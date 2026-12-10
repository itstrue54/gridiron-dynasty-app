package com.nflsim.data.roster

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.Conference
import com.nflsim.engine.model.LeagueNames
import com.nflsim.engine.model.Position
import com.nflsim.engine.model.TeamSeed
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The league block as the editor shows it. Blank: the game's own name. */
data class LeagueFields(
    val name: String = "", val short: String = "",
    val americanName: String = "", val americanShort: String = "",
    val continentalName: String = "", val continentalShort: String = "",
    val wildCard: String = "", val divisional: String = "",
    val conferenceChampionship: String = "", val championship: String = "",
)

/** A club as the editor shows it, by the [slot] it takes. Blank: the slot's default. */
data class ClubFields(
    val slot: String, val abbrev: String = "", val city: String = "",
    val nickname: String = "", val stadium: String = "",
)

/** A player as the editor shows it. Null: the game generates it. */
data class PlayerFields(
    val name: String, val position: String,
    val overall: Int? = null, val number: Int? = null, val age: Int? = null,
)

/** An edit, made or refused with a reason the player reads. */
sealed interface Edit {
    data class Ok(val draft: RosterDraft) : Edit
    data class Refused(val why: String) : Edit
}

/** A file opened in the editor: a draft, or null with [errors] saying why not. */
data class Opened(val draft: RosterDraft?, val notes: List<String>, val errors: List<String>)

/**
 * A roster file (SPEC 9.4) as the roster editor changes it: the document
 * itself, a field at a time. Everything the editor does not show - ratings,
 * staff, schemes, keys it has never heard of - is carried through untouched,
 * and a field set blank is taken out of the file, so the game's default
 * stands. Clubs are held by slot, the default abbreviation of the club they
 * replace, placed exactly as LeagueImport places them, and every field is
 * read the way RosterJson reads it - what the editor shows is what imports.
 * A team the importer would skip is kept as written and listed in
 * [notShown]. It always writes the "teams" shape.
 */
class RosterDraft private constructor(
    /** The file's top-level keys but "teams" and "_readme": the league, players with no team, anything else. */
    private val rest: JsonObject,
    /** Each changed club, by slot. A club with no changes and no players is not here. */
    private val clubs: Map<String, JsonObject>,
    /** Teams the importer skips, as the file wrote them. */
    private val kept: List<Kept>,
) {
    private data class Kept(val team: JsonElement, val label: String)

    companion object {
        /** The 32 slots, in the game's order; each one's defaults. */
        val slots: List<TeamSeed> get() = LeagueGenerator.teamSeeds

        /** Positions a player can be given: every one the game has, as the importer reads them. */
        val positions: List<String> = Position.entries.map { it.label }

        private val OVERALL = 40..99
        private val NUMBER = 0..99
        private val AGE = 20..45
        private const val ABBREV_MAX = 4

        fun empty(): RosterDraft = RosterDraft(JsonObject(emptyMap()), emptyMap(), emptyList())

        /** Opens any roster file the importer reads as JSON. A CSV, or anything else, opens nothing. */
        fun open(text: String): Opened {
            val root = if (!RosterJson.looksLikeJson(text)) null
                else runCatching { reader.parseToJsonElement(text) }.getOrNull()
            if (root == null) return Opened(null, emptyList(), listOf("This file is not JSON, so the editor cannot open it."))
            val file = when (root) {
                is JsonArray -> JsonObject(mapOf("players" to root))
                is JsonObject -> root
                else -> return Opened(null, emptyList(), listOf("This file is not a roster file."))
            }
            if (listOf("teams", "players", "league").none { it in file }) {
                return Opened(null, emptyList(), listOf("There are no teams, players or league in this file."))
            }
            val teams = file["teams"]?.let { it as? JsonArray ?: return Opened(null, emptyList(), listOf("\"teams\" in this file is not a list.")) }
            val loose = file["players"]?.let { it as? JsonArray ?: return Opened(null, emptyList(), listOf("\"players\" in this file is not a list.")) }

            val clubs = linkedMapOf<String, JsonObject>()
            val kept = mutableListOf<Kept>()
            val notes = mutableListOf<String>()

            // LeagueImport.placeClubs, step for step: the slot it names, its own abbreviation's in its
            // division, the first free in its division, then in its conference, then anywhere.
            fun place(team: JsonObject, where: String) {
                val abbrev = team.text(ABBREV).uppercase()
                if (abbrev.isEmpty()) { kept += Kept(team, "${label(team).ifEmpty { where }}: it has no abbreviation"); return }
                val slot = team.text(SLOT).uppercase()
                val conference = team.text(CONFERENCE).takeIf { it.isNotEmpty() }?.let(RosterJson::conferenceOf)
                val division = team.text(DIVISION).takeIf { it.isNotEmpty() }?.let(RosterJson::divisionOf)
                fun free(s: TeamSeed) = s.abbrev !in clubs
                fun fits(s: TeamSeed) = (conference == null || s.conference == conference) && (division == null || s.division == division)
                val named = slot.takeIf { it.isNotEmpty() }?.let { s -> slots.firstOrNull { free(it) && it.abbrev == s } }
                val seed = named
                    ?: slots.firstOrNull { free(it) && it.abbrev == abbrev && fits(it) }
                    ?: slots.firstOrNull { free(it) && fits(it) }
                    ?: slots.firstOrNull { free(it) && (conference == null || it.conference == conference) }
                    ?: slots.firstOrNull(::free)
                // A 33rd club: the importer refuses the whole file, and says so.
                if (seed == null) { kept += Kept(team, "${label(team)}: a league has 32 clubs"); return }
                if (slot.isNotEmpty() && named == null) notes += "$abbrev: " +
                    (if (slots.any { it.abbrev == slot }) "the slot $slot is already taken by another club"
                    else "no club in the game has the slot $slot") + ", so it is in slot ${seed.abbrev}."
                clubs[seed.abbrev] = team.withPlayers(team.players().map { p ->
                    // A player's team that says his own club's name says nothing - and would not follow a rename.
                    if (p is JsonObject && p.playerText(TEAM).uppercase() == abbrev) p.withPlayerField(TEAM, "", null) else p
                })
            }

            teams?.forEachIndexed { i, t ->
                if (t is JsonObject) place(t, "team ${i + 1}") else kept += Kept(t, "team ${i + 1}: not a team")
            }

            // Players listed on their own go under their club; those with none, or with a club the
            // importer would not find, stay in "players". Like the importer, a flat list's clubs come
            // from its players' teams only when the file lists no clubs of its own.
            val clubsFromPlayers = clubs.isEmpty() && kept.none { (it.team as? JsonObject)?.text(ABBREV)?.isNotEmpty() == true }
            val free = mutableListOf<JsonElement>()
            var moved = 0
            loose?.forEach { p ->
                val team = (p as? JsonObject)?.playerText(TEAM)?.uppercase().orEmpty()
                val slot = clubs.entries.firstOrNull { (s, t) -> abbrevIn(s, t) == team }?.key
                when {
                    team.isEmpty() -> free += p
                    slot != null -> clubs[slot] = clubs.getValue(slot).let { it.withPlayers(it.players() + (p as JsonObject).withPlayerField(TEAM, "", null)) }
                    clubsFromPlayers -> place(JsonObject(mapOf("abbrev" to JsonPrimitive(team),
                        "players" to JsonArray(listOf((p as JsonObject).withPlayerField(TEAM, "", null))))), team)
                    else -> { free += p; return@forEach }
                }
                if (team.isNotEmpty()) moved++
            }

            val rest = LinkedHashMap(file)
            listOf("teams", "players", README).forEach { rest.remove(it) }
            if (free.isNotEmpty()) rest["players"] = JsonArray(free)

            if (root is JsonArray || moved > 0) {
                notes += "The editor saves the \"teams\" shape: players listed with a team are now under their club" +
                    if (free.isNotEmpty()) "; ${free.size} kept in \"players\"." else "."
            }
            clubs.entries.groupBy { (s, t) -> abbrevIn(s, t) }.filter { it.value.size > 1 }.forEach { (abbrev, twice) ->
                notes += "$abbrev is the abbreviation of ${twice.size} clubs; give each its own."
            }
            if (kept.isNotEmpty()) notes += "${kept.size} team${if (kept.size == 1) "" else "s"} kept in the file but not shown in the editor."
            val draft = RosterDraft(JsonObject(rest), clubs.filter { (s, t) -> changed(s, t) }, kept)
            return Opened(draft, notes, emptyList())
        }

        private const val README = "_readme"

        private val readme = JsonArray(listOf(
            "Fourth & Forever roster file, made with the roster editor. It is your own data: nothing like it ships with the game.",
            "It needs Fourth & Forever 1.1 or later.",
            "In the app: title screen -> Start with my own rosters -> pick this file.",
            "Anything left out keeps the game's default.",
        ).map(::JsonPrimitive))

        private val reader = Json { isLenient = true }

        @OptIn(ExperimentalSerializationApi::class)
        private val writer = Json { prettyPrint = true; prettyPrintIndent = "  " }

        // Team and league keys as RosterJson reads them: these spellings, any case, the first listed winning.
        private val SLOT = listOf("slot")
        private val ABBREV = listOf("abbrev", "abbreviation", "abbr", "code")
        private val CITY = listOf("city", "location", "market")
        private val NICKNAME = listOf("nickname", "name", "mascot")
        private val STADIUM = listOf("stadium")
        private val CONFERENCE = listOf("conference", "conf")
        private val DIVISION = listOf("division", "div")
        /** What every written team carries; any other key, or a player, is a change. */
        private val PLACEMENT = SLOT + ABBREV + CONFERENCE + DIVISION
        private val NAME = listOf("name")
        private val SHORT = listOf("short", "abbrev", "abbreviation")
        private val FULL_NAME = listOf("name", "full")
        private val CONFERENCES = listOf("conferences")
        private val CHAMPIONSHIP = listOf("championship", "championshipGame", "final")
        private val WILD_CARD = listOf("wildCard")
        private val DIVISIONAL = listOf("divisional")
        private val CONFERENCE_CHAMPIONSHIP = listOf("conferenceChampionship")
        /** A player's keys are matched loosely, as RosterImporter matches a column (RosterFormat.normalise). */
        private val TEAM = RosterFormat.Columns.TEAM

        private fun changed(slot: String, team: JsonObject): Boolean =
            team.players().isNotEmpty() || abbrevIn(slot, team) != slot ||
                team.keys.any { k -> !k.isOneOf(PLACEMENT) && k != "players" && k != "roster" }

        /** The abbreviation a team in [slot] imports under. */
        private fun abbrevIn(slot: String, team: JsonObject): String = team.text(ABBREV).uppercase().ifEmpty { slot }

        private fun label(team: JsonObject): String =
            listOf(team.text(ABBREV).uppercase(), team.text(CITY), team.text(NICKNAME)).filter { it.isNotEmpty() }.joinToString(" ")

        private fun fieldsOf(p: JsonObject): PlayerFields {
            val name = p.playerText(RosterFormat.Columns.FULL).ifEmpty {
                listOf(p.playerText(RosterFormat.Columns.FIRST), p.playerText(RosterFormat.Columns.LAST)).filter { it.isNotEmpty() }.joinToString(" ")
            }
            val position = p.playerText(RosterFormat.Columns.POSITION).let { RosterFormat.POSITION_ALIASES[RosterFormat.normalise(it)]?.label ?: it }
            return PlayerFields(name, position, p.playerText(RosterFormat.Columns.OVERALL).toIntOrNull(),
                p.playerText(RosterFormat.Columns.JERSEY).toIntOrNull(), p.playerText(RosterFormat.Columns.AGE).toIntOrNull())
        }

        private fun String.isOneOf(aliases: List<String>) = aliases.any { equals(it, ignoreCase = true) }

        /** The key RosterJson reads for [aliases]: the first spelling the object has, in any case. */
        private fun JsonObject.keyOf(aliases: List<String>): String? =
            aliases.firstNotNullOfOrNull { a -> keys.firstOrNull { it.equals(a, ignoreCase = true) } }

        /** The text RosterJson reads for [aliases], trimmed; "" if there is none. */
        private fun JsonObject.text(aliases: List<String>): String =
            keyOf(aliases)?.let { (this[it] as? JsonPrimitive)?.content?.trim() }.orEmpty()

        /**
         * This object with [value] under [key] - in its place, if it has one - and every other
         * key [matches] gone; a null value takes them all out. The other keys keep their places.
         */
        private fun JsonObject.put(matches: (String) -> Boolean, key: String, value: JsonElement?): JsonObject {
            val out = LinkedHashMap<String, JsonElement>()
            forEach { (k, v) ->
                when {
                    !matches(k) -> out[k] = v
                    k == key && value != null -> out[k] = value
                }
            }
            if (value != null && key !in out) out[key] = value
            return JsonObject(out)
        }

        /**
         * A text under the key RosterJson reads (the first of [aliases] if there is none), only if
         * it differs from what is there: an unchanged field is not touched. Blank takes it out.
         */
        private fun JsonObject.withText(aliases: List<String>, value: String): JsonObject {
            val v = value.trim()
            if (v == text(aliases)) return this
            return put({ it.isOneOf(aliases) }, keyOf(aliases) ?: aliases.first(), v.takeIf { it.isNotEmpty() }?.let(::JsonPrimitive))
        }

        private fun JsonObject.playerKey(names: Set<String>): String? = keys.firstOrNull { RosterFormat.normalise(it) in names }

        /** A player's field as RosterJson reads it into a row: JSON null is no value. */
        private fun JsonObject.playerText(names: Set<String>): String =
            playerKey(names)?.let { this[it] as? JsonPrimitive }?.takeUnless { it is JsonNull }?.content?.trim().orEmpty()

        private fun JsonObject.withPlayerField(names: Set<String>, key: String, value: JsonElement?): JsonObject =
            put({ RosterFormat.normalise(it) in names }, playerKey(names) ?: key, value)

        private fun JsonObject.withPlayerNumber(names: Set<String>, key: String, was: Int?, value: Int?): JsonObject =
            if (value == was) this else withPlayerField(names, key, value?.let(::JsonPrimitive))

        /** The team's players, under "players" or "roster" as the importer reads them. */
        private fun JsonObject.players(): List<JsonElement> = (this["players"] as? JsonArray ?: this["roster"] as? JsonArray).orEmpty()

        private fun JsonObject.withPlayers(players: List<JsonElement>): JsonObject {
            val key = if (this["players"] !is JsonArray && this["roster"] is JsonArray) "roster" else "players"
            return put({ it == key }, key, JsonArray(players))
        }

        private fun JsonObject.stadiumKey(): String? = keys.firstOrNull { it.isOneOf(STADIUM) }

        private fun JsonObject.stadium(): String = when (val s = stadiumKey()?.let { this[it] }) {
            is JsonObject -> s.text(NAME)
            is JsonPrimitive -> if (s is JsonNull) "" else s.content.trim()
            else -> ""
        }

        private fun JsonObject.withStadium(value: String): JsonObject {
            val v = value.trim()
            if (v == stadium()) return this
            val key = stadiumKey()
            // A stadium written as an object keeps its other fields; only its name changes.
            val obj = key?.let { this[it] } as? JsonObject
            val written = when {
                obj != null -> obj.withText(NAME, v).takeIf { it.isNotEmpty() }
                v.isEmpty() -> null
                else -> JsonPrimitive(v)
            }
            return put({ it.isOneOf(STADIUM) }, key ?: "stadium", written)
        }

        /** The key RosterJson takes a conference's names from - the last that names it - and those names. */
        private fun JsonObject.conference(c: Conference): Pair<String, Pair<String, String>>? {
            var found: Pair<String, Pair<String, String>>? = null
            forEach { (k, v) ->
                if (RosterJson.conferenceOf(k) != c) return@forEach
                val names = when (v) {
                    is JsonPrimitive -> v.content.trim().takeIf { it.isNotEmpty() }?.let { it to "" }
                    is JsonObject -> (v.text(FULL_NAME) to v.text(SHORT)).takeIf { (n, s) -> n.isNotEmpty() || s.isNotEmpty() }
                    else -> null
                }
                if (names != null) found = k to names
            }
            return found
        }

        private fun Enum<*>.word(): String = name.lowercase().replaceFirstChar { it.uppercase() }
    }

    val league: LeagueFields get() {
        val l = rest["league"] as? JsonObject ?: return LeagueFields()
        val conferences = l.keyOf(CONFERENCES)?.let { l[it] } as? JsonObject
        val (americanName, americanShort) = conferences?.conference(Conference.AMERICAN)?.second ?: ("" to "")
        val (continentalName, continentalShort) = conferences?.conference(Conference.CONTINENTAL)?.second ?: ("" to "")
        return LeagueFields(l.text(NAME), l.text(SHORT), americanName, americanShort, continentalName, continentalShort,
            l.text(WILD_CARD), l.text(DIVISIONAL), l.text(CONFERENCE_CHAMPIONSHIP), l.text(CHAMPIONSHIP))
    }

    /**
     * The names the game will use, read from the league block by the importer itself: a
     * conference given only a name takes it as its short too, and one given only a short
     * takes it as its name - so a default shown beside a field is the one that imports.
     */
    fun names(): LeagueNames =
        rest["league"]?.let { RosterJson.parse(JsonObject(mapOf("league" to it)).toString()).names } ?: LeagueNames()

    fun club(slot: String): ClubFields {
        require(slots.any { it.abbrev == slot }) { "no slot $slot" }
        val t = clubs[slot] ?: return ClubFields(slot)
        return ClubFields(slot, abbrev = abbrevIn(slot, t).takeIf { it != slot }.orEmpty(),
            city = t.text(CITY), nickname = t.text(NICKNAME), stadium = t.stadium())
    }

    fun players(slot: String): List<PlayerFields> =
        clubs[slot]?.players().orEmpty().filterIsInstance<JsonObject>().map(::fieldsOf)

    /** The slots whose club the file changes, in the game's order. */
    val changedSlots: Set<String> get() = slots.map { it.abbrev }.filter { it in clubs }.toSet()

    /** What the file holds that the editor keeps but does not show: teams the importer skips, players with no team, other keys. */
    val notShown: List<String> get() = kept.map { it.label } +
        listOfNotNull((rest["players"] as? JsonArray)?.size?.takeIf { it > 0 }?.let { "$it player${if (it == 1) "" else "s"} with no club" }) +
        rest.keys.filter { it != "league" && it != "players" }.map { "\"$it\"" }

    fun withLeague(f: LeagueFields): RosterDraft {
        var l = rest["league"] as? JsonObject ?: JsonObject(emptyMap())
        l = l.withText(NAME, f.name).withText(SHORT, f.short)
            .withText(WILD_CARD, f.wildCard).withText(DIVISIONAL, f.divisional)
            .withText(CONFERENCE_CHAMPIONSHIP, f.conferenceChampionship)
            .withText(CHAMPIONSHIP, f.championship)
        val conferencesKey = l.keyOf(CONFERENCES)
        var conferences = conferencesKey?.let { l[it] } as? JsonObject ?: JsonObject(emptyMap())
        listOf(
            Triple(Conference.AMERICAN, f.americanName, f.americanShort),
            Triple(Conference.CONTINENTAL, f.continentalName, f.continentalShort),
        ).forEach { (c, name, short) ->
            val now = name.trim() to short.trim()
            val read = conferences.conference(c)
            if (now == (read?.second ?: ("" to ""))) return@forEach
            // Into the entry the importer reads, any other for the conference gone; a bare name becomes an object.
            val key = read?.first ?: conferences.keys.firstOrNull { RosterJson.conferenceOf(it) == c } ?: c.word()
            val obj = (read?.first?.let { conferences[it] } as? JsonObject ?: JsonObject(emptyMap()))
                .withText(FULL_NAME, now.first).withText(SHORT, now.second)
            conferences = conferences.put({ RosterJson.conferenceOf(it) == c }, key, obj.takeIf { it.isNotEmpty() })
        }
        l = l.put({ it.isOneOf(CONFERENCES) }, conferencesKey ?: "conferences", conferences.takeIf { it.isNotEmpty() })
        return RosterDraft(rest.put({ it == "league" }, "league", l.takeIf { it.isNotEmpty() }), clubs, kept)
    }

    fun withClub(f: ClubFields): Edit {
        if (slots.none { it.abbrev == f.slot }) return Edit.Refused("There is no club in slot ${f.slot}.")
        val abbrev = f.abbrev.trim().uppercase().ifEmpty { f.slot }
        // Checked only when it changes: a file's own odd abbreviation stays until it is.
        if (abbrev != abbrevOf(f.slot)) {
            if (abbrev.length > ABBREV_MAX) return Edit.Refused("An abbreviation is at most $ABBREV_MAX characters.")
            if (!abbrev.all(Char::isLetterOrDigit)) return Edit.Refused("An abbreviation is letters and digits only, no spaces.")
        }
        slots.firstOrNull { it.abbrev != f.slot && abbrevOf(it.abbrev) == abbrev }?.let {
            return Edit.Refused("The ${nameOf(it)} already use $abbrev.")
        }
        val team = teamOf(f.slot).withText(ABBREV, abbrev)
            .withText(CITY, f.city).withText(NICKNAME, f.nickname).withStadium(f.stadium)
        return Edit.Ok(withTeam(f.slot, team))
    }

    /** Adds a player to the club in [slot] (null [index]) or changes the one at [index]; only the fields that changed are written. */
    fun withPlayer(slot: String, index: Int?, p: PlayerFields): Edit {
        if (slots.none { it.abbrev == slot }) return Edit.Refused("There is no club in slot $slot.")
        val team = teamOf(slot)
        val list = team.players()
        val objects = list.indices.filter { list[it] is JsonObject }
        val at = index?.let { objects.getOrNull(it) ?: return Edit.Refused("That player is not on the list.") }
        val old = at?.let { list[it] as JsonObject } ?: JsonObject(emptyMap())
        val was = fieldsOf(old)
        val name = p.name.trim()
        val position = p.position.trim().uppercase()
        val why = when {
            name.isEmpty() -> "A player needs a name."
            position.isEmpty() -> "A player needs a position."
            // The editor checks what is changed: a file's own odd value stays until it is.
            position != was.position && position !in positions -> "Position must be one of ${positions.joinToString(" ")}."
            p.overall != was.overall && p.overall != null && p.overall !in OVERALL -> "Overall must be ${OVERALL.first} to ${OVERALL.last}."
            p.number != was.number && p.number != null && p.number !in NUMBER -> "Number must be ${NUMBER.first} to ${NUMBER.last}."
            p.age != was.age && p.age != null && p.age !in AGE -> "Age must be ${AGE.first} to ${AGE.last}."
            else -> null
        }
        if (why != null) return Edit.Refused(why)
        var player = old
        if (name != was.name) {
            player = player.withPlayerField(RosterFormat.Columns.FIRST + RosterFormat.Columns.LAST, "", null)
                .withPlayerField(RosterFormat.Columns.FULL, "name", JsonPrimitive(name))
        }
        if (position != was.position) player = player.withPlayerField(RosterFormat.Columns.POSITION, "position", JsonPrimitive(position))
        player = player.withPlayerNumber(RosterFormat.Columns.OVERALL, "overall", was.overall, p.overall)
            .withPlayerNumber(RosterFormat.Columns.JERSEY, "number", was.number, p.number)
            .withPlayerNumber(RosterFormat.Columns.AGE, "age", was.age, p.age)
        val players = if (at == null) list + player else list.toMutableList().also { it[at] = player }
        return Edit.Ok(withTeam(slot, team.withPlayers(players)))
    }

    fun withoutPlayer(slot: String, index: Int): RosterDraft {
        val team = clubs[slot] ?: return this
        val list = team.players()
        val at = list.indices.filter { list[it] is JsonObject }.getOrNull(index) ?: return this
        return withTeam(slot, team.withPlayers(list.toMutableList().also { it.removeAt(at) }))
    }

    /** The file: pretty JSON in the "teams" shape, a note on what it is first. */
    fun toJson(): String {
        val out = linkedMapOf<String, JsonElement>(README to readme)
        rest["league"]?.let { out["league"] = it }
        out["teams"] = JsonArray(slots.mapNotNull { s -> clubs[s.abbrev]?.let { written(s, it) } } + kept.map { it.team })
        rest.forEach { (k, v) -> if (k !in out) out[k] = v }
        return writer.encodeToString(JsonElement.serializer(), JsonObject(out))
    }

    /** A club as written: where it goes first - slot, abbreviation, conference, division - then the rest as it was. */
    private fun written(seed: TeamSeed, team: JsonObject): JsonObject {
        val out = linkedMapOf<String, JsonElement>(
            "slot" to JsonPrimitive(seed.abbrev),
            "abbrev" to JsonPrimitive(abbrevIn(seed.abbrev, team)),
            "conference" to JsonPrimitive(seed.conference.word()),
            "division" to JsonPrimitive(seed.division.word()),
        )
        team.forEach { (k, v) -> if (!k.isOneOf(PLACEMENT)) out[k] = v }
        return JsonObject(out)
    }

    private fun teamOf(slot: String): JsonObject =
        clubs[slot] ?: JsonObject(mapOf("slot" to JsonPrimitive(slot), "abbrev" to JsonPrimitive(slot)))

    /** The draft with [team] in [slot] - or without it, when it no longer changes anything. */
    private fun withTeam(slot: String, team: JsonObject): RosterDraft =
        RosterDraft(rest, if (changed(slot, team)) clubs + (slot to team) else clubs - slot, kept)

    private fun abbrevOf(slot: String): String = clubs[slot]?.let { abbrevIn(slot, it) } ?: slot

    private fun nameOf(seed: TeamSeed): String {
        val c = club(seed.abbrev)
        return "${c.city.ifEmpty { seed.city }} ${c.nickname.ifEmpty { seed.nickname }}"
    }

    override fun equals(other: Any?): Boolean =
        other is RosterDraft && rest == other.rest && clubs == other.clubs && kept == other.kept

    override fun hashCode(): Int = (rest.hashCode() * 31 + clubs.hashCode()) * 31 + kept.hashCode()
}

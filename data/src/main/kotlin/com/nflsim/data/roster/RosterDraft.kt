package com.nflsim.data.roster

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.Conference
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
 * replace; a team the editor cannot give a slot is kept as written and
 * listed in [notShown]. It always writes the "teams" shape.
 */
class RosterDraft private constructor(
    /** The file's top-level keys but "teams" and "_readme": the league, players with no team, anything else. */
    private val rest: JsonObject,
    /** Each changed club, by slot. A club with no changes and no players is not here. */
    private val clubs: Map<String, JsonObject>,
    /** Teams with no slot of their own, as the file wrote them. */
    private val kept: List<Kept>,
) {
    private data class Kept(val team: JsonElement, val label: String)

    companion object {
        /** The 32 slots, in the game's order; each one's defaults. */
        val slots: List<TeamSeed> get() = LeagueGenerator.teamSeeds

        /** Positions a player can be given: the game's 17. */
        val positions: List<String> = listOf("QB", "RB", "FB", "WR", "TE", "LT", "LG", "C", "RG", "RT",
            "EDGE", "DT", "LB", "CB", "S", "K", "P")

        private val OVERALL = 40..99
        private val NUMBER = 0..99
        private val AGE = 20..45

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

            // A team takes the slot it names; else its own abbreviation's, else the first free in its division - the importer's order.
            fun place(team: JsonObject, where: String) {
                val slot = team.field(SLOT).uppercase()
                val abbrev = team.field(ABBREV).uppercase()
                val conference = team.field(CONFERENCE).takeIf { it.isNotEmpty() }?.let(RosterJson::conferenceOf)
                val division = team.field(DIVISION).takeIf { it.isNotEmpty() }?.let(RosterJson::divisionOf)
                fun free(s: TeamSeed) = s.abbrev !in clubs
                fun fits(s: TeamSeed) = (conference == null || s.conference == conference) && (division == null || s.division == division)
                val own = slots.firstOrNull { it.abbrev == abbrev && fits(it) }
                val (seed, why) = when {
                    slot.isNotEmpty() -> slots.firstOrNull { it.abbrev == slot }
                        .let { s -> if (s == null) null to "no club has the slot $slot" else s.takeIf(::free) to "an earlier team has the slot $slot" }
                    abbrev.isEmpty() -> null to "it has no abbreviation"
                    own != null -> own.takeIf(::free) to "an earlier team has the slot $abbrev"
                    else -> slots.firstOrNull { free(it) && fits(it) } to "no free place in its division"
                }
                if (seed != null) clubs[seed.abbrev] = team.withPlayers(team.players().map { p ->
                    // A player's team that says his own club's name says nothing - and would not follow a rename.
                    if (p is JsonObject && p.field(TEAM).uppercase() == abbrev) p.with(TEAM, "", null) else p
                })
                else kept += Kept(team, "${label(team).ifEmpty { where }}: $why")
            }

            teams?.forEachIndexed { i, t ->
                if (t is JsonObject) place(t, "team ${i + 1}") else kept += Kept(t, "team ${i + 1}: not a team")
            }

            // Players listed on their own go under their club; those with none stay in "players".
            val free = mutableListOf<JsonElement>()
            var moved = 0
            loose?.forEach { p ->
                val team = (p as? JsonObject)?.field(TEAM)?.uppercase().orEmpty()
                if (team.isEmpty()) { free += p; return@forEach }
                val player = (p as JsonObject).with(TEAM, "", null)
                moved++
                val slot = clubs.entries.firstOrNull { (s, t) -> t.field(ABBREV).uppercase().ifEmpty { s } == team }?.key
                val k = kept.indexOfFirst { (it.team as? JsonObject)?.field(ABBREV)?.uppercase() == team }
                when {
                    slot != null -> clubs[slot] = clubs.getValue(slot).let { it.withPlayers(it.players() + player) }
                    k >= 0 -> kept[k] = kept[k].copy(team = (kept[k].team as JsonObject).let { it.withPlayers(it.players() + player) })
                    else -> place(JsonObject(mapOf("abbrev" to JsonPrimitive(team), "players" to JsonArray(listOf(player)))), team)
                }
            }

            val rest = LinkedHashMap(file)
            listOf("teams", "players", README).forEach { rest.remove(it) }
            if (free.isNotEmpty()) rest["players"] = JsonArray(free)

            val notes = mutableListOf<String>()
            if (root is JsonArray || moved > 0) {
                notes += "The editor saves the \"teams\" shape: players listed with a team are now under their club" +
                    if (free.isNotEmpty()) "; ${free.size} with no team ${if (free.size == 1) "is" else "are"} kept in \"players\"." else "."
            }
            if (kept.isNotEmpty()) notes += "${kept.size} team${if (kept.size == 1) "" else "s"} kept in the file but not shown in the editor."
            val draft = RosterDraft(JsonObject(rest), clubs.filter { (s, t) -> changed(s, t) }, kept)
            return Opened(draft, notes, emptyList())
        }

        private const val README = "_readme"

        private val readme = JsonArray(listOf(
            "Gridiron Dynasty roster file, made with the roster editor. It is your own data: nothing like it ships with the game.",
            "It needs Gridiron Dynasty 1.1 or later.",
            "In the app: title screen -> Start with my own rosters -> pick this file.",
            "Anything left out keeps the game's default.",
        ).map(::JsonPrimitive))

        private val reader = Json { isLenient = true }

        @OptIn(ExperimentalSerializationApi::class)
        private val writer = Json { prettyPrint = true; prettyPrintIndent = "  " }

        // Keys as RosterJson reads them, normalised (RosterFormat.normalise).
        private val SLOT = setOf("slot")
        private val ABBREV = setOf("abbrev", "abbreviation", "abbr", "code")
        private val CITY = setOf("city", "location", "market")
        private val NICKNAME = setOf("nickname", "name", "mascot")
        private val STADIUM = setOf("stadium")
        private val CONFERENCE = setOf("conference", "conf")
        private val DIVISION = setOf("division", "div")
        private val LISTS = setOf("players", "roster")
        /** What every written team carries; any other key, or a player, is a change. */
        private val PLACEMENT = SLOT + ABBREV + CONFERENCE + DIVISION
        private val TEAM = RosterFormat.Columns.TEAM
        private val NAME = setOf("name")
        private val SHORT = setOf("short", "abbrev", "abbreviation")
        private val FULL_NAME = setOf("name", "full")
        private val CONFERENCES = setOf("conferences")
        private val CHAMPIONSHIP = setOf("championship", "championshipgame", "final")
        private val WILD_CARD = setOf("wildcard")
        private val DIVISIONAL = setOf("divisional")
        private val CONFERENCE_CHAMPIONSHIP = setOf("conferencechampionship")

        private fun changed(slot: String, team: JsonObject): Boolean =
            team.players().isNotEmpty() ||
                team.field(ABBREV).uppercase().let { it.isNotEmpty() && it != slot } ||
                team.keys.any { RosterFormat.normalise(it) !in PLACEMENT + LISTS }

        private fun label(team: JsonObject): String =
            listOf(team.field(ABBREV).uppercase(), team.field(CITY), team.field(NICKNAME)).filter { it.isNotEmpty() }.joinToString(" ")

        private fun fieldsOf(p: JsonObject): PlayerFields {
            val name = p.field(RosterFormat.Columns.FULL).ifEmpty {
                listOf(p.field(RosterFormat.Columns.FIRST), p.field(RosterFormat.Columns.LAST)).filter { it.isNotEmpty() }.joinToString(" ")
            }
            val position = p.field(RosterFormat.Columns.POSITION).let { RosterFormat.POSITION_ALIASES[RosterFormat.normalise(it)]?.label ?: it }
            return PlayerFields(name, position, p.number(RosterFormat.Columns.OVERALL),
                p.number(RosterFormat.Columns.JERSEY), p.number(RosterFormat.Columns.AGE))
        }

        /** The text under the first of [names], trimmed; "" if there is none. */
        private fun JsonObject.field(names: Set<String>): String =
            entries.firstOrNull { RosterFormat.normalise(it.key) in names }?.value
                ?.let { it as? JsonPrimitive }?.takeUnless { it is JsonNull }?.content?.trim().orEmpty()

        private fun JsonObject.number(names: Set<String>): Int? = field(names).toIntOrNull()

        /**
         * This object with [value] under the first of [names] (or [key], if it has none) and the
         * others gone; a null value takes them all out. The other keys keep their places.
         */
        private fun JsonObject.with(names: Set<String>, key: String, value: JsonElement?): JsonObject {
            val out = LinkedHashMap<String, JsonElement>()
            var set = false
            forEach { (k, v) ->
                when {
                    RosterFormat.normalise(k) !in names -> out[k] = v
                    value != null && !set -> { out[k] = value; set = true }
                }
            }
            if (value != null && !set) out[key] = value
            return JsonObject(out)
        }

        /** [with] a text, only if it differs from what is there: an unchanged field is not touched. Blank takes it out. */
        private fun JsonObject.withText(names: Set<String>, key: String, value: String): JsonObject {
            val v = value.trim()
            return if (v == field(names)) this else with(names, key, v.takeIf { it.isNotEmpty() }?.let(::JsonPrimitive))
        }

        private fun JsonObject.withNumber(names: Set<String>, key: String, was: Int?, value: Int?): JsonObject =
            if (value == was) this else with(names, key, value?.let(::JsonPrimitive))

        /** The team's players, under "players" or "roster" as the importer reads them. */
        private fun JsonObject.players(): List<JsonElement> = (this["players"] as? JsonArray ?: this["roster"] as? JsonArray).orEmpty()

        private fun JsonObject.withPlayers(players: List<JsonElement>): JsonObject {
            val key = if (this["players"] !is JsonArray && this["roster"] is JsonArray) "roster" else "players"
            return with(setOf(key), key, JsonArray(players))
        }

        private fun JsonObject.stadium(): String = when (val s = entries.firstOrNull { RosterFormat.normalise(it.key) in STADIUM }?.value) {
            is JsonObject -> s.field(NAME)
            is JsonPrimitive -> if (s is JsonNull) "" else s.content.trim()
            else -> ""
        }

        private fun JsonObject.withStadium(value: String): JsonObject {
            val v = value.trim()
            if (v == stadium()) return this
            // A stadium written as an object keeps its other fields; only its name changes.
            val obj = entries.firstOrNull { RosterFormat.normalise(it.key) in STADIUM }?.value as? JsonObject
            val written = when {
                obj != null -> obj.withText(NAME, "name", v).takeIf { it.isNotEmpty() }
                v.isEmpty() -> null
                else -> JsonPrimitive(v)
            }
            return with(STADIUM, "stadium", written)
        }

        private fun Enum<*>.word(): String = name.lowercase().replaceFirstChar { it.uppercase() }
    }

    val league: LeagueFields get() {
        val l = rest["league"] as? JsonObject ?: return LeagueFields()
        val conferences = l.entries.firstOrNull { RosterFormat.normalise(it.key) in CONFERENCES }?.value as? JsonObject
        fun conference(c: Conference): Pair<String, String> =
            when (val e = conferences?.entries?.firstOrNull { RosterJson.conferenceOf(it.key) == c }?.value) {
                is JsonObject -> e.field(FULL_NAME) to e.field(SHORT)
                is JsonPrimitive -> (if (e is JsonNull) "" else e.content.trim()) to ""
                else -> "" to ""
            }
        val (americanName, americanShort) = conference(Conference.AMERICAN)
        val (continentalName, continentalShort) = conference(Conference.CONTINENTAL)
        return LeagueFields(l.field(NAME), l.field(SHORT), americanName, americanShort, continentalName, continentalShort,
            l.field(WILD_CARD), l.field(DIVISIONAL), l.field(CONFERENCE_CHAMPIONSHIP), l.field(CHAMPIONSHIP))
    }

    fun club(slot: String): ClubFields {
        require(slots.any { it.abbrev == slot }) { "no slot $slot" }
        val t = clubs[slot] ?: return ClubFields(slot)
        return ClubFields(slot, abbrev = t.field(ABBREV).uppercase().takeIf { it != slot }.orEmpty(),
            city = t.field(CITY), nickname = t.field(NICKNAME), stadium = t.stadium())
    }

    fun players(slot: String): List<PlayerFields> =
        clubs[slot]?.players().orEmpty().filterIsInstance<JsonObject>().map(::fieldsOf)

    /** The slots whose club the file changes, in the game's order. */
    val changedSlots: Set<String> get() = slots.map { it.abbrev }.filter { it in clubs }.toSet()

    /** What the file holds that the editor keeps but does not show: teams with no slot, players with no team, other keys. */
    val notShown: List<String> get() = kept.map { it.label } +
        listOfNotNull((rest["players"] as? JsonArray)?.size?.takeIf { it > 0 }?.let { "$it player${if (it == 1) "" else "s"} with no team" }) +
        rest.keys.filter { it != "league" && it != "players" }.map { "\"$it\"" }

    fun withLeague(f: LeagueFields): RosterDraft {
        var l = rest["league"] as? JsonObject ?: JsonObject(emptyMap())
        l = l.withText(NAME, "name", f.name).withText(SHORT, "short", f.short)
            .withText(WILD_CARD, "wildCard", f.wildCard).withText(DIVISIONAL, "divisional", f.divisional)
            .withText(CONFERENCE_CHAMPIONSHIP, "conferenceChampionship", f.conferenceChampionship)
            .withText(CHAMPIONSHIP, "championship", f.championship)
        var conferences = l.entries.firstOrNull { RosterFormat.normalise(it.key) in CONFERENCES }?.value as? JsonObject ?: JsonObject(emptyMap())
        val was = league
        listOf(
            Triple(Conference.AMERICAN, f.americanName to f.americanShort, was.americanName to was.americanShort),
            Triple(Conference.CONTINENTAL, f.continentalName to f.continentalShort, was.continentalName to was.continentalShort),
        ).forEach { (c, now, before) ->
            val name = now.first.trim() to now.second.trim()
            if (name == before) return@forEach
            val key = conferences.keys.firstOrNull { RosterJson.conferenceOf(it) == c } ?: c.word()
            // A conference written as a bare name becomes an object once it has two.
            val obj = (conferences[key] as? JsonObject ?: JsonObject(emptyMap()))
                .with(FULL_NAME, "name", name.first.takeIf { it.isNotEmpty() }?.let(::JsonPrimitive))
                .with(SHORT, "short", name.second.takeIf { it.isNotEmpty() }?.let(::JsonPrimitive))
            conferences = conferences.with(setOf(RosterFormat.normalise(key)), key, obj.takeIf { it.isNotEmpty() })
        }
        l = l.with(CONFERENCES, "conferences", conferences.takeIf { it.isNotEmpty() })
        return RosterDraft(rest.with(setOf("league"), "league", l.takeIf { it.isNotEmpty() }), clubs, kept)
    }

    fun withClub(f: ClubFields): Edit {
        if (slots.none { it.abbrev == f.slot }) return Edit.Refused("There is no club in slot ${f.slot}.")
        val abbrev = f.abbrev.trim().uppercase().ifEmpty { f.slot }
        slots.firstOrNull { it.abbrev != f.slot && abbrevOf(it.abbrev) == abbrev }?.let {
            return Edit.Refused("The ${nameOf(it)} already use $abbrev.")
        }
        val team = teamOf(f.slot).withText(ABBREV, "abbrev", abbrev)
            .withText(CITY, "city", f.city).withText(NICKNAME, "nickname", f.nickname).withStadium(f.stadium)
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
            player = player.with(RosterFormat.Columns.FIRST + RosterFormat.Columns.LAST, "", null)
                .with(RosterFormat.Columns.FULL, "name", JsonPrimitive(name))
        }
        if (position != was.position) player = player.with(RosterFormat.Columns.POSITION, "position", JsonPrimitive(position))
        player = player.withNumber(RosterFormat.Columns.OVERALL, "overall", was.overall, p.overall)
            .withNumber(RosterFormat.Columns.JERSEY, "number", was.number, p.number)
            .withNumber(RosterFormat.Columns.AGE, "age", was.age, p.age)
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
            "abbrev" to JsonPrimitive(team.field(ABBREV).uppercase().ifEmpty { seed.abbrev }),
            "conference" to JsonPrimitive(seed.conference.word()),
            "division" to JsonPrimitive(seed.division.word()),
        )
        team.forEach { (k, v) -> if (RosterFormat.normalise(k) !in PLACEMENT) out[k] = v }
        return JsonObject(out)
    }

    private fun teamOf(slot: String): JsonObject =
        clubs[slot] ?: JsonObject(mapOf("slot" to JsonPrimitive(slot), "abbrev" to JsonPrimitive(slot)))

    /** The draft with [team] in [slot] - or without it, when it no longer changes anything. */
    private fun withTeam(slot: String, team: JsonObject): RosterDraft =
        RosterDraft(rest, if (changed(slot, team)) clubs + (slot to team) else clubs - slot, kept)

    private fun abbrevOf(slot: String): String = clubs[slot]?.field(ABBREV)?.uppercase()?.ifEmpty { null } ?: slot

    private fun nameOf(seed: TeamSeed): String {
        val c = club(seed.abbrev)
        return "${c.city.ifEmpty { seed.city }} ${c.nickname.ifEmpty { seed.nickname }}"
    }

    override fun equals(other: Any?): Boolean =
        other is RosterDraft && rest == other.rest && clubs == other.clubs && kept == other.kept

    override fun hashCode(): Int = (rest.hashCode() * 31 + clubs.hashCode()) * 31 + kept.hashCode()
}

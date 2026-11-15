package com.nflsim.data.roster

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** SPEC 9.4: the roster editor's model - a roster file changed a field at a time. */
class RosterDraftTest {

    /** The file with no whitespace, so a test can look for `"key":value`. */
    private fun compact(text: String): String = Json.parseToJsonElement(text).toString()

    private fun ok(e: Edit): RosterDraft = assertIs<Edit.Ok>(e, (e as? Edit.Refused)?.why).draft

    private fun opened(text: String): RosterDraft {
        val o = RosterDraft.open(text)
        return assertNotNull(o.draft, "${o.errors}")
    }

    @Test
    fun `an empty draft writes a file that imports as the default league`() {
        val text = RosterDraft.empty().withLeague(LeagueFields(name = "Example Football League")).toJson()
        val r = LeagueImport.build(text, 2026, 1L)
        val league = assertNotNull(r.league, "${r.errors}")
        assertEquals("Example Football League", league.names.league)
        assertEquals("New York", league.teams.single { it.abbrev == "NYS" }.city)
        assertTrue(text.trimStart().startsWith("{\n  \"_readme\""), text)
    }

    @Test
    fun `a renamed club lands in its own slot`() {
        val draft = ok(RosterDraft.empty().withClub(ClubFields("BOS", abbrev = "BAY", nickname = "Knights")))
        val league = assertNotNull(LeagueImport.build(draft.toJson(), 2026, 1L).league)
        val bay = league.teams.single { it.abbrev == "BAY" }
        assertEquals("Boston", bay.city)
        assertEquals("Knights", bay.nickname)
        assertEquals(setOf("BOS"), draft.changedSlots)
    }

    @Test
    fun `blank reverts to the default`() {
        val knights = ok(RosterDraft.empty().withClub(ClubFields("BOS", city = "Harbor City", nickname = "Knights")))
        val draft = ok(knights.withClub(ClubFields("BOS", city = "Harbor City", nickname = "")))
        assertEquals("", draft.club("BOS").nickname)
        assertEquals("", draft.club("BOS").abbrev)
        val out = compact(draft.toJson())
        assertFalse("\"nickname\"" in out, out)
        assertTrue("\"abbrev\":\"BOS\"" in out, out)
        // Every field back to its default: the club is unchanged and leaves the file.
        val none = ok(draft.withClub(ClubFields("BOS")))
        assertEquals(emptySet(), none.changedSlots)
        assertFalse("\"BOS\"" in compact(none.toJson()))
    }

    @Test
    fun `abbreviations are trimmed and uppercased`() {
        val draft = ok(RosterDraft.empty().withClub(ClubFields("BOS", abbrev = " bay ")))
        assertEquals("BAY", draft.club("BOS").abbrev)
        assertTrue("\"abbrev\":\"BAY\"" in compact(draft.toJson()))
        // All blank is the slot's own.
        assertEquals("", ok(draft.withClub(ClubFields("BOS", abbrev = "   "))).club("BOS").abbrev)
    }

    @Test
    fun `an abbreviation another club uses is refused`() {
        val refused = assertIs<Edit.Refused>(RosterDraft.empty().withClub(ClubFields("NYS", abbrev = "BOS")))
        assertTrue("Boston" in refused.why, refused.why)
        // A changed abbreviation is taken as well, and the default it left is free.
        val bay = ok(RosterDraft.empty().withClub(ClubFields("BOS", abbrev = "BAY")))
        assertIs<Edit.Refused>(bay.withClub(ClubFields("NYS", abbrev = "BAY")))
        val nys = ok(bay.withClub(ClubFields("NYS", abbrev = "BOS")))
        // ... until the club that left it wants it back.
        assertIs<Edit.Refused>(nys.withClub(ClubFields("BOS")))
    }

    @Test
    fun `out of range numbers are refused`() {
        val d = RosterDraft.empty()
        fun add(p: PlayerFields) = d.withPlayer("BOS", null, p)
        val p = PlayerFields("Sam Example", "QB")
        listOf(
            p.copy(overall = 39), p.copy(overall = 100),
            p.copy(number = 100),
            p.copy(age = 19), p.copy(age = 46),
        ).forEach { assertIs<Edit.Refused>(add(it), "$it") }
        ok(add(p.copy(overall = 40)))
        val added = ok(add(p.copy(overall = 99)))
        assertEquals(listOf(p.copy(overall = 99)), added.players("BOS"))
        // A refused edit leaves the draft as it was.
        assertIs<Edit.Refused>(added.withPlayer("BOS", 0, p.copy(overall = 100)))
        assertEquals(99, added.players("BOS").single().overall)
        // Name and position are required; the position is one of the game's.
        assertIs<Edit.Refused>(add(PlayerFields(" ", "QB")))
        assertIs<Edit.Refused>(add(PlayerFields("Sam Example", "XQ")))
    }

    @Test
    fun `fields the editor does not show survive a round trip`() {
        val file = """
            {"teams":[{"abbrev":"BOS","staff":{"headCoach":"Chris Sample"},"x":1,
              "players":[{"name":"Sam Example","position":"WR","overall":80,"ratings":{"spd":93},"college":"State"}]}]}
        """.trimIndent()
        val draft = opened(file)
        val edited = ok(draft.withPlayer("BOS", 0, draft.players("BOS").single().copy(overall = 85)))
        val out = compact(edited.toJson())
        listOf("\"ratings\":{\"spd\":93}", "\"college\":\"State\"", "\"staff\":{\"headCoach\":\"Chris Sample\"}", "\"x\":1", "\"overall\":85")
            .forEach { assertTrue(it in out, "$it missing from $out") }
    }

    @Test
    fun `a flat players list opens into the teams shape`() {
        val o = RosterDraft.open("""{"players":[{"name":"Sam Example","position":"QB","team":"BOS"},{"name":"Riley Sample","position":"RB"}]}""")
        val draft = assertNotNull(o.draft, "${o.errors}")
        assertEquals("Sam Example", draft.players("BOS").single().name)
        val root = Json.parseToJsonElement(draft.toJson()).jsonObject
        val team = root.getValue("teams").jsonArray.single().jsonObject
        assertEquals("BOS", team.getValue("slot").jsonPrimitive.content)
        assertEquals("Sam Example", team.getValue("players").jsonArray.single().jsonObject.getValue("name").jsonPrimitive.content)
        val loose = root.getValue("players").jsonArray.single().jsonObject
        assertEquals("Riley Sample", loose.getValue("name").jsonPrimitive.content)
        assertTrue(o.notes.any { "teams" in it }, "${o.notes}")
    }

    @Test
    fun `a team with no slot of its own is kept and listed`() {
        // The importer skips a team with no abbreviation; the editor keeps it as written and says so.
        val draft = opened("""{"teams":[{"abbrev":"NYS","nickname":"Knights"},{"nickname":"Rooks","x":1}]}""")
        assertEquals("Knights", draft.club("NYS").nickname)
        assertTrue(draft.notShown.single().contains("Rooks"), "${draft.notShown}")
        val teams = (Json.parseToJsonElement(draft.toJson()).jsonObject.getValue("teams") as JsonArray).map { it as JsonObject }
        assertEquals(listOf("Knights", "Rooks"), teams.map { it.getValue("nickname").jsonPrimitive.content })
        assertEquals(JsonObject(mapOf("nickname" to JsonPrimitive("Rooks"), "x" to JsonPrimitive(1))), teams[1])
    }

    /** Each slot as the editor shows it, and as [text] imports: abbreviation, city, nickname. */
    private fun shownAndImported(draft: RosterDraft, text: String): Pair<List<String>, List<String>> {
        val league = assertNotNull(LeagueImport.build(text, 2026, 1L).league)
        val shown = RosterDraft.slots.map { s ->
            val c = draft.club(s.abbrev)
            "${c.abbrev.ifEmpty { s.abbrev }} ${c.city.ifEmpty { s.city }} ${c.nickname.ifEmpty { s.nickname }}"
        }
        // The league's clubs are in slot order.
        return shown to league.teams.map { "${it.abbrev} ${it.city} ${it.nickname}" }
    }

    @Test
    fun `teams are placed where the importer places them`() {
        val west = (1..5).joinToString(",") { """{"abbrev":"WE$it","city":"West $it","conference":"Continental","division":"West"}""" }
        val file = """{"teams":[
            {"slot":"ZZZ","abbrev":"BOS","city":"Harbor City"},
            {"abbrev":"NYS","nickname":"Knights"},
            {"abbrev":"NYS","nickname":"Rooks"},
            $west,
            {"slot":"NYS","abbrev":"NYK","nickname":"Bishops"}
        ]}"""
        val draft = opened(file)
        assertEquals(emptyList(), draft.notShown)
        assertEquals("Harbor City", draft.club("BOS").city)
        assertEquals("Rooks", draft.club("PHI").nickname, "a second NYS takes the first free slot")
        assertEquals("West 5", draft.club("WAS").city, "a full division sends it on to its conference")
        val (shown, imported) = shownAndImported(draft, file)
        assertEquals(imported, shown)
        // The file the editor writes imports the same way.
        assertEquals(imported, shownAndImported(draft, draft.toJson()).second)
    }

    @Test
    fun `fields are read the way the importer reads them`() {
        val file = """{"league":{"Name":"Example Football League","wild_card":"Not Read","wildCard":"First Round"},
            "teams":[{"code":"B1","abbrev":"BOS","name":"Boston Knights","nickname":"Knights","nick_name":"Not Read"}]}"""
        val draft = opened(file)
        assertEquals(ClubFields("BOS", nickname = "Knights"), draft.club("BOS"))
        assertEquals("Example Football League", draft.league.name)
        assertEquals("First Round", draft.league.wildCard)
        val (shown, imported) = shownAndImported(draft, file)
        assertEquals(imported, shown)
        val names = assertNotNull(LeagueImport.build(file, 2026, 1L).league).names
        assertEquals(names.league to names.wildCard, draft.league.name to draft.league.wildCard)
        // An edit goes where the importer reads it, and the key it does not read stays as it was.
        val edited = ok(draft.withClub(draft.club("BOS").copy(nickname = "Rooks")))
            .withLeague(draft.league.copy(wildCard = "Opening Round"))
        val out = edited.toJson()
        val league = assertNotNull(LeagueImport.build(out, 2026, 1L).league)
        assertEquals("Rooks", league.teams.single { it.abbrev == "BOS" }.nickname)
        assertEquals("Opening Round", league.names.wildCard)
        assertTrue("\"nick_name\":\"Not Read\"" in compact(out) && "\"wild_card\":\"Not Read\"" in compact(out), out)
    }

    @Test
    fun `a file that is not JSON opens nothing`() {
        val o = RosterDraft.open("name,position\nA,QB")
        assertNull(o.draft)
        assertTrue(o.errors.isNotEmpty())
    }

    @Test
    fun `a file the editor writes opens as the same draft`() {
        val draft = ok(ok(RosterDraft.empty()
            .withLeague(LeagueFields(name = "Example Football League", americanName = "Eastern Football Conference", championship = "Example Bowl"))
            .withClub(ClubFields("KC", abbrev = "EXA", city = "Example City", stadium = "Example Field")))
            .withPlayer("KC", null, PlayerFields("Sam Example", "QB", overall = 84, number = 12, age = 27)))
        val again = opened(draft.toJson())
        assertEquals(draft.league, again.league)
        assertEquals(draft.club("KC"), again.club("KC"))
        assertEquals(draft.players("KC"), again.players("KC"))
        assertEquals(draft.toJson(), again.toJson())
        val league = assertNotNull(LeagueImport.build(draft.toJson(), 2026, 1L).league)
        assertEquals("Example Field", league.teams.single { it.abbrev == "EXA" }.stadium.name)
        assertEquals("Example Bowl", league.names.championship)
    }

    @Test
    fun `a player can be removed`() {
        val draft = ok(RosterDraft.empty().withPlayer("BOS", null, PlayerFields("Sam Example", "QB")))
        val gone = draft.withoutPlayer("BOS", 0)
        assertEquals(emptyList(), gone.players("BOS"))
        assertEquals(emptySet(), gone.changedSlots)
    }

    @Test
    fun `a slot that is taken is told apart from one no club has`() {
        val taken = RosterDraft.open("""{"teams":[{"slot":"BOS","abbrev":"BAY"},{"slot":"BOS","abbrev":"HAR"}]}""")
        assertTrue(taken.notes.any { "HAR" in it && "already taken" in it }, "${taken.notes}")
        val none = RosterDraft.open("""{"teams":[{"slot":"ZZZ","abbrev":"BAY"}]}""")
        assertTrue(none.notes.any { "BAY" in it && "no club in the game has the slot ZZZ" in it }, "${none.notes}")
    }

    @Test
    fun `conference names show as the game reads them`() {
        // A name alone is its short too, a short alone its name too, and a bare string both.
        val named = RosterDraft.empty().withLeague(LeagueFields(
            americanName = "Eastern Football Conference", continentalShort = "WFC"))
        val bare = opened("""{"league":{"conferences":{"American":"Eastern Conference","Continental":{"short":"WFC"}}}}""")
        listOf(named, bare).forEach { draft ->
            val imported = assertNotNull(LeagueImport.build(draft.toJson(), 2026, 1L).league).names
            assertEquals(imported, draft.names())
        }
        assertEquals("Eastern Football Conference", named.names().conference(com.nflsim.engine.model.Conference.AMERICAN))
        assertEquals("WFC", named.names().conferenceFull(com.nflsim.engine.model.Conference.CONTINENTAL))
        assertEquals("Eastern Conference", bare.names().conference(com.nflsim.engine.model.Conference.AMERICAN))
        // Nothing named: the game's own.
        assertEquals(com.nflsim.engine.model.LeagueNames(), RosterDraft.empty().names())
    }

    @Test
    fun `every position the game has can be given, long snappers too`() {
        assertEquals(com.nflsim.engine.model.Position.entries.map { it.label }, RosterDraft.positions)
        val draft = ok(RosterDraft.empty().withPlayer("BOS", null, PlayerFields("Sam Example", "LS")))
        assertEquals("LS", draft.players("BOS").single().position)
        val league = assertNotNull(LeagueImport.build(draft.toJson(), 2026, 1L).league)
        assertTrue(league.teams.single { it.abbrev == "BOS" }.roster.any {
            league.playersById.getValue(it).let { p -> p.name == "Sam Example" && p.position == com.nflsim.engine.model.Position.LS }
        })
    }

    @Test
    fun `an abbreviation is up to four letters or digits`() {
        val d = RosterDraft.empty()
        listOf("BAYSX", "B Y", "B-Y", "B.Y").forEach {
            assertIs<Edit.Refused>(d.withClub(ClubFields("BOS", abbrev = it)), it)
        }
        assertEquals("BAY2", ok(d.withClub(ClubFields("BOS", abbrev = "bay2"))).club("BOS").abbrev)
        // A file's own odd abbreviation stays until it is changed: the club's other fields still edit.
        val odd = opened("""{"teams":[{"slot":"BOS","abbrev":"BOS-X"}]}""")
        assertEquals("Knights", ok(odd.withClub(odd.club("BOS").copy(nickname = "Knights"))).club("BOS").nickname)
    }
}

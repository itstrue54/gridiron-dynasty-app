package com.nflsim.data.roster

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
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
        val draft = opened("""{"teams":[{"abbrev":"NYS","nickname":"Knights"},{"abbrev":"NYS","nickname":"Rooks"}]}""")
        assertEquals("Knights", draft.club("NYS").nickname)
        assertTrue(draft.notShown.single().contains("Rooks"), "${draft.notShown}")
        val teams = (Json.parseToJsonElement(draft.toJson()).jsonObject.getValue("teams") as JsonArray).map { it as JsonObject }
        assertEquals(listOf("Knights", "Rooks"), teams.map { it.getValue("nickname").jsonPrimitive.content })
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
}

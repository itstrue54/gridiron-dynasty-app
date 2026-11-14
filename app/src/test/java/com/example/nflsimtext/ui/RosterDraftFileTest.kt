package com.example.nflsimtext.ui

import com.nflsim.data.roster.Edit
import com.nflsim.data.roster.LeagueFields
import com.nflsim.data.roster.LeagueImport
import com.nflsim.data.roster.PlayerFields
import com.nflsim.data.roster.RosterDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The roster editor's draft, kept on the phone as the maker goes. */
class RosterDraftFileTest {

    @get:Rule val temp = TemporaryFolder()

    private val slot = RosterDraft.slots.first().abbrev

    private fun draft(): RosterDraft {
        val named = RosterDraft.empty().withLeague(LeagueFields(name = "Example Football League"))
        return (named.withPlayer(slot, null, PlayerFields("Sam Example", "QB", overall = 84, number = 12, age = 27)) as Edit.Ok).draft
    }

    @Test
    fun `a saved draft loads back as it was`() {
        val saved = draft()
        RosterDraftFile.save(temp.root, saved)
        val loaded = RosterDraftFile.load(temp.root)
        assertEquals(saved.league, loaded.league)
        assertEquals(saved.players(slot), loaded.players(slot))
        assertEquals("Example Football League", loaded.league.name)
    }

    @Test
    fun `no draft, or one that will not read, is an empty one`() {
        assertEquals(RosterDraft.empty(), RosterDraftFile.load(temp.root))
        File(temp.root, RosterDraftFile.NAME).writeText("garbage")
        assertEquals(RosterDraft.empty(), RosterDraftFile.load(temp.root))
    }

    @Test
    fun `start over takes the draft away`() {
        RosterDraftFile.save(temp.root, draft())
        RosterDraftFile.clear(temp.root)
        assertEquals(RosterDraft.empty(), RosterDraftFile.load(temp.root))
    }

    @Test
    fun `check reads a draft as the importer does`() {
        val result = LeagueImport.build(draft().toJson(), DynastyStore.YEAR, 1L)
        assertNotNull(result.errors.joinToString(), result.league)
        val lines = DynastyStore.importSummaryLines(result)
        assertTrue(lines.joinToString("\n"), lines.first().startsWith("1 player read"))
    }
}

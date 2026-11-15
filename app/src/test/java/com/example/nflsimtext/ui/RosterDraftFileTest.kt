package com.example.nflsimtext.ui

import com.nflsim.data.roster.Edit
import com.nflsim.data.roster.LeagueFields
import com.nflsim.data.roster.LeagueImport
import com.nflsim.data.roster.PlayerFields
import com.nflsim.data.roster.RosterDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        val loaded = RosterDraftFile.load(temp.root).draft
        assertEquals(saved.league, loaded.league)
        assertEquals(saved.players(slot), loaded.players(slot))
        assertEquals("Example Football League", loaded.league.name)
    }

    @Test
    fun `no draft is an empty one, and says nothing`() {
        assertEquals(RosterDraftFile.Loaded(RosterDraft.empty(), null), RosterDraftFile.load(temp.root))
    }

    @Test
    fun `a draft that will not open is kept aside, not written over`() {
        File(temp.root, RosterDraftFile.NAME).writeText("garbage")
        val loaded = RosterDraftFile.load(temp.root)
        assertEquals(RosterDraft.empty(), loaded.draft)
        assertEquals("Your saved draft would not open; it was kept as roster-draft.bad.json and this is a new one.", loaded.notice)
        assertEquals("garbage", File(temp.root, RosterDraftFile.BAD_NAME).readText())
        // The new draft's first write leaves the old one where it was put.
        RosterDraftFile.save(temp.root, draft())
        assertEquals("garbage", File(temp.root, RosterDraftFile.BAD_NAME).readText())
        assertNull("the new draft opens, and nothing is said", RosterDraftFile.load(temp.root).notice)
    }

    @Test
    fun `start over takes the draft away`() {
        RosterDraftFile.save(temp.root, draft())
        RosterDraftFile.clear(temp.root)
        assertEquals(RosterDraft.empty(), RosterDraftFile.load(temp.root).draft)
    }

    @Test
    fun `check reads a draft as the importer does`() {
        val result = LeagueImport.build(draft().toJson(), DynastyStore.YEAR, 1L)
        assertNotNull(result.errors.joinToString(), result.league)
        val lines = DynastyStore.importSummaryLines(result)
        assertTrue(lines.joinToString("\n"), lines.first().startsWith("1 player read"))
    }
}

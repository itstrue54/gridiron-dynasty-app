package com.example.nflsimtext.ui

import com.nflsim.data.roster.Edit
import com.nflsim.data.roster.RosterDraft
import org.junit.Assert.assertEquals
import org.junit.Test

/** A refused field says what the file keeps, so the field and the draft never disagree unseen. */
class RosterEditorFieldTest {

    private val first = RosterDraft.slots[0]
    private val second = RosterDraft.slots[1]

    @Test
    fun `a refused abbreviation says the file keeps the one the draft holds`() {
        val partial = (RosterDraft.empty().withClub(RosterDraft.empty().club(first.abbrev).copy(abbrev = "QZ")) as Edit.Ok).draft
        val kept = partial.club(first.abbrev).abbrev
        val refused = partial.withClub(partial.club(first.abbrev).copy(abbrev = second.abbrev)) as Edit.Refused
        assertEquals("${refused.why} The file keeps QZ.", refusal(refused.why, kept, first.abbrev))
    }

    @Test
    fun `a refused field the draft leaves blank says the file keeps the default`() {
        assertEquals("No. The file keeps the default, ${first.abbrev}.", refusal("No.", "", first.abbrev))
    }
}

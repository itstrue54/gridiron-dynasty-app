package com.example.nflsimtext.ui

import com.nflsim.engine.narrative.CrowdCue
import com.nflsim.engine.narrative.CrowdReaction
import com.nflsim.engine.narrative.DraftCommentary.Mood
import com.nflsim.engine.offseason.FreeAgentTalk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Draft night's pacing, and the free agent's interest in words. */
class DraftShowTest {

    @Test
    fun `the first round is the show, the late rounds move quickly, and the user's pick always gets it all`() {
        assertTrue(DraftShow.announces(1, false, Mood.FINE))
        assertTrue(DraftShow.argues(1, false, Mood.FINE))
        assertTrue(DraftShow.announces(3, false, Mood.FINE))
        assertFalse(DraftShow.argues(3, false, Mood.FINE))
        assertTrue(DraftShow.argues(3, false, Mood.HATE))
        assertFalse(DraftShow.announces(6, false, Mood.LIKE))
        assertTrue(DraftShow.announces(6, false, Mood.LOVE))
        assertTrue(DraftShow.announces(7, true, Mood.FINE) && DraftShow.argues(7, true, Mood.FINE))
        assertTrue(DraftShow.holdMs(1, false, spoken = false) > DraftShow.holdMs(5, false, spoken = false))
        assertTrue(DraftShow.holdMs(6, true, spoken = true) >= DraftShow.holdMs(1, false, spoken = true))
        assertTrue(DraftShow.beforeCrowdMs(1, false) > DraftShow.beforeCrowdMs(5, false))
    }

    @Test
    fun `the room's reaction reads in words`() {
        assertEquals("The room erupts.", DraftShow.crowdLine(CrowdReaction(CrowdCue.ROAR, 1f)))
        assertEquals("Loud boos.", DraftShow.crowdLine(CrowdReaction(CrowdCue.BOO, 1f)))
        assertEquals("Scattered boos.", DraftShow.crowdLine(CrowdReaction(CrowdCue.BOO, 0.6f)))
        assertEquals("Polite applause.", DraftShow.crowdLine(null))
    }

    @Test
    fun `interest says what it is worth against another club's money`() {
        fun read(edge: Float) = FreeAgentTalk.Read(FreeAgentTalk.Interest.OPEN, edge, FreeAgentTalk.Priority.MONEY)
        assertEquals("Another club would have to pay about 6% more than you to win him.", interestLine(read(0.06f)))
        assertEquals("You would have to pay about 8% more than an ordinary club to win him.", interestLine(read(-0.08f)))
        assertTrue("money" in interestLine(read(0.001f)))
    }

    @Test
    fun `money fits a narrow column`() {
        assertEquals("$66M", shortMoney(66_100))
        assertEquals("$4.2M", shortMoney(4_210))
        assertEquals("$840k", shortMoney(840))
    }
}

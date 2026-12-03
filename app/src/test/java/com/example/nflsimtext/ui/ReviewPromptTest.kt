package com.example.nflsimtext.ui

import com.example.nflsimtext.ui.ReviewPrompt.Moment
import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.season.DynastyEngine
import com.nflsim.engine.season.DynastyPhase
import com.nflsim.engine.season.GameOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The review sheet is asked for only after a good moment, once he has played enough, and not often. */
class ReviewPromptTest {

    private val day = 24L * 60 * 60 * 1000
    private val now = 1_000L * day

    @Test
    fun `nothing is asked without a moment, too early, too soon after the last, or too often`() {
        assertFalse(ReviewPrompt.shouldAsk(null, 50, 0, 0, now))
        assertFalse(ReviewPrompt.shouldAsk(Moment.CHAMPIONSHIP, ReviewPrompt.MIN_WEEKS - 1, 0, 0, now))
        assertTrue(ReviewPrompt.shouldAsk(Moment.CHAMPIONSHIP, ReviewPrompt.MIN_WEEKS, 0, 0, now))
        assertFalse(ReviewPrompt.shouldAsk(Moment.PLAYOFF_WIN, 50, now - 10 * day, 1, now))
        assertTrue(ReviewPrompt.shouldAsk(Moment.PLAYOFF_WIN, 50, now - ReviewPrompt.GAP_DAYS * day, 1, now))
        assertFalse(ReviewPrompt.shouldAsk(Moment.CHAMPIONSHIP, 50, 0, ReviewPrompt.MAX_ASKS, now))
    }

    @Test
    fun `a plain win waits for a few more weeks than a big moment`() {
        assertFalse(ReviewPrompt.shouldAsk(Moment.WIN, ReviewPrompt.MIN_WEEKS, 0, 0, now))
        assertTrue(ReviewPrompt.shouldAsk(Moment.WIN, ReviewPrompt.MIN_WEEKS + 4, 0, 0, now))
    }

    private val start by lazy {
        val league = LeagueGenerator.generate(2026, 3L)
        DynastyEngine.start(league, 2026, 3L, league.teams.first().id)
    }

    @Test
    fun `a week his club won is a moment, and one it lost is not`() {
        val us = start.userTeamId
        val them = start.league.teams.first { it.id != us }.id
        val won = start.copy(week = start.week + 1, results = start.results + GameOutcome(1, us, them, 24, 10))
        val lost = start.copy(week = start.week + 1, results = start.results + GameOutcome(1, us, them, 3, 10))
        assertEquals(Moment.WIN, ReviewPrompt.momentOf(start, won))
        assertNull(ReviewPrompt.momentOf(start, lost))
        assertNull(ReviewPrompt.momentOf(start, start))
    }

    @Test
    fun `a title is the biggest moment`() {
        val playoffs = start.copy(phase = DynastyPhase.PLAYOFFS)
        val champs = playoffs.copy(phase = DynastyPhase.OFFSEASON, champion = start.userTeamId.v)
        val out = playoffs.copy(phase = DynastyPhase.OFFSEASON, champion = start.league.teams.first { it.id != start.userTeamId }.id.v)
        assertEquals(Moment.CHAMPIONSHIP, ReviewPrompt.momentOf(playoffs, champs))
        assertNull(ReviewPrompt.momentOf(playoffs, out))
    }
}

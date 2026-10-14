package com.example.nflsimtext.ui

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.CareerSeason
import com.nflsim.engine.season.DynastyEngine
import org.junit.Assert.assertEquals
import org.junit.Test

/** A career table's Year column: a past season reads as its year, the one being played with a star. */
class CareerYearTest {

    private val league = LeagueGenerator.generate(2026, 5L)
    private val dynasty = DynastyEngine.start(league, 2026, 5L, league.teams.first().id)
    private val man = league.players.first { it.teamId != null }

    @Test
    fun `a past season reads as its year`() {
        // This recursed until the stack ran out, crashing any card with a finished season on it.
        assertEquals("2025", yearText(CareerSeason(2025), man, dynasty))
    }

    @Test
    fun `the season being played is starred until it joins the career`() {
        assertEquals("2026*", yearText(CareerSeason(2026), man, dynasty))
    }
}

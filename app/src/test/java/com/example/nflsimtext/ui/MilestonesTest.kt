package com.example.nflsimtext.ui

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.season.DynastyEngine
import com.nflsim.engine.season.DynastyPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MilestonesTest {

    private val start = DynastyEngine.start(LeagueGenerator.generate(2026, 3L), 2026, 3L, LeagueGenerator.generate(2026, 3L).teams.first().id)
        .copy(phase = DynastyPhase.REGULAR_SEASON)

    private fun at(week: Int) = hubMilestones(start.copy(week = week))

    @Test fun `the deadline counts down, presses, then goes`() {
        assertEquals("9 weeks away: the window closes when week 10 kicks off.", at(1).first { it.title == "Trade deadline" }.detail)
        assertTrue(!at(1).first { it.title == "Trade deadline" }.soon)
        assertTrue(at(8).first { it.title == "Trade deadline" }.soon)
        assertTrue(at(10).first { it.title == "Trade deadline" }.detail.startsWith("Last chance"))
        assertTrue(at(11).none { it.title == "Trade deadline" })
    }

    @Test fun `nothing outside the regular season`() {
        assertTrue(hubMilestones(start.copy(phase = DynastyPhase.PLAYOFFS)).isEmpty())
    }

    @Test fun `the season's end is counted`() {
        assertEquals("Two weeks left in the regular season, this one included.", at(17).first { it.title == "Postseason" }.detail)
        assertEquals("This is the last week of the regular season.", at(18).first { it.title == "Postseason" }.detail)
        assertEquals("18 weeks left in the regular season, this one included.", at(1).first { it.title == "Postseason" }.detail)
    }
}

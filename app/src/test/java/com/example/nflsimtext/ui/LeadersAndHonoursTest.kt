package com.example.nflsimtext.ui

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.season.DynastyEngine
import com.nflsim.engine.season.DynastyPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LeadersAndHonoursTest {

    @Test
    fun `every leaders category ranks the season's numbers, best first`() {
        val league = LeagueGenerator.generate(2026, 5L)
        var d = DynastyEngine.start(league, 2026, 5L, league.teams.first().id)
        repeat(4) { d = DynastyEngine.advance(d) }
        assertTrue(d.playerStats.isNotEmpty())
        LEADER_CATEGORIES.forEach { (name, leaders) ->
            val top = leaders(d.league, d.playerStats, 10)
            assertTrue("$name has leaders after four weeks", top.isNotEmpty())
            assertEquals("$name is sorted", top.map { it.value }.sortedDescending(), top.map { it.value })
        }
    }

    @Test
    fun `a finished year's honours include all four teams and reach the history`() {
        val league = LeagueGenerator.generate(2026, 6L)
        var d = DynastyEngine.start(league, 2026, 6L, league.teams.first().id)
        while (d.phase != DynastyPhase.OFFSEASON) d = DynastyEngine.advance(d)
        d = DynastyEngine.advance(d) // the offseason: the year joins the record
        val honours = d.league.history.seasons.last().awards!!.honours
        listOf(ALL_PRO_FIRST, ALL_PRO_SECOND, PRO_BOWL, ALL_ROOKIE).forEach { tier ->
            assertTrue("tier $tier is voted", honours.any { it.tier == tier })
        }
    }

    @Test
    fun `every leaders category heads its value column with a unit`() {
        LEADER_CATEGORIES.forEach { (name, _) -> assertTrue("$name has a unit", leaderUnit(name) != "No.") }
    }
}

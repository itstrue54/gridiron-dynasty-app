package com.example.nflsimtext.ui

import com.example.nflsimtext.ui.components.PositionFilter
import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.Position
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one position filter every list of players carries. */
class PositionFilterTest {

    private val league = LeagueGenerator.generate(2026, 5L)
    private val roster = league.roster(league.teams.first().id)

    @Test
    fun `All shows everyone, a group shows its own`() {
        val tackle = roster.first { it.position == Position.LT }
        assertTrue(PositionFilter.shows(PositionFilter.ALL, tackle))
        assertTrue(PositionFilter.shows("OL", tackle))
        assertFalse(PositionFilter.shows("WR", tackle))
    }

    @Test
    fun `a list offers only the groups it has men at, in the usual order`() {
        val receiversAndCorners = roster.filter { it.position == Position.WR || it.position == Position.CB }
        assertEquals(listOf("All", "WR", "CB"), PositionFilter.choicesFor(receiversAndCorners))
        assertEquals(PositionFilter.CHOICES, PositionFilter.choicesFor(roster))
    }

    @Test
    fun `a record's position label reads as its group`() {
        assertTrue(PositionFilter.showsLabel("OL", "RG"))
        assertTrue(PositionFilter.showsLabel("EDGE", "EDGE"))
        assertFalse(PositionFilter.showsLabel("S", "CB"))
        assertEquals(listOf("All", "QB", "ST"), PositionFilter.choicesForLabels(listOf("K", "QB", "LS")))
    }
}

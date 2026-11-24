package com.example.nflsimtext.ui

import com.nflsim.engine.sim.PlayLines
import com.nflsim.engine.sim.PlayLog
import com.nflsim.engine.sim.Side
import org.junit.Assert.assertEquals
import com.example.nflsimtext.ui.components.PlayEvent
import org.junit.Test

/** The game log marks turnovers by reading the line, so every way of writing one must read as one. */
class PlayEventTest {

    private fun play(text: String) = PlayLog(
        quarter = 2, clock = 300, offense = Side.HOME, down = 2, distance = 7, yardLine = 40,
        homeScore = 7, awayScore = 3, text = text,
    )

    @Test
    fun `every interception and fumble line is marked as a turnover`() {
        (PlayLines.templates.getValue("pass.interception") + PlayLines.templates.getValue("run.fumble"))
            .forEach { template ->
                assertEquals(template, PlayEvent.TURNOVER, eventOf(listOf(play(template)), 0))
            }
    }

    @Test
    fun `an ordinary completion is not`() {
        PlayLines.templates.getValue("pass.complete").forEach { template ->
            assertEquals(template, null, eventOf(listOf(play(template)), 0))
        }
    }

    @Test
    fun `a stop on fourth down, called a turnover on downs, is marked as one`() {
        PlayLines.templates.getValue("downs").forEach { call ->
            val line = PlayLines.templates.getValue("run.stuffed").first() + " " + call
            assertEquals(line, PlayEvent.TURNOVER, eventOf(listOf(play(line)), 0))
        }
    }

    @Test
    fun `every penalty line carries the yellow flag, even one that gives a first down`() {
        PlayLines.templates.keys.filter { it.startsWith("penalty.") }.flatMap { PlayLines.templates.getValue(it) }
            .forEach { template ->
                assertEquals(template, PlayEvent.PENALTY, eventOf(listOf(play(template)), 0))
                assertEquals(template, PlayEvent.PENALTY, eventOf(listOf(play("$template First down.")), 0))
            }
    }

    @Test
    fun `the spike is offered in the last two minutes of a half or the game, before fourth down`() {
        fun at(quarter: Int, seconds: Int, down: Int = 1) =
            spikeable(com.nflsim.engine.sim.GameState(com.nflsim.engine.model.TeamId(1), com.nflsim.engine.model.TeamId(2),
                quarter = quarter, secondsLeft = seconds, down = down))
        assertEquals(true, at(2, 120))
        assertEquals(true, at(4, 45, down = 3))
        assertEquals(true, at(5, 30))
        assertEquals(false, at(2, 121))
        assertEquals(false, at(1, 60))
        assertEquals(false, at(3, 60))
        assertEquals(false, at(4, 60, down = 4))
    }
}

package com.example.nflsimtext.ui

import com.nflsim.engine.playbook.Playbooks
import com.nflsim.engine.sim.PlayState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the play-call card keeps and says as the user picks. */
class PlayCallChoiceTest {

    private val book = Playbooks.forScheme("OFF_WEST_COAST")
    private val first = book.formations[0]
    private val second = book.formations[1]
    private val play = first.plays[0]

    @Test
    fun `tapping the formation already chosen keeps the pick, another formation clears it`() {
        assertEquals(play, PlayCallChoice.afterFormationTap(first, first, play))
        assertNull(PlayCallChoice.afterFormationTap(first, second, play))
    }

    @Test
    fun `the window says whose call it shows, and only a formation when nobody has called a play`() {
        assertEquals("Your call", PlayCallChoice.windowTitle(picked = play, coordinators = play))
        assertEquals("Coordinator's call", PlayCallChoice.windowTitle(picked = null, coordinators = play))
        assertEquals("Formation", PlayCallChoice.windowTitle(picked = null, coordinators = null))
    }

    private val state = PlayState()

    @Test
    fun `audibles come from the play's own formation and never repeat the call`() {
        Playbooks.forScheme("OFF_WEST_COAST").plays.forEach { (f, p) ->
            val audibles = PlayCallChoice.audibles(f, p, state)
            assertTrue("${f.name} ${p.name}: $audibles", audibles.size <= 2 && audibles.all { it in f.plays } && p !in audibles)
        }
        Playbooks.forScheme("DEF_43_OVER").plays.forEach { (f, p) ->
            val audibles = PlayCallChoice.audibles(f, p, state)
            assertTrue("${f.name} ${p.name}: $audibles", audibles.size <= 2 && audibles.all { it in f.plays } && p !in audibles)
        }
    }

    @Test
    fun `the window's audibles are the league's, as the engine's are`() {
        val calling = com.nflsim.engine.tuning.TuningTable.REALISTIC.calling
        val noIntermediate = calling.copy(audibleIntermediateMin = 99, audibleIntermediateMax = 99)
        val moved = com.nflsim.engine.ratings.SchemeCatalog.all
            .filter { it.side == com.nflsim.engine.ratings.SchemeSide.OFFENSE }
            .flatMap { Playbooks.forScheme(it.id).plays }
            .any { (f, p) -> p.isRun && PlayCallChoice.audibles(f, p, state, calling) != PlayCallChoice.audibles(f, p, state, noIntermediate) }
        assertTrue("the window ignored the league's tuning", moved)
    }

    @Test
    fun `swapping keeps two different audibles`() {
        val (f, p) = Playbooks.forScheme("OFF_WEST_COAST").plays.first { (f, p) -> PlayCallChoice.audibles(f, p, state).size == 2 }
        val current = PlayCallChoice.audibles(f, p, state)
        val other = f.plays.first { it != p && it !in current }
        val swapped = PlayCallChoice.swap(current, 0, other, called = p)
        assertEquals(listOf(other, current[1]), swapped)
        // Swapping in the other audible or the called play changes nothing.
        assertEquals(current, PlayCallChoice.swap(current, 0, current[1], called = p))
        assertEquals(current, PlayCallChoice.swap(current, 1, p, called = p))
    }

    @Test
    fun `the plays he can swap in are the formation's others`() {
        val (f, p) = Playbooks.forScheme("OFF_WEST_COAST").plays.first { (f, p) -> PlayCallChoice.audibles(f, p, state).size == 2 }
        val current = PlayCallChoice.audibles(f, p, state)
        val options = PlayCallChoice.swapOptions(f, p, current)
        assertTrue(options.isNotEmpty() && options.none { it == p || it in current } && options.all { it in f.plays })
    }
}

package com.example.nflsimtext.ui

import com.nflsim.engine.playbook.Playbooks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}

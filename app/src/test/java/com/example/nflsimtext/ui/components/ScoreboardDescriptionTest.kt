package com.example.nflsimtext.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** What a screen reader says for the scoreboard: the score as a sentence, and where it is played. */
class ScoreboardDescriptionTest {

    private val away = TeamScore("AUS", "Austin", 24)
    private val home = TeamScore("MEM", "Memphis", 17)

    @Test
    fun `a game in progress says the score, the clock and who has the ball`() {
        assertEquals(
            "Austin 24, Memphis 17, third quarter, 4 minutes 12 seconds, Austin has the ball.",
            scoreboardDescription(away, home, 3, "04:12", status = null, holder = away, venue = null),
        )
    }

    @Test
    fun `a venue is read after the score`() {
        assertEquals(
            "Austin 24, Memphis 17, Final. At Example Park.",
            scoreboardDescription(away, home, 4, "00:00", status = "Final", holder = null, venue = "Example Park"),
        )
    }

    @Test
    fun `the venue line names the stadium`() {
        assertEquals("at Example Park", venueLine("Example Park"))
    }
}

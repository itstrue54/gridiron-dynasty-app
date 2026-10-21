package com.example.nflsimtext.ui

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.season.DynastyEngine
import com.nflsim.engine.season.DynastyPhase
import com.nflsim.engine.season.Schedule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What the phone pass found: the postseason's game on screen, and a stale note on a new week. */
class PhoneFindingsTest {

    @get:Rule val temp = TemporaryFolder()

    @Test
    fun `no playoff game to show until the season is over, then the user's last one if he played`() {
        val league = LeagueGenerator.generate(2026, 14L)
        var d = DynastyEngine.start(league, 2026, 14L, league.teams.first().id)
        while (d.phase != DynastyPhase.PLAYOFFS) d = DynastyEngine.advance(d)
        assertNull("the postseason has not been played", lastPlayoffGame(d))
        d = DynastyEngine.advance(d)
        assertEquals(DynastyPhase.OFFSEASON, d.phase)
        val shown = lastPlayoffGame(d)
        val played = d.league.history.games.filter {
            it.year == d.year && it.week > Schedule.WEEKS && (it.home == d.userTeam || it.away == d.userTeam)
        }
        if (played.isEmpty()) assertNull(shown) else assertEquals(played.last(), shown)
    }

    @Test
    fun `a note from last week is gone when the week is played`() = runBlocking {
        val store = DynastyStore(temp.root)
        store.newDynasty(seed = 15L)
        store.setEditPlayers(true)
        assertTrue(store.message != null)
        store.advance()
        assertNull(store.message)
    }

    @Test
    fun `the weeks left count this one, and the last week says so`() {
        val league = LeagueGenerator.generate(2026, 14L)
        val d = DynastyEngine.start(league, 2026, 14L, league.teams.first().id).copy(phase = DynastyPhase.REGULAR_SEASON)
        assertTrue(hubMilestones(d.copy(week = 18)).any { it.detail == "This is the last week of the regular season." })
    }
}

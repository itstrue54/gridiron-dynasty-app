package com.example.nflsimtext.ui

import com.nflsim.engine.season.DynastyPhase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.concurrent.thread

/** The called week through the store, the way the hub drives it: the week turns and the last game is the one just played. */
class LiveWeekFlowTest {

    @get:Rule val temp = TemporaryFolder()

    @Test
    fun `a called week moves on and leaves its own game as the last one`() = runBlocking {
        val store = DynastyStore(temp.root)
        store.newDynasty(seed = 11L)
        store.advance() // preseason into the regular season
        var played = 0
        while (store.dynasty!!.phase == DynastyPhase.REGULAR_SEASON && played < 6) {
            val before = store.dynasty!!
            val mine = before.schedule.week(before.week).any { it.involves(before.userTeamId) }
            val helper = thread {
                while (store.dynasty === before) {
                    store.live?.takeSuggestion()
                    Thread.sleep(1)
                }
            }
            store.playLive()
            helper.join(5_000)
            val after = store.dynasty!!
            assertNull(store.live)
            assertEquals("week ${before.week} moved on", before.week + 1, after.week)
            if (mine) {
                val g = after.lastGame!!
                assertTrue("last game is the user's", g.home == after.userTeamId || g.away == after.userTeamId)
                assertTrue("a new game, not the old one", g !== before.lastGame)
                val archived = after.league.history.games.last { it.year == after.year && it.week == before.week &&
                    (it.home == after.userTeam || it.away == after.userTeam) }
                assertEquals(g.homeScore, archived.homeScore)
            }
            played++
        }
    }
}

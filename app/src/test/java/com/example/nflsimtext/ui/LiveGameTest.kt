package com.example.nflsimtext.ui

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.playbook.Playbooks
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** SPEC 5.4: the called game, driven the way the screen drives it. */
class LiveGameTest {

    private fun start(): Dynasty {
        val league = LeagueGenerator.generate(2026, 44L)
        return DynastyEngine.start(league, 2026, 44L, league.teams.first().id)
    }

    private fun live(d: Dynasty) = LiveGame(
        Playbooks.forScheme(d.team.offenseScheme), Playbooks.forScheme(d.team.defenseScheme))

    /** Plays the week on a worker, answering from here with [answer] until it ends. */
    private fun play(d: Dynasty, game: LiveGame, answer: (LiveGame, Int) -> Unit): Pair<Dynasty, Int> {
        val pool = Executors.newSingleThreadExecutor()
        val week = pool.submit<Dynasty> { DynastyEngine.advance(d, caller = game) }
        // Count each question once: the loop may see it again before the game moves on.
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>())
        while (!week.isDone) {
            val a = game.ask
            if (a != null) {
                if (seen.add(a)) answer(game, seen.size)
            } else Thread.sleep(1)
        }
        val asked = seen.size
        pool.shutdown()
        return week.get(30, TimeUnit.SECONDS) to asked
    }

    @Test
    fun `taking every call is the coordinators' week`() {
        val d = start()
        val (after, asked) = play(d, live(d)) { g, _ -> g.takeSuggestion(); Thread.sleep(0) }
        assertTrue("he was asked at every snap: $asked", asked > 100)
        assertEquals(DynastyEngine.advance(d), after)
    }

    @Test
    fun `a second tap on an old snap is not the answer to the next`() {
        val d = start()
        // Every call answered twice: the stray copy must not play the next snap.
        val (after, _) = play(d, live(d)) { g, _ -> g.takeSuggestion(); g.takeSuggestion() }
        assertEquals(DynastyEngine.advance(d), after)
    }

    @Test
    fun `letting the coordinators finish ends the game`() {
        val d = start()
        val (after, asked) = play(d, live(d)) { g, n -> if (n >= 5) g.finish() else g.takeSuggestion() }
        assertTrue("five calls, then the coordinators: $asked", asked in 5..6)
        assertEquals(DynastyEngine.advance(d), after)
    }

    @Test
    fun `his game says it is over while the rest of the week plays`() {
        val d = start()
        val game = live(d)
        assertEquals(null, game.finalScore)
        val (after, _) = play(d, game) { g, _ -> g.takeSuggestion() }
        val last = after.lastGame!!
        assertEquals(last.homeScore to last.awayScore, game.finalScore)
    }

    @Test
    fun `plays the other club ran between his calls are all there to show`() {
        val d = start()
        val gaps = mutableListOf<Int>()
        play(d, live(d)) { g, _ ->
            val n = g.ask!!.snap!!.plays.size
            assertTrue("seen ${g.playsSeen} of $n", g.playsSeen in 0..n)
            gaps += n - g.playsSeen
            g.takeSuggestion()
        }
        // He is never asked on the other club's kicks, so some gaps hold more than one play.
        assertTrue("gaps $gaps", gaps.any { it > 1 })
    }

    @Test
    fun `the snap he called is the one at his call's place in the log`() {
        val d = start()
        val game = live(d)
        val asks = mutableListOf<Pair<Int?, Int>>()
        val (after, _) = play(d, game) { g, _ ->
            // He calls his offence only, so the other club's snaps go by between his calls.
            g.callDefense = false
            // A snap's own call: not a fourth-down choice or a kickoff.
            val a = g.ask
            if (a is LiveGame.Ask.Offense || a is LiveGame.Ask.Defense) asks += g.calledAt to a.snap!!.plays.size
            g.takeSuggestion()
        }
        val log = after.lastGame!!.playByPlay
        val side = if (after.lastGame!!.home == d.userTeamId) com.nflsim.engine.sim.Side.HOME else com.nflsim.engine.sim.Side.AWAY
        assertEquals("before his first call nothing is his", null, asks.first().first)
        asks.zipWithNext().forEach { (before, now) ->
            if (before.second < log.size && log[before.second].kind == com.nflsim.engine.sim.PlayKind.SNAP) {
                assertEquals(before.second, now.first)
                assertEquals(side, log[before.second].offense)
            }
        }
        assertTrue("some of his calls were asked", asks.size > 20)
    }

    private fun snapFor(d: Dynasty) = com.nflsim.engine.sim.Snap(
        com.nflsim.engine.sim.GameState(d.userTeamId, d.league.teams.last().id), com.nflsim.engine.sim.Side.HOME, emptyList())

    @Test
    fun `the audibles he sends with his call are the ones his quarterback carries`() {
        val d = start()
        val game = live(d)
        val book = Playbooks.forScheme(d.team.offenseScheme)
        val (f, p) = book.plays.first { (f, p) -> p.pass != null && f.plays.count { it.run != null } >= 2 }
        val call = Playbooks.offense(f, p)
        val mine = f.plays.filter { it.run != null }.take(2).map { Playbooks.offense(f, it) }
        val snap = snapFor(d)
        val pool = Executors.newSingleThreadExecutor()
        val carried = pool.submit<List<com.nflsim.engine.sim.OffensivePlayCall>> {
            val c = game.offense(snap, call)
            game.offenseAudibles(snap, c, emptyList())
        }
        while (game.ask == null) Thread.sleep(1)
        game.answer(call, mine)
        assertEquals(mine, carried.get(10, TimeUnit.SECONDS))
        pool.shutdown()
    }

    @Test
    fun `his own call from a formation with no audibles carries none, not the coordinator's`() {
        val d = start()
        val game = live(d)
        val book = Playbooks.forScheme(d.team.offenseScheme)
        val (f, p) = book.plays.first { it.second.pass != null }
        val call = Playbooks.offense(f, p)
        val his = listOf(Playbooks.offense(f, f.plays.first { it != p }))
        val snap = snapFor(d)
        val pool = Executors.newSingleThreadExecutor()
        val carried = pool.submit<List<com.nflsim.engine.sim.OffensivePlayCall>> {
            val c = game.offense(snap, call)
            game.offenseAudibles(snap, c, his)
        }
        while (game.ask == null) Thread.sleep(1)
        // The window said "No audible from this formation": he sends none.
        game.answer(call, emptyList())
        assertEquals(emptyList<Any>(), carried.get(10, TimeUnit.SECONDS))
        pool.shutdown()
    }

    @Test
    fun `taking the coordinator's call takes his audibles`() {
        val d = start()
        val game = live(d)
        val book = Playbooks.forScheme(d.team.offenseScheme)
        val (f, p) = book.plays.first { it.second.pass != null }
        val call = Playbooks.offense(f, p)
        val his = listOf(Playbooks.offense(f, f.plays.first { it != p }))
        val snap = snapFor(d)
        val pool = Executors.newSingleThreadExecutor()
        val carried = pool.submit<List<com.nflsim.engine.sim.OffensivePlayCall>> {
            val c = game.offense(snap, call)
            game.offenseAudibles(snap, c, his)
        }
        while (game.ask == null) Thread.sleep(1)
        game.takeSuggestion()
        assertEquals(his, carried.get(10, TimeUnit.SECONDS))
        pool.shutdown()
    }
}

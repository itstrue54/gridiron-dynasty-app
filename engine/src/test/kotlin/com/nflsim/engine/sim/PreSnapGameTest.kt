package com.nflsim.engine.sim

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every snap in every game reads and audibles at the line, and the log keeps its stages (SPEC 5.3). */
class PreSnapGameTest {

    private fun start(): Dynasty {
        val league = LeagueGenerator.generate(2026, 44L)
        return DynastyEngine.start(league, 2026, 44L, league.teams.first().id)
    }

    private val week: Dynasty by lazy { DynastyEngine.advance(start()) }
    private val plays: List<PlayLog> by lazy { week.lastGame!!.playByPlay }

    @Test
    fun `a coordinator-called game is the same with or without a caller that takes every suggestion`() {
        val d = start()
        val echo = object : SnapCaller {
            override fun offenseAudibles(snap: Snap, call: OffensivePlayCall, suggested: List<OffensivePlayCall>) = suggested
            override fun defenseAudibles(snap: Snap, call: DefensivePlayCall, suggested: List<DefensivePlayCall>) = suggested
        }
        val called = DynastyEngine.advance(d, caller = echo)
        assertEquals(week, called)
        assertEquals(plays.map { it.stages }, called.lastGame!!.playByPlay.map { it.stages })
    }

    @Test
    fun `audibles and reads happen in a game nobody calls`() {
        val snaps = plays.filter { it.kind == PlayKind.SNAP }
        assertTrue(snaps.any { it.stages.isNotEmpty() }, "no snap told a stage")
        assertTrue(snaps.any { it.summary?.startsWith("Audibled to") == true }, "nobody audibled in a whole game")
    }

    /** What his side called on each of its snaps, by the snap's place in the log, with the audibles it took. */
    private class Recorder(val d: Dynasty) : SnapCaller {
        val asked = mutableMapOf<Int, Pair<String, List<String>>>()
        val defended = mutableMapOf<Int, String>()
        override fun offenseAudibles(snap: Snap, call: OffensivePlayCall, suggested: List<OffensivePlayCall>): List<OffensivePlayCall> {
            val scheme = d.league.team(d.userTeamId).offenseScheme
            asked[snap.plays.size] = PlayReport.offenseCall(call, scheme) to suggested.map { PlayReport.offenseCall(it, scheme) }
            return suggested
        }
        override fun defenseAudibles(snap: Snap, call: DefensivePlayCall, suggested: List<DefensivePlayCall>): List<DefensivePlayCall> {
            defended[snap.plays.size] = PlayReport.defenseCall(call, d.league.team(d.userTeamId).defenseScheme)
            return suggested
        }
    }

    @Test
    fun `the log names the call that ran, after any audible`() {
        val d = start()
        val recorder = Recorder(d)
        val game = DynastyEngine.advance(d, caller = recorder).lastGame!!
        val side = if (game.home == d.userTeamId) Side.HOME else Side.AWAY
        val his = game.playByPlay.withIndex().filter { (_, p) -> p.kind == PlayKind.SNAP && p.offense == side && p.offenseCall != null }
        // Every one of his snaps was asked for at its own place in the log.
        his.forEach { (i, p) -> assertTrue(i in recorder.asked, "snap $i (${p.text}) was never asked for") }
        val audibled = his.filter { (_, p) -> p.summary?.startsWith("Audibled to") == true }
        assertTrue(audibled.isNotEmpty(), "he never audibled")
        audibled.forEach { (i, p) ->
            val (called, audibles) = recorder.asked.getValue(i)
            assertTrue(p.offenseCall in audibles && p.offenseCall != called,
                "${p.offenseCall} logged after an audible from $called, but the audibles offered were $audibles")
            assertTrue(p.summary!!.contains(p.offenseCall!!.substringAfter(" - ")), "${p.summary} vs ${p.offenseCall}")
        }
    }

    @Test
    fun `a flag before the snap logs the calls as called, since no audible was told`() {
        // A quarterback who always takes an audible when he has one, so flags fall on audibled snaps.
        val base = start()
        val tuning = base.league.tuning.copy(preSnap = base.league.tuning.preSnap.copy(audibleBar = -100f))
        var d = base.copy(league = base.league.copy(tuning = tuning))
        val flagged = mutableListOf<Pair<PlayLog, Pair<String, List<String>>>>()
        repeat(4) {
            val recorder = Recorder(d)
            d = DynastyEngine.advance(d, caller = recorder)
            val game = d.lastGame!!
            val side = if (game.home == d.userTeamId) Side.HOME else Side.AWAY
            game.playByPlay.withIndex()
                .filter { (i, p) -> p.offense == side && i in recorder.asked &&
                    listOf("False start", "Offside", "Delay of game", "Encroachment", "Neutral zone").any { it in p.text } }
                .forEach { (i, p) -> flagged += p to recorder.asked.getValue(i) }
        }
        assertTrue(flagged.any { (_, asked) -> asked.second.isNotEmpty() }, "no flag fell on a snap with an audible to take")
        flagged.forEach { (p, asked) -> assertEquals(asked.first, p.offenseCall, p.text) }
    }

    @Test
    fun `the same seed plays the same game, stages and all`() {
        val again = DynastyEngine.advance(start()).lastGame!!.playByPlay
        assertEquals(plays.map { it.text to it.stages }, again.map { it.text to it.stages })
    }

    @Test
    fun `a flag before the snap tells no stage`() {
        val flags = plays.filter { p -> listOf("False start", "Offside", "Delay of game").any { it in p.text } }
        flags.forEach { assertTrue(it.stages.isEmpty(), "${it.text}: ${it.stages}") }
    }
}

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

    @Test
    fun `the log names the call that ran, after any audible`() {
        val d = start()
        val asked = mutableListOf<Pair<String, List<String>>>()
        val recorder = object : SnapCaller {
            override fun offenseAudibles(snap: Snap, call: OffensivePlayCall, suggested: List<OffensivePlayCall>): List<OffensivePlayCall> {
                val scheme = d.league.team(d.userTeamId).offenseScheme
                asked += PlayReport.offenseCall(call, scheme) to suggested.map { PlayReport.offenseCall(it, scheme) }
                return suggested
            }
        }
        val game = DynastyEngine.advance(d, caller = recorder).lastGame!!
        val side = if (game.home == d.userTeamId) Side.HOME else Side.AWAY
        val his = game.playByPlay.filter { it.kind == PlayKind.SNAP && it.offense == side && it.offenseCall != null }
        val audibled = his.filter { it.summary?.startsWith("Audibled to") == true }
        audibled.forEach { p ->
            assertTrue(asked.any { (called, audibles) -> p.offenseCall in audibles && p.offenseCall != called },
                "${p.offenseCall} logged after an audible, but it was neither of the audibles offered")
            assertTrue(p.summary!!.contains(p.offenseCall!!.substringAfter(" - ")), "${p.summary} vs ${p.offenseCall}")
        }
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

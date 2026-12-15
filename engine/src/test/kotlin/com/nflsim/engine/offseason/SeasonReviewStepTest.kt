package com.nflsim.engine.offseason

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.PlayerStatus
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyEngine
import com.nflsim.engine.season.DynastyPhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The season-end review as the offseason runs it (SPEC 7 phase 4). */
class SeasonReviewStepTest {

    private fun toOffseason(d0: Dynasty): Dynasty {
        var d = d0
        while (d.phase != DynastyPhase.OFFSEASON) d = DynastyEngine.advance(d)
        return d
    }

    private val season: Dynasty by lazy {
        val league = LeagueGenerator.generate(2026, 33L)
        toOffseason(DynastyEngine.start(league, 2026, 33L, league.teams.first().id))
    }

    private val pause: ContractsPause by lazy { OffseasonEngine.runToContracts(season) }

    @Test
    fun `the user's club loses nobody to the review`() {
        val user = season.userTeamId
        assertTrue(pause.state.valueCuts.none { it.team == user.v }, "${pause.state.valueCuts.filter { it.team == user.v }}")
        // ...though it was reviewed, and the review would have acted on an AI club.
        assertTrue(pause.state.reviews.containsKey(user.v))
    }

    @Test
    fun `an AI club's released men are free agents with their dead money booked`() {
        val cuts = pause.state.valueCuts
        assertTrue(cuts.isNotEmpty(), "no club released anybody at its review")
        val byId = pause.state.players.associateBy { it.id.v }
        cuts.forEach { r ->
            val p = byId.getValue(r.player)
            assertEquals(null, p.teamId, r.name)
            assertEquals(PlayerStatus.FREE_AGENT, p.status, r.name)
            assertTrue(r.reason.isNotBlank(), "${r.name} released with no reason")
        }
        cuts.groupBy { it.team }.forEach { (team, mine) ->
            assertTrue((pause.state.deadMoney[team] ?: 0) >= mine.sumOf { it.deadMoney }, "club $team")
        }
    }

    @Test
    fun `a club reviewed twice in a row stays within its caps`() {
        val max = season.league.tuning.review.maxReleases
        val first = pause
        // Through the spring and a whole second season to the next one.
        val d = toOffseason(DynastyEngine.advance(season))
        val second = OffseasonEngine.runToContracts(d)
        listOf(first, second).forEach { p ->
            p.state.valueCuts.groupBy { it.team }.forEach { (team, mine) ->
                assertTrue(mine.size <= max, "club $team released ${mine.size} in ${p.year}")
            }
        }
    }

    @Test
    fun `the reviews of every club are kept for the contracts pause`() {
        assertEquals(season.league.teams.map { it.id.v }.toSet(), pause.state.reviews.keys)
        assertTrue(pause.state.reviews.values.all { it.isNotEmpty() })
    }
}

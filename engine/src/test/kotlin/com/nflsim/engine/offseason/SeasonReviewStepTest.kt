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
    fun `a review release keeps why he went, not only where he stood`() {
        // The role line alone ("a starter at TE") says nothing about the cut.
        val cuts = pause.state.valueCuts.filter { it.reason.isNotBlank() }
        assertTrue(cuts.isNotEmpty(), "no club released anybody at its review")
        val reviews = pause.state.reviews.values.flatten().associateBy { it.player }
        cuts.forEach { r ->
            assertEquals(reviews.getValue(r.player).reasons.joinToString("; "), r.reason, r.name)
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
    fun `the offseason report counts every review release, not just the twenty best men cut`() {
        // The report's release list keeps the league's twenty best men cut, so
        // counting review releases from it stopped near twenty a spring.
        val atReview = pause.state.valueCuts.count { it.reason.isNotBlank() }
        assertTrue(atReview > 0, "no club released anybody at its review")
        val report = DynastyEngine.advance(season).lastOffseason!!
        assertEquals(atReview, report.reviewReleases)
    }

    @Test
    fun `the reviews of every club are kept for the contracts pause`() {
        assertEquals(season.league.teams.map { it.id.v }.toSet(), pause.state.reviews.keys)
        assertTrue(pause.state.reviews.values.all { it.isNotEmpty() })
    }

    @Test
    fun `the user's club gets the same calls as advice that an AI club would act on`() {
        val user = season.userTeamId
        val club = season.league.team(user)
        val reviewed = pause.state.reviews.getValue(user.v)
        // The same rules run on his roster as it stood at the review: the men the
        // review judged, with whatever contracts they carried then.
        val judged = reviewed.map { it.player }.toSet()
        val roster = pause.state.players.filter { it.id.v in judged }
        val direct = RosterReview.review(
            club = club, roster = roster, year = pause.year,
            scheme = { pos -> pause.ctx.scheme(user, pos) },
            worth = { p -> pause.pricer.annual(p, pause.ctx.scheme(user, p.position), pause.year) },
            ai = season.league.tuning.ai, t = season.league.tuning.review,
            // His own general manager's eye, as the step reads every club.
            rng = com.nflsim.engine.rng.SplitMixRng(season.league.seed).split("review-read"),
        )
        val acted = direct.filter { it.call != ReviewCall.KEEP }
        assertTrue(acted.isNotEmpty(), "the fixture's club has no advice to compare")
        assertEquals(acted.map { it.player to it.call }, pause.advice.map { it.player to it.call })
        assertTrue(pause.advice.all { it.call != ReviewCall.KEEP })
    }
}

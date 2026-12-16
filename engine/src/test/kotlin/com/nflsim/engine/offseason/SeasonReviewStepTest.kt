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

    /**
     * The same spring with the user in [club]'s chair and his general
     * manager's judgement set to [judgement].
     */
    private fun withUserJudgement(club: com.nflsim.engine.model.TeamId, judgement: Float): ContractsPause {
        val league = season.league.copy(teams = season.league.teams.map {
            if (it.id == club) it.copy(gm = it.gm.copy(judgement = judgement)) else it
        })
        return OffseasonEngine.runToContracts(season.copy(userTeam = club.v, league = league))
    }

    @Test
    fun `the user's advice is his own general manager's read`() {
        // Buffalo (the fifth club) is where, this spring, a hopeless eye sees a
        // move a perfect one doesn't: the first four clubs' advice comes out the same.
        val user = season.league.teams[4].id
        val sharp = withUserJudgement(user, 1f)
        val poor = withUserJudgement(user, 0f)
        // A perfect eye reads every man at what the market would pay him.
        sharp.state.reviews.getValue(user.v).forEach { r ->
            val p = sharp.state.players.first { it.id.v == r.player }
            assertEquals(sharp.pricer.annual(p, sharp.ctx.scheme(user, p.position), sharp.year), r.worth, r.name)
        }
        // A hopeless one reads them otherwise, and his advice shows it.
        val sharpReads = sharp.state.reviews.getValue(user.v).map { it.player to it.worth }
        val poorReads = poor.state.reviews.getValue(user.v).map { it.player to it.worth }
        assertTrue(sharpReads != poorReads, "a hopeless GM read every man exactly")
        assertTrue(sharp.advice.map { it.player to it.call } != poor.advice.map { it.player to it.call },
            "the user's advice came out the same from a perfect and a hopeless general manager")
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

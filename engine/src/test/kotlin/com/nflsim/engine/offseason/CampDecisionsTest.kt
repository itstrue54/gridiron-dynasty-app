package com.nflsim.engine.offseason

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.Contract
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.PlayerId
import com.nflsim.engine.model.PlayerStatus
import com.nflsim.engine.model.TeamId
import com.nflsim.engine.ratings.overall
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyEngine
import com.nflsim.engine.season.DynastyPhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What clubs do with what camp showed: cuts and trades, and the user's as suggestions he takes or not. */
class CampDecisionsTest {

    private val season: Dynasty by lazy {
        val league = LeagueGenerator.generate(2026, 33L)
        var d = DynastyEngine.start(league, 2026, 33L, league.teams.first().id)
        while (d.phase != DynastyPhase.OFFSEASON) d = DynastyEngine.advance(d)
        d
    }
    private val pause: CutdownPause by lazy { OffseasonEngine.runToDraft(season).toCutdown() }

    /**
     * The same league with the user at a club that trades a man at camp, so
     * his suggestions and an offer are there to test.
     */
    private val mover: CutdownPause by lazy {
        // The clubs that traded at camp; as the user, the first that is offered a trade.
        pause.campTrades.map { it.from }.distinct().take(5).firstNotNullOfOrNull { club ->
            val d = season.copy(userTeam = club)
            OffseasonEngine.runToDraft(d).toCutdown().takeIf { it.campOffers.isNotEmpty() }
        } ?: error("no club that traded at camp is offered a trade as the user")
    }

    @Test
    fun `a man traded at camp is not then cut by the club that got him`() {
        val cut = pause.campReleases.map { it.player }.toSet()
        assertTrue(pause.campTrades.none { it.player in cut }, "traded and cut: ${pause.campTrades.filter { it.player in cut }.map { it.name }}")
    }

    @Test
    fun `the league's clubs cut and trade at camp, within their limits`() {
        val cuts = pause.campReleases
        val trades = pause.campTrades
        assertTrue(cuts.size + trades.size >= 10, "only ${cuts.size} cuts and ${trades.size} trades at camp")
        val user = pause.userTeam.v
        assertTrue(cuts.none { it.team == user } && trades.none { it.from == user || it.to == user }, "the user's club was moved for him")
        val byClub = (cuts.map { it.team } + trades.map { it.from }).groupingBy { it }.eachCount()
        assertTrue(byClub.values.all { it <= season.league.tuning.ai.campMaxMoves }, "$byClub")
        val now = pause.state.players.associateBy { it.id.v }
        cuts.forEach { c ->
            val p = now.getValue(c.player)
            assertEquals(null, p.teamId, "${c.name} cut but still signed")
            assertTrue(c.savings > 0, "${c.name} cut for nothing")
        }
        trades.forEach { t -> assertEquals(t.to, now.getValue(t.player).teamId?.v, "${t.name} not where he was traded") }
        // Each trade paid its seller a late pick next year.
        val paid = pause.state.pickTrades.filter { it.reason == CampDecisions.CAMP_REASON }
        assertEquals(trades.size, paid.size)
        paid.forEach { pk ->
            assertTrue(pk.round >= 6 && pk.year == pause.year + 1)
            // A pick a club was paid at camp can pay for its own camp buy later the same camp, so
            // the pick sits with the last club in its chain of camp trades.
            val last = paid.last { it.year == pk.year && it.round == pk.round && it.original == pk.original }
            assertTrue(pause.state.picks.any { it.year == pk.year && it.round == pk.round && it.original == pk.original && it.owner == last.to },
                "$pk: held by ${pause.state.picks.filter { it.year == pk.year && it.round == pk.round && it.original == pk.original }.map { it.owner }}, last sent to ${last.to}")
        }
    }

    @Test
    fun `nobody hurt, signed this year, or needed to field a position is let go`() {
        val reported = pause.reported
        pause.campReleases.forEach { c ->
            val p = reported.getValue(c.player)
            assertTrue((p.contract?.signedYear ?: 0) < pause.year, "${c.name} was signed this year")
        }
        pause.campInjuries.forEach { h ->
            assertTrue(pause.campReleases.none { it.player == h.player } && pause.campTrades.none { it.player == h.player })
        }
        pause.state.players.filter { it.teamId != null }.groupBy { it.teamId!! }.forEach { (team, men) ->
            men.groupBy { it.position }.forEach { (pos, atPos) ->
                val had = pause.reported.values.count { it.teamId == team && it.position == pos }
                if (had >= TeamNeeds.requiredStarters(pos)) assertTrue(atPos.size >= TeamNeeds.requiredStarters(pos), "$team short at $pos")
            }
        }
    }

    @Test
    fun `the user's camp moves are suggestions, each with its reason, and made only when he takes them`() {
        val pause = mover
        val plan = pause.campPlan
        assertTrue(plan.isNotEmpty())
        // His club is untouched until he decides.
        plan.forEach { m -> assertTrue(pause.roster.any { it.id == m.player.id }) }
        plan.forEach { m ->
            assertTrue(m.player.id.v in pause.suggested.release, "${m.player.name} planned but not suggested")
            assertTrue(pause.whyCut(m.player).startsWith(pause.campReason(m).substringBefore(".")))
        }
        // Taking an offer makes that trade and nothing else.
        pause.campOffers.first().let { offer ->
            val after = pause.takeCampTrade(offer)
            assertTrue(after.roster.none { it.id == offer.player.id })
            assertEquals(offer.to, after.state.players.first { it.id == offer.player.id }.teamId)
            assertTrue(after.state.picks.any { it == offer.pick!!.copy(owner = pause.userTeam.v) })
            assertEquals(pause.roster.size - 1, after.roster.size)
        }
    }

    @Test
    fun `left to the front office, the user's club makes its camp moves as every club does`() {
        val pause = mover
        assertTrue(pause.campPlan.isNotEmpty())
        val next = pause.decide(null).first
        pause.campPlan.forEach { m ->
            // A man cut whom nobody signs may leave the league altogether.
            val p = next.league.players.firstOrNull { it.id == m.player.id }
            if (m.to != null) assertEquals(m.to, p?.teamId) else assertTrue(p?.teamId != pause.userTeam, "${m.player.name} kept")
        }
    }

    /**
     * [camp] with [man] made the cheapest to keep at [buyer] - old, so worth
     * little to a club - and [buyer] filled past the 53 with young men worth
     * more to it than he is: the cut to 53 would let him go first. Its extra
     * men at his position are its worst there, so whether it would trade for
     * him is as it was.
     */
    private fun crowded(camp: CutdownPause, man: Player, buyer: TeamId): CutdownPause {
        val year = camp.year
        val players = camp.state.players.map { if (it.id == man.id) it.copy(birthYear = year - 37) else it }
        val club = players.filter { it.teamId == buyer && it.id != man.id }
        val scheme = { p: Player -> camp.draft.ctx.scheme(buyer, p.position) }
        val worstAtHisPosition = club.filter { it.position == man.position }.minByOrNull { overall(it, scheme(it)) }
        val atHisPosition = (TeamNeeds.ROSTER_TEMPLATE[man.position] ?: 1) + 1
        val best = club.filter { it.position != man.position }.sortedByDescending { overall(it, scheme(it)) }
        val templates = List(atHisPosition) { worstAtHisPosition }.filterNotNull() + generateSequence { best }.flatten().take(70).toList()
        // Four past the 53, and far inside the camp limit of 90, so the buyer still has a place for him.
        val wanted = (53 + 4 - club.size).coerceAtLeast(atHisPosition)
        var next = players.maxOf { it.id.v }
        val extra = templates.take(wanted).map {
            it.copy(id = PlayerId(++next), birthYear = year - 24, injuryWeeks = 0, status = PlayerStatus.ACTIVE,
                contract = Contract.of(years = 1, totalValue = Contract.MIN_BASE_SALARY, signedYear = year,
                    bonusShare = 0f, guaranteedShare = 0f))
        }
        return CutdownPause(camp.draft, camp.state.copy(players = players + extra), camp.campBefore,
            camp.campInjuries, camp.reported, camp.campReleases, camp.campTrades)
    }

    @Test
    fun `a man the user's club trades at camp is not cut by the club that got him`() {
        val offer = mover.campOffers.first()
        val buyer = offer.to!!
        val camp = crowded(mover, offer.player, buyer)
        // He is still the man his club would move, and the buyer still wants him.
        assertTrue(camp.campOffers.any { it.player.id == offer.player.id && it.to == buyer },
            "no longer offered: ${camp.campPlan.map { "${it.player.name} -> ${it.to}" }}")
        val next = camp.decide(null).first
        assertEquals(buyer, next.league.players.firstOrNull { it.id == offer.player.id }?.teamId,
            "${offer.player.name} traded to $buyer and cut by it")
    }

    @Test
    fun `a man the league trades at camp is not cut to 53 by the club that got him`() {
        val trade = pause.campTrades.first()
        val buyer = TeamId(trade.to)
        val man = pause.state.players.first { it.id.v == trade.player }
        val next = crowded(pause, man, buyer).decide(null).first
        assertEquals(buyer, next.league.players.firstOrNull { it.id == man.id }?.teamId, "${trade.name} traded to $buyer and cut by it")
    }

    @Test
    fun `a patient general manager makes fewer camp moves than a hasty one`() {
        // Patience is 1.28 + riskTolerance x 0.5: every club's GM made hasty, then patient.
        // Patience only gates the passed-by moves, so one league - or two - can tie or
        // flip (seeds 33 and 41 after the season-end review: 28 hasty, 29 patient).
        // Nine leagues are counted together: seeds 33 to 40, chosen before they
        // were run, and 41, the seed that flipped, so it isn't left out.
        fun league(seed: Long): Dynasty = if (seed == 33L) season else LeagueGenerator.generate(2026, seed).let { league ->
            var d = DynastyEngine.start(league, 2026, seed, league.teams.first().id)
            while (d.phase != DynastyPhase.OFFSEASON) d = DynastyEngine.advance(d)
            d
        }
        fun moves(d: Dynasty, risk: Float): Int {
            val league = d.league.copy(teams = d.league.teams.map { it.copy(gm = it.gm.copy(riskTolerance = risk)) })
            val camp = OffseasonEngine.runToDraft(d.copy(league = league)).toCutdown()
            return camp.campReleases.size + camp.campTrades.size
        }
        var hasty = 0
        var patient = 0
        (33L..41L).forEach { seed ->
            val d = league(seed)
            hasty += moves(d, 0f)
            patient += moves(d, 1f)
        }
        assertTrue(hasty > patient, "hasty $hasty vs patient $patient")
    }

}

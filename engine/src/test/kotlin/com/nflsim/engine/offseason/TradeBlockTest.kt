package com.nflsim.engine.offseason

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.PickAsset
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.PlayerStatus
import com.nflsim.engine.model.TeamId
import com.nflsim.engine.model.TransactionKind
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyEngine
import com.nflsim.engine.season.DynastyPhase
import com.nflsim.engine.season.TradeDesk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The season-end trade block: a club shops the men it can do without before it cuts them. */
class TradeBlockTest {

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

    /** The book a review shops on: everyone as the contracts step finds them, this year's draft ahead. */
    private val book: TradeDesk.Book by lazy {
        val ctx = pause.ctx
        TradeDesk.Book(
            league = ctx.league,
            players = pause.state.players,
            picks = pause.state.picks,
            deadMoney = pause.state.deadMoney,
            year = ctx.newYear,
            draftYear = ctx.newYear,
            order = Picks.draftOrder(ctx.league.teams.map { it.id }, { id -> ctx.standings.record(id).winPct },
                ctx.dynasty.results, ctx.dynasty.playoffs),
            rosterLimit = OffseasonEngine.OFFSEASON_ROSTER_LIMIT,
            scheme = { team, pos -> ctx.scheme(team, pos) },
        )
    }
    private val user get() = season.userTeamId
    private val t get() = season.league.tuning.review
    private val seller by lazy { season.league.teams[1] }

    private fun active(team: TeamId) = book.players.filter { it.teamId == team && it.status == PlayerStatus.ACTIVE }
    private fun aiBuyers(sellerId: TeamId) = season.league.teams.filter { it.id != sellerId && it.id != user }
    private fun picksOf(b: TradeDesk.Book, team: TeamId) = b.picks.filter { it.owner == team.v && it.year == b.draftYear }

    /** Whether [buyer] would give [pick] for [p], and [seller] would take it, by the desk's own rules. */
    private fun dealable(b: TradeDesk.Book, p: Player, sellerId: TeamId, buyer: TeamId, pick: PickAsset): Boolean {
        val proposal = TradeDesk.Proposal(buyer, give = setOf(p.id.v), getPicks = listOf(pick))
        return TradeDesk.evaluate(b, sellerId, proposal).accepted &&
            TradeDesk.value(b, pick, b.league.team(sellerId)) >= TradeDesk.value(b, p, b.league.team(sellerId))
    }

    /** One of [seller]'s men some AI club would pay a pick for, by the desk's own rules. */
    private val sellable: Player by lazy {
        active(seller.id).sortedBy { it.id.v }.first { p ->
            aiBuyers(seller.id).any { buyer -> picksOf(book, buyer.id).any { dealable(book, p, seller.id, buyer.id, it) } }
        }
    }

    @Test
    fun `a shopped man worth more than he costs goes for a pick to a club that wants him`() {
        val r = TradeBlock.shop(book, listOf(seller.id to sellable.id.v), user, t)
        assertTrue(r.unsold.isEmpty(), "unsold: ${r.unsold}")
        val move = r.moves.single()
        assertEquals(sellable.id.v, move.player)
        assertEquals(seller.id.v, move.from)
        assertEquals(TradeBlock.REASON, move.reason)
        assertEquals(TeamId(move.to), r.book.players.first { it.id == sellable.id }.teamId)
        val pick = r.pickTrades.single()
        assertEquals(move.to, pick.from)
        assertEquals(seller.id.v, pick.to)
        assertEquals(TradeBlock.REASON, pick.reason)
    }

    /** The latest round any AI club would pay for [p], and the clubs that would pay in it. */
    private fun takers(p: Player): Pair<Int, List<com.nflsim.engine.model.Team>> {
        val dealable = aiBuyers(seller.id).associateWith { b -> picksOf(book, b.id).filter { dealable(book, p, seller.id, b.id, it) } }
        val round = dealable.values.flatten().maxOfOrNull { it.round } ?: return 0 to emptyList()
        return round to dealable.filter { (_, picks) -> picks.any { it.round == round } }.keys.toList()
    }

    @Test
    fun `within a round the club that values him most gets him, whatever its id`() {
        // Among the AI clubs that would pay a pick in the latest round anyone would, the one that
        // rates him highest buys; a tie goes to the club drafting earlier (the worse record).
        fun best(p: Player, clubs: List<com.nflsim.engine.model.Team>) =
            clubs.sortedWith(compareByDescending<com.nflsim.engine.model.Team> { TradeDesk.value(book, p, it) }
                .thenBy { book.order.indexOf(it.id) }).first()
        // A man the lowest-numbered taker is not the best home for, so a club's number can't pass for merit.
        val (man, round, clubs) = active(seller.id).sortedBy { it.id.v }.asSequence()
            .map { p -> takers(p).let { (r, c) -> Triple(p, r, c) } }
            .first { (p, _, c) -> c.size >= 2 && best(p, c).id != c.minBy { it.id.v }.id }
        val expected = best(man, clubs)
        val r = TradeBlock.shop(book, listOf(seller.id to man.id.v), user, t)
        assertEquals(expected.id.v, r.moves.single().to,
            "round $round values: ${clubs.associate { it.id.v to TradeDesk.value(book, man, it) }}")
    }

    @Test
    fun `the cheapest pick the buyer accepts is the one paid`() {
        val r = TradeBlock.shop(book, listOf(seller.id to sellable.id.v), user, t)
        val paid = r.pickTrades.single()
        // No later-round pick from any AI club would have done.
        aiBuyers(seller.id).forEach { buyer ->
            picksOf(book, buyer.id).filter { it.round > paid.round }.forEach { pick ->
                assertTrue(!dealable(book, sellable, seller.id, buyer.id, pick),
                    "a round ${pick.round} pick from club ${buyer.id.v} would have done, but a round ${paid.round} was paid")
            }
        }
    }

    @Test
    fun `nobody buys a man no club would give a pick for, and he comes back unsold`() {
        // The man the league rates lowest, and past it: at 41 not even a pick's worth to anyone.
        val worst = active(seller.id).minBy { p -> aiBuyers(seller.id).maxOf { TradeDesk.value(book, p, it) } }
        val old = worst.copy(birthYear = book.year - 41)
        val b = book.copy(players = book.players.map { if (it.id == old.id) old else it })
        aiBuyers(seller.id).forEach { buyer ->
            picksOf(b, buyer.id).forEach { pick ->
                val v = TradeDesk.evaluate(b, seller.id, TradeDesk.Proposal(buyer.id, give = setOf(old.id.v), getPicks = listOf(pick)))
                assertTrue(!v.accepted, "club ${buyer.id.v} would still give a round ${pick.round} pick")
            }
        }
        val r = TradeBlock.shop(b, listOf(seller.id to old.id.v), user, t)
        assertTrue(r.moves.isEmpty())
        assertEquals(listOf(seller.id to old.id.v), r.unsold)
        assertEquals(b, r.book)
    }

    @Test
    fun `a buyer without cap room or roster space never takes him`() {
        // Every club buried in dead money: nobody can take on a contract.
        val broke = book.copy(deadMoney = season.league.teams.associate { it.id.v to 1_000_000 })
        val noRoom = TradeBlock.shop(broke, listOf(seller.id to sellable.id.v), user, t)
        assertTrue(noRoom.moves.isEmpty(), "${noRoom.moves}")
        // Every roster already at the limit.
        val full = book.copy(rosterLimit = season.league.teams.minOf { active(it.id).size })
        val noSpace = TradeBlock.shop(full, listOf(seller.id to sellable.id.v), user, t)
        assertTrue(noSpace.moves.isEmpty(), "${noSpace.moves}")
    }

    @Test
    fun `the user's club never buys or sells on the block`() {
        val mine = active(user).first()
        val r = TradeBlock.shop(book, listOf(user to mine.id.v, seller.id to sellable.id.v), user, t)
        assertTrue(r.moves.none { it.from == user.v || it.to == user.v }, "${r.moves}")
        assertTrue(r.pickTrades.none { it.from == user.v || it.to == user.v }, "${r.pickTrades}")
        assertTrue((user to mine.id.v) in r.unsold)
    }

    @Test
    fun `a buyer takes no more than its share a spring`() {
        val many = active(seller.id).filter { p ->
            aiBuyers(seller.id).any { b -> picksOf(book, b.id).any { dealable(book, p, seller.id, b.id, it) } }
        }.take(6).map { seller.id to it.id.v }
        val r = TradeBlock.shop(book, many, user, t)
        r.moves.groupBy { it.to }.forEach { (buyer, bought) ->
            assertTrue(bought.size <= t.maxBought, "club $buyer bought ${bought.size}")
        }
    }

    @Test
    fun `a shop trade and a review release reach the transactions feed and the offseason report`() {
        val shopped = pause.state.trades.filter { it.reason == TradeBlock.REASON }
        assertTrue(shopped.isNotEmpty(), "no club sold anybody off its block this spring")
        val released = pause.state.valueCuts.filter { it.reason.isNotBlank() }
        assertTrue(released.isNotEmpty(), "no review release this spring")

        val next = DynastyEngine.advance(season)
        val wire = next.league.transactions.filter { it.year == pause.ctx.newYear }
        shopped.forEach { m ->
            assertNotNull(wire.firstOrNull { it.kind == TransactionKind.TRADED && it.player == m.player && it.team == m.to },
                "${m.name}'s trade is not on the wire")
        }
        released.forEach { r ->
            assertNotNull(wire.firstOrNull { it.kind == TransactionKind.RELEASED && it.player == r.player && it.team == r.team },
                "${r.name}'s release is not on the wire")
        }
        val report = assertNotNull(next.lastOffseason)
        assertTrue(report.shopTrades == shopped.size, "report counts ${report.shopTrades}, spring made ${shopped.size}")
    }
}

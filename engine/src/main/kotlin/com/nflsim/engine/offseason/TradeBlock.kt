package com.nflsim.engine.offseason

import com.nflsim.engine.model.TeamId
import com.nflsim.engine.season.TradeDesk
import com.nflsim.engine.tuning.TuningTable

/**
 * The season-end trade block (SPEC 7 phase 4): the men a club's review
 * shopped - spare, and worth more than they cost - are offered to the
 * league's other clubs for a pick in the coming draft before the club
 * thinks of cutting them.
 *
 * Every deal goes through the trade desk's own rules (TradeDesk.evaluate):
 * the buyer must rate the man above the pick by its seller's margin and stay
 * under the cap and the roster limit once the contract moves; the seller
 * must rate the pick at least as highly as the man. The cheapest pick that
 * does both is the one paid: rounds from the last up; in a round, the club
 * that values him most (a tie to the club drafting earlier), so no club
 * gains from its number; its latest slot in that round. A club buys at
 * most [TuningTable.Review.maxBought] men a spring. The user's club neither
 * buys nor sells here - his review is advice only.
 */
object TradeBlock {

    const val REASON = "shopped at the season-end review"

    data class Result(
        val book: TradeDesk.Book,
        val moves: List<TradeMove>,
        val pickTrades: List<PickTrade>,
        /** The shopped men nobody took, as they were offered. */
        val unsold: List<Pair<TeamId, Int>>,
    )

    fun shop(book: TradeDesk.Book, shopped: List<Pair<TeamId, Int>>, except: TeamId, t: TuningTable.Review): Result {
        var b = book
        val moves = mutableListOf<TradeMove>()
        val pickTrades = mutableListOf<PickTrade>()
        val unsold = mutableListOf<Pair<TeamId, Int>>()
        val bought = mutableMapOf<TeamId, Int>()
        val buyers = book.league.teams.map { it.id }.filter { it != except }.sortedBy { it.v }

        shopped.sortedBy { it.first.v }.forEach { offer ->
            val (seller, id) = offer
            val man = b.players.firstOrNull { it.id.v == id && it.teamId == seller }
            if (seller == except || man == null) { unsold += offer; return@forEach }
            val sellerClub = b.league.team(seller)
            val keepsHim = TradeDesk.value(b, man, sellerClub)
            val picks = b.picks.filter { it.year == b.draftYear }
            fun accepts(buyer: TeamId, pick: com.nflsim.engine.model.PickAsset) =
                TradeDesk.value(b, pick, sellerClub) >= keepsHim &&
                    TradeDesk.evaluate(b, seller, TradeDesk.Proposal(buyer, give = setOf(id), getPicks = listOf(pick))).accepted
            // The latest round anyone would pay; in it, the club that values him most (a tie to the
            // club drafting earlier), never the one that happens to be numbered first.
            val deal = picks.map { it.round }.distinct().sortedDescending().firstNotNullOfOrNull { round ->
                buyers.filter { it != seller && (bought[it] ?: 0) < t.maxBought }
                    .mapNotNull { buyer ->
                        picks.filter { it.round == round && it.owner == buyer.v }
                            .sortedByDescending { PickValue.slot(it, b.draftYear, b.order) }
                            .firstOrNull { accepts(buyer, it) }
                            ?.let { buyer to it }
                    }
                    .sortedWith(compareByDescending<Pair<TeamId, com.nflsim.engine.model.PickAsset>> {
                        TradeDesk.value(b, man, b.league.team(it.first))
                    }.thenBy { b.order.indexOf(it.first) })
                    .firstOrNull()
            }
            if (deal == null) { unsold += offer; return@forEach }
            val (buyer, pick) = deal
            val made = TradeDesk.make(b, seller, TradeDesk.Proposal(buyer, give = setOf(id), getPicks = listOf(pick)), week = 0)
            if (made == null) { unsold += offer; return@forEach }
            b = made.book
            moves += made.moves.map { it.copy(reason = REASON) }
            pickTrades += made.pickTrades.map { it.copy(reason = REASON) }
            bought[buyer] = (bought[buyer] ?: 0) + 1
        }
        return Result(b, moves, pickTrades, unsold)
    }
}

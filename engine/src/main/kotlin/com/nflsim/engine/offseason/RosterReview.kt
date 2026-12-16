package com.nflsim.engine.offseason

import com.nflsim.engine.model.Player
import com.nflsim.engine.model.Position
import com.nflsim.engine.model.Team
import com.nflsim.engine.narrative.TemplateBook
import com.nflsim.engine.ratings.Scheme
import com.nflsim.engine.rng.Rng
import com.nflsim.engine.rng.SplitMixRng
import com.nflsim.engine.tuning.TuningTable

/** What a club decides about a man at its season-end review. */
enum class ReviewCall { KEEP, RELEASE, SHOP }

/**
 * Where he stands in his position group: one of its starters, depth the
 * roster carries, past what it carries, or a starter or backup with a
 * younger man about as good behind him.
 */
enum class Role { STARTER, BACKUP, BLOCKED, SURPLUS }

/** One man's review: where he stands, the call, why, and the money behind it (thousands). */
data class Review(
    val player: Int,
    val name: String,
    val position: Position,
    val role: Role,
    val call: ReviewCall,
    val reasons: List<String>,
    val capHit: Int,
    /** His general manager's read of what the market would pay him now (Pricer.annual: ability, age and last season's production), as true as his judgement. */
    val worth: Int,
    /** This year's cap hit less what a release now accelerates onto this year. */
    val saving: Int,
    /** Everything a release now would leave on the books, this year and next. */
    val deadMoney: Int,
)

/**
 * A club's season-end review of everyone under contract (SPEC 7 phase 4):
 * does it still **need** him (where he stands in his group), does it still
 * **want** him (his cap hit against his worth), and can it **afford to move
 * on** (what a release saves after dead money). Each man is kept, released,
 * or shopped to the league before he would be cut.
 *
 * Judgement, as good as the general manager's: he reads each man's worth
 * through [TuningTable.Review.misread] shrunk by his judgement, from a child
 * of [rng] named for the year, the club and the man, so the same roster gets
 * the same review. Thresholds
 * are TuningTable.Review; the overpaid big-deal cut keeps the value cut's
 * own thresholds (ai.capBigDeal, ai.capMeaningfulSaving), which it replaces.
 *
 * Never releases or shops a man his group can't spare (its required
 * starters), and never releases a starter for being blocked - a blocked
 * starter is shopped or kept. At most [TuningTable.Review.maxReleases]
 * releases, largest overpay first, and [TuningTable.Review.maxShopped] on
 * the block, largest surplus value first.
 */
object RosterReview {

    private val book = TemplateBook("/narrative/review.json")

    fun review(
        club: Team,
        roster: List<Player>,
        year: Int,
        scheme: (Position) -> Scheme,
        /** What the market would pay him now. */
        worth: (Player) -> Int,
        ai: TuningTable.Ai,
        t: TuningTable.Review,
        /** The club's eye: each man's misread comes from a child of it named for the year, the club and the man. */
        rng: Rng,
    ): List<Review> {
        val active = roster.filter { it.contract?.isActive(year) == true }
        val value = active.associate { it.id.v to rosterValue(it, scheme(it.position), year, club.gm.winNowVsFuture, ai) }

        // ---- need: where each man stands in his group --------------------
        val role = mutableMapOf<Int, Role>()
        val starts = mutableSetOf<Int>()
        active.groupBy { it.position }.forEach { (pos, men) ->
            val ranked = men.sortedByDescending { value.getValue(it.id.v) }
            val required = TeamNeeds.requiredStarters(pos)
            val carried = TeamNeeds.ROSTER_TEMPLATE[pos] ?: required
            ranked.forEachIndexed { i, p ->
                val mine = value.getValue(p.id.v)
                val blocked = ranked.drop(i + 1).any {
                    p.age(year) - it.age(year) >= t.youngerBy && mine - value.getValue(it.id.v) <= t.behindWithin
                }
                if (i < required) starts += p.id.v
                role[p.id.v] = when {
                    i >= carried -> Role.SURPLUS
                    blocked -> Role.BLOCKED
                    i < required -> Role.STARTER
                    else -> Role.BACKUP
                }
            }
        }

        // ---- want and afford: the money -----------------------------------
        class Case(val p: Player, val hit: Int, val fair: Int, val deadNow: Int, val deadAll: Int) {
            val saving get() = hit - deadNow
            val spare get() = role.getValue(p.id.v) == Role.SURPLUS || role.getValue(p.id.v) == Role.BLOCKED
            // Moving on must not cost more than it saves, on a big deal as on a spare man's.
            val affordable get() = deadNow <= saving * t.deadShare
            val overpaidBig get() = hit > fair * club.gm.patience && hit > ai.capBigDeal && saving > ai.capMeaningfulSaving && affordable
            val overpaidSpare get() = spare && p.id.v !in starts && hit > fair && affordable
            // A trade accelerates the same dead money onto the seller as a release does (TradeDesk), so the same limit holds.
            val shoppable get() = spare && fair - hit >= t.shopSurplus && affordable
        }
        // His general manager's read of each man's worth: off by a share that
        // shrinks with his judgement, the same every time he looks at the man.
        val sd = t.misread * (1f - club.gm.judgement.coerceIn(0f, 1f))
        fun read(p: Player): Int {
            val true_ = worth(p)
            if (sd <= 0f) return true_
            val e = rng.split("$year|${club.id.v}|${p.id.v}").gaussian(0f, sd).coerceIn(-t.misreadClamp * sd, t.misreadClamp * sd)
            // Never nothing or less, even with the floor slid to zero.
            return Math.round(true_ * (1f + e).coerceAtLeast(t.misreadFloor)).coerceAtLeast(1)
        }
        val cases = active.map { p ->
            val dead = p.contract!!.deadCap(year)
            Case(p, p.capHit(year), read(p), dead.thisYear, dead.total)
        }

        // Who goes, within what each group can spare and the club's caps.
        val left = active.groupingBy { it.position }.eachCount().toMutableMap()
        fun spare(p: Player) = (left[p.position] ?: 0) > TeamNeeds.requiredStarters(p.position)
        val calls = mutableMapOf<Int, ReviewCall>()
        cases.filter { it.overpaidBig || it.overpaidSpare }
            .sortedByDescending { it.hit - it.fair }
            .forEach { c ->
                if (calls.count { it.value == ReviewCall.RELEASE } >= t.maxReleases || !spare(c.p)) return@forEach
                calls[c.p.id.v] = ReviewCall.RELEASE
                left[c.p.position] = left.getValue(c.p.position) - 1
            }
        cases.filter { it.p.id.v !in calls && it.shoppable }
            .sortedByDescending { it.fair - it.hit }
            .forEach { c ->
                if (calls.count { it.value == ReviewCall.SHOP } >= t.maxShopped || !spare(c.p)) return@forEach
                calls[c.p.id.v] = ReviewCall.SHOP
                left[c.p.position] = left.getValue(c.p.position) - 1
            }

        // ---- the words -----------------------------------------------------
        return cases.map { c ->
            val p = c.p
            val r = role.getValue(p.id.v)
            val call = calls[p.id.v] ?: ReviewCall.KEEP
            val pos = p.position.label
            val reasons = buildList {
                add(when (r) {
                    Role.STARTER -> line("review.starter", "pos" to pos)
                    Role.BACKUP -> line("review.backup", "pos" to pos)
                    Role.SURPLUS -> line("review.surplus", "pos" to pos)
                    Role.BLOCKED -> line("review.blocked")
                })
                when (call) {
                    ReviewCall.RELEASE -> {
                        add(line(if (c.overpaidBig) "review.overpaid" else "review.costsMore"))
                        add(line("review.saves", "money" to money(c.saving)))
                        // A cut at a loss says so: what stays on this year's cap is more than it frees.
                        if (c.deadNow > c.saving) add(line("review.deadMoney", "money" to money(c.deadNow)))
                    }
                    ReviewCall.SHOP -> add(line("review.worthMore"))
                    ReviewCall.KEEP -> when {
                        (c.overpaidBig || c.overpaidSpare || c.shoppable) && !spare(p) -> add(line("review.thin", "pos" to pos))
                        (c.spare || c.hit > c.fair * club.gm.patience) && c.hit > c.fair && !c.affordable ->
                            add(line("review.deadMoney", "money" to money(c.deadNow)))
                    }
                }
            }
            Review(p.id.v, p.name, p.position, r, call, reasons, c.hit, c.fair, c.saving, c.deadAll)
        }
    }

    private fun line(key: String, vararg slots: Pair<String, Any>): String = book.write(key, SplitMixRng(0L), *slots)

    private fun money(thousands: Int): String =
        if (thousands >= 1_000) "$%.1fM".format(thousands / 1_000.0) else "$%dk".format(thousands.coerceAtLeast(0))
}

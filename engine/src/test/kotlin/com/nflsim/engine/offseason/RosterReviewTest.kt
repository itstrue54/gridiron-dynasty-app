package com.nflsim.engine.offseason

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.Contract
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.PlayerId
import com.nflsim.engine.model.Position
import com.nflsim.engine.model.Ratings
import com.nflsim.engine.ratings.Scheme
import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.model.Team
import com.nflsim.engine.rng.Rng
import com.nflsim.engine.rng.SplitMixRng
import com.nflsim.engine.tuning.TuningTable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The season-end review: need, want and whether a club can afford to move on, for every man under contract. */
class RosterReviewTest {

    private val league by lazy { LeagueGenerator.generate(2026, 9L) }
    private val year = 2027
    private val ai = TuningTable.REALISTIC.ai
    private val t = TuningTable.REALISTIC.review

    // An even-handed front office: no youth or win-now lean, average patience,
    // and a general manager who reads his own men exactly, so these tests see
    // the rules themselves; the judgement tests below set it lower.
    private val club by lazy {
        val c = league.teams.first()
        c.copy(gm = c.gm.copy(winNowVsFuture = 0.5f, riskTolerance = 0.5f, judgement = 1f))
    }
    private val scheme: (Position) -> Scheme = { pos ->
        if (pos.isOffense) SchemeCatalog[club.offenseScheme] else SchemeCatalog[club.defenseScheme]
    }

    /** A deal with [hit] on this year's cap and [dead] of it accelerated on a release now. */
    private fun deal(hit: Int, dead: Int = 0, years: Int = 3): Contract =
        Contract(years, List(years) { hit - dead / years }, signingBonus = dead, signedYear = year)

    /** One man for a group: how good, how old, his deal. */
    private data class Man(val ovr: Int, val age: Int, val hit: Int, val dead: Int = 0)

    private var nextId = 900_000

    /** The club's roster with [pos] replaced by [men], all copies of one template so only these numbers differ. */
    private fun rosterWith(pos: Position, men: List<Man>): List<Player> {
        val base = league.roster(club.id).map { it.copy(contract = deal(it.capHit(year).coerceAtLeast(Contract.MIN_BASE_SALARY))) }
        val template = base.first { it.position == pos }
        val group = men.map { m ->
            template.copy(
                id = PlayerId(nextId++),
                lastName = "Man${m.ovr}x${m.age}",
                ratings = Ratings.uniform(m.ovr),
                birthYear = year - m.age,
                contract = deal(m.hit, m.dead),
            )
        }
        return base.filter { it.position != pos } + group
    }

    private fun review(
        roster: List<Player>,
        worth: Map<Int, Int> = emptyMap(),
        gm: Team = club,
        tt: TuningTable.Review = t,
        rng: Rng = SplitMixRng(7L),
    ) = RosterReview.review(gm, roster, year, scheme, { p -> worth[p.id.v] ?: p.capHit(year) }, ai, tt, rng)

    private fun judged(judgement: Float) = club.copy(gm = club.gm.copy(judgement = judgement))

    /** Six good receivers and six surplus ones each paid exactly what he is worth: a true read keeps them all. */
    private fun evenSurplus(): List<Player> = rosterWith(Position.WR,
        listOf(Man(85, 27, 5_000), Man(84, 27, 5_000), Man(83, 27, 5_000), Man(82, 27, 5_000), Man(81, 27, 5_000), Man(80, 27, 5_000)) +
            List(6) { Man(60, 27, 1_000) })

    private fun List<Review>.of(p: Player) = first { it.player == p.id.v }

    private fun group(roster: List<Player>, pos: Position) = roster.filter { it.position == pos }

    @Test
    fun `a surplus man paid over his worth is released`() {
        val roster = rosterWith(Position.WR, listOf(
            Man(80, 27, 5_000), Man(78, 27, 4_000), Man(76, 27, 3_000), Man(70, 27, 1_200),
            Man(68, 27, 1_000), Man(66, 27, 1_000), Man(60, 27, 2_000)))
        val last = group(roster, Position.WR).last()
        val r = review(roster, mapOf(last.id.v to 900)).of(last)
        assertEquals(Role.SURPLUS, r.role)
        assertEquals(ReviewCall.RELEASE, r.call, "${r.reasons}")
    }

    @Test
    fun `a starter is never released for being blocked, and a group at its required starters loses nobody`() {
        // A lone quarterback paid five times his worth: his group has nobody to spare.
        val qbRoster = rosterWith(Position.QB, listOf(Man(60, 33, 40_000)))
        val qb = group(qbRoster, Position.QB).single()
        assertEquals(ReviewCall.KEEP, review(qbRoster, mapOf(qb.id.v to 8_000)).of(qb).call)
        // A starting back with a younger man as good behind him, a little overpaid: shopped or kept, never cut for it.
        val rbRoster = rosterWith(Position.RB, listOf(Man(75, 28, 3_000), Man(74, 23, 1_000), Man(62, 25, 900), Man(60, 25, 900)))
        val starter = group(rbRoster, Position.RB).first()
        val r = review(rbRoster, mapOf(starter.id.v to 2_500)).of(starter)
        assertEquals(Role.BLOCKED, r.role)
        assertTrue(r.call != ReviewCall.RELEASE, "${r.call} ${r.reasons}")
    }

    @Test
    fun `a man whose release costs more in dead money than it saves is not released`() {
        val roster = rosterWith(Position.WR, listOf(
            Man(80, 27, 5_000), Man(78, 27, 4_000), Man(76, 27, 3_000), Man(70, 27, 1_200),
            Man(68, 27, 1_000), Man(66, 27, 1_000), Man(60, 27, 2_000, dead = 3_000)))
        val last = group(roster, Position.WR).last()
        val r = review(roster, mapOf(last.id.v to 900)).of(last)
        assertEquals(Role.SURPLUS, r.role)
        assertTrue(r.call != ReviewCall.RELEASE, "${r.call} ${r.reasons}")
    }

    @Test
    fun `an overpaid big deal whose release costs more in dead money than it saves is not released`() {
        // The old value cut's case, but most of the deal is bonus still to come: cutting him books more than it saves.
        val roster = rosterWith(Position.WR, listOf(
            Man(80, 27, 20_000, dead = 15_000), Man(78, 27, 4_000), Man(76, 27, 3_000), Man(70, 27, 1_200),
            Man(68, 27, 1_000), Man(66, 27, 1_000)))
        val star = group(roster, Position.WR).first()
        val r = review(roster, mapOf(star.id.v to 6_000)).of(star)
        assertTrue(r.saving > ai.capMeaningfulSaving, "the setup should save enough to tempt the old cut: ${r.saving}")
        assertTrue(r.call != ReviewCall.RELEASE, "${r.call} ${r.reasons} saving ${r.saving} dead ${r.deadMoney}")
    }

    @Test
    fun `an overpaid big deal with depth behind him is released, as the old value cut did`() {
        val roster = rosterWith(Position.WR, listOf(
            Man(80, 27, 20_000), Man(78, 27, 4_000), Man(76, 27, 3_000), Man(70, 27, 1_200),
            Man(68, 27, 1_000), Man(66, 27, 1_000)))
        val star = group(roster, Position.WR).first()
        val r = review(roster, mapOf(star.id.v to 6_000)).of(star)
        assertEquals(Role.STARTER, r.role)
        assertEquals(ReviewCall.RELEASE, r.call, "${r.reasons}")
    }

    @Test
    fun `a blocked man worth more than he costs is shopped, not released`() {
        val roster = rosterWith(Position.RB, listOf(Man(80, 27, 4_000), Man(74, 28, 1_000), Man(73, 24, 900), Man(60, 25, 900)))
        val backup = group(roster, Position.RB)[1]
        // Worth a clear margin more than his 1,000 deal, past the shopping bar.
        val r = review(roster, mapOf(backup.id.v to 1_000 + t.shopSurplus + 1_000)).of(backup)
        assertEquals(Role.BLOCKED, r.role)
        assertEquals(ReviewCall.SHOP, r.call, "${r.reasons}")
    }

    @Test
    fun `a blocked man whose trade would leave more dead money than it frees is not shopped`() {
        // The same backup, but his deal is nearly all bonus: a trade accelerates
        // 900 onto the seller's cap to free 100 - worse than the club will eat to cut a man.
        val roster = rosterWith(Position.RB, listOf(Man(80, 27, 4_000), Man(74, 28, 1_000, dead = 900), Man(73, 24, 900), Man(60, 25, 900)))
        val backup = group(roster, Position.RB)[1]
        val r = review(roster, mapOf(backup.id.v to 1_000 + t.shopSurplus + 1_000)).of(backup)
        assertEquals(Role.BLOCKED, r.role)
        assertEquals(ReviewCall.KEEP, r.call, "${r.reasons}")
    }

    @Test
    fun `a younger man as good behind a backup makes him blocked`() {
        val roster = rosterWith(Position.RB, listOf(Man(80, 27, 4_000), Man(74, 28, 1_000), Man(73, 24, 900), Man(60, 25, 900)))
        val (_, second, third, fourth) = group(roster, Position.RB)
        val reviews = review(roster)
        assertEquals(Role.BLOCKED, reviews.of(second).role)
        assertEquals(Role.BACKUP, reviews.of(third).role)
        assertEquals(Role.BACKUP, reviews.of(fourth).role)
    }

    @Test
    fun `no club releases more than maxReleases or shops more than maxShopped`() {
        // Six spare receivers overpaid and six worth more than they cost.
        val men = listOf(Man(85, 27, 5_000), Man(84, 27, 5_000), Man(83, 27, 5_000), Man(82, 27, 5_000), Man(81, 27, 5_000), Man(80, 27, 5_000)) +
            List(6) { Man(60, 27, 2_000) } + List(6) { Man(61, 27, 900) }
        val roster = rosterWith(Position.WR, men)
        val wrs = group(roster, Position.WR)
        val worth = wrs.drop(6).take(6).associate { it.id.v to 900 } + wrs.drop(12).associate { it.id.v to 900 + t.shopSurplus + 1_600 }
        val reviews = review(roster, worth)
        assertEquals(t.maxReleases, reviews.count { it.call == ReviewCall.RELEASE })
        assertEquals(t.maxShopped, reviews.count { it.call == ReviewCall.SHOP })
    }

    @Test
    fun `a man kept says only where he stands`() {
        // Nobody reads a keep's why: the advice and the releases carry only moves.
        val qbRoster = rosterWith(Position.QB, listOf(Man(60, 33, 40_000)))
        val qb = group(qbRoster, Position.QB).single()
        val r = review(qbRoster, mapOf(qb.id.v to 8_000)).of(qb)
        assertEquals(ReviewCall.KEEP, r.call)
        assertEquals(1, r.reasons.size, "${r.reasons}")
    }

    @Test
    fun `every reason is words, never a number from a rating`() {
        val roster = rosterWith(Position.WR, listOf(
            Man(80, 27, 20_000), Man(78, 27, 4_000), Man(76, 27, 3_000), Man(70, 27, 1_200),
            Man(68, 27, 1_000), Man(66, 27, 1_000), Man(60, 27, 2_000)))
        val wrs = group(roster, Position.WR)
        val reviews = review(roster, mapOf(wrs.first().id.v to 6_000, wrs.last().id.v to 900))
        val money = Regex("""\$[0-9.]+[Mk]""")
        val said = reviews.flatMap { it.reasons }
        assertTrue(said.isNotEmpty())
        said.forEach { line ->
            assertTrue(line.isNotBlank())
            assertTrue(money.replace(line, "").none { it.isDigit() }, line)
        }
    }

    @Test
    fun `the review is the same every time for the same roster`() {
        val roster = rosterWith(Position.RB, listOf(Man(80, 27, 4_000), Man(74, 28, 1_000), Man(73, 24, 900), Man(60, 25, 900)))
        assertEquals(review(roster), review(roster))
    }

    @Test
    fun `every man under contract gets one review`() {
        val roster = rosterWith(Position.RB, listOf(Man(80, 27, 4_000), Man(74, 28, 1_000)))
        val reviews = review(roster)
        assertEquals(roster.filter { it.contract?.isActive(year) == true }.map { it.id.v }.sorted(), reviews.map { it.player }.sorted())
    }

    @Test
    fun `a sharp general manager's review is the true-worth review`() {
        val roster = evenSurplus()
        val misreading = t.copy(misread = 0.3f)
        assertEquals(review(roster, tt = t.copy(misread = 0f)), review(roster, gm = judged(1f), tt = misreading))
    }

    @Test
    fun `a poor general manager makes calls a sharp one would not`() {
        val roster = evenSurplus()
        val tt = t.copy(misread = 0.3f)
        val sharp = review(roster, gm = judged(1f), tt = tt)
        val poor = review(roster, gm = judged(0f), tt = tt)
        assertTrue(sharp.none { it.call == ReviewCall.RELEASE && it.position == Position.WR }, "${sharp.filter { it.call != ReviewCall.KEEP }}")
        assertTrue(sharp.map { it.call } != poor.map { it.call }, "a poor read changed nothing")
        // His calls follow his read, not the truth: every man he releases he reads as worth less than he costs.
        poor.filter { it.call == ReviewCall.RELEASE }.forEach { assertTrue(it.worth < it.capHit, "$it") }
    }

    @Test
    fun `a general manager misreads a man the same way every time he looks`() {
        val roster = evenSurplus()
        val tt = t.copy(misread = 0.3f)
        assertEquals(review(roster, gm = judged(0f), tt = tt, rng = SplitMixRng(7L)), review(roster, gm = judged(0f), tt = tt, rng = SplitMixRng(7L)))
    }

    @Test
    fun `a general manager's read of a man doesn't depend on the order he looks or who else is there`() {
        // The contracts screen rebuilds the review after the user moves a man:
        // every other man must be read as before.
        val roster = evenSurplus()
        val tt = t.copy(misread = 0.3f)
        val poor = judged(0f)
        val first = review(roster, gm = poor, tt = tt).associateBy { it.player }
        val shuffled = review(roster.shuffled(java.util.Random(5L)), gm = poor, tt = tt).associateBy { it.player }
        assertEquals(first.mapValues { it.value.worth to it.value.call }, shuffled.mapValues { it.value.worth to it.value.call })
        // One man gone from another group: nobody left is read differently.
        val gone = roster.first { it.position == Position.TE }
        val fewer = review(roster.filter { it.id != gone.id }, gm = poor, tt = tt).associateBy { it.player }
        assertEquals(first.filterKeys { it != gone.id.v }.mapValues { it.value.worth }, fewer.mapValues { it.value.worth })
    }

    @Test
    fun `a club willing to eat more dead money than it saves cuts the man`() {
        // Saving 1,200 a year after 1,800 of bonus comes forward: a loss, within twice the saving.
        val roster = rosterWith(Position.WR, listOf(
            Man(80, 27, 5_000), Man(78, 27, 4_000), Man(76, 27, 3_000), Man(70, 27, 1_200),
            Man(68, 27, 1_000), Man(66, 27, 1_000), Man(60, 27, 3_000, dead = 1_800)))
        val last = group(roster, Position.WR).last()
        val dead = last.contract!!.deadCap(year).thisYear
        val saving = last.capHit(year) - dead
        assertTrue(saving in 1 until dead, "the setup should be a cut at a loss: saving $saving, dead $dead")
        assertTrue(dead <= 2 * saving, "within twice the saving: saving $saving, dead $dead")
        val worth = mapOf(last.id.v to 900)
        assertEquals(ReviewCall.RELEASE, review(roster, worth, tt = t.copy(deadShare = 2f)).of(last).call)
        assertTrue(review(roster, worth, tt = t.copy(deadShare = 1f)).of(last).call != ReviewCall.RELEASE)
    }

    @Test
    fun `a cut at a loss says what it leaves on the cap`() {
        // The same cut at a loss as above: the reasons name the dead money, not only the saving.
        val roster = rosterWith(Position.WR, listOf(
            Man(80, 27, 5_000), Man(78, 27, 4_000), Man(76, 27, 3_000), Man(70, 27, 1_200),
            Man(68, 27, 1_000), Man(66, 27, 1_000), Man(60, 27, 3_000, dead = 1_800)))
        val last = group(roster, Position.WR).last()
        val r = review(roster, mapOf(last.id.v to 900), tt = t.copy(deadShare = 2f)).of(last)
        assertEquals(ReviewCall.RELEASE, r.call)
        assertTrue(r.reasons.any { "dead money" in it }, "${r.reasons}")
    }

    @Test
    fun `a cut that saves more than it leaves behind does not mention dead money`() {
        val roster = rosterWith(Position.WR, listOf(
            Man(80, 27, 5_000), Man(78, 27, 4_000), Man(76, 27, 3_000), Man(70, 27, 1_200),
            Man(68, 27, 1_000), Man(66, 27, 1_000), Man(60, 27, 3_000)))
        val last = group(roster, Position.WR).last()
        val r = review(roster, mapOf(last.id.v to 900), tt = t.copy(deadShare = 2f)).of(last)
        assertEquals(ReviewCall.RELEASE, r.call)
        assertTrue(r.reasons.none { "dead money" in it }, "${r.reasons}")
    }

    @Test
    fun `no misread, at the slider's widest, reads a man as worth nothing or less`() {
        // The tuning editor runs misread to twice its default; past a share of 1 a raw
        // read could go to zero or below and make every man look overpaid.
        val roster = league.roster(club.id).map { it.copy(contract = it.contract ?: deal(Contract.MIN_BASE_SALARY)) }
        val worth = roster.associate { it.id.v to 5_000 }
        val reads = listOf(t.copy(misread = t.misread * 2), t.copy(misread = t.misread * 2, misreadFloor = 0f)).flatMap { widest ->
            (0 until 40).flatMap { seed -> review(roster, worth, gm = judged(0f), tt = widest, rng = SplitMixRng(seed.toLong())) }
        }
        assertTrue(reads.isNotEmpty())
        assertTrue(reads.all { it.worth > 0 }, "reads at or below zero: ${reads.filter { it.worth <= 0 }.take(3)}")
    }
}

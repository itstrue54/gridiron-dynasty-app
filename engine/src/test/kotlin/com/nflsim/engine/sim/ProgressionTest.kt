package com.nflsim.engine.sim

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.RatingId
import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.ratings.SchemeSide
import com.nflsim.engine.rng.SplitMixRng
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The quarterback works through his reads after the snap (SPEC 5). */
class ProgressionTest {

    private val league by lazy { LeagueGenerator.generate(2026, 9L) }
    private val offScheme by lazy { SchemeCatalog.all.first { it.side == SchemeSide.OFFENSE } }
    private val defScheme by lazy { SchemeCatalog.all.first { it.side == SchemeSide.DEFENSE } }

    private fun context(): PlayContext {
        val roster = league.roster(league.teams.first().id)
        return PlayContext(
            offense = OffenseUnit.from(DepthChart.auto(roster, offScheme), Personnel.P_11, offScheme),
            defense = DefenseUnit.from(DepthChart.auto(roster, defScheme), DefensiveFront.FOUR_THREE_OVER, defScheme),
            // Midfield, first and ten: no red zone, no hurry.
            state = PlayState(yardLine = 40),
        )
    }

    private fun Player.with(vararg r: Pair<RatingId, Int>) = copy(ratings = ratings.with(*r))

    private fun withQb(ctx: PlayContext, v: Int) = ctx.copy(offense = ctx.offense.copy(
        quarterback = ctx.offense.quarterback.with(RatingId.PLAY_RECOGNITION to v, RatingId.AWARENESS to v)))

    private val cover3 = DefensivePlayCall(DefensiveFront.FOUR_THREE_OVER, Coverage.COVER_3)
    private val dig = OffensivePlayCall.Pass(PassConcept.DIG, Personnel.P_11)
    private val slant = OffensivePlayCall.Pass(PassConcept.SLANT, Personnel.P_11)

    private fun snaps(ctx: PlayContext, call: OffensivePlayCall.Pass, n: Int = 3000, seed: Long = 5L,
                      preSnap: PreSnapResult? = null, def: DefensivePlayCall = cover3): List<PlayResult> {
        val rng = SplitMixRng(seed)
        return (1..n).map { PassResolution.resolve(ctx, call, def, rng, preSnap) }
    }

    private fun PlayResult.read(): Int? = log["readThrown"]?.toInt()

    @Test
    fun `a sharp quarterback gets past his first read more often`() {
        fun pastFirst(v: Int): Double {
            val thrown = snaps(withQb(context(), v), dig).mapNotNull { it.read() }.filter { it > 0 }
            return thrown.count { it >= 2 }.toDouble() / thrown.size
        }
        val sharp = pastFirst(90)
        val raw = pastFirst(50)
        assertTrue(sharp > raw, "past read 1: sharp $sharp, raw $raw")
    }

    @Test
    fun `a quick concept goes to read 1 or the checkdown`() {
        snaps(context(), slant).mapNotNull { it.read() }.forEach { assertTrue(it in 0..2, "slant thrown to read $it") }
    }

    @Test
    fun `the ball goes to a man in the read order`() {
        val ctx = context()
        val inOrder = ReadOrder.forCall(dig).map { ctx.offense.skillPlayers[it.slot].id }.toSet()
        val targets = snaps(ctx, dig).mapNotNull { it.target }
        assertTrue(targets.isNotEmpty())
        targets.forEach { assertTrue(it in inOrder, "thrown to $it, reads are $inOrder") }
    }

    @Test
    fun `a misread throws more interceptions`() {
        // Across a spread of matchups and calls, the same snaps read right and misread.
        val offs = SchemeCatalog.all.filter { it.side == SchemeSide.OFFENSE }
        val defs = SchemeCatalog.all.filter { it.side == SchemeSide.DEFENSE }
        fun picks(misread: Boolean): Int = (0 until 8).sumOf { i ->
            val os = offs[i % offs.size]; val ds = defs[i % defs.size]
            val ctx = PlayContext(
                offense = OffenseUnit.from(DepthChart.auto(league.roster(league.teams[i].id), os), Personnel.P_11, os),
                defense = DefenseUnit.from(DepthChart.auto(league.roster(league.teams[i + 8].id), ds), DefensiveFront.FOUR_THREE_OVER, ds),
                state = PlayState(yardLine = 40),
            )
            val real = Look.of(cover3)
            val p = PreSnapResult(dig, cover3, Disguise.ROTATION, real, real, misread = misread, audibled = false,
                leader = null, leaderMisread = false, answered = false, stages = emptyList())
            snaps(ctx, dig, n = 2000, seed = 11L + i, preSnap = p).count { it.outcome == PlayOutcome.INTERCEPTION }
        }
        val misread = picks(true)
        val read = picks(false)
        assertTrue(misread > read * 1.15, "interceptions: misread $misread, read right $read")
    }

    @Test
    fun `pressure cuts the progression short`() {
        val base = context()
        fun meanReads(blocking: Int, rushing: Int): Double {
            val ctx = base.copy(
                offense = base.offense.copy(line = base.offense.line.map { it.with(RatingId.PASS_BLOCK to blocking) }),
                defense = base.defense.copy(
                    edges = base.defense.edges.map { it.with(RatingId.POWER_MOVES to rushing, RatingId.FINESSE_MOVES to rushing) },
                    interior = base.defense.interior.map { it.with(RatingId.POWER_MOVES to rushing, RatingId.FINESSE_MOVES to rushing) },
                ),
            )
            val seen = snaps(ctx, dig).mapNotNull { it.log["readsSeen"] }
            return seen.average()
        }
        val clean = meanReads(blocking = 95, rushing = 40)
        val collapsing = meanReads(blocking = 40, rushing = 95)
        assertTrue(collapsing < clean, "reads seen: clean pocket $clean, collapsing $collapsing")
    }

    @Test
    fun `a routine first-read completion tells no read line`() {
        val routine = snaps(context(), dig).filter {
            it.outcome == PlayOutcome.COMPLETION && it.read() == 1 && it.log["lockedOn"] == null && it.log["jumped"] == null
        }
        assertTrue(routine.isNotEmpty())
        routine.forEach { assertTrue(it.log.stages.isEmpty(), "routine catch told: ${it.log.stages}") }
    }

    @Test
    fun `a quarterback with one look never locks on`() {
        // A slow reader, and a pocket that only ever gives him one look: there is nothing
        // to come off, so he can't have stared anything down.
        val base = withQb(context(), 50)
        val r = base.tuning.passing.copy(cleanReads = 1f, pressuredReads = 1f, readsPerProcessing = 0f, lockOnBase = 1f)
        val ctx = base.copy(tuning = base.tuning.copy(passing = r))
        val locked = snaps(ctx, dig, n = 1000).count { it.log["lockedOn"] != null }
        assertEquals(0, locked, "locked on with one look")
    }

    @Test
    fun `where locking on stops and how fast his read error grows are the league's tuning`() {
        // A quarterback at 85 is past the default point where locking on stops (80);
        // move that point up and he can lock on again.
        val base = withQb(context(), 85)
        fun locks(p: com.nflsim.engine.tuning.TuningTable.Passing) =
            snaps(base.copy(tuning = base.tuning.copy(passing = p)), dig, n = 2000).count { it.log["lockedOn"] != null }
        val t = base.tuning.passing.copy(lockOnBase = 1f)
        assertEquals(0, locks(t))
        assertTrue(locks(t.copy(lockOnNone = 100f)) > 0)
        // The error's range is a field too: the defaults keep the old 30.
        assertEquals(30f, t.lockOnRange)
        assertEquals(30f, t.readNoiseRange)
    }

    @Test
    fun `a jumped route that is caught anyway is told as a step late`() {
        val base = context()
        val c = base.tuning.coverage.copy(jumpBase = 1f, jumpMax = 1f)
        val ctx = base.copy(tuning = base.tuning.copy(coverage = c), narration = SplitMixRng(4L))
        // A line from read.jumped, with its names (one word each here) filled by anyone.
        val beaten = PlayLines.templates.getValue("read.jumped").map { way ->
            Regex(Regex.escape(way).replace(Regex("\\{[a-z]+\\}"), "\\\\E\\\\S+\\\\Q"))
        }
        val caught = snaps(ctx, dig, n = 1500).filter { it.log["jumped"] != null && it.outcome == PlayOutcome.COMPLETION }
        assertTrue(caught.isNotEmpty(), "no jumped route was caught")
        caught.forEach { r ->
            assertTrue(r.log.stages.none { line -> beaten.any { it.matches(line) } }, "caught, but told as beaten: ${r.log.stages}")
            assertTrue(r.log.stages.isNotEmpty(), "a jumped route says so")
        }
    }

    @Test
    fun `the same seed throws to the same man`() {
        val a = snaps(context(), dig, n = 400, seed = 9L).map { it.target to it.yards }
        val b = snaps(context(), dig, n = 400, seed = 9L).map { it.target to it.yards }
        assertEquals(a, b)
    }
}

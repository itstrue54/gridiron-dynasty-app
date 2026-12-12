package com.nflsim.engine.sim

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.Position
import com.nflsim.engine.model.RatingId
import com.nflsim.engine.playbook.Audibles
import com.nflsim.engine.playbook.Playbooks
import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.ratings.SchemeSide
import com.nflsim.engine.rng.SplitMixRng
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The pre-snap stage: the look, the quarterback's read, his audible, the defensive leader's answer. */
class PreSnapTest {

    private val league by lazy { LeagueGenerator.generate(2026, 9L) }
    private val offScheme by lazy { SchemeCatalog.all.first { it.side == SchemeSide.OFFENSE } }
    private val defScheme by lazy { SchemeCatalog.all.first { it.side == SchemeSide.DEFENSE } }

    private fun context(front: DefensiveFront = DefensiveFront.FOUR_THREE_OVER): PlayContext {
        val roster = league.roster(league.teams.first().id)
        return PlayContext(
            offense = OffenseUnit.from(DepthChart.auto(roster, offScheme), Personnel.P_11, offScheme),
            defense = DefenseUnit.from(DepthChart.auto(roster, defScheme), front, defScheme),
            state = PlayState(),
        )
    }

    private fun Player.sharp(v: Int) = copy(ratings = ratings.with(RatingId.PLAY_RECOGNITION to v, RatingId.AWARENESS to v))

    private fun withQb(ctx: PlayContext, v: Int) = ctx.copy(offense = ctx.offense.copy(quarterback = ctx.offense.quarterback.sharp(v)))

    private fun withDefence(ctx: PlayContext, v: Int) = ctx.copy(defense = ctx.defense.copy(
        linebackers = ctx.defense.linebackers.map { it.sharp(v) },
        safeties = ctx.defense.safeties.map { it.sharp(v) },
        corners = ctx.defense.corners.map { it.sharp(v) },
    ))

    private val pass = OffensivePlayCall.Pass(PassConcept.DIG, Personnel.P_11)
    private val run = OffensivePlayCall.Run(RunConcept.INSIDE_ZONE, Personnel.P_11)
    private val quick = OffensivePlayCall.Pass(PassConcept.SLANT, Personnel.P_11)
    private val cover3 = DefensivePlayCall(DefensiveFront.FOUR_THREE_OVER, Coverage.COVER_3)
    private val blitz = DefensivePlayCall(DefensiveFront.FOUR_THREE_OVER, Coverage.COVER_1, extraRushers = 2)
    private val lightBox = DefensivePlayCall(DefensiveFront.FOUR_THREE_OVER, Coverage.COVER_4, boxAdd = -1)

    @Test
    fun `the result is one of the call or its audibles, on both sides`() {
        val ctx = context()
        val rng = SplitMixRng(1L)
        repeat(2000) {
            val r = PreSnap.resolve(ctx, pass, listOf(run, quick), cover3, listOf(blitz, lightBox), rng)
            assertTrue(r.offense in listOf(pass, run, quick), "${r.offense}")
            assertTrue(r.defense in listOf(cover3, blitz, lightBox), "${r.defense}")
            assertEquals(r.offense != pass, r.audibled)
            assertEquals(r.defense != cover3, r.answered)
        }
    }

    private fun misreadRate(ctx: PlayContext, disguisedOnly: Boolean, trials: Int = 4000): Double {
        val rng = SplitMixRng(2L)
        val results = (1..trials).map { PreSnap.resolve(ctx, pass, listOf(run, quick), cover3, listOf(blitz), rng) }
            .filter { if (disguisedOnly) it.disguise != Disguise.NONE else it.disguise == Disguise.NONE }
        return results.count { it.misread }.toDouble() / results.size.coerceAtLeast(1)
    }

    @Test
    fun `a sharp quarterback reads disguises right more often than a raw one`() {
        val sharp = misreadRate(withQb(context(), 90), disguisedOnly = true)
        val raw = misreadRate(withQb(context(), 50), disguisedOnly = true)
        assertTrue(raw - sharp > 0.10, "misread: sharp $sharp, raw $raw")
    }

    @Test
    fun `an undisguised look is almost always read right`() {
        val rate = misreadRate(withQb(context(), 50), disguisedOnly = false)
        assertTrue(rate < 0.05, "undisguised misread rate $rate")
    }

    @Test
    fun `a sharp quarterback audibles into the better play more often`() {
        // Against a light box a pass with a run audible: the run fits better.
        val t = context().tuning.preSnap
        val real = Look(lightBox.coverage, lightBox.box, lightBox.isBlitz)
        val best = listOf(pass, run, quick).maxBy { PreSnap.fit(it, real, t) }
        fun bestShare(v: Int): Double {
            val ctx = withDefence(withQb(context(), v), 40)
            val rng = SplitMixRng(3L)
            return (1..3000).count {
                PreSnap.resolve(ctx, pass, listOf(run, quick), lightBox, emptyList(), rng).offense == best
            } / 3000.0
        }
        val sharp = bestShare(90)
        val raw = bestShare(50)
        assertTrue(sharp > raw, "lands on the better play: sharp $sharp, raw $raw")
    }

    @Test
    fun `the defensive leader is a linebacker or safety`() {
        listOf(DefensiveFront.NICKEL_FOUR_TWO, DefensiveFront.GOAL_LINE, DefensiveFront.DIME_FOUR_ONE).forEach { f ->
            val unit = context(f).defense
            val leader = assertNotNull(PreSnap.leaderOf(unit, defScheme))
            assertTrue(leader.position in setOf(Position.LB, Position.S), "$f leader is a ${leader.position}")
        }
    }

    @Test
    fun `a good leader answers an audible more often than a poor one`() {
        // The quarterback audibles to a run against a light box; a leader who reads it brings the box back.
        val stacked = DefensivePlayCall(DefensiveFront.FOUR_THREE_OVER, Coverage.COVER_1, boxAdd = 1)
        fun answers(v: Int): Double {
            val ctx = withDefence(withQb(context(), 90), v)
            val rng = SplitMixRng(4L)
            val audibled = (1..4000).map { PreSnap.resolve(ctx, pass, listOf(run, quick), lightBox, listOf(stacked), rng) }
                .filter { it.audibled && it.offense == run }
            return audibled.count { it.defense == stacked }.toDouble() / audibled.size.coerceAtLeast(1)
        }
        val good = answers(90)
        val poor = answers(45)
        assertTrue(good > poor, "answered: good $good, poor $poor")
    }

    @Test
    fun `no audibles, no switch`() {
        val ctx = context()
        val rng = SplitMixRng(5L)
        repeat(500) {
            val r = PreSnap.resolve(ctx, pass, emptyList(), cover3, emptyList(), rng)
            assertEquals(pass, r.offense)
            assertEquals(cover3, r.defense)
            assertFalse(r.audibled)
            assertFalse(r.answered)
        }
    }

    @Test
    fun `the same seed gives the same pre-snap`() {
        val ctx = context()
        val a = (1..200).map { PreSnap.resolve(ctx, pass, listOf(run, quick), cover3, listOf(blitz), SplitMixRng(it.toLong())) }
        val b = (1..200).map { PreSnap.resolve(ctx, pass, listOf(run, quick), cover3, listOf(blitz), SplitMixRng(it.toLong())) }
        assertEquals(a, b)
    }

    @Test
    fun `stage lines name who did it`() {
        val ctx = withDefence(withQb(context(), 90), 90).copy(narration = SplitMixRng(6L))
        val qb = ctx.offense.quarterback.lastName
        val leader = PreSnap.leaderOf(ctx.defense, defScheme)!!.lastName
        val stacked = DefensivePlayCall(DefensiveFront.FOUR_THREE_OVER, Coverage.COVER_1, boxAdd = 1)
        val rng = SplitMixRng(7L)
        val results = (1..3000).map { PreSnap.resolve(ctx, pass, listOf(run, quick), lightBox, listOf(stacked), rng) }
        val audible = results.first { it.audibled }
        assertTrue(audible.stages.any { qb in it }, "${audible.stages}")
        val answer = results.first { it.answered }
        assertTrue(answer.stages.any { leader in it }, "${answer.stages}")
    }

    @Test
    fun `book audibles resolve too`() {
        // Every call of every book goes through with its own audibles and stays on its sheet.
        val ctx = context()
        val rng = SplitMixRng(8L)
        val book = Playbooks.forScheme(offScheme.id)
        val dbook = Playbooks.forScheme(defScheme.id)
        val d = dbook.plays.first().let { (f, p) -> Playbooks.defense(f, p) }
        book.plays.take(40).forEach { (f, p) ->
            val call = Playbooks.offense(f, p)
            val auds = Audibles.offense(book, call, ctx.state)
            val r = PreSnap.resolve(ctx, call, auds, d, Audibles.defense(dbook, d, ctx.state), rng)
            assertTrue(r.offense == call || r.offense in auds)
        }
    }
}

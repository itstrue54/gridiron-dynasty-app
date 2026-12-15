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
    private val lightBox = DefensivePlayCall(DefensiveFront.FOUR_THREE_OVER, Coverage.COVER_4, boxAdd = -2)   // light for 11 personnel, which blocks six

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
        // Against a light box on second and three, a pass with a run audible:
        // the run fits clearly better (by more than the audible bar).
        val t = context().tuning.preSnap
        val real = Look(lightBox.coverage, lightBox.box, lightBox.isBlitz)
        val best = listOf(pass, run, quick).maxBy { PreSnap.fit(it, real, t, down = 2, distance = 3) }
        fun bestShare(v: Int): Double {
            val ctx = withDefence(withQb(context(), v), 40).copy(state = PlayState(down = 2, distance = 3))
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
    fun `a leader who answers a call the quarterback never changed doesn't say the defense adjusts too`() {
        // The leader can answer the formation itself; "too" only follows an audible.
        val ctx = withDefence(context(), 95).copy(narration = SplitMixRng(11L))
        val stacked = DefensivePlayCall(DefensiveFront.FOUR_THREE_OVER, Coverage.COVER_1, boxAdd = 1)
        val rng = SplitMixRng(12L)
        val answers = (1..6000).map { PreSnap.resolve(ctx, run, emptyList(), lightBox, listOf(stacked, blitz), rng) }
            .filter { it.answered }
        assertTrue(answers.size >= 20, "only ${answers.size} answers to check")
        answers.forEach { r -> assertFalse(r.stages.any { " too" in it }, "${r.stages}") }
    }

    @Test
    fun `a misread of an honest look is told, never silent`() {
        // The rare misread of an undisguised look still costs him; the play says so.
        val ctx = context().copy(narration = SplitMixRng(8L))
        val qb = ctx.offense.quarterback.lastName
        val rng = SplitMixRng(9L)
        val honest = (1..4000).map { PreSnap.resolve(ctx, pass, listOf(run, quick), cover3, listOf(blitz), rng) }
            .filter { it.disguise == Disguise.NONE && it.misread }
        assertTrue(honest.isNotEmpty(), "no honest misreads to check")
        honest.forEach { r -> assertTrue(r.stages.any { qb in it && r.qbRead.words in it }, "${r.stages}") }
    }

    @Test
    fun `how strong a disguise is and how noisy a read is are the league's tuning`() {
        // A disguise is full strength at a secondary of 100 by default; ask for 200 and
        // the same secondary hides it less well, so it is read right more often.
        val ctx = withDefence(context(), 80)
        val t = ctx.tuning.preSnap
        assertEquals(50f, t.disguiseFloor)
        assertEquals(50f, t.disguiseRange)
        assertEquals(30f, t.judgmentNoiseRange)
        val weaker = ctx.copy(tuning = ctx.tuning.copy(preSnap = t.copy(disguiseRange = 150f)))
        assertTrue(misreadRate(weaker, disguisedOnly = true) < misreadRate(ctx, disguisedOnly = true))
    }

    @Test
    fun `a caller's audibles are kept only when they belong to the call, never the call itself`() {
        val coordinator = listOf(run, quick)
        val screen = OffensivePlayCall.Pass(PassConcept.SCREEN, Personnel.P_11)
        // The call itself and repeats are dropped, and two at most go to the line.
        assertEquals(listOf(run), PreSnap.offered(pass, listOf(pass, run, run), coordinator))
        assertEquals(listOf(run, quick), PreSnap.offered(pass, listOf(run, quick, screen), coordinator))
        // None is his to send.
        assertEquals(emptyList<OffensivePlayCall>(), PreSnap.offered(pass, emptyList(), coordinator))
        // Another personnel isn't this call's: the coordinator's stand.
        val heavy = OffensivePlayCall.Run(RunConcept.INSIDE_ZONE, Personnel.P_22)
        assertEquals(coordinator, PreSnap.offered(pass, listOf(heavy), coordinator))
        // On defence, the same rule in the call's front.
        val other = DefensivePlayCall(DefensiveFront.THREE_FOUR_TWO_GAP, Coverage.COVER_2_ZONE)
        assertEquals(listOf(blitz), PreSnap.offered(cover3, listOf(cover3, blitz), listOf(lightBox)))
        assertEquals(listOf(lightBox), PreSnap.offered(cover3, listOf(other), listOf(lightBox)))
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

    @Test
    fun `a run fits worse the more yards each down has to make`() {
        val t = context().tuning.preSnap
        val nickel = Look(Coverage.COVER_2_ZONE, 6, false)
        val run = OffensivePlayCall.Run(RunConcept.INSIDE_ZONE)
        val firstTen = PreSnap.fit(run, nickel, t, down = 1, distance = 10)
        val thirdNine = PreSnap.fit(run, nickel, t, down = 3, distance = 9)
        val thirdOne = PreSnap.fit(run, nickel, t, down = 3, distance = 1)
        assertTrue(thirdNine < firstTen && thirdNine < thirdOne, "1st&10 $firstTen, 3rd&9 $thirdNine, 3rd&1 $thirdOne")
        // A light box on third and long does not make a run the better play than a pass.
        val pass = OffensivePlayCall.Pass(PassConcept.CURL)
        assertTrue(PreSnap.fit(pass, nickel, t, down = 3, distance = 9) > thirdNine)
    }

    @Test
    fun `a box is light or heavy of what the personnel can block`() {
        assertEquals(6, PreSnap.blockers(Personnel.P_11))
        assertEquals(7, PreSnap.blockers(Personnel.P_12))
        assertEquals(7, PreSnap.blockers(Personnel.P_21))
        val t = context().tuning.preSnap
        val run11 = OffensivePlayCall.Run(RunConcept.INSIDE_ZONE, Personnel.P_11)
        val run12 = OffensivePlayCall.Run(RunConcept.INSIDE_ZONE, Personnel.P_12)
        val seven = Look(Coverage.COVER_3, 7, false)
        assertEquals(t.fitBoxPerMan, PreSnap.fit(run12, seven, t) - PreSnap.fit(run11, seven, t), 1e-5f,
            "12 personnel blocks the man 11 leaves free in a seven-man box")
    }

    @Test
    fun `the fit weighs a look against what is usual, so no kind of play is favoured on every snap`() {
        val t = context().tuning.preSnap
        val slant = OffensivePlayCall.Pass(PassConcept.SLANT, Personnel.P_11)
        val curl = OffensivePlayCall.Pass(PassConcept.CURL, Personnel.P_11)
        val blitzLook = Look(Coverage.COVER_1, 6, true)
        val calm = Look(Coverage.COVER_1, 6, false)
        // Against a blitz the quick throw gains on the rest of the book; without one it loses.
        assertTrue(PreSnap.fit(slant, blitzLook, t) - PreSnap.fit(curl, blitzLook, t) >
            PreSnap.fit(slant, calm, t) - PreSnap.fit(curl, calm, t))
        // A route that stops beats zone, a slant beats man.
        val zone = Look(Coverage.COVER_3, 6, false)
        assertTrue(PreSnap.fit(curl, zone, t) > PreSnap.fit(slant, zone, t))
        assertTrue(PreSnap.fit(slant, calm, t) > PreSnap.fit(curl, calm, t))
        // A blitz is news against how often one comes: an average snap's blitz term is nothing.
        val run = OffensivePlayCall.Run(RunConcept.INSIDE_ZONE, Personnel.P_11)
        val expected = t.blitzRate * PreSnap.fit(run, blitzLook, t) + (1 - t.blitzRate) * PreSnap.fit(run, calm, t)
        val noBlitzTerm = PreSnap.fit(run, calm, t.copy(fitRunVsBlitz = 0f))
        assertEquals(noBlitzTerm, expected, 1e-4f)
    }

    @Test
    fun `a staff that has read a run tendency hides its loaded box and its leader waits for the check`() {
        // A loaded box against 11 personnel; a staff that has noticed the offence runs (SPEC 5.4) against one that hasn't.
        val loaded = DefensivePlayCall(DefensiveFront.FOUR_THREE_OVER, Coverage.COVER_3, boxAdd = 1)
        val boxWindow = context().tuning.adaptation.boxWindow
        val blind = withQb(context(), 70)
        val knowing = blind.copy(adaptBox = boxWindow)
        fun misread(ctx: PlayContext): Double {
            val rng = SplitMixRng(21L)
            return (1..4000).count { PreSnap.resolve(ctx, run, listOf(pass, quick), loaded, emptyList(), rng).let { it.misread && it.qbRead.box < 8 } } / 4000.0
        }
        val m0 = misread(blind); val m1 = misread(knowing)
        assertTrue(m1 > m0 + 0.10, "the stacked box read as lighter: knowing $m1, blind $m0")

        // He checks out of the run against a box he reads right; how often does the leader answer it?
        val alternates = listOf(DefensivePlayCall(DefensiveFront.FOUR_THREE_OVER, Coverage.COVER_2_ZONE), blitz)
        fun answerRate(ctx: PlayContext): Double {
            val rng = SplitMixRng(22L)
            val checked = (1..6000).map { PreSnap.resolve(ctx, run, listOf(pass, quick), loaded, alternates, rng) }
                .filter { it.audibled && it.offense !is OffensivePlayCall.Run }
            assertTrue(checked.size > 100, "only ${checked.size} checks")
            return checked.count { it.answered } / checked.size.toDouble()
        }
        val a0 = answerRate(blind); val a1 = answerRate(knowing)
        assertTrue(a1 > a0 + 0.05, "the leader answers the check: knowing $a1, blind $a0")
    }
}

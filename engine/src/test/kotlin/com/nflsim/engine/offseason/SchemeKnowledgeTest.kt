package com.nflsim.engine.offseason

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.Coach
import com.nflsim.engine.model.CoachId
import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.ratings.SchemeSide
import com.nflsim.engine.rng.SplitMixRng
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SchemeKnowledgeTest {

    private val league = LeagueGenerator.generate(2026, 12L)
    private val t = league.tuning.staff
    private val club = league.teams.first()
    private val head = league.coaches.getValue(club.staff.headCoach)

    /** The same man, but a defensive head coach. */
    private val defensive: Coach = head.copy(scheme = SchemeCatalog.defensive.first().id)

    @Test fun `a coach knows his own side as well as his game plan, and the other less`() {
        assertEquals(SchemeSide.DEFENSE, SchemeKnowledge.homeSide(defensive))
        assertEquals(defensive.ratings.gameplan, SchemeKnowledge.of(defensive, offense = false, t = t))
        assertEquals((defensive.ratings.gameplan - t.knowledgeGap).toInt().coerceAtLeast(0), SchemeKnowledge.of(defensive, true, t))
    }

    @Test fun `he learns the other side every year, and stops short of his own`() {
        var c = defensive
        val start = SchemeKnowledge.of(c, true, t)
        var years = 0
        while (years++ < 30) c = SchemeKnowledge.learn(c, t, SplitMixRng(years.toLong()))
        val cap = SchemeKnowledge.of(c, false, t) - t.knowledgeCapGap
        assertTrue(SchemeKnowledge.of(c, true, t) > start, "he learned")
        assertEquals(cap.toInt(), SchemeKnowledge.of(c, true, t), "and stopped at his cap")
        assertEquals(c.ratings.gameplan, SchemeKnowledge.of(c, false, t), "his own side is untouched")
    }

    @Test fun `an offensive coach learns the defence, not the offence`() {
        val o = head.copy(scheme = SchemeCatalog.offensive.first().id)
        val after = SchemeKnowledge.learn(o, t, SplitMixRng(1))
        assertNull(after.offenseKnowledge)
        assertTrue(after.defenseKnowledge != null)
    }

    @Test fun `a defensive head coach's offence leans on his coordinator`() {
        val weak = league.copy(coaches = league.coaches + (defensive.id to defensive))
        val strongOc = league.coaches.getValue(club.staff.offCoordinator).let { oc ->
            oc.copy(ratings = oc.ratings.copy(gameplan = 90))
        }
        val weakOc = strongOc.copy(ratings = strongOc.ratings.copy(gameplan = 40))
        val withStrong = weak.copy(coaches = weak.coaches + (strongOc.id to strongOc))
        val withWeak = weak.copy(coaches = weak.coaches + (weakOc.id to weakOc))
        val strongPlan = SchemeKnowledge.plan(withStrong, club, offense = true)!!
        val weakPlan = SchemeKnowledge.plan(withWeak, club, offense = true)!!
        assertTrue(strongPlan - weakPlan >= 40, "the coordinator's gap shows: $strongPlan vs $weakPlan")
        // And the same coordinator under an offensive head coach plans higher than under the defensive one.
        val offensiveHead = head.copy(scheme = SchemeCatalog.offensive.first().id)
        val easy = withStrong.copy(coaches = withStrong.coaches + (offensiveHead.id to offensiveHead))
        assertTrue(SchemeKnowledge.plan(easy, club, offense = true)!! > strongPlan)
    }

    @Test fun `a league of the same head coaches plans as the coordinators do, give or take rounding`() {
        league.teams.forEach { team ->
            val oc = league.coaches.getValue(team.staff.offCoordinator).ratings.gameplan
            val plan = SchemeKnowledge.plan(league, team, true)!!
            assertTrue(kotlin.math.abs(plan - oc) <= 25, "plan $plan for coordinator $oc")
        }
        // The league's mean head coach adds nothing on average.
        val shift = league.teams.map { SchemeKnowledge.plan(league, it, true)!! - league.coaches.getValue(it.staff.offCoordinator).ratings.gameplan }
        assertTrue(kotlin.math.abs(shift.average()) < 1.0, "average shift ${shift.average()}")
    }
}

package com.nflsim.engine.offseason

import com.nflsim.engine.model.Coach
import com.nflsim.engine.model.CoachRole
import com.nflsim.engine.model.League
import com.nflsim.engine.model.Team
import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.ratings.SchemeSide
import com.nflsim.engine.rng.Rng
import com.nflsim.engine.tuning.TuningTable
import kotlin.math.roundToInt

/**
 * What a coach knows of each side of the ball (SPEC 4.7). A coach comes up
 * on one side: his scheme is an offence or a defence, and he knows that side
 * as well as his game plan rating says. The other side he knows less - the
 * defensive head coach has never drawn up a passing game - until he has
 * spent years around it.
 *
 * Only a head coach's knowledge reaches the field, and through his
 * coordinators: a side's game plan is its coordinator's rating moved by how
 * much the head coach knows of that side over what the league's head
 * coaches do. A defensive head coach with a poor offensive coordinator
 * plays a weak offence; a strong coordinator covers for him. Measured
 * against the league's head coaches, as every other coaching rating is
 * against its mean, so a league's scoring stays where it was calibrated.
 */
object SchemeKnowledge {

    /** The side his own scheme is on. */
    fun homeSide(c: Coach): SchemeSide = SchemeCatalog.find(c.scheme)?.side ?: SchemeSide.OFFENSE

    /** How well he knows [offense] or the other side of the ball, 0..100. */
    fun of(c: Coach, offense: Boolean, t: TuningTable.Staff): Int {
        (if (offense) c.offenseKnowledge else c.defenseKnowledge)?.let { return it }
        val own = (homeSide(c) == SchemeSide.OFFENSE) == offense
        val base = c.ratings.gameplan
        return if (own) base else (base - t.knowledgeGap).roundToInt().coerceAtLeast(0)
    }

    /** A year of learning the side he did not come up with, up to just short of his own. */
    fun learn(c: Coach, t: TuningTable.Staff, rng: Rng): Coach {
        val weakIsOffense = homeSide(c) == SchemeSide.DEFENSE
        val now = of(c, weakIsOffense, t)
        val cap = (of(c, !weakIsOffense, t) - t.knowledgeCapGap).roundToInt()
        if (now >= cap) return c
        val next = (now + t.knowledgeGrowth + rng.gaussian(0f, 1f)).roundToInt().coerceIn(now, cap).coerceIn(0, 100)
        return if (weakIsOffense) c.copy(offenseKnowledge = next) else c.copy(defenseKnowledge = next)
    }

    /** What the league's head coaches know of a side, on average. */
    fun leagueMean(league: League, offense: Boolean): Float {
        val heads = league.teams.mapNotNull { league.coaches[it.staff.headCoach] }
        if (heads.isEmpty()) return league.tuning.staff.coachMean
        return heads.sumOf { of(it, offense, league.tuning.staff) }.toFloat() / heads.size
    }

    /**
     * [team]'s game plan rating on a side, as the sim reads it: the
     * coordinator's, moved by his head coach's knowledge of that side. Null
     * for an empty coordinator's chair and no head coach to cover it, which
     * plays as a league-average staff.
     */
    fun plan(league: League, team: Team, offense: Boolean): Int? {
        val t = league.tuning.staff
        val coordinator = league.coaches[if (offense) team.staff.offCoordinator else team.staff.defCoordinator]
        val head = league.coaches[team.staff.headCoach]?.takeIf { it.role == CoachRole.HEAD_COACH }
        val covered = head?.let { t.knowledgeShare * (of(it, offense, t) - leagueMean(league, offense)) } ?: 0f
        val base = coordinator?.ratings?.gameplan ?: return if (covered == 0f) null else (t.coachMean + covered).roundToInt()
        return (base + covered).roundToInt()
    }

    /** In words, for the Staff screen. */
    fun describe(knows: Int, mean: Float): String = when {
        knows >= mean + 10 -> "knows it well"
        knows >= mean - 10 -> "knows it about as well as most"
        knows >= mean - 25 -> "still learning it"
        else -> "does not know it"
    }
}

package com.nflsim.engine.model

import kotlinx.serialization.Serializable

/** docs/SPEC.md section 4.7. */
@Serializable
enum class CoachRole { HEAD_COACH, OFFENSIVE_COORDINATOR, DEFENSIVE_COORDINATOR, SPECIAL_TEAMS_COORDINATOR, POSITION_COACH }

/** All 0..100. docs/SPEC.md section 4.7. */
@Serializable
data class CoachRatings(
    val development: Int,
    val gameplan: Int,
    val adjustments: Int,
    val discipline: Int,
    val motivation: Int,
    val evaluation: Int,
) {
    init {
        val all = listOf(development, gameplan, adjustments, discipline, motivation, evaluation)
        require(all.all { it in 0..100 }) { "coach ratings must be 0..100, got $all" }
    }
}

/**
 * docs/SPEC.md section 4.7.
 *
 * [scheme] is a String key into `schemes.json`, not a `SchemeId` type - the
 * spec's `SchemeId` is stale, Team already keys schemes by String.
 *
 * [tendencies] are the game plan's levers for his role (SPEC 5.4): an
 * offensive coordinator's pass game, a defensive coordinator's pressure and
 * coverage, a head coach's fourth down - drawn near his scheme's values
 * (gen.Tendencies), so two coaches running one scheme still differ.
 */
@Serializable
data class Coach(
    val id: CoachId,
    val name: String,
    val age: Int,
    val role: CoachRole,
    val scheme: String,
    val ratings: CoachRatings,
    /** Mentor, for coaching-tree flavor. */
    val tree: CoachId? = null,
    val hotSeat: Int = 0,
    val contractYearsLeft: Int = 1,
    val tendencies: GamePlan = GamePlan(),
    /**
     * What he knows of each side's schemes (SPEC 4.7), 0..100. Null is what
     * he came up with: his game plan rating on the side of his own scheme,
     * and less on the other (offseason.SchemeKnowledge). Once he has been
     * learning the other side, the figure is kept here.
     */
    val offenseKnowledge: Int? = null,
    val defenseKnowledge: Int? = null,
)

/** docs/SPEC.md section 4.7. */
@Serializable
data class Staff(
    val headCoach: CoachId,
    val offCoordinator: CoachId,
    val defCoordinator: CoachId,
    val stCoordinator: CoachId,
    val positionCoaches: Map<PositionGroup, CoachId>,
    val scoutingDept: Int = 50,
    val trainingStaff: Int = 50,
    val medicalStaff: Int = 50,
) {
    companion object {
        /**
         * A club with nobody hired. Saves written before staffs existed carry
         * no staff field at all, so they decode into this and the save
         * migration hires them a real one (docs/SPEC.md 9.1).
         *
         * Generated coach ids start at 1, so 0 resolves to nobody and every
         * rating lookup falls back to league average rather than throwing.
         */
        val UNASSIGNED = Staff(
            headCoach = CoachId(0),
            offCoordinator = CoachId(0),
            defCoordinator = CoachId(0),
            stCoordinator = CoachId(0),
            positionCoaches = emptyMap(),
        )
    }
}

package com.nflsim.engine.model

import kotlinx.serialization.Serializable

/** A contract dispute, from the club's side of the table. */
@Serializable
enum class DemandState { NONE, PENDING, REFUSED, SETTLED }

@Serializable
/**
 * Where a man stands. IR, PUP and NFI are the reserve lists (season.InjuredReserve): on his club and
 * paid, but not one of its 53. PUP is a football injury carried from camp, NFI one from away from it.
 */
enum class PlayerStatus { ACTIVE, IR, PUP, SUSPENDED, PRACTICE_SQUAD, FREE_AGENT, RETIRED, NFI }

@Serializable
data class Player(
    val id: PlayerId,
    val firstName: String,
    val lastName: String,
    val position: Position,
    val archetype: Archetype,
    val birthYear: Int,
    val heightIn: Int,
    val weightLb: Int,
    val college: String,
    /** Optional. Real rosters have them; generated players may not. */
    val jersey: Int? = null,
    val ratings: Ratings,
    val traits: HiddenTraits,
    val teamId: TeamId? = null,
    val contract: Contract? = null,
    val status: PlayerStatus = PlayerStatus.ACTIVE,
    /** Seasons spent in the current scheme. Drives familiarity. */
    val yearsInSystem: Int = 0,
    /** Seasons with his current club. Older saves carry none and fall back on years in the scheme. */
    val yearsWithClub: Int? = null,
    /** Accrued seasons, for free agency eligibility. */
    val accruedSeasons: Int = 0,
    /** Consecutive franchise or transition tags from his club; the CBA escalates each. */
    val timesTagged: Int = 0,
    /** Pro Bowls from the league's own vote; the fifth-year option's tiers count them. */
    val proBowls: Int = 0,
    /** 0..100, resets weekly. */
    val fatigue: Int = 0,
    /** Games he will still miss through injury; 0 is available. */
    val injuryWeeks: Int = 0,
    /** His club's games since he went on a reserve list: pro football's minimums count games, not weeks. */
    val reserveGames: Int = 0,
    /** Times this season he has been designated to return from injured reserve (twice at most). */
    val returnDesignations: Int = 0,
    /** Weeks left in his practice window, once designated to return; null when he is not. */
    val returnWindow: Int? = null,
    /** His season is over: no way back off reserve until the spring. */
    val seasonEnding: Boolean = false,
    /** This season's wear and tear, 0..100: snaps build it, the week between games eases it. */
    val wear: Int = 0,
    /** 0..100. */
    val morale: Int = 75,
    /** -100..100: how he is playing this month, not how good he is. Resets each season. */
    val form: Int = 0,
    /** Games he has been called up from a practice squad for this season (season.GameDay; at most three). */
    val elevations: Int = 0,
    /** Where his club stands on the deal he has asked it to fix (SPEC 10.1). */
    val demand: DemandState = DemandState.NONE,
    /**
     * The least his agent has said he will take while the demand stands, a
     * year in thousands; 0 until an offer falls short. It never comes down
     * while he waits: the snub that named it cost him morale, and a market
     * priced off that morale would otherwise let him sign for less than the
     * figure he was just quoted (SPEC 8.3).
     */
    val demandFloor: Int = 0,
    /** Everything he has done, season by season (SPEC 4, 9.2). */
    val careerStats: CareerStats = CareerStats(),
) {
    init {
        require(archetype.group == position.group) {
            "$archetype is a ${archetype.group} archetype, cannot be assigned to $position"
        }
    }

    val name: String get() = "$firstName $lastName"
    /** Seasons with his current club, which a new scheme does not reset. */
    val clubYears: Int get() = yearsWithClub ?: yearsInSystem

    fun age(inYear: Int): Int = inYear - birthYear

    fun capHit(year: Int): Int = contract?.capHit(year) ?: 0

    val isFreeAgent: Boolean get() = teamId == null || contract == null

    operator fun get(id: RatingId): Int = ratings[id]

    override fun toString(): String = "$name ($position, ${archetype.label})"
}

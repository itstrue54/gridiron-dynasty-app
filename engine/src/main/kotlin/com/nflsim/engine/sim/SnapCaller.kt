package com.nflsim.engine.sim

/**
 * Who calls a club's snaps: its coordinators, or the user (SPEC 5.4).
 *
 * Before each snap the coordinators' calls are made as they always are - from
 * the game's own stream - and handed here as the suggestion. Whatever comes
 * back is played. Returning the suggestion every time plays the game exactly
 * as the coordinators would have, draw for draw; a different call changes
 * what happens from that snap on, and nothing before it.
 *
 * A caller may block while a person decides: the game waits on it.
 */
interface SnapCaller {
    /** The club's call with the ball. */
    fun offense(snap: Snap, suggested: OffensivePlayCall): OffensivePlayCall = suggested

    /** The club's call without it. */
    fun defense(snap: Snap, suggested: DefensivePlayCall): DefensivePlayCall = suggested

    /**
     * The two audibles the quarterback takes to the line with [call], the
     * club's call with the ball (SPEC 5.3). [suggested] is what the
     * coordinator would give him for it. What is checked (PreSnap.offered):
     * each must be a run or pass in [call]'s personnel, or the suggestion
     * stands; the call itself and repeats are dropped, and two at most are
     * kept. An empty list means none, not the coordinator's. Nothing checks
     * that an audible is on the club's sheet: the app only offers its own.
     */
    fun offenseAudibles(snap: Snap, call: OffensivePlayCall, suggested: List<OffensivePlayCall>): List<OffensivePlayCall> = suggested

    /** The defensive leader's two alternates for [call]: the same checks, in [call]'s front. */
    fun defenseAudibles(snap: Snap, call: DefensivePlayCall, suggested: List<DefensivePlayCall>): List<DefensivePlayCall> = suggested

    /** Fourth down: go for it, punt or kick. */
    fun fourthDown(snap: Snap, suggested: FourthDownChoice): FourthDownChoice = suggested

    /**
     * After a snap that leaves the clock running, with a timeout left that
     * would save time: stop the clock? [suggested] is whether the
     * coordinators would; [snap] is the game as the snap began, its play in
     * the log (SPEC 5.10).
     */
    fun timeout(snap: Snap, suggested: Boolean): Boolean = suggested

    /**
     * A playoff game this caller speaks in is about to kick off (SPEC 5.4):
     * [title] names it ("American championship"). It may wait here while the user
     * gets ready. A regular-season game, the only one of its week, does not
     * call it.
     */
    fun kickoff(title: String, home: com.nflsim.engine.model.TeamId, away: com.nflsim.engine.model.TeamId) {}

    /** The game this caller spoke in is over: a playoff game, or the regular-season game of the week. */
    fun final(homeScore: Int, awayScore: Int) {}

    /**
     * The caller's club's depth chart as its coach has it now, read before
     * each snap: a change he made mid-game - a hurt man's backup moved up, a
     * struggling starter benched - plays from the next snap. Null, unchanged.
     */
    fun depthPins(): com.nflsim.engine.model.DepthPins? = null
}

/** A snap as the caller sees it: the game as it stands, and every play so far. */
data class Snap(
    val state: GameState,
    /** The side the caller speaks for. */
    val side: Side,
    val plays: List<PlayLog>,
) {
    val onOffense: Boolean get() = state.possession == side
}

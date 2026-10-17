package com.nflsim.engine.model

import kotlinx.serialization.Serializable

/**
 * The entire save file. Everything else hangs off this.
 *
 * Teams and players are stored as lists rather than maps so the format stays
 * simple across serializers; the by-id indexes are built on demand.
 */
@Serializable
data class League(
    val saveVersion: Int = CURRENT_SAVE_VERSION,
    val seed: Long,
    val year: Int,
    val teams: List<Team>,
    val players: List<Player>,
    val coaches: Map<CoachId, Coach> = emptyMap(),
    /** Every club's draft picks for the next three drafts (SPEC 8.4). */
    val picks: List<PickAsset> = emptyList(),
    /** SPEC 12: every coefficient in the sim, saved with the league. */
    val tuning: com.nflsim.engine.tuning.TuningTable = com.nflsim.engine.tuning.TuningTable.REALISTIC,
    /** What the league remembers of the seasons behind it (SPEC 4.7, 9.2). */
    val history: LeagueHistory = LeagueHistory(),
    /** The transactions wire, append-only and kept forever (SPEC 4.7, 9.2). */
    val transactions: List<Transaction> = emptyList(),
    /** What the league and its conferences are called (SPEC 9.4). */
    val names: LeagueNames = LeagueNames(),
    /** General managers out of work, newest first, for clubs to hire (offseason.Staffing). */
    val gmPool: List<GmProfile> = emptyList(),
) {
    /** The league with a move on the wire. */
    fun logged(vararg moves: Transaction): League = copy(transactions = transactions + moves)

    val teamsById: Map<TeamId, Team> by lazy { teams.associateBy { it.id } }
    val playersById: Map<PlayerId, Player> by lazy { players.associateBy { it.id } }

    fun team(id: TeamId): Team = teamsById[id] ?: error("no team $id")
    fun player(id: PlayerId): Player = playersById[id] ?: error("no player $id")
    fun coach(id: CoachId): Coach = coaches[id] ?: error("no coach $id")

    fun roster(teamId: TeamId): List<Player> = team(teamId).roster.map { player(it) }

    /** A club's division as this league names it: "American West", or the game's "American West". */
    fun divisionName(team: Team): String = names.division(team.conference, team.division)

    fun divisions(): Map<Pair<Conference, Division>, List<Team>> =
        teams.groupBy { it.conference to it.division }

    val freeAgents: List<Player> get() = players.filter { it.teamId == null }

    companion object {
        const val CURRENT_SAVE_VERSION = 1
        const val TEAM_COUNT = 32
        const val ROSTER_SIZE = 53
    }
}

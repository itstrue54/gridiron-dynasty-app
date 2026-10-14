package com.nflsim.engine.season

import com.nflsim.engine.model.League
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.PlayerId
import com.nflsim.engine.model.PlayerStatus
import com.nflsim.engine.model.TeamId
import com.nflsim.engine.model.Transaction
import com.nflsim.engine.model.TransactionKind
import com.nflsim.engine.offseason.rosterValue
import com.nflsim.engine.ratings.SchemeCatalog

/**
 * The reserve lists as the NFL runs them (the CBA and the 2022 amendments
 * to it): injured reserve, and from camp the PUP and NFI lists.
 *
 * A man on any of them is on his club and paid, but not one of its 53. He
 * misses at least [MIN_GAMES] of his club's games - games, not weeks, so a
 * bye does not count. Off injured reserve he comes back only when his club
 * designates him to return: [DESIGNATIONS] a club a season, at most
 * [PLAYER_DESIGNATIONS] for any one man, each counting. A designated man has
 * [WINDOW_WEEKS] weeks (the CBA's 21 days) to be activated, or his season
 * is over. A man on PUP or NFI needs no designation, but is activated before
 * his club's [LIST_DEADLINE_GAMES]th game or not at all.
 *
 * Who goes on and comes off is a club's call. The league's clubs make it on
 * the wire (RosterMoves), by [staffCall]; the user makes his own, man by man,
 * or leaves a man to his staff.
 */
object InjuredReserve {

    /** Club games a man misses on a reserve list before he may come back. */
    const val MIN_GAMES = 4

    /** Return designations a club has in a season. */
    const val DESIGNATIONS = 8

    /** Times one man may be designated in a season; each counts against the club's eight. */
    const val PLAYER_DESIGNATIONS = 2

    /** Weeks a designated man has to be activated: the CBA's 21-day window. */
    const val WINDOW_WEEKS = 3

    /**
     * PUP and NFI: activated before this many of his club's games, or not this
     * season - the four he must miss, the five-week window to begin practising
     * and the three weeks to be activated once he does.
     */
    const val LIST_DEADLINE_GAMES = MIN_GAMES + 5 + WINDOW_WEEKS

    private val LISTS = setOf(PlayerStatus.IR, PlayerStatus.PUP, PlayerStatus.NFI)

    fun onReserve(p: Player): Boolean = p.status in LISTS

    /** Designated to return, his window open. */
    fun designated(p: Player): Boolean = p.status == PlayerStatus.IR && p.returnWindow != null

    /** The list he is on, as a line of text says it. */
    fun listName(p: Player): String = when (p.status) {
        PlayerStatus.PUP -> "PUP list"
        PlayerStatus.NFI -> "non-football injury list"
        else -> "injured reserve"
    }

    /** Return designations the club has left this season. */
    fun designationsLeft(league: League, team: TeamId): Int =
        (DESIGNATIONS - league.team(team).returnDesignations).coerceAtLeast(0)

    /**
     * Why he may not come off his list yet, by the rules alone - health and a
     * place on the 53 are Transactions.activate's to check - or null if he may.
     */
    fun activateRefusal(p: Player): String? = when {
        !onReserve(p) -> "${p.name} is not on a reserve list."
        p.seasonEnding -> "${p.name} is out for the season."
        p.reserveGames < MIN_GAMES ->
            "${p.name} must miss ${MIN_GAMES - p.reserveGames} more " + games(MIN_GAMES - p.reserveGames) + " first."
        p.status == PlayerStatus.IR && p.returnWindow == null ->
            "${p.name} must be designated to return first."
        else -> null
    }

    /** Healthy, and free by the rules to take his place again. */
    fun readyToReturn(p: Player): Boolean = p.injuryWeeks == 0 && activateRefusal(p) == null

    /** Why the club may not designate him to return, or null if it may. */
    fun designateRefusal(league: League, team: TeamId, p: Player): String? = when {
        p.teamId != team || p.status != PlayerStatus.IR -> "${p.name} is not on this club's injured reserve."
        p.seasonEnding -> "${p.name} is out for the season."
        p.returnWindow != null -> "${p.name} is already designated to return."
        p.returnDesignations >= PLAYER_DESIGNATIONS ->
            "${p.name} has been designated to return $PLAYER_DESIGNATIONS times this season, the most a man may be."
        designationsLeft(league, team) == 0 -> "All $DESIGNATIONS of the club's return designations are used."
        // His window would close before he had missed the games he must.
        p.reserveGames + WINDOW_WEEKS < MIN_GAMES ->
            "Too early: ${p.name} has missed ${p.reserveGames} of the $MIN_GAMES games he must, and the window is $WINDOW_WEEKS weeks."
        else -> null
    }

    /** Designate him to return: his window opens, and one of the club's eight is spent. */
    fun designate(league: League, team: TeamId, id: PlayerId, week: Int = 0): Transactions.Outcome {
        val p = league.playersById[id] ?: return Transactions.Outcome.Refused("There is no such player.")
        designateRefusal(league, team, p)?.let { return Transactions.Outcome.Refused(it) }
        val left = designationsLeft(league, team) - 1
        val next = league.copy(
            players = league.players.map {
                if (it.id == id) it.copy(returnWindow = WINDOW_WEEKS, returnDesignations = it.returnDesignations + 1) else it
            },
            teams = league.teams.map { if (it.id == team) it.copy(returnDesignations = it.returnDesignations + 1) else it },
        ).logged(Transaction.of(league.year, week, TransactionKind.DESIGNATED_TO_RETURN, team, p))
        return Transactions.Outcome.Done(
            next, "${p.position.label} ${p.name} is designated to return: $WINDOW_WEEKS weeks to be activated. " +
                "$left of the club's $DESIGNATIONS designations left.",
        )
    }

    /** Rule him out for the season: he stays on his list until the spring. */
    fun endSeason(league: League, team: TeamId, id: PlayerId, week: Int = 0): Transactions.Outcome {
        val p = league.playersById[id] ?: return Transactions.Outcome.Refused("There is no such player.")
        if (p.teamId != team || !onReserve(p)) return Transactions.Outcome.Refused("${p.name} is not on this club's reserve lists.")
        if (p.seasonEnding) return Transactions.Outcome.Refused("${p.name} is already out for the season.")
        return Transactions.Outcome.Done(
            league.copy(players = league.players.map {
                if (it.id == id) it.copy(seasonEnding = true, returnWindow = null) else it
            }).logged(Transaction.of(league.year, week, TransactionKind.SEASON_ENDED, team, p)),
            "${p.position.label} ${p.name} is out for the season.",
        )
    }

    /** Onto injured reserve, off the 53: the club's call for any man who is hurt. */
    fun place(league: League, team: TeamId, id: PlayerId, week: Int = 0): Transactions.Outcome {
        val p = league.playersById[id] ?: return Transactions.Outcome.Refused("There is no such player.")
        if (p.teamId != team || p.status != PlayerStatus.ACTIVE || id !in league.team(team).roster) {
            return Transactions.Outcome.Refused("${p.name} is not on this club's 53.")
        }
        if (p.injuryWeeks == 0) return Transactions.Outcome.Refused("${p.name} is not hurt.")
        return Transactions.Outcome.Done(
            league.copy(players = league.players.map { if (it.id == id) onList(it, PlayerStatus.IR) else it })
                .logged(Transaction.of(league.year, week, TransactionKind.INJURED_RESERVE, team, p)),
            "${p.position.label} ${p.name} goes on injured reserve: out at least $MIN_GAMES games.",
        )
    }

    /** A man as he goes onto [list]: his count of games starts again, and no window is open. */
    fun onList(p: Player, list: PlayerStatus): Player =
        p.copy(status = list, reserveGames = 0, returnWindow = null)

    /** A man as he comes off: back on the 53, nothing open. His designations this season stay counted. */
    fun offList(p: Player): Player = p.copy(status = PlayerStatus.ACTIVE, reserveGames = 0, returnWindow = null)

    /** What a club's staff would do with one of its men on a reserve list this week. */
    enum class Call { ACTIVATE, DESIGNATE, WAIT }

    /**
     * The staff's call, from what his ratings make him worth to the club
     * (rosterValue): a healthy man the rules let back comes back; a man on
     * injured reserve who will be healthy inside a window is designated if he
     * is worth a place - within `irDesignateMargin` of the man he would put
     * out at his position - and the club can spare the designation, keeping
     * `irDesignationsHeldBack` for the stretch until its last
     * `irSpendFreelyWeeks` weeks.
     */
    fun staffCall(league: League, team: TeamId, p: Player, weeksLeft: Int): Call {
        if (readyToReturn(p)) return Call.ACTIVATE
        if (p.status != PlayerStatus.IR || designateRefusal(league, team, p) != null) return Call.WAIT
        if (p.reserveGames < MIN_GAMES - 1 || p.injuryWeeks > WINDOW_WEEKS) return Call.WAIT
        val ai = league.tuning.ai
        val held = if (weeksLeft > ai.irSpendFreelyWeeks) ai.irDesignationsHeldBack else 0
        if (designationsLeft(league, team) <= held) return Call.WAIT
        val club = league.team(team)
        val offence = SchemeCatalog.tuned(club.offenseScheme, league.tuning)
        val defence = SchemeCatalog.tuned(club.defenseScheme, league.tuning)
        fun value(m: Player) = rosterValue(m, if (m.position.isOffense) offence else defence, league.year, club.gm.winNowVsFuture, ai)
        val active = RosterMoves.active(league, team)
        val weakest = active.filter { it.position == p.position }.minOfOrNull(::value)
            ?: active.minOfOrNull(::value) ?: return Call.DESIGNATE
        return if (value(p) + ai.irDesignateMargin >= weakest) Call.DESIGNATE else Call.WAIT
    }

    private fun games(n: Int) = if (n == 1) "game" else "games"
}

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
 * The reserve lists as pro football runs them (the CBA and the 2022 amendments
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

    /**
     * The games [team] plays in a window opened before the game of [week]
     * (the wire's week, 0 out of season): its [WINDOW_WEEKS] weeks less the
     * club's bye if one falls in them. The CBA's 21 days are days, so a bye
     * runs the window down like any other week, but it is not a game he
     * misses. Weeks past the regular season are counted as games.
     */
    fun windowGames(schedule: Schedule, team: TeamId, week: Int): Int {
        val first = week.coerceAtLeast(1)
        return (first until first + WINDOW_WEEKS).count { w -> w > Schedule.WEEKS || schedule.week(w).any { it.involves(team) } }
    }

    /**
     * Why the club may not designate him to return, or null if it may.
     * [windowGames] is the games his club plays inside the window
     * ([windowGames] of the schedule); left out, a game every week. A man
     * designated short of his games must be able to miss the rest before the
     * window's last week, or the designation only spends one of the eight
     * and ends his season.
     */
    fun designateRefusal(league: League, team: TeamId, p: Player, windowGames: Int = WINDOW_WEEKS): String? = when {
        p.teamId != team || p.status != PlayerStatus.IR -> "${p.name} is not on this club's injured reserve."
        p.seasonEnding -> "${p.name} is out for the season."
        p.returnWindow != null -> "${p.name} is already designated to return."
        p.returnDesignations >= PLAYER_DESIGNATIONS ->
            "${p.name} has been designated to return $PLAYER_DESIGNATIONS times this season, the most a man may be."
        designationsLeft(league, team) == 0 -> "All $DESIGNATIONS of the club's return designations are used."
        // His window would close before he had missed the games he must.
        p.reserveGames + windowGames < MIN_GAMES ->
            "Too early: ${p.name} has missed ${p.reserveGames} of the $MIN_GAMES games he must, and the window is $WINDOW_WEEKS weeks" +
                (if (windowGames < WINDOW_WEEKS) " with the club's bye in it." else ".")
        else -> null
    }

    /** Designate him to return: his window opens, and one of the club's eight is spent. */
    fun designate(league: League, team: TeamId, id: PlayerId, week: Int = 0, windowGames: Int = WINDOW_WEEKS): Transactions.Outcome {
        val p = league.playersById[id] ?: return Transactions.Outcome.Refused("There is no such player.")
        designateRefusal(league, team, p, windowGames)?.let { return Transactions.Outcome.Refused(it) }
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
    fun staffCall(league: League, team: TeamId, p: Player, weeksLeft: Int, windowGames: Int = WINDOW_WEEKS): Call {
        if (readyToReturn(p)) return Call.ACTIVATE
        if (p.status != PlayerStatus.IR || designateRefusal(league, team, p, windowGames) != null) return Call.WAIT
        // A game short at most: the wire (RosterMoves) knows no schedule, and a
        // window opened on it has two more weeks before its last, so even with
        // the bye in them he has missed his games by then.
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

    // ---- the user's calls ---------------------------------------------

    /** What a club can do with one of its hurt men, or one on a reserve list. */
    enum class Move { PLACE_ON_IR, DESIGNATE, ACTIVATE, END_SEASON, STAFF }

    /** One move open to the club: what it is, why it can't be made now (null if it can), and whether the staff would. */
    data class Option(val move: Move, val refusal: String?, val suggested: Boolean)

    /**
     * Every move the rules know for [p], each with its refusal and the staff's
     * pick marked: a hurt man on the 53 may go on injured reserve; a man on IR
     * may be designated, activated or ruled out; one on PUP or NFI activated
     * or ruled out; and any of them left to the staff. Empty for a healthy
     * man on the 53, or one not the club's.
     */
    fun options(league: League, team: TeamId, p: Player, weeksLeft: Int, windowGames: Int = WINDOW_WEEKS): List<Option> {
        if (p.teamId != team || p.id !in league.team(team).roster) return emptyList()
        if (!onReserve(p)) {
            if (p.injuryWeeks == 0) return emptyList()
            return listOf(
                Option(Move.PLACE_ON_IR, null, suggested = p.injuryWeeks >= MIN_GAMES),
                Option(Move.STAFF, null, suggested = false),
            )
        }
        val call = staffCall(league, team, p, weeksLeft, windowGames)
        val activate = activateRefusal(p)
            ?: (if (p.injuryWeeks > 0) "${p.name} is still hurt: ${p.injuryWeeks} more ${games(p.injuryWeeks)}." else null)
            ?: (if (RosterMoves.active(league, team).size >= Transactions.ROSTER_LIMIT) "The 53 is full: release somebody first." else null)
        val out = mutableListOf<Option>()
        if (p.status == PlayerStatus.IR) out += Option(Move.DESIGNATE, designateRefusal(league, team, p, windowGames), call == Call.DESIGNATE)
        out += Option(Move.ACTIVATE, activate, call == Call.ACTIVATE)
        out += Option(Move.END_SEASON, if (p.seasonEnding) "${p.name} is already out for the season." else null, suggested = false)
        out += Option(Move.STAFF, null, suggested = false)
        return out
    }

    /** Where he stands on his list, as a line of text: games missed, his window, or his season over. */
    fun standing(p: Player): String = when {
        !onReserve(p) -> if (p.injuryWeeks > 0) "Hurt: out ${p.injuryWeeks} more ${games(p.injuryWeeks)}" else "Healthy"
        p.seasonEnding -> "Out for the season"
        designated(p) -> "Designated to return: ${p.returnWindow} more ${if (p.returnWindow == 1) "week" else "weeks"} to activate him"
        p.reserveGames < MIN_GAMES -> "Missed ${p.reserveGames} of the $MIN_GAMES games he must"
        p.status == PlayerStatus.IR -> "Missed his $MIN_GAMES games: designate him to bring him back"
        else -> "Missed his $MIN_GAMES games: activate him when healthy, before game $LIST_DEADLINE_GAMES"
    } + if (onReserve(p) && p.injuryWeeks > 0 && !p.seasonEnding) ", hurt ${p.injuryWeeks} more ${games(p.injuryWeeks)}" else ""

    // ---- the cut to 53 ------------------------------------------------

    /**
     * Men a club may put on injured reserve at the cut to 53 and still bring
     * back (the 2023 amendment); anyone else it puts there then is out for
     * the season. Bringing one back still takes a designation.
     */
    const val CUTDOWN_RETURNS = 2

    /** Where a man hurt in camp may go at the cut, by how he was hurt (TrainingCamp.CampInjury.Kind). */
    fun listsAtCut(kind: com.nflsim.engine.offseason.TrainingCamp.CampInjury.Kind?): List<PlayerStatus> = when (kind) {
        com.nflsim.engine.offseason.TrainingCamp.CampInjury.Kind.SPRING -> listOf(PlayerStatus.PUP, PlayerStatus.IR)
        com.nflsim.engine.offseason.TrainingCamp.CampInjury.Kind.NON_FOOTBALL -> listOf(PlayerStatus.NFI, PlayerStatus.IR)
        else -> listOf(PlayerStatus.IR)
    }

    /** One man's place at the cut: his list, and for injured reserve whether he may come back this season. */
    data class AtCut(val list: PlayerStatus, val returnable: Boolean = true)

    /**
     * A club's staff at the cut: a man who will miss at least [MIN_GAMES] goes
     * on PUP or NFI where he may - it costs him no games he was not missing,
     * and needs no designation - and otherwise on injured reserve, where the
     * best [CUTDOWN_RETURNS] who will heal this season, by roster value, may
     * come back. A man missing fewer stays on the 53.
     */
    fun staffAtCut(
        hurt: List<Player>,
        kinds: Map<Int, com.nflsim.engine.offseason.TrainingCamp.CampInjury.Kind>,
        value: (Player) -> Float,
    ): Map<Int, AtCut> {
        val out = mutableMapOf<Int, AtCut>()
        val long = hurt.filter { it.injuryWeeks >= MIN_GAMES }
        val toIr = mutableListOf<Player>()
        long.forEach { p ->
            val list = listsAtCut(kinds[p.id.v]).first()
            if (list == PlayerStatus.IR) toIr += p else out[p.id.v] = AtCut(list)
        }
        val back = toIr.filter { it.injuryWeeks < com.nflsim.engine.sim.Injury.SEASON_ENDING }
            .sortedByDescending(value).take(CUTDOWN_RETURNS).map { it.id.v }.toSet()
        toIr.forEach { out[it.id.v] = AtCut(PlayerStatus.IR, returnable = it.id.v in back) }
        return out
    }

    /** Why [at] is not a place he may take at the cut, or null if it is. */
    fun atCutRefusal(p: Player, kind: com.nflsim.engine.offseason.TrainingCamp.CampInjury.Kind?, at: AtCut): String? = when {
        p.injuryWeeks == 0 -> "${p.name} is not hurt."
        at.list !in listsAtCut(kind) -> when (at.list) {
            PlayerStatus.PUP -> "${p.name} was hurt in camp, not before it: only injured reserve can take him."
            PlayerStatus.NFI -> "${p.name} was hurt playing football: the NFI list is for injuries away from it."
            else -> "${p.name} cannot go on that list."
        }
        else -> null
    }

    /** The men at the cut as their places put them: on their lists, off the 53, IR's unreturnable out for the season. */
    fun placeAtCut(players: List<Player>, places: Map<Int, AtCut>): List<Player> = players.map { p ->
        val at = places[p.id.v] ?: return@map p
        onList(p, at.list).copy(seasonEnding = at.list == PlayerStatus.IR && !at.returnable)
    }

    // ---- releasing a hurt man ------------------------------------------

    /**
     * An injury settlement: what releasing a hurt man adds to his club's dead
     * money - his pay for the games he will still miss, of [gamesLeft], beyond
     * what his guarantee already owes. A club cannot cut a man for being hurt
     * and owe him nothing; at camp the alternative is injured reserve
     * (waived/injured, reverting to his club). Base salary is paid over the
     * season's [Schedule.WEEKS] weeks.
     */
    fun settlement(p: Player, year: Int, gamesLeft: Int = Schedule.GAMES_PER_TEAM, gamesOut: Int = p.injuryWeeks): Int {
        val c = p.contract ?: return 0
        if (gamesOut <= 0 || !c.isActive(year)) return 0
        val base = c.baseSalary.getOrElse(c.yearIndex(year)) { 0 }
        val guaranteed = minOf(c.guaranteedRemaining(year), base)
        val owed = base / Schedule.WEEKS * minOf(gamesOut, gamesLeft.coerceAtLeast(0))
        return minOf(owed, base - guaranteed).coerceAtLeast(0)
    }

    /** Games left in the regular season from the wire's [week] (1-based); a week of 0 is the whole season. */
    fun gamesLeft(week: Int): Int =
        if (week <= 0) Schedule.GAMES_PER_TEAM else (Schedule.GAMES_PER_TEAM - (week - 1)).coerceAtLeast(0)

    private fun games(n: Int) = if (n == 1) "game" else "games"
}

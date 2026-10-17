package com.nflsim.engine.season

import com.nflsim.engine.model.League
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.PlayerStatus
import com.nflsim.engine.model.TeamId
import com.nflsim.engine.model.Transaction
import com.nflsim.engine.model.TransactionKind
import com.nflsim.engine.offseason.TeamNeeds
import com.nflsim.engine.offseason.rosterValue
import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.rng.SplitMixRng
import com.nflsim.engine.tuning.TuningTable

/**
 * The Tuesday transactions wire: what a club does between games when men
 * get hurt.
 *
 * A player out for [IR_WEEKS] or more goes on injured reserve. He stays on
 * the club's books - his contract still counts - but not against the 53, so
 * the club can fill his place. Every club does that; it is the medical
 * staff's call, not a football one.
 *
 * The rest is the front office's, and the league's own clubs make it here:
 * fill the open place at the position that most needs a body, from their
 * own practice squad first and the street second; top the squad back up;
 * and when a man comes off reserve, cut whoever was keeping his place warm.
 * The user's club is left to make those calls itself, except that a man
 * the rules let back walks into an empty place, and the men he has left to
 * his staff are decided as every club decides its own.
 *
 * Coming off reserve follows pro football's rules (InjuredReserve): a man on
 * injured reserve needs one of his club's eight designations and is back
 * inside its window or not this season; one on PUP or NFI comes back once
 * he has missed his four games and is healthy, before the deadline.
 */
object RosterMoves {

    /** The pro football's minimum stay on injured reserve, in games. */
    const val IR_WEEKS = 4

    /** The players an pro football club dresses on game day: the floor it has to reach. */
    const val GAME_DAY = 46

    /** Contracts a club will tear up in a week to be able to field a team. */
    private const val MAX_SALARY_CLEARED = 2

    fun onReserve(p: Player): Boolean = InjuredReserve.onReserve(p)

    /** Everyone who counts against the 53. */
    fun active(league: League, team: TeamId): List<Player> =
        league.roster(team).filterNot(::onReserve)

    /** A man on reserve who is healthy again, free by the rules to come back, and waiting for a place. */
    fun readyToReturn(p: Player): Boolean = InjuredReserve.readyToReturn(p)

    fun afterWeek(
        league: League,
        tuning: TuningTable,
        userTeam: TeamId? = null,
        weeksLeft: Int = Schedule.WEEKS,
        /** The user's men he has left to his staff to decide (Dynasty.staffInjuryCalls). */
        staffCalls: Set<Int> = emptySet(),
    ): League {
        // The wire dates a move by the game it comes before.
        val wire = Schedule.WEEKS - weeksLeft + 1
        var l = placeOnReserve(league, wire)
        l.teams.forEach { team ->
            l = if (team.id != userTeam) manage(l, team.id, tuning, weeksLeft, wire)
                else returnWhereRoom(designations(l, team.id, weeksLeft, wire, only = staffCalls), team.id, wire)
        }
        return closeWindows(l, wire)
    }

    /**
     * The club's designations this week, by its staff's call (InjuredReserve.staffCall):
     * every man on its injured reserve, or for the user's club only the men in [only].
     */
    private fun designations(start: League, team: TeamId, weeksLeft: Int, wire: Int, only: Set<Int>? = null): League {
        var league = start
        league.roster(team).filter { it.status == PlayerStatus.IR && (only == null || it.id.v in only) }
            .sortedByDescending { it.injuryWeeks == 0 }
            .forEach { man ->
                val now = league.player(man.id)
                if (InjuredReserve.staffCall(league, team, now, weeksLeft) != InjuredReserve.Call.DESIGNATE) return@forEach
                val outcome = InjuredReserve.designate(league, team, man.id, week = wire)
                if (outcome is Transactions.Outcome.Done) league = outcome.league
            }
        return league
    }

    /**
     * The week's end on the reserve lists, at every club: a designated man's
     * window closes a week, and one still on reserve when it shuts is out for
     * the season, as is a man on PUP or NFI past the deadline.
     */
    private fun closeWindows(league: League, wire: Int): League {
        val clubOf = league.teams.flatMap { t -> t.roster.map { it to t.id } }.toMap()
        val moves = mutableListOf<Transaction>()
        val players = league.players.map { p ->
            val club = clubOf[p.id] ?: return@map p
            when {
                p.seasonEnding || !onReserve(p) -> p
                // The window runs the week he is designated and three more: 21 days from the designation.
                InjuredReserve.designated(p) -> {
                    val left = p.returnWindow!!
                    if (left > 0) p.copy(returnWindow = left - 1)
                    else p.copy(returnWindow = null, seasonEnding = true).also {
                        moves += Transaction.of(league.year, wire, TransactionKind.SEASON_ENDED, club, p)
                    }
                }
                p.status != PlayerStatus.IR && p.reserveGames >= InjuredReserve.LIST_DEADLINE_GAMES ->
                    p.copy(seasonEnding = true).also {
                        moves += Transaction.of(league.year, wire, TransactionKind.SEASON_ENDED, club, p)
                    }
                else -> p
            }
        }
        return league.copy(players = players).logged(*moves.toTypedArray())
    }

    /**
     * The user's healed men come back on their own while there is a place
     * for them, as they did before reserve existed. Only a club that filled
     * his place has a decision to make, and that one is left to the user.
     */
    private fun returnWhereRoom(start: League, team: TeamId, wire: Int): League {
        var league = start
        league.roster(team).filter(::readyToReturn).forEach { back ->
            val outcome = Transactions.activate(league, team, back.id, week = wire)
            if (outcome is Transactions.Outcome.Done) league = outcome.league
        }
        return league
    }

    /** Everyone out long enough goes on reserve, at every club. */
    private fun placeOnReserve(league: League, wire: Int): League {
        val clubOf = league.teams.flatMap { t -> t.roster.map { it to t.id } }.toMap()
        val moves = mutableListOf<Transaction>()
        val players = league.players.map {
            val club = clubOf[it.id]
            if (club != null && it.status == PlayerStatus.ACTIVE && it.injuryWeeks >= IR_WEEKS) {
                moves += Transaction.of(league.year, wire, TransactionKind.INJURED_RESERVE, club, it)
                InjuredReserve.onList(it, PlayerStatus.IR)
            } else it
        }
        return league.copy(players = players).logged(*moves.toTypedArray())
    }

    /**
     * The front office's week for one club, made now: what the league's clubs
     * do on the wire - its return designations, men back off reserve with the
     * stopgap cut, salary cleared if it cannot field a team, the open places
     * filled where it is thinnest and the squad topped up. The user asks for it
     * from the hub when injuries leave his roster short; [wire] is the game the
     * moves come before. The moves are the league's transactions past what it had.
     */
    fun frontOfficeFix(league: League, team: TeamId, tuning: TuningTable, weeksLeft: Int, wire: Int): Pair<League, List<Transaction>> {
        val after = manage(league, team, tuning, weeksLeft, wire)
        return after to after.transactions.drop(league.transactions.size)
    }

    private fun manage(start: League, team: TeamId, tuning: TuningTable, weeksLeft: Int, wire: Int): League {
        var league = start
        val club = league.team(team)
        val offence = SchemeCatalog.tuned(club.offenseScheme, tuning)
        val defence = SchemeCatalog.tuned(club.defenseScheme, tuning)
        fun value(p: Player) = rosterValue(
            p, if (p.position.isOffense) offence else defence, league.year, club.gm.winNowVsFuture, tuning.ai)
        fun apply(outcome: Transactions.Outcome): Boolean {
            if (outcome is Transactions.Outcome.Done) league = outcome.league
            return outcome is Transactions.Outcome.Done
        }

        // Its designations for the week, then back off reserve: he takes his place again and the stopgap goes.
        league = designations(league, team, weeksLeft, wire)
        league.roster(team).filter(::readyToReturn).forEach { back ->
            val active = active(league, team)
            if (active.size >= Transactions.ROSTER_LIMIT) {
                val spare = active.filter { it.position == back.position }.minByOrNull(::value)
                    ?: active.minByOrNull(::value)
                    ?: return@forEach
                apply(Transactions.release(league, team, spare.id, week = wire))
            }
            apply(Transactions.activate(league, team, back.id, week = wire))
        }

        // A club that cannot field a team clears salary, the way a real one
        // does: without this a club at the cap plays out the year short,
        // because every replacement costs money it has not got.
        var cleared = 0
        while (active(league, team).size < GAME_DAY &&
            Transactions.spaceFor(league, team) < Transactions.price(weeksLeft) &&
            cleared++ < MAX_SALARY_CLEARED
        ) {
            val worth = Transactions.price(weeksLeft) * 2
            val cut = active(league, team)
                .filter { it.capHit(league.year) - (it.contract?.deadCap(league.year)?.thisYear ?: 0) > worth }
                // The most money saved per point of what he gives.
                .maxByOrNull { p ->
                    val saving = p.capHit(league.year) - (p.contract?.deadCap(league.year)?.thisYear ?: 0)
                    saving / value(p).coerceAtLeast(1f)
                } ?: break
            if (!apply(Transactions.release(league, team, cut.id, week = wire))) break
        }

        // Fill the open places where the club is thinnest.
        var guard = 0
        while (active(league, team).size < Transactions.ROSTER_LIMIT && guard++ < Transactions.ROSTER_LIMIT) {
            val healthy = active(league, team).filter { it.injuryWeeks == 0 }.groupingBy { it.position }.eachCount()
            val need = TeamNeeds.ROSTER_TEMPLATE.maxByOrNull { (pos, required) -> required - (healthy[pos] ?: 0) }!!.key
            val squad = league.team(team).practiceSquad.map { league.player(it) }
            // Its own squad first, then the street; another club's squad only
            // for a man clearly better than either, since he costs a 53 place
            // and leaves that club a hole it will fill from the street.
            val home = listOfNotNull(
                squad.filter { it.position == need }.maxByOrNull(::value),
                Transactions.freeAgents(league).filter { it.position == need }.maxByOrNull(::value),
            ).maxByOrNull(::value)
            val poach = Transactions.poachable(league, team)
                .map { it.first }.filter { it.position == need }.maxByOrNull(::value)
            val margin = tuning.ai.poachClearUpgrade
            val pick = when {
                poach != null && (home == null || value(poach) >= value(home) + margin) -> poach
                home != null -> home
                else -> squad.maxByOrNull(::value) ?: break
            }
            if (!apply(Transactions.sign(league, team, pick.id, weeksLeft = weeksLeft, week = wire))) break
        }

        // And the squad back to sixteen: the street first, then camp bodies.
        // The seed moves with the league, so the same week signs the same men.
        if (league.team(team).practiceSquad.size < PracticeSquads.SIZE) {
            val (players, squads) = PracticeSquads.fill(
                listOf(league.team(team)), league.players, league.year, tuning,
                SplitMixRng(league.seed).split("squad|${team.v}|${league.year}|${league.players.size}"),
            )
            league = league.copy(
                players = players,
                teams = league.teams.map {
                    if (it.id == team) it.copy(practiceSquad = squads.getValue(team)) else it
                },
            )
        }
        return league
    }
}

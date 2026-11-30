package com.nflsim.engine.season

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.League
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.PlayerId
import com.nflsim.engine.model.PlayerStatus
import com.nflsim.engine.model.Position
import com.nflsim.engine.model.TeamId
import com.nflsim.engine.model.TransactionKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pro football's reserve rules (InjuredReserve): designations, windows, minimums, deadlines. */
class InjuredReserveTest {

    private val league = LeagueGenerator.generate(2026, 9L)
    private val user = league.teams[0].id
    private val other = league.teams[1].id

    /** [count] of [team]'s receivers and backs on [list], having missed [games], hurt for [weeks] more. */
    private fun onList(
        l: League, team: TeamId, count: Int = 1, list: PlayerStatus = PlayerStatus.IR, games: Int = 0, weeks: Int = 0,
    ): Pair<League, List<PlayerId>> {
        val men = l.roster(team).filter { it.position == Position.WR || it.position == Position.RB || it.position == Position.TE }
            .take(count).map { it.id }.toSet()
        return l.copy(players = l.players.map {
            if (it.id in men) InjuredReserve.onList(it, list).copy(reserveGames = games, injuryWeeks = weeks) else it
        }) to men.toList()
    }

    private fun done(o: Transactions.Outcome): League = (o as? Transactions.Outcome.Done)?.league
        ?: error("refused: ${(o as Transactions.Outcome.Refused).reason}")

    private fun refused(o: Transactions.Outcome) = assertTrue(o is Transactions.Outcome.Refused, "$o")

    @Test
    fun `a designation opens his window and spends one of the club's eight`() {
        val (l, ids) = onList(league, user, games = InjuredReserve.MIN_GAMES)
        val after = done(InjuredReserve.designate(l, user, ids.single()))
        val man = after.player(ids.single())
        assertEquals(InjuredReserve.WINDOW_WEEKS, man.returnWindow)
        assertEquals(1, man.returnDesignations)
        assertEquals(InjuredReserve.DESIGNATIONS - 1, InjuredReserve.designationsLeft(after, user))
        assertTrue(after.transactions.any { it.kind == TransactionKind.DESIGNATED_TO_RETURN && it.player == ids.single().v })
    }

    @Test
    fun `a club has eight designations and no more`() {
        val (start, ids) = onList(league, user, count = 9, games = InjuredReserve.MIN_GAMES)
        var l = start
        ids.take(InjuredReserve.DESIGNATIONS).forEach { l = done(InjuredReserve.designate(l, user, it)) }
        assertEquals(0, InjuredReserve.designationsLeft(l, user))
        refused(InjuredReserve.designate(l, user, ids.last()))
    }

    @Test
    fun `a man may be designated twice, and both count`() {
        val (l0, ids) = onList(league, user, games = InjuredReserve.MIN_GAMES)
        val id = ids.single()
        var l = done(InjuredReserve.designate(l0, user, id))
        // Back, hurt again, back on reserve and through his games again.
        l = done(Transactions.activate(l, user, id).let { if (it is Transactions.Outcome.Refused) roomFor(l, id) else it })
        l = l.copy(players = l.players.map { if (it.id == id) InjuredReserve.onList(it, PlayerStatus.IR).copy(reserveGames = InjuredReserve.MIN_GAMES) else it })
        l = done(InjuredReserve.designate(l, user, id))
        assertEquals(2, l.team(user).returnDesignations)
        l = done(roomFor(l, id))
        l = l.copy(players = l.players.map { if (it.id == id) InjuredReserve.onList(it, PlayerStatus.IR).copy(reserveGames = InjuredReserve.MIN_GAMES) else it })
        val third = InjuredReserve.designate(l, user, id)
        refused(third)
        assertTrue("2 times" in (third as Transactions.Outcome.Refused).reason)
    }

    /** Activate [id], releasing a receiver first if the 53 is full. */
    private fun roomFor(l: League, id: PlayerId): Transactions.Outcome {
        val full = RosterMoves.active(l, user).size >= Transactions.ROSTER_LIMIT
        val room = if (!full) l else done(Transactions.release(l, user,
            RosterMoves.active(l, user).first { it.position == Position.WR && it.id != id }.id))
        return Transactions.activate(room, user, id)
    }

    @Test
    fun `he does not come off reserve before four games, nor off injured reserve undesignated`() {
        val (l, ids) = onList(league, user, games = InjuredReserve.MIN_GAMES - 1)
        val man = l.player(ids.single())
        assertNotNull(InjuredReserve.activateRefusal(man))
        val four = l.copy(players = l.players.map { if (it.id == man.id) it.copy(reserveGames = InjuredReserve.MIN_GAMES) else it })
        assertTrue("designated" in InjuredReserve.activateRefusal(four.player(man.id))!!)
        refused(Transactions.activate(four, user, man.id))
    }

    @Test
    fun `a designation too early to use is refused`() {
        val (l, ids) = onList(league, user, games = 0)
        refused(InjuredReserve.designate(l, user, ids.single()))
    }

    @Test
    fun `a window that closes with him still on reserve ends his season`() {
        val (l0, ids) = onList(league, user, games = InjuredReserve.MIN_GAMES, weeks = 10)
        var l = done(InjuredReserve.designate(l0, user, ids.single()))
        repeat(InjuredReserve.WINDOW_WEEKS) { l = RosterMoves.afterWeek(l, l.tuning, user) }
        assertTrue(InjuredReserve.designated(l.player(ids.single())), "three weeks after the designation, still his to use")
        l = RosterMoves.afterWeek(l, l.tuning, user)
        val man = l.player(ids.single())
        assertEquals(PlayerStatus.IR, man.status)
        assertTrue(man.seasonEnding)
        assertNull(man.returnWindow)
        refused(InjuredReserve.designate(l, user, man.id))
        assertTrue(l.transactions.any { it.kind == TransactionKind.SEASON_ENDED && it.player == man.id.v })
    }

    @Test
    fun `the user's healed man on injured reserve waits for him to designate, unless left to the staff`() {
        val (l, ids) = onList(league, user, games = InjuredReserve.MIN_GAMES)
        val mine = RosterMoves.afterWeek(l, l.tuning, user)
        assertEquals(PlayerStatus.IR, mine.player(ids.single()).status, "his call")
        assertEquals(0, mine.team(user).returnDesignations)
        val staff = RosterMoves.afterWeek(l, l.tuning, user, staffCalls = setOf(ids.single().v))
        assertEquals(1, staff.team(user).returnDesignations, "the staff spent one")
        // Designated and healed, he walks back into an empty place on his own.
        val room = done(Transactions.release(staff, user, RosterMoves.active(staff, user).first { it.position == Position.K }.id))
        val back = RosterMoves.afterWeek(room, room.tuning, user)
        assertEquals(PlayerStatus.ACTIVE, back.player(ids.single()).status)
    }

    @Test
    fun `a man on PUP comes back after his games without a designation, and not after the deadline`() {
        val (l, ids) = onList(league, other, list = PlayerStatus.PUP, games = InjuredReserve.MIN_GAMES)
        val after = RosterMoves.afterWeek(l, l.tuning, user)
        assertEquals(PlayerStatus.ACTIVE, after.player(ids.single()).status)
        assertEquals(0, after.team(other).returnDesignations, "PUP does not use the eight")

        val (late, lateIds) = onList(league, user, list = PlayerStatus.NFI, games = InjuredReserve.LIST_DEADLINE_GAMES, weeks = 2)
        val gone = RosterMoves.afterWeek(late, late.tuning, user).player(lateIds.single())
        assertTrue(gone.seasonEnding, "past the deadline, his season is over")
    }

    @Test
    fun `a bye does not count toward his games`() {
        val (l, ids) = onList(league, user, games = 1, weeks = 5)
        // A week in which only other clubs played.
        val elsewhere = l.teams.map { it.id }.filter { it != user }
        val teams = WeekRunner.teams(l, l.tuning)
        val result = com.nflsim.engine.sim.GameSimulator(teams.getValue(elsewhere[0]), teams.getValue(elsewhere[1]), l.tuning)
            .simulate(com.nflsim.engine.rng.SplitMixRng(3L))
        val after = WeekRunner.afterWeek(l, listOf(result), l.tuning, user)
        assertEquals(1, after.player(ids.single()).reserveGames, "his club did not play")
        assertEquals(4, after.player(ids.single()).injuryWeeks, "but the week still heals")
    }

    @Test
    fun `the staff keeps designations back for the stretch, and spends them late`() {
        val held = league.tuning.ai.irDesignationsHeldBack
        val (start, ids) = onList(league, other, count = InjuredReserve.DESIGNATIONS, games = InjuredReserve.MIN_GAMES)
        // The man waiting is the club's best receiver's equal: worth a place by any measure.
        val best = start.roster(other).filter { it.position == Position.WR }.maxBy { com.nflsim.engine.ratings.overall(it) }
        var l = start.copy(players = start.players.map { if (it.id == ids.first()) it.copy(ratings = best.ratings) else it })
        ids.drop(held).forEach { l = done(InjuredReserve.designate(l, other, it)) }
        assertEquals(held, InjuredReserve.designationsLeft(l, other))
        val waiting = l.player(ids.first())
        assertEquals(InjuredReserve.Call.WAIT, InjuredReserve.staffCall(l, other, waiting, weeksLeft = 12), "held back")
        assertEquals(InjuredReserve.Call.DESIGNATE, InjuredReserve.staffCall(l, other, waiting, weeksLeft = 2), "spent late")
    }

    @Test
    fun `the options say what may be done with him, why not, and the staff's pick`() {
        val (hurtL, hurtIds) = league.let { l ->
            val wr = l.roster(user).first { it.position == Position.WR }
            l.copy(players = l.players.map { if (it.id == wr.id) it.copy(injuryWeeks = 6) else it }) to listOf(wr.id)
        }
        val onFiftyThree = InjuredReserve.options(hurtL, user, hurtL.player(hurtIds.single()), weeksLeft = 10)
        assertEquals(listOf(InjuredReserve.Move.PLACE_ON_IR, InjuredReserve.Move.STAFF), onFiftyThree.map { it.move })
        assertTrue(onFiftyThree.first().suggested, "out six games: the staff would put him on reserve")

        val (l, ids) = onList(league, user, games = InjuredReserve.MIN_GAMES)
        val opts = InjuredReserve.options(l, user, l.player(ids.single()), weeksLeft = 10).associateBy { it.move }
        assertNull(opts.getValue(InjuredReserve.Move.DESIGNATE).refusal)
        assertTrue("designated" in opts.getValue(InjuredReserve.Move.ACTIVATE).refusal!!)
        assertTrue(InjuredReserve.options(league, user, league.roster(user).first { it.injuryWeeks == 0 }, 10).isEmpty())
    }

    // ---- a bye inside the window --------------------------------------

    private val schedule = ScheduleGenerator.generate(league, 2026, com.nflsim.engine.rng.SplitMixRng(9L).split("schedule|2026"))
    private val bye = schedule.byeWeek(user)!!

    /**
     * The user designates [id] before the game of [week], then the weeks run:
     * his club's games count, its bye does not, and his window shuts a week
     * at a time all the same. Returns him as the user sees him each week of
     * the window, from the designation to its last.
     */
    private fun walkWindow(start: League, id: PlayerId, week: Int): List<Player> {
        var l = done(InjuredReserve.designate(start, user, id, week = week,
            windowGames = InjuredReserve.windowGames(schedule, user, week)))
        val seen = mutableListOf(l.player(id))
        var w = week
        while (InjuredReserve.designated(l.player(id))) {
            val played = schedule.week(w).any { it.involves(user) }
            l = l.copy(players = l.players.map { if (it.id == id && played) it.copy(reserveGames = it.reserveGames + 1) else it })
            l = RosterMoves.afterWeek(l, l.tuning, user, weeksLeft = Schedule.WEEKS - w)
            w++
            if (InjuredReserve.designated(l.player(id))) seen += l.player(id)
        }
        return seen
    }

    @Test
    fun `a window with his club's bye in it counts only the games his club plays`() {
        // Designated before the game ahead of the bye, one game missed: the old
        // count (one game a week) let it through, and the window's last week
        // came with him a game short - nothing the user could do.
        val (l, ids) = onList(league, user, games = 1, weeks = 10)
        val week = bye - 1
        assertEquals(InjuredReserve.WINDOW_WEEKS - 1, InjuredReserve.windowGames(schedule, user, week))
        val refusal = InjuredReserve.designateRefusal(l, user, l.player(ids.single()),
            windowGames = InjuredReserve.windowGames(schedule, user, week))
        assertNotNull(refusal, "a window he cannot use is not opened")
        assertTrue("bye" in refusal, refusal)

        // A game more and the window is his to use, bye and all.
        val (l2, ids2) = onList(league, user, games = 2, weeks = 10)
        val last = walkWindow(l2, ids2.single(), week).last()
        assertEquals(0, last.returnWindow)
        assertTrue(last.reserveGames >= InjuredReserve.MIN_GAMES, "his last week, and he has missed his games")
    }

    @Test
    fun `no designation the rules allow reaches the window's last week with him short of his games`() {
        for (week in (bye - InjuredReserve.WINDOW_WEEKS)..(bye + 1)) for (games in 0 until InjuredReserve.MIN_GAMES) {
            val (l, ids) = onList(league, user, games = games, weeks = 10)
            val windowGames = InjuredReserve.windowGames(schedule, user, week)
            if (InjuredReserve.designateRefusal(l, user, l.player(ids.single()), windowGames = windowGames) != null) continue
            val last = walkWindow(l, ids.single(), week).last()
            assertEquals(0, last.returnWindow, "week $week, $games missed")
            assertNull(InjuredReserve.activateRefusal(last)?.takeIf { "more game" in it },
                "week $week, $games missed: the last week of his window, and he may be activated")
        }
    }
}

package com.nflsim.engine.season

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.Contract
import com.nflsim.engine.model.Position
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A hurt man cannot be cut for nothing (InjuredReserve.settlement). */
class InjurySettlementTest {

    private val league = LeagueGenerator.generate(2026, 9L)
    private val team = league.teams[1].id
    /** A receiver on a plain deal: $3.6M base this year, nothing guaranteed, no bonus. */
    private val man = league.roster(team).first { it.position == Position.WR }
        .copy(contract = Contract(years = 2, baseSalary = listOf(3_600, 3_600), signedYear = 2026))
    private val l = league.copy(players = league.players.map { if (it.id == man.id) man else it })

    @Test
    fun `a hurt man's release owes his pay for the games he will miss`() {
        val hurt = man.copy(injuryWeeks = 3)
        assertEquals(3_600 / Schedule.WEEKS * 3, InjuredReserve.settlement(hurt, 2026))
        assertEquals(0, InjuredReserve.settlement(man, 2026), "a healthy man is owed nothing")
    }

    @Test
    fun `it is capped by the games left and never pays the guarantee twice`() {
        val out = man.copy(injuryWeeks = 30)
        assertEquals(3_600 / Schedule.WEEKS * 2, InjuredReserve.settlement(out, 2026, gamesLeft = 2))
        val guaranteed = out.copy(contract = out.contract!!.copy(guaranteed = 3_600))
        assertEquals(0, InjuredReserve.settlement(guaranteed, 2026), "his guarantee already owes it all")
    }

    @Test
    fun `releasing him in season puts the settlement on the books and says so`() {
        val hurt = l.copy(players = l.players.map { if (it.id == man.id) it.copy(injuryWeeks = 4) else it })
        val healthy = Transactions.release(l, team, man.id, week = 5) as Transactions.Outcome.Done
        val withInjury = Transactions.release(hurt, team, man.id, week = 5) as Transactions.Outcome.Done
        val extra = withInjury.league.team(team).finances.deadMoney - healthy.league.team(team).finances.deadMoney
        assertEquals(3_600 / Schedule.WEEKS * 4, extra)
        assertTrue("injury settlement" in withInjury.note, withInjury.note)
    }
}

package com.example.nflsimtext.ui

import com.nflsim.engine.season.DynastyPhase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The front office's review is advice the user acts on from his roster while
 * the contracts screen waits: what he does there has to reach the pause, or
 * free agency opens on the roster as it was.
 */
class ContractsPauseMovesTest {

    @get:Rule val temp = TemporaryFolder()

    @Test
    fun `a man released while the contracts screen is open stays released`() = runBlocking {
        val store = DynastyStore(temp.root)
        store.newDynasty(seed = 7L)
        while (store.dynasty!!.phase != DynastyPhase.OFFSEASON) store.advance()
        store.openContracts()
        val pause = store.contracts
        assertNotNull(pause)
        // A man under contract for the new year, not one of the expiring the screen decides.
        val expiring = pause!!.expiring.map { it.player.id.v }.toSet()
        val d = store.dynasty!!
        val man = d.league.roster(d.userTeamId).first { it.id.v !in expiring && it.contract?.isActive(pause.year) == true }.id.v

        store.releasePlayer(man)
        assertTrue(store.message!!, store.message!!.contains("released"))

        assertNotNull("the contracts screen closed under him", store.contracts)
        store.decideContracts(null)
        val fa = store.freeAgency
        assertNotNull(fa)
        assertTrue("free agency opened with him back on the club", fa!!.roster.none { it.id.v == man })
    }

    @Test
    fun `his calls on the expiring men survive a release made from his roster`() = runBlocking {
        val store = DynastyStore(temp.root)
        store.newDynasty(seed = 7L)
        while (store.dynasty!!.phase != DynastyPhase.OFFSEASON) store.advance()
        store.openContracts()
        val pause = store.contracts!!
        val expiring = pause.expiring.map { it.player.id.v }.toSet()
        val kept = pause.expiring.first().player.id.v
        val d = store.dynasty!!
        val man = d.league.roster(d.userTeamId).first { it.id.v !in expiring && it.contract?.isActive(pause.year) == true }.id.v
        val call = com.nflsim.engine.offseason.ContractDecision(com.nflsim.engine.offseason.ContractChoice.WALK)
        // The screen writes his calls to the store: leaving it for the roster drops the screen, not the calls.
        store.contractCalls[kept] = call
        store.contractCalls[man] = call

        store.releasePlayer(man)

        assertEquals("his call on an expiring man was lost", call, store.contractCalls[kept])
        assertTrue("a call on a man who is not among the expiring outlived the rebuild", man !in store.contractCalls)
    }
}

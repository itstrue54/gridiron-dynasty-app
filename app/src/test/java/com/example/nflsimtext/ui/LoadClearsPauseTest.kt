package com.example.nflsimtext.ui

import com.nflsim.engine.season.DynastyPhase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * An offseason pause is a run of one dynasty, held in memory. Another
 * dynasty loaded, restored or started over it must not inherit it: the hub
 * would send the new one back to the other's contracts, and deciding them
 * would carry the other league on.
 */
class LoadClearsPauseTest {

    @get:Rule val temp = TemporaryFolder()

    private suspend fun offseasonWithContractsOpen(store: DynastyStore) {
        while (store.dynasty!!.phase != DynastyPhase.OFFSEASON) store.advance()
        store.openContracts()
        assertNotNull(store.contracts)
    }

    @Test
    fun `loading another save drops the open offseason`() = runBlocking {
        val store = DynastyStore(temp.root)
        store.newDynasty(seed = 11L, into = 2)
        val other = store.dynasty!!
        store.newDynasty(seed = 7L, into = 1)
        offseasonWithContractsOpen(store)
        store.contractCalls[1] = com.nflsim.engine.offseason.ContractDecision(com.nflsim.engine.offseason.ContractChoice.WALK)

        assertTrue(store.load(2))

        assertEquals(other.seed, store.dynasty!!.seed)
        assertNull("the loaded save inherited the other's contracts", store.contracts)
        assertTrue("the other's calls came with it", store.contractCalls.isEmpty())
        assertTrue("a pause stayed open", store.freeAgency == null && store.draftRoom == null && store.cutdown == null)
    }

    @Test
    fun `starting a new dynasty drops the open offseason`() = runBlocking {
        val store = DynastyStore(temp.root)
        store.newDynasty(seed = 7L, into = 1)
        offseasonWithContractsOpen(store)

        store.newDynasty(seed = 11L, into = 2)

        assertNull("the new dynasty inherited the old one's contracts", store.contracts)
        assertTrue("a pause stayed open", store.freeAgency == null && store.draftRoom == null && store.cutdown == null)
    }
}

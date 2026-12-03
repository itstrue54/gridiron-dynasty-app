package com.example.nflsimtext.ui

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.season.DynastyEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hub's Where to go: every screen a GM needs, each once, each saying what it is for. */
class HubMenuTest {

    private val dynasty by lazy {
        val league = LeagueGenerator.generate(2026, 7L)
        DynastyEngine.start(league, 2026, 7L, league.teams.first().id)
    }

    @Test
    fun `every destination appears once and says what it is for`() {
        val all = hubSections(dynasty, tradesOpen = true, tradeCalls = 0, demands = 0).flatMap { it.items }
        assertEquals(all.map { it.tab }.distinct().size, all.size)
        all.forEach { assertTrue(it.title, it.detail.isNotBlank()) }
        // The screens new players could not find: all on the hub now.
        listOf(Tab.ROSTER, Tab.DEPTH, Tab.OFFSEASON, Tab.TRADES, Tab.MARKET, Tab.STANDINGS, Tab.SETTINGS, Tab.GLOSSARY)
            .forEach { tab -> assertTrue("$tab", all.any { it.tab == tab }) }
    }

    @Test
    fun `trades show only while the desk is open, with the calls counted`() {
        fun trades(open: Boolean, calls: Int) =
            hubSections(dynasty, open, calls, 0).flatMap { it.items }.firstOrNull { it.tab == Tab.TRADES }
        assertNull(trades(false, 2))
        assertEquals("2 calling", trades(true, 2)!!.badge)
        assertNull(trades(true, 0)!!.badge)
    }

    @Test
    fun `demands are counted, and last game waits for a game`() {
        val items = hubSections(dynasty, false, 0, demands = 3).flatMap { it.items }
        assertEquals("3", items.first { it.tab == Tab.DEMANDS }.badge)
        assertFalse(items.any { it.tab == Tab.GAME })
    }

    @Test
    fun `free agency and the draft room are a tap from the hub while they are open`() {
        val closed = hubSections(dynasty, false, 0, 0).flatMap { it.items }
        assertTrue(closed.any { it.tab == Tab.MARKET })
        assertFalse(closed.any { it.tab == Tab.FREE_AGENCY || it.tab == Tab.DRAFT })
        val spring = hubSections(dynasty, false, 0, 0, freeAgencyOpen = true).flatMap { it.items }
        assertEquals("Open", spring.first { it.tab == Tab.FREE_AGENCY }.badge)
        assertFalse("one way to the market at a time", spring.any { it.tab == Tab.MARKET })
        val draft = hubSections(dynasty, false, 0, 0, draftOpen = true)
        assertEquals(Tab.DRAFT, draft.first { it.title == "Add players" }.items.first().tab)
    }
}

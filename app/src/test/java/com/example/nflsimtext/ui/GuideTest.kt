package com.example.nflsimtext.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tutorial, Help and the tour: complete, and each tip shown only when what it points at is there. */
class GuideTest {

    @Test
    fun `a tip about a control waits for the control, and a tip about the screen does not`() {
        val none = tourSteps(Tab.HUB, emptySet())
        assertTrue(none.all { it.anchor == null })
        val all = tourSteps(Tab.HUB, setOf(TourAnchor.HUB_PLAY, TourAnchor.HUB_CALL, TourAnchor.BOTTOM_BAR))
        assertEquals(TOURS.getValue(Tab.HUB), all)
        assertTrue(tourSteps(Tab.SCHEDULE, setOf(TourAnchor.BOTTOM_BAR)).isEmpty())
    }

    @Test
    fun `every tip, page and help answer says something`() {
        TOURS.values.flatten().forEach { assertTrue(it.title, it.title.isNotBlank() && it.text.length > 20) }
        TUTORIAL.forEach { p -> assertTrue(p.title, p.points.isNotEmpty() && p.points.all { it.isNotBlank() }) }
        HELP.forEach { t -> assertTrue(t.title, t.entries.isNotEmpty() && t.entries.all { it.a.length > 20 }) }
        HELP.filter { it.goTo != null }.forEach { assertTrue(it.title, it.goLabel.isNotBlank()) }
    }

    @Test
    fun `every spotlight the tips name is one the app marks`() {
        val known = setOf(TourAnchor.HUB_PLAY, TourAnchor.HUB_CALL, TourAnchor.BOTTOM_BAR, TourAnchor.ROSTER_DEPTH, TourAnchor.LIVE_TAKE)
        TOURS.values.flatten().mapNotNull { it.anchor }.forEach { assertTrue(it, it in known) }
    }
}

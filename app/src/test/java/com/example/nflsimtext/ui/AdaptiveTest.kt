package com.example.nflsimtext.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which layout a window gets, by its width. */
class AdaptiveTest {

    @Test
    fun `phones upright are compact, phones on their side and open foldables medium, tablets expanded`() {
        assertEquals(Adaptive.Width.COMPACT, Adaptive.width(384))   // S24 Ultra upright
        assertEquals(Adaptive.Width.COMPACT, Adaptive.width(599))
        assertEquals(Adaptive.Width.MEDIUM, Adaptive.width(600))
        assertEquals(Adaptive.Width.MEDIUM, Adaptive.width(673))   // a book-style foldable open
        assertEquals(Adaptive.Width.EXPANDED, Adaptive.width(840))
        assertEquals(Adaptive.Width.EXPANDED, Adaptive.width(1280)) // a 10-inch tablet flat
    }

    @Test
    fun `the main tabs move to the side once the window is wider than a phone upright`() {
        assertFalse(Adaptive.sideRail(412))
        assertTrue(Adaptive.sideRail(600))
        assertTrue(Adaptive.sideRail(915))  // a phone on its side
    }

    @Test
    fun `a tip's card sits beside the side rail, where neither under nor over it has room`() {
        val h = 1000f
        val w = 2000f
        assertEquals(TourCardPlace.CENTER, tourCardPlace(null, null, null, h, w))
        assertEquals(TourCardPlace.BESIDE, tourCardPlace(0f, 1000f, 200f, h, w))     // the rail, full height
        assertEquals(TourCardPlace.CENTER, tourCardPlace(0f, 1000f, 2000f, h, w))    // tall and wide: no room beside
        assertEquals(TourCardPlace.BELOW, tourCardPlace(100f, 200f, 2000f, h, w))
        assertEquals(TourCardPlace.ABOVE, tourCardPlace(900f, 1000f, 2000f, h, w))   // the bottom bar
    }
}

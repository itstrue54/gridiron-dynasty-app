package com.example.nflsimtext.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The reads design: a just-played snap is told one stage at a time, then its result. */
class StageRevealTest {

    @Test
    fun `nothing but the first stage at the start`() {
        assertEquals(1, StageReveal.visible(total = 3, startedAtMs = 1_000, nowMs = 1_000, stepMs = 500, revealAll = false))
    }

    @Test
    fun `one more stage each step`() {
        assertEquals(2, StageReveal.visible(3, 1_000, 1_500, 500, false))
        assertEquals(3, StageReveal.visible(3, 1_000, 2_000, 500, false))
    }

    @Test
    fun `everything once revealAll`() {
        assertEquals(3, StageReveal.visible(3, 1_000, 1_000, 500, revealAll = true))
    }

    @Test
    fun `never more than total`() {
        assertEquals(3, StageReveal.visible(3, 1_000, 60_000, 500, false))
        assertEquals(0, StageReveal.visible(0, 1_000, 1_000, 500, false))
    }

    @Test
    fun `the result is the beat after the last stage`() {
        // Lines counted with the result: three stages and the result make four.
        assertEquals(false, StageReveal.resultShown(stages = 3, visible = 3))
        assertEquals(true, StageReveal.resultShown(stages = 3, visible = 4))
        assertEquals(true, StageReveal.resultShown(stages = 0, visible = StageReveal.visible(1, 0, 0, 500, false)))
        assertEquals(1_500L, StageReveal.resultAfterMs(stages = 3, stepMs = 500))
    }

    @Test
    fun `a play already told is not told again when its card comes back`() {
        // The card leaves the screen (a depth chart, another tab) and comes back later.
        val memory = RevealMemory()
        val play = "3rd & 4 - Reyes to Ortiz for 9"
        val first = memory.start(play, nowMs = 1_000)
        val back = memory.start(play, nowMs = 60_000)
        assertEquals(first, back)
        assertEquals(4, StageReveal.visible(4, back, 60_000, 500, revealAll = false))
        // A tap to show it all stays shown.
        val other = "1st & 10 - Inside zone for 3"
        memory.start(other, nowMs = 70_000)
        memory.showAll(other)
        assertTrue(memory.allShown(other))
        assertFalse(memory.allShown(play))
    }

    @Test
    fun `the memory keeps the most recent plays only`() {
        val memory = RevealMemory(capacity = 2)
        memory.start("a", 1); memory.start("b", 2); memory.start("c", 3)
        assertEquals(10L, memory.start("a", 10))
        assertEquals(3L, memory.start("c", 20))
    }

    @Test
    fun `the result is up once its stages' beats have passed, or a tap showed it all`() {
        // Three stages a beat apart from 1,000: the result line comes at 2,500.
        assertFalse(StageReveal.resultDue(stages = 3, startedAtMs = 1_000, nowMs = 2_499, stepMs = 500, allShown = false))
        assertTrue(StageReveal.resultDue(3, 1_000, 2_500, 500, false))
        assertTrue(StageReveal.resultDue(3, 1_000, 1_000, 500, allShown = true))
        assertTrue(StageReveal.resultDue(0, 1_000, 1_000, 500, false))
    }

    @Test
    fun `the board holds at the play being told until its result is up`() {
        // Twelve plays shown, the one being told is the 11th (index 10): the board
        // stands at its snap, so the score and the ball don't tell the ending first.
        assertEquals(10, StageReveal.boardShown(shown = 12, revealedAt = 10, revealing = true, resultUp = false))
        assertEquals(12, StageReveal.boardShown(12, 10, revealing = true, resultUp = true))
        assertEquals(12, StageReveal.boardShown(12, 10, revealing = false, resultUp = false))
        assertEquals(12, StageReveal.boardShown(12, null, revealing = true, resultUp = false))
    }

    @Test
    fun `in a called game only the snap he called is told in beats`() {
        // His call went to the line at log index 40: that snap is told in beats.
        assertTrue(StageReveal.isHisSnap(revealedAt = 40, calledAt = 40))
        // The other club's snap after it (he called offence only) shows whole.
        assertFalse(StageReveal.isHisSnap(revealedAt = 43, calledAt = 40))
        // Before his first call, nothing is his.
        assertFalse(StageReveal.isHisSnap(revealedAt = 3, calledAt = null))
        assertFalse(StageReveal.isHisSnap(revealedAt = null, calledAt = 40))
    }

    @Test
    fun `what waits on a result line goes as soon as a tap shows it all`() = kotlinx.coroutines.runBlocking {
        // Three stages a beat apart from 1,000: the result is due at 2,500, but a tap at 1,200 shows it all.
        var now = 1_000L
        var tapped = false
        StageReveal.awaitResult(stages = 3, startedAtMs = 1_000, stepMs = 500, allShown = { tapped },
            now = { now }, pause = { ms -> now += ms; if (now >= 1_200) tapped = true })
        assertTrue("released at $now", now < 1_400)
        // Untouched, it waits the beats out.
        now = 1_000L
        StageReveal.awaitResult(3, 1_000, 500, allShown = { false }, now = { now }, pause = { ms -> now += ms })
        assertTrue("released at $now", now >= 2_500)
    }

    @Test
    fun `a pending effect for one play is dropped when the next play comes`() = kotlinx.coroutines.runBlocking {
        val latest = LatestOnly()
        var fired = mutableListOf<Int>()
        val first = latest.launch(this) { kotlinx.coroutines.delay(10_000); fired += 1 }
        val second = latest.launch(this) { fired += 2 }
        second.join()
        assertTrue("the first play's effect still pending", first.isCancelled)
        assertEquals(listOf(2), fired)
    }
}

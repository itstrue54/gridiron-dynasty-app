package com.example.nflsimtext.audio

import com.nflsim.engine.narrative.CrowdCue
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CrowdSynthTest {

    private val synth = CrowdSynth()

    private fun peak(s: ShortArray) = s.maxOf { abs(it.toInt()) }
    private fun rms(s: ShortArray, from: Int, to: Int) = Math.sqrt((from until to).sumOf { (s[it].toDouble() * s[it]) } / (to - from))

    @Test fun `every cue renders sound that is loud enough and does not clip`() {
        CrowdCue.entries.forEach { cue ->
            val pcm = synth.render(cue, 1f)
            assertTrue("$cue has length", pcm.size > synth.rate / 2)
            assertTrue("$cue is audible: ${peak(pcm)}", peak(pcm) > 20_000)
            assertTrue("$cue stays inside 16 bits: ${peak(pcm)}", peak(pcm) < 32_767)
        }
    }

    @Test fun `level scales the loudness`() {
        val loud = peak(synth.render(CrowdCue.ROAR, 1f))
        val soft = peak(synth.render(CrowdCue.ROAR, 0.25f))
        assertTrue("$soft vs $loud", soft in (loud / 5)..(loud / 3))
        assertEquals("level 0 is silence", 0, peak(synth.render(CrowdCue.ROAR, 0f)))
    }

    @Test fun `the same cue renders the same samples`() {
        assertArrayEquals(synth.render(CrowdCue.BOO, 0.8f), synth.render(CrowdCue.BOO, 0.8f))
    }

    @Test fun `a roar builds then dies away, and the final win outlasts a cheer`() {
        val roar = synth.render(CrowdCue.ROAR, 1f)
        val start = rms(roar, 0, 800)
        val middle = rms(roar, synth.rate / 3, synth.rate / 3 + 4000)
        val end = rms(roar, roar.size - 4000, roar.size)
        assertTrue("it builds: $start -> $middle", middle > start * 3)
        assertTrue("it dies away: $middle -> $end", end < middle / 4)
        assertTrue(synth.render(CrowdCue.WIN, 1f).size > synth.render(CrowdCue.CHEER, 1f).size * 3)
    }

    @Test fun `the cues are different sounds`() {
        val a = synth.render(CrowdCue.BOO, 1f); val b = synth.render(CrowdCue.CHEER, 1f)
        val n = minOf(a.size, b.size)
        assertTrue((0 until n).count { a[it] != b[it] } > n / 2)
    }

    @Test fun `the bed loops without a seam`() {
        val bed = synth.bed()
        assertTrue(peak(bed) > 8_000)
        // The last sample and the first are neighbours in the loop: no jump bigger than the signal wanders.
        val jump = abs(bed.last().toInt() - bed.first().toInt())
        val typical = (1 until 2000).map { abs(bed[it].toInt() - bed[it - 1].toInt()) }.average()
        assertTrue("seam $jump vs typical $typical", jump < typical * 8 + 1500)
    }
}

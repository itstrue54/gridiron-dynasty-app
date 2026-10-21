package com.example.nflsimtext.audio

import com.nflsim.engine.narrative.CrowdCue
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/**
 * A crowd, made from nothing: filtered noise for the air of a stadium and a
 * handful of detuned, vibrato'd voices through a vowel-ish filter for the
 * human part. No recordings, so nothing to license and nothing to ship; the
 * app plays what this renders (CrowdAudio). Pure Kotlin, 16-bit mono, and
 * deterministic: the same cue renders the same samples.
 */
class CrowdSynth(val rate: Int = RATE) {

    /** The cue as 16-bit samples, peaking at [level] (0..1) of full scale. */
    fun render(cue: CrowdCue, level: Float): ShortArray {
        val buf = when (cue) {
            CrowdCue.ROAR -> roar(2.8f, low = 700f, high = 1500f, voices = 14, pitch = 230f, punch = 1.0f)
            CrowdCue.CHEER -> roar(1.6f, low = 1000f, high = 1900f, voices = 9, pitch = 300f, punch = 0.8f)
            CrowdCue.GROAN -> groan(2.0f)
            CrowdCue.BOO -> boo(2.4f)
            CrowdCue.MURMUR -> murmur(1.3f)
            CrowdCue.GASP -> gasp(1.0f)
            CrowdCue.WIN -> win()
            CrowdCue.LOSS -> loss()
        }
        return toPcm(buf, level)
    }

    /** A bed of crowd air that loops without a seam. */
    fun bed(seconds: Float = 4f): ShortArray {
        val fade = (0.5f * rate).toInt()
        val n = (seconds * rate).toInt()
        val rng = Rng(0xBEDL)
        val raw = FloatArray(n + fade)
        val air = noiseLayer(n + fade, rng, 450f, 450f, 0.9f)
        val hum = noiseLayer(n + fade, rng.fork(1), 1100f, 1100f, 0.7f)
        val swell = slowNoise(n + fade, rng.fork(2), 0.25f)
        for (i in raw.indices) raw[i] = (air[i] * 0.8f + hum[i] * 0.35f) * (0.75f + 0.25f * swell[i])
        // Crossfade the tail into the head so the loop has no click.
        val out = FloatArray(n)
        for (i in 0 until n) out[i] = raw[i]
        for (i in 0 until fade) {
            val w = i / fade.toFloat()
            out[i] = raw[i] * w + raw[n + i] * (1f - w)
        }
        return toPcm(out, 0.5f)
    }

    // --- cues ----------------------------------------------------------

    private fun roar(seconds: Float, low: Float, high: Float, voices: Int, pitch: Float, punch: Float): FloatArray {
        val n = samples(seconds)
        val rng = Rng(0xA0A1L + voices)
        val air = noiseLayer(n, rng, low, high, 0.8f, sweepSeconds = 0.7f)
        val crowd = voiceLayer(n, rng.fork(3), pitch, pitch * 1.25f, voices, spread = 0.09f, vibratoHz = 5.5f, vibrato = 0.02f,
            formant = (low + high) / 2f * 0.8f, formantQ = 1.2f)
        val buf = FloatArray(n) { air[it] * 0.9f + crowd[it] * 0.55f }
        return shaped(buf, rng.fork(4), attack = 0.12f, hold = 0.35f * punch + 0.2f, decay = seconds * 0.45f, flutter = 0.22f)
    }

    private fun groan(seconds: Float): FloatArray {
        val n = samples(seconds)
        val rng = Rng(0x6120AL)
        val voice = voiceLayer(n, rng, 330f, 170f, 12, spread = 0.07f, vibratoHz = 4.5f, vibrato = 0.03f, formant = 520f, formantQ = 1.6f)
        val air = noiseLayer(n, rng.fork(1), 600f, 400f, 0.9f, sweepSeconds = seconds)
        return shaped(FloatArray(n) { voice[it] * 0.8f + air[it] * 0.4f }, rng.fork(2), attack = 0.2f, hold = 0.4f, decay = seconds * 0.5f, flutter = 0.15f)
    }

    private fun boo(seconds: Float): FloatArray {
        val n = samples(seconds)
        val rng = Rng(0xB00L)
        val voice = voiceLayer(n, rng, 165f, 150f, 16, spread = 0.06f, vibratoHz = 3.2f, vibrato = 0.045f, formant = 360f, formantQ = 2.2f)
        val air = noiseLayer(n, rng.fork(1), 500f, 500f, 1.0f)
        return shaped(FloatArray(n) { voice[it] * 0.9f + air[it] * 0.3f }, rng.fork(2), attack = 0.3f, hold = 1.0f, decay = seconds * 0.35f, flutter = 0.3f)
    }

    private fun gasp(seconds: Float): FloatArray {
        val n = samples(seconds)
        val rng = Rng(0x6A5FL)
        val air = noiseLayer(n, rng, 900f, 2200f, 0.7f, sweepSeconds = 0.25f)
        return shaped(air, rng.fork(1), attack = 0.06f, hold = 0.15f, decay = seconds * 0.6f, flutter = 0.1f)
    }

    private fun murmur(seconds: Float): FloatArray {
        val n = samples(seconds)
        val rng = Rng(0x30B30L)
        val air = noiseLayer(n, rng, 500f, 700f, 0.9f, sweepSeconds = seconds)
        return shaped(air, rng.fork(1), attack = 0.3f, hold = 0.3f, decay = seconds * 0.5f, flutter = 0.25f)
    }

    /** The final whistle, home side ahead: a roar, and the roar swelling again. */
    private fun win(): FloatArray {
        val seconds = 6.5f
        val n = samples(seconds)
        val out = FloatArray(n)
        listOf(0f to 1.0f, 0.9f to 0.9f, 2.0f to 0.7f).forEach { (at, gain) ->
            val burst = roar(3.2f, 800f, 1700f, 16, 240f, 1.0f)
            val start = samples(at)
            for (i in burst.indices) if (start + i < n) out[start + i] += burst[i] * gain
        }
        return out
    }

    /** The final whistle, home side behind: a long groan, and the stadium emptying into murmur. */
    private fun loss(): FloatArray {
        val seconds = 5f
        val n = samples(seconds)
        val out = FloatArray(n)
        val groan = groan(2.2f)
        for (i in groan.indices) out[i] += groan[i]
        val tail = murmur(3.5f)
        val start = samples(1.2f)
        for (i in tail.indices) if (start + i < n) out[start + i] += tail[i] * 0.7f
        return out
    }

    // --- building blocks -----------------------------------------------

    private fun samples(seconds: Float) = (seconds * rate).toInt()

    /** Band-passed noise whose centre moves from [from] to [to] over [sweepSeconds]. */
    private fun noiseLayer(n: Int, rng: Rng, from: Float, to: Float, q: Float, sweepSeconds: Float = 0.5f): FloatArray {
        val out = FloatArray(n)
        val band = Band()
        val sweep = max(1, samples(sweepSeconds))
        for (i in 0 until n) {
            val fc = from + (to - from) * (i.toFloat() / sweep).coerceAtMost(1f)
            out[i] = band.step(rng.next(), coef(fc), 1f / q) * 2.2f
        }
        return out
    }

    /**
     * Voices: [voices] sawtooth oscillators, detuned within [spread] of the
     * pitch gliding from [f0] to [f1], each with its own vibrato, through a
     * formant filter so they read as a vowel and not a buzz.
     */
    private fun voiceLayer(
        n: Int, rng: Rng, f0: Float, f1: Float, voices: Int, spread: Float,
        vibratoHz: Float, vibrato: Float, formant: Float, formantQ: Float,
    ): FloatArray {
        val phase = FloatArray(voices) { rng.next() * 0.5f + 0.5f }
        val detune = FloatArray(voices) { 1f + rng.next() * spread }
        val rate1 = FloatArray(voices) { vibratoHz * (0.8f + 0.4f * (rng.next() * 0.5f + 0.5f)) }
        val band = Band()
        val band2 = Band()
        val out = FloatArray(n)
        for (i in 0 until n) {
            val t = i.toFloat() / rate
            val glide = f0 + (f1 - f0) * (i.toFloat() / n)
            var sum = 0f
            for (v in 0 until voices) {
                val wobble = 1f + vibrato * sin(2.0 * PI * rate1[v] * t + v).toFloat()
                phase[v] += glide * detune[v] * wobble / rate
                if (phase[v] >= 1f) phase[v] -= 1f
                sum += 2f * phase[v] - 1f
            }
            val x = sum / voices
            out[i] = band2.step(band.step(x, coef(formant), 1f / formantQ), coef(formant * 2.2f), 1f / 1.5f) * 2.5f
        }
        return out
    }

    /** Slow random wander in 0..1, [hz] fast: what makes a crowd breathe. */
    private fun slowNoise(n: Int, rng: Rng, hz: Float): FloatArray {
        val out = FloatArray(n)
        val a = (2.0 * PI * hz / rate).toFloat().coerceAtMost(0.5f)
        var y = 0f
        for (i in 0 until n) { y += a * (rng.next() - y); out[i] = (y * 6f).coerceIn(-1f, 1f) * 0.5f + 0.5f }
        return out
    }

    /** An attack, a hold and an exponential decay, with the crowd's flutter on top. */
    private fun shaped(buf: FloatArray, rng: Rng, attack: Float, hold: Float, decay: Float, flutter: Float): FloatArray {
        val wander = slowNoise(buf.size, rng, 6f)
        val k = 3.5f / decay
        for (i in buf.indices) {
            val t = i.toFloat() / rate
            val env = when {
                t < attack -> t / attack
                t < attack + hold -> 1f
                else -> exp(-k * (t - attack - hold))
            }
            buf[i] *= env * (1f - flutter + flutter * 2f * wander[i])
        }
        return buf
    }

    private fun toPcm(buf: FloatArray, level: Float): ShortArray {
        var peak = 0f
        for (x in buf) peak = max(peak, kotlin.math.abs(x))
        val gain = if (peak > 0f) level.coerceIn(0f, 1f) * 0.9f / peak else 0f
        return ShortArray(buf.size) { (buf[it] * gain * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort() }
    }

    /** The state-variable filter's frequency coefficient. */
    private fun coef(hz: Float): Float = (2.0 * sin(PI * hz.coerceIn(20f, rate / 2.5f) / rate)).toFloat()

    /** A state-variable band-pass: stable across the sweeps used here. */
    private class Band {
        private var lp = 0f
        private var bp = 0f
        fun step(x: Float, f: Float, damping: Float): Float {
            val hp = x - lp - damping * bp
            bp += f * hp
            lp += f * bp
            return bp
        }
    }

    /** A tiny deterministic generator: a crowd that sounds the same every time. */
    private class Rng(seed: Long) {
        private var s = if (seed == 0L) 0x9E3779B97F4A7C15uL.toLong() else seed * 0x9E3779B97F4A7C15uL.toLong()
        fun next(): Float {
            s = s xor (s shl 13); s = s xor (s ushr 7); s = s xor (s shl 17)
            return ((s ushr 11).toDouble() / (1L shl 53).toDouble()).toFloat() * 2f - 1f
        }
        fun fork(tag: Int) = Rng(s + tag * 0x2545F4914F6CDD1DL)
    }

    companion object {
        const val RATE = 22_050
    }
}

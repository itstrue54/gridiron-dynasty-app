package com.example.nflsimtext.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.nflsimtext.R
import com.nflsim.engine.narrative.CrowdCue
import com.nflsim.engine.narrative.CrowdReaction
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** How loud the crowd is allowed to be, whatever the stadium. */
enum class CrowdVolume(val label: String, val gain: Float) {
    OFF("off", 0f), LOW("low", 0.4f), NORMAL("normal", 0.7f), LOUD("loud", 1f);

    fun next(): CrowdVolume = entries[(ordinal + 1) % entries.size]
}

/** The player's crowd setting, in the same preferences file as the theme and the haptics. */
object CrowdSound {
    private const val PREFS = "call_sheet"
    private const val KEY = "crowd_volume"

    /** Read by the screens; changing it changes what they play. */
    var volume by mutableStateOf(CrowdVolume.NORMAL)
        private set
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        volume = CrowdVolume.entries.firstOrNull { it.name == saved } ?: CrowdVolume.NORMAL
    }

    fun set(context: Context, to: CrowdVolume) {
        volume = to
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, to.name).apply()
    }
}

/**
 * Plays the crowd: real stadium recordings (res/raw/crowd_*, see
 * docs/AUDIO-CREDITS.md), a one-shot for each reaction on top of a looping
 * stadium bed whose level the game sets. Where a cue has more than one take
 * they take turns, so a second touchdown does not sound like the first. A
 * cue whose recording has not finished loading falls back to the synthesized
 * crowd (CrowdSynth). Everything is quiet when the player turns the crowd off.
 */
class CrowdAudio private constructor(context: Context) {

    private val app = context.applicationContext
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val pool = SoundPool.Builder().setMaxStreams(MAX_AT_ONCE).setAudioAttributes(attributes).build()
    private val takes: Map<CrowdCue, List<Int>> = TAKES.mapValues { (_, ids) -> ids.map { pool.load(app, it, 1) } }
    private val ready = ConcurrentHashMap.newKeySet<Int>()
    private val turn = ConcurrentHashMap<CrowdCue, Int>()
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "crowd-audio").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val synth = CrowdSynth()
    private val rendered = ConcurrentHashMap<CrowdCue, ShortArray>()
    private var bed: MediaPlayer? = null
    private var bedLevel = 0f

    init {
        pool.setOnLoadCompleteListener { _, id, status -> if (status == 0) ready += id }
    }

    /** One reaction, as loud as it is and as the player allows; null or off plays nothing. */
    fun play(reaction: CrowdReaction?) {
        val gain = CrowdSound.volume.gain
        if (reaction == null || gain <= 0f) return
        val volume = (reaction.level * gain).coerceIn(0f, 1f)
        val options = takes[reaction.cue].orEmpty().filter { it in ready }
        if (options.isNotEmpty()) {
            val n = turn.merge(reaction.cue, 1, Int::plus)!!
            pool.play(options[n % options.size], volume, volume, 1, 0, 1f)
        } else {
            synthesized(reaction.cue, volume)
        }
    }

    /** The air under the game, 0..1; 0 stops it. */
    fun bed(level: Float) {
        bedLevel = level
        main.post {
            runCatching {
                val volume = (CrowdSound.volume.gain * bedLevel * BED_SCALE).coerceIn(0f, 1f)
                if (volume <= 0f) { stopBed(); return@post }
                val player = bed ?: MediaPlayer.create(app, R.raw.crowd_bed)?.also {
                    it.setAudioAttributes(attributes)
                    it.isLooping = true
                    it.start()
                    bed = it
                } ?: return@post
                player.setVolume(volume, volume)
            }.onFailure { Log.w(TAG, "crowd bed failed", it) }
        }
    }

    /** Everything quiet: a screen has gone, or the app has. */
    fun hush() {
        bedLevel = 0f
        main.post { stopBed() }
        pool.autoPause()
    }

    private fun stopBed() {
        bed?.let { runCatching { it.stop() }; it.release() }
        bed = null
    }

    /** The made crowd, for a cue with no recording ready yet. */
    private fun synthesized(cue: CrowdCue, volume: Float) {
        worker.execute {
            runCatching {
                val pcm = rendered.getOrPut(cue) { synth.render(cue, 1f) }
                val t = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(synth.rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                t.write(pcm, 0, pcm.size)
                t.setVolume(volume)
                t.play()
                main.postDelayed({ runCatching { t.stop() }; t.release() }, pcm.size * 1000L / synth.rate + 150)
            }.onFailure { Log.w(TAG, "synthesized crowd failed", it) }
        }
    }

    companion object {
        private const val TAG = "CrowdAudio"
        private const val MAX_AT_ONCE = 3
        /** The bed sits well under the reactions. */
        private const val BED_SCALE = 0.45f

        /** The recordings for each cue, taken in turn. */
        private val TAKES = mapOf(
            CrowdCue.ROAR to listOf(R.raw.crowd_roar_1, R.raw.crowd_roar_2),
            CrowdCue.CHEER to listOf(R.raw.crowd_cheer_1, R.raw.crowd_cheer_2),
            CrowdCue.GROAN to listOf(R.raw.crowd_groan),
            CrowdCue.BOO to listOf(R.raw.crowd_boo_1, R.raw.crowd_boo_2),
            CrowdCue.GASP to listOf(R.raw.crowd_gasp),
            CrowdCue.MURMUR to listOf(R.raw.crowd_murmur),
            CrowdCue.WIN to listOf(R.raw.crowd_win),
            CrowdCue.LOSS to listOf(R.raw.crowd_loss),
        )

        @Volatile private var instance: CrowdAudio? = null
        fun get(context: Context): CrowdAudio = instance ?: synchronized(this) {
            instance ?: CrowdAudio(context).also { instance = it }
        }
    }
}

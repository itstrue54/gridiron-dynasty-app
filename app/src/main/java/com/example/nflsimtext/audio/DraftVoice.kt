package com.example.nflsimtext.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nflsim.engine.narrative.DraftCommentary
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** The player's draft-night commentary setting, in the same preferences file as the crowd's. */
object CommentaryVoice {
    private const val PREFS = "call_sheet"
    private const val KEY = "commentary_voice"

    /** Whether draft night is read aloud. Read by the screens. */
    var on by mutableStateOf(true)
        private set
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        on = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)
    }

    fun set(context: Context, to: Boolean) {
        on = to
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, to).apply()
    }
}

/**
 * Draft night read aloud from recorded clips (SPEC 8.5): a male
 * commentator's recordings of every slot, round, club, position and analyst
 * line, played one after another - "With the seventh pick in the draft," /
 * "the Boston Colonials select" / "a wide receiver." The clips ship with the
 * app in `assets/draft_voice/`, so nothing needs a network.
 *
 * A clip that is missing is skipped - a club of the user's own rosters
 * falls back to [DraftCommentary.ANY_CLUB_CLIP] - and nothing is heard when
 * the player has turned commentary off or the crowd is off.
 */
class DraftVoice(context: Context) {

    private val app = context.applicationContext
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val available: Set<String> = runCatching { app.assets.list(DIR)?.toSet() }.getOrNull().orEmpty()
    @Volatile private var playing: MediaPlayer? = null

    /** Whether anything will be heard: commentary on, the crowd not off, and the clips there. */
    val audible: Boolean get() = available.isNotEmpty() && CommentaryVoice.on && CrowdSound.volume != CrowdVolume.OFF

    /** The file that says [key], or the stand-in for a club with no recording. */
    private fun file(key: String): String? = when {
        "$key$EXT" in available -> "$key$EXT"
        key.startsWith("club_") && "${DraftCommentary.ANY_CLUB_CLIP}$EXT" in available -> "${DraftCommentary.ANY_CLUB_CLIP}$EXT"
        else -> null
    }

    /** Plays [keys] in order and returns when the last has finished, or at once if nothing would be heard. */
    suspend fun play(keys: List<String>) {
        if (!audible) return
        for (key in keys) play(file(key) ?: continue)
    }

    private suspend fun play(name: String) {
        withTimeoutOrNull(CLIP_LIMIT_MS) {
            suspendCancellableCoroutine { cont ->
                val player = runCatching {
                    MediaPlayer().apply {
                        setAudioAttributes(attributes)
                        app.assets.openFd("$DIR/$name").use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                        setVolume(VOICE_GAIN, VOICE_GAIN)
                        prepare()
                    }
                }.onFailure { Log.w(TAG, "could not play $name", it) }.getOrNull()
                if (player == null) { cont.resume(Unit); return@suspendCancellableCoroutine }
                val done = {
                    if (playing === player) playing = null
                    runCatching { player.release() }
                    if (cont.isActive) cont.resume(Unit)
                }
                player.setOnCompletionListener { done() }
                player.setOnErrorListener { _, _, _ -> done(); true }
                cont.invokeOnCancellation { runCatching { player.stop() }; done() }
                playing = player
                player.start()
            }
        }
    }

    /** Quiet now. */
    fun stop() {
        playing?.let { runCatching { it.stop(); it.release() } }
        playing = null
    }

    /** Done with the voice for good. */
    fun shutdown() = stop()

    companion object {
        private const val TAG = "DraftVoice"
        /** Where the clips are, and what they are. */
        const val DIR = "draft_voice"
        const val EXT = ".ogg"
        /** The longest any one clip should take, in case the player never reports back. */
        private const val CLIP_LIMIT_MS = 9_000L
        /** The voice sits over the crowd. */
        private const val VOICE_GAIN = 1f
    }
}

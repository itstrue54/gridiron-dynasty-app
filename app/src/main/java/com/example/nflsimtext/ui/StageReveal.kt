package com.example.nflsimtext.ui

import kotlinx.coroutines.launch

/**
 * A just-played snap told one stage at a time (the reads design): the
 * pre-snap read, the audible, the reads, then the result line.
 */
object StageReveal {

    /** How many of [total] stage lines show [nowMs] after the reveal began, a line every [stepMs]. */
    fun visible(total: Int, startedAtMs: Long, nowMs: Long, stepMs: Long, revealAll: Boolean): Int {
        if (total <= 0) return 0
        if (revealAll) return total
        val steps = ((nowMs - startedAtMs).coerceAtLeast(0) / stepMs.coerceAtLeast(1)).toInt()
        return (1 + steps).coerceAtMost(total)
    }

    /**
     * Whether the result line shows, [visible] counting the lines with the
     * result last ([visible] of `stages + 1`): it comes the beat after the
     * last stage, and its edge, the crowd and the haptics wait for it.
     */
    fun resultShown(stages: Int, visible: Int): Boolean = visible > stages

    /** How long after the reveal begins the result line shows. */
    fun resultAfterMs(stages: Int, stepMs: Long): Long = stages * stepMs

    /** Whether a play's result line is up: its [stages]' beats have passed since [startedAtMs], or a tap showed it all. */
    fun resultDue(stages: Int, startedAtMs: Long, nowMs: Long, stepMs: Long, allShown: Boolean): Boolean =
        allShown || nowMs - startedAtMs >= resultAfterMs(stages, stepMs)

    /**
     * How many plays the scoreboard and the field count: [shown], or - while
     * the play at [revealedAt] is still being told - only those before it, so
     * the board stands at its snap and the score, the ball and the banner
     * don't give the ending away before its result line.
     */
    fun boardShown(shown: Int, revealedAt: Int?, revealing: Boolean, resultUp: Boolean): Int =
        if (revealing && !resultUp && revealedAt != null) revealedAt else shown

    /**
     * In a called game, whether the last play ([revealedAt]) is the snap he
     * called ([calledAt], LiveGame): only that one is told in beats. The other
     * club's snaps that ran since show whole.
     */
    fun isHisSnap(revealedAt: Int?, calledAt: Int?): Boolean = revealedAt != null && revealedAt == calledAt

    /**
     * Waits until a play's result line is up - its [stages]' beats passed
     * since [startedAtMs], or a tap showed it all ([allShown]) - for what
     * waits on it: the crowd, the haptics, the score's flourish. A tap
     * releases them at once rather than after the beats it skipped.
     */
    suspend fun awaitResult(
        stages: Int, startedAtMs: Long, stepMs: Long, allShown: () -> Boolean,
        now: () -> Long = System::currentTimeMillis,
        pause: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    ) {
        while (!resultDue(stages, startedAtMs, now(), stepMs, allShown())) pause(POLL_MS)
    }

    /** How often what waits on a result line looks again. */
    const val POLL_MS = 100L
}

/**
 * When each recent play's reveal began, and whether a tap showed it all,
 * kept outside the card. The Last play card leaves composition when the
 * in-game depth chart or roster opens or the user changes tab, and state
 * remembered in it would start the reveal over when it came back; read from
 * here, a play already told shows as told. Plays are keyed by their log
 * line; only the most recent [capacity] are kept.
 */
class RevealMemory(private val capacity: Int = 64) {
    private class Entry(val startedAtMs: Long, var all: Boolean = false)

    private val entries = object : LinkedHashMap<Any, Entry>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Any, Entry>?) = size > capacity
    }

    /** When [play]'s reveal began: [nowMs] the first time it is shown, the same time ever after. */
    @Synchronized
    fun start(play: Any, nowMs: Long): Long = entries.getOrPut(play) { Entry(nowMs) }.startedAtMs

    /** A tap showed [play] whole. */
    @Synchronized
    fun showAll(play: Any) { entries[play]?.all = true }

    @Synchronized
    fun allShown(play: Any): Boolean = entries[play]?.all == true

    companion object {
        /** The app's: the card reads this, so a play is told once however often it is shown. */
        val app = RevealMemory()
    }
}

/**
 * One pending effect at a time: launching the next cancels the last, so a
 * haptic still waiting on play N's result never fires once play N+1 is up.
 */
class LatestOnly {
    private var job: kotlinx.coroutines.Job? = null

    fun launch(scope: kotlinx.coroutines.CoroutineScope, block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit): kotlinx.coroutines.Job {
        job?.cancel()
        return scope.launch(block = block).also { job = it }
    }
}

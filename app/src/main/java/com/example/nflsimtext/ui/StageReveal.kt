package com.example.nflsimtext.ui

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
}

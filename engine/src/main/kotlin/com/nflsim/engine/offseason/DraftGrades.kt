package com.nflsim.engine.offseason

import com.nflsim.engine.model.Player
import com.nflsim.engine.ratings.Scouting
import com.nflsim.engine.ratings.ScoutingLens
import com.nflsim.engine.ratings.SchemeFitGrade
import com.nflsim.engine.ratings.overall
import com.nflsim.engine.tuning.TuningTable

/**
 * A pick's grade, the way the morning-after columns give one: value against
 * where the league had him, with credit for a need filled and a fit to the
 * club's scheme. Judged on what the league could see - its boards, a
 * scouting read of the class - never on what a prospect truly is.
 */
object DraftGrades {

    /** One pick's grade: its letter and score, where the boards had him, and what moved it. */
    data class Grade(
        val letter: String,
        val score: Float,
        val overallPick: Int,
        /** Where the league's boards had him, 1 the best. */
        val consensusRank: Int,
        val need: Float,
        val fit: Float,
        val position: String,
        /** Where the boards had him against where he went, smoothed as the score is: above 1 is value. */
        val value: Float = 1f,
    ) {
        /** Why, in a line: value or reach, the need, the fit. */
        val why: String get() = buildList {
            // The words read the value as the grade does: seven spots early is a reach at pick 10, not at pick 200.
            add(
                when {
                    value >= 1f + WORDING_MARGIN -> "Ranked ${ordinal(consensusRank)} on the league's boards, taken ${ordinal(overallPick)}: value"
                    value <= 1f - WORDING_MARGIN -> "Ranked ${ordinal(consensusRank)} on the league's boards, taken ${ordinal(overallPick)}: a reach"
                    else -> "Taken about where the league's boards had him (${ordinal(consensusRank)})"
                },
            )
            when {
                need >= 0.6f -> add("fills a need at $position")
                need <= 0.25f -> add("a position the club was deep at")
            }
            add("scheme fit ${SchemeFitGrade.letter(fit)}")
        }.joinToString(", ") + "."
    }

    /**
     * The league's board: the class in the order a department of
     * `draftGradeConsensusDept`, watching it whole, would put it - each
     * prospect's rank, 1 the best.
     */
    fun consensus(prospects: List<Player>, ai: TuningTable.Ai, scouting: TuningTable.Scouting): Map<Int, Int> =
        prospects.sortedWith(compareByDescending<Player> { p ->
            ScoutingLens.of(
                p.id.v, CONSENSUS_VIEWER,
                Scouting.prospect(p.id.v, p.position, ai.draftGradeConsensusDept, emptySet(), scouting) * ai.draftScoutingConfidence,
                scouting,
            ).view(overall(p)).point
        }.thenBy { it.id.v }).mapIndexed { i, p -> p.id.v to i + 1 }.toMap()

    /** A pick at [overallPick] of a man the boards had at [rank], for a club with [need] there and [fit] to its scheme. */
    fun grade(overallPick: Int, rank: Int, need: Float, fit: Float, position: String, ai: TuningTable.Ai): Grade {
        val k = ai.draftGradeSmoothing
        val value = (overallPick + k) / (rank + k)
        val score = value * (1f + ai.draftGradeNeedWeight * (need - 0.5f) + ai.draftGradeFitWeight * (fit - 0.5f))
        return Grade(letter(score, ai), score, overallPick, rank, need, fit, position, value)
    }

    /** A class's grade: its picks' scores, the earlier ones counting for more, as a letter. */
    fun classGrade(grades: List<Grade>, ai: TuningTable.Ai): String? {
        if (grades.isEmpty()) return null
        val weights = grades.map { 1f / (it.overallPick + ai.draftGradeSmoothing) }
        val score = grades.zip(weights).sumOf { (g, w) -> (g.score * w).toDouble() } / weights.sum()
        return letter(score.toFloat(), ai)
    }

    private val LETTERS = listOf("A+", "A", "A-", "B+", "B", "B-", "C+", "C", "C-", "D")

    private fun letter(score: Float, ai: TuningTable.Ai): String =
        ai.draftGradeBands.zip(LETTERS).firstOrNull { (bar, _) -> score >= bar }?.second ?: "F"

    /** How far from even a pick's value must be for its line to call it value or a reach. */
    private const val WORDING_MARGIN = 0.1f

    /** The viewer the league's boards read the class as: nobody's own club. */
    private const val CONSENSUS_VIEWER = 0

    private fun ordinal(n: Int): String {
        val suffix = if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
        return "$n$suffix"
    }
}

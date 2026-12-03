package com.nflsim.engine.offseason

import com.nflsim.engine.model.Coach
import com.nflsim.engine.model.Player
import com.nflsim.engine.narrative.TemplateBook
import com.nflsim.engine.rng.SplitMixRng
import kotlin.math.roundToInt

/**
 * A prospect interviewed by the user's club before the draft (SPEC 4.6,
 * 8.5): what a sit-down learns that tape and the combine cannot - how hard
 * he works, how he takes coaching, how quickly he thinks, how big his ego
 * is - and from that, his compatibility with this club: its head coach and
 * its scheme. Lines from `narrative/draft.json`.
 *
 * An interview is a read, not the truth. Each trait is heard with an error
 * of its own (`ERROR`), fixed for the man and the club, so a club that
 * misjudges a man in the room misjudges him every time it looks back at
 * its notes. Compatibility is worked out from those reads, never from the
 * true traits.
 *
 * A club has [SLOTS] interviews a draft. Nothing here moves a rating, a
 * board or a pick; the error comes from a stream of its own split from the
 * league seed by the year, the man and the club.
 */
object DraftInterview {

    /** Interviews a club has a draft. */
    const val SLOTS = 10
    /** How far an interview may misjudge a trait, one standard deviation on its 0..100 scale. */
    const val ERROR = 7f
    /** Ego from here clashes with a strict head coach. */
    const val EGO_CLASH_FROM = 60
    /** How hard a clash bites at the strictest coach, per point of ego past [EGO_CLASH_FROM]. */
    const val CLASH_WEIGHT = 0.5f
    /** A trait read at or above this is a strength, under [LOW_UNDER] a concern. */
    const val HIGH_FROM = 65
    const val LOW_UNDER = 40

    /** How much of compatibility each part makes. */
    private const val W_COACHABLE = 0.25f
    private const val W_WORK = 0.25f
    private const val W_IQ = 0.20f
    private const val W_FIT = 0.30f

    /** A question, his answer, and the trait it read. */
    data class Answer(val question: String, val answer: String, val trait: String, val read: Int)

    /** What the club took away from the room. */
    data class Result(
        val playerId: Int,
        /** 0..99: how well he would sit with this coach in this scheme. */
        val compatibility: Int,
        val answers: List<Answer>,
    ) {
        val letter: String get() = letter(compatibility)
    }

    private val book = TemplateBook("/narrative/draft.json")

    /**
     * The interview of [p] by the club [clubId], whose head coach is [coach]
     * and whose scheme fits him [fit] (0..1).
     */
    fun of(p: Player, clubId: Int, coach: Coach, fit: Float, seed: Long, year: Int): Result {
        val rng = SplitMixRng(seed).split("interview|$year|${p.id.v}|$clubId")
        val t = p.traits
        fun heard(trueValue: Int) = (trueValue + rng.gaussian(0f, ERROR)).roundToInt().coerceIn(0, 99)
        val work = heard(t.workEthic)
        val coachable = heard(t.coachability)
        val iq = heard(t.footballIq)
        val ego = heard(t.ego)
        val fitScore = ((fit - 0.5f) / 0.5f * 100f).coerceIn(0f, 100f)
        val clash = (ego - EGO_CLASH_FROM).coerceAtLeast(0) * coach.ratings.discipline / 100f * CLASH_WEIGHT
        val compatibility = (W_COACHABLE * coachable + W_WORK * work + W_IQ * iq + W_FIT * fitScore - clash)
            .roundToInt().coerceIn(0, 99)
        fun answer(trait: String, read: Int): Answer {
            val band = when {
                read >= HIGH_FROM -> "high"
                read < LOW_UNDER -> "low"
                else -> "mid"
            }
            val words = SplitMixRng(seed).split("interview|$year|${p.id.v}|$trait")
            return Answer(
                question = book.templates.getValue("interview.q.$trait").first(),
                answer = book.write("interview.$trait.$band", words),
                trait = trait, read = read,
            )
        }
        return Result(p.id.v, compatibility, listOf(
            answer("work", work), answer("coach", coachable), answer("iq", iq), answer("ego", ego),
        ))
    }

    /** A compatibility as a letter. */
    fun letter(compatibility: Int): String = when {
        compatibility >= 70 -> "A"
        compatibility >= 60 -> "B"
        compatibility >= 50 -> "C"
        compatibility >= 40 -> "D"
        else -> "F"
    }
}

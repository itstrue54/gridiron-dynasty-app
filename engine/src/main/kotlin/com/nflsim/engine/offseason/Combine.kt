package com.nflsim.engine.offseason

import com.nflsim.engine.model.Player
import com.nflsim.engine.model.Position
import com.nflsim.engine.model.RatingId
import com.nflsim.engine.narrative.TemplateBook
import com.nflsim.engine.rng.SplitMixRng
import kotlin.math.roundToInt

/**
 * The scouting combine (SPEC 8.5): the class measured in six drills before
 * the draft, the same numbers for every club.
 *
 * A drill measures a man's body, so each result is read from his true
 * physical ratings - speed for the 40, strength for the bench, jumping
 * for the vertical - against his position's typical result, since ratings
 * are relative to a position, with a stopwatch's worth of noise. The best prospects do
 * not all run: a few let their tape speak, save the 40 for their pro day,
 * or nurse a hamstring. Quarterbacks, kickers, punters and snappers do not
 * bench. Only the top of the class is invited; the rest are measured at
 * their pro days, which the league does not see.
 *
 * Measurements only. Nothing here moves a rating, a board or a pick, and
 * the noise and the absences come from a stream of their own, split from
 * the league seed by the year and the man, so the numbers are the same
 * however often they are read. The scales are not simulation
 * coefficients: they translate ratings into the units a combine reports.
 */
object Combine {

    /** The six drills, as a combine reports them. */
    enum class Drill(val label: String, val short: String, val lowerIsBetter: Boolean) {
        FORTY("40-yard dash", "40", true),
        BENCH("Bench press (225 lb)", "Bench", false),
        VERTICAL("Vertical jump", "Vert", false),
        BROAD("Broad jump", "Broad", false),
        THREE_CONE("3-cone drill", "Cone", true),
        SHUTTLE("20-yard shuttle", "Shuttle", true),
    }

    /** Why a man has no number in a drill he could have run. */
    enum class Absence(val key: String) {
        TAPE("tape"), PRO_DAY("pro_day"), HAMSTRING("hamstring"), UNINVITED("uninvited"),
    }

    /** One man's combine: his numbers, and why any are missing. */
    data class Workout(
        val playerId: Int,
        val results: Map<Drill, Float>,
        val absence: Absence? = null,
    ) {
        val invited: Boolean get() = absence != Absence.UNINVITED
        /** The drills he could have done and did not. */
        val skipped: Set<Drill> get() = when (absence) {
            null -> emptySet()
            else -> Drill.entries.toSet() - results.keys
        }
        operator fun get(drill: Drill): Float? = results[drill]
    }

    /** How many of the class are invited, best on the league's boards first. */
    const val INVITES = 330
    /** The top of the boards, where some men choose not to run. */
    const val STARS = 40
    /** The chance a man in [STARS] sits out some drills by choice. */
    const val STAR_SKIP = 0.45f
    /** The chance any invited man is nursing an injury. */
    const val HURT = 0.06f

    /** Positions that do not bench. */
    val NO_BENCH = setOf(Position.QB, Position.K, Position.P, Position.LS)

    private val RUNNING = setOf(Drill.FORTY, Drill.THREE_CONE, Drill.SHUTTLE)

    /** A prospect's typical physical rating at his position: where [SCALES] are set. */
    private const val TYPICAL = 60

    /** A position's typical combine: the 40, bench reps, vertical and broad jump in inches, 3-cone, shuttle. */
    private data class Scale(
        val forty: Float, val bench: Float, val vertical: Float, val broad: Float, val cone: Float, val shuttle: Float,
    )

    private val LINE = Scale(5.25f, 26f, 27.5f, 102f, 7.75f, 4.75f)

    /** Where a position's prospects measure, on real combines' averages. */
    private val SCALES: Map<Position, Scale> = mapOf(
        Position.QB to Scale(4.80f, 0f, 31f, 113f, 7.10f, 4.35f),
        Position.RB to Scale(4.52f, 18f, 34f, 120f, 7.00f, 4.25f),
        Position.FB to Scale(4.80f, 22f, 31f, 112f, 7.30f, 4.45f),
        Position.WR to Scale(4.48f, 14f, 35f, 122f, 6.95f, 4.22f),
        Position.TE to Scale(4.72f, 20f, 33f, 117f, 7.15f, 4.35f),
        Position.LT to LINE, Position.LG to LINE, Position.C to LINE, Position.RG to LINE, Position.RT to LINE,
        Position.DT to Scale(5.05f, 28f, 29f, 105f, 7.60f, 4.65f),
        Position.EDGE to Scale(4.75f, 24f, 33f, 118f, 7.15f, 4.40f),
        Position.LB to Scale(4.68f, 22f, 33.5f, 118f, 7.10f, 4.30f),
        Position.CB to Scale(4.47f, 13f, 35.5f, 123f, 6.95f, 4.20f),
        Position.S to Scale(4.55f, 15f, 35f, 121f, 7.00f, 4.25f),
        Position.K to Scale(4.95f, 0f, 29f, 108f, 7.30f, 4.45f),
        Position.P to Scale(4.95f, 0f, 29f, 108f, 7.30f, 4.45f),
        Position.LS to Scale(5.00f, 18f, 28f, 104f, 7.50f, 4.55f),
    )

    private val book = TemplateBook("/narrative/draft.json")

    /**
     * The class's combine: a workout for every man in [prospects], invited
     * by [consensus] (his rank on the league's boards, 1 the best).
     */
    fun of(prospects: List<Player>, consensus: Map<Int, Int>, seed: Long, year: Int): Map<Int, Workout> =
        prospects.associate { p -> p.id.v to workout(p, consensus[p.id.v] ?: Int.MAX_VALUE, seed, year) }

    /** One man's workout, ranked [rank] on the league's boards. */
    fun workout(p: Player, rank: Int, seed: Long, year: Int): Workout {
        if (rank > INVITES) return Workout(p.id.v, emptyMap(), Absence.UNINVITED)
        val rng = SplitMixRng(seed).split("combine|$year|${p.id.v}")
        val absence = when {
            rng.nextFloat() < HURT -> Absence.HAMSTRING
            rank <= STARS && rng.nextFloat() < STAR_SKIP -> if (rng.nextBoolean()) Absence.TAPE else Absence.PRO_DAY
            else -> null
        }
        val sitting: Set<Drill> = when (absence) {
            Absence.TAPE -> RUNNING
            Absence.PRO_DAY -> setOf(Drill.FORTY)
            Absence.HAMSTRING -> RUNNING + Drill.VERTICAL + Drill.BROAD
            else -> emptySet()
        }
        val r = p.ratings
        val b = SCALES.getValue(p.position)
        // Ratings are relative to the position, so each drill is read from the
        // position's typical result at a prospect's typical rating (TYPICAL).
        fun off(id: RatingId) = (r[id] - TYPICAL).toFloat()
        val all = mapOf(
            Drill.FORTY to (b.forty - 0.0065f * off(RatingId.SPEED) + rng.gaussian(0f, 0.03f))
                .coerceIn(4.20f, 5.75f).hundredths(),
            Drill.BENCH to (b.bench + 0.35f * off(RatingId.STRENGTH) + rng.gaussian(0f, 1.2f))
                .coerceIn(4f, 46f).roundToInt().toFloat(),
            Drill.VERTICAL to (b.vertical + 0.22f * off(RatingId.JUMPING) + rng.gaussian(0f, 1f))
                .coerceIn(20f, 46f).halves(),
            Drill.BROAD to (b.broad + 0.45f * off(RatingId.JUMPING) + 0.10f * off(RatingId.SPEED) + rng.gaussian(0f, 2f))
                .coerceIn(88f, 145f).roundToInt().toFloat(),
            Drill.THREE_CONE to (b.cone - 0.012f * off(RatingId.AGILITY) + rng.gaussian(0f, 0.05f))
                .coerceIn(6.40f, 8.40f).hundredths(),
            Drill.SHUTTLE to (b.shuttle - 0.006f * off(RatingId.AGILITY) - 0.004f * off(RatingId.ACCELERATION) +
                rng.gaussian(0f, 0.04f)).coerceIn(3.85f, 5.10f).hundredths(),
        )
        val results = all.filterKeys { it !in sitting && !(it == Drill.BENCH && p.position in NO_BENCH) }
        return Workout(p.id.v, results, absence)
    }

    /** A result as a combine prints it: 4.42, 24, 35.5, 10'2", 6.95. */
    fun format(drill: Drill, value: Float): String = when (drill) {
        Drill.BENCH -> "${value.roundToInt()}"
        Drill.VERTICAL -> if (value % 1f == 0f) "${value.roundToInt()}\"" else "$value\""
        Drill.BROAD -> value.roundToInt().let { "${it / 12}'${it % 12}\"" }
        else -> String.format(java.util.Locale.ROOT, "%.2f", value)
    }

    /** Why he has no numbers, in a line. */
    fun note(absence: Absence): String = book.templates.getValue("combine.skip.${absence.key}").first()

    private fun Float.hundredths(): Float = (this * 100f).roundToInt() / 100f
    private fun Float.halves(): Float = (this * 2f).roundToInt() / 2f
}

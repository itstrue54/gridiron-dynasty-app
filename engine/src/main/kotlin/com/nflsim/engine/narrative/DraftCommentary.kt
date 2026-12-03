package com.nflsim.engine.narrative

import com.nflsim.engine.gen.NameGenerator
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.Team
import com.nflsim.engine.offseason.DraftGrades
import com.nflsim.engine.offseason.DraftPick
import com.nflsim.engine.rng.SplitMixRng

/**
 * Draft night (SPEC 8.5): each pick announced from the podium, the
 * analyst's take on it, and the crowd's. Lines from `narrative/draft.json`.
 *
 * The analyst says what the pick's grade says (DraftGrades): he loves an A,
 * likes a B, shrugs at a C and doubts or pans what grades a D or an F, and
 * gives the reasons the grade gives - value or a reach against the league's
 * boards, a need filled or a deep position, the scheme fit.
 *
 * The crowd goes by the same grade, nudged by the fit - a man built for the
 * club's scheme lifts it a step, one who is not drops it - and by the
 * round: the room is full and loud for the first round, thinner by the
 * third, and by the fourth round only the very best and worst picks draw
 * much of a reaction at all.
 *
 * Words and sound only. Nothing here moves a pick or a grade; a line is
 * chosen from a stream of its own split from the league seed by the year
 * and the pick. Not a simulation coefficient: the thresholds and levels
 * below are how loud a room is, not anything the game draws.
 */
object DraftCommentary {

    /** The analyst's verdict, best first. */
    enum class Mood(val key: String) { LOVE("love"), LIKE("like"), FINE("fine"), DOUBT("doubt"), HATE("hate") }

    /** One pick, as draft night hears it. */
    data class Call(
        val overallPick: Int,
        val round: Int,
        /** From the podium. */
        val announcement: String,
        /** The analyst's take, with its reasons. */
        val verdict: String,
        val mood: Mood,
        /** How the crowd takes it, after any nudge for fit; null for a shrug. */
        val crowdMood: Mood,
        val crowd: CrowdReaction?,
        /**
         * The recorded clips that say the podium's line: the slot or the
         * round, the club, the position ([voiceClips] names them). The
         * recordings cannot know a generated man's name, so the voice says
         * what he plays and the screen says who he is.
         */
        val podiumClips: List<String> = emptyList(),
        /** The recorded clips that say the analyst's take, word for word as [verdict]. */
        val analystClips: List<String> = emptyList(),
    )

    /** A fit from here lifts the crowd a step; under [FIT_POOR] drops it. */
    const val FIT_GOOD = 0.90f
    const val FIT_POOR = 0.60f
    /** Value at or past 1 by this much is a reason to say so. */
    const val VALUE_MARGIN = 0.1f
    /** A need from here is a reason to say so; under [DEEP_UNDER] the club was already deep. */
    const val NEED_FROM = 0.6f
    const val DEEP_UNDER = 0.25f

    private val book = TemplateBook("/narrative/draft.json")

    val templates: Map<String, List<String>> get() = book.templates

    /** The analyst's mood for a grade's letter. */
    fun mood(letter: String?): Mood = when (letter) {
        "A+", "A" -> Mood.LOVE
        "A-", "B+" -> Mood.LIKE
        "B", "B-", "C+" -> Mood.FINE
        "C", "C-" -> Mood.DOUBT
        null -> Mood.FINE
        else -> Mood.HATE
    }

    /** The crowd's mood: the analyst's, a step up for a scheme fit, a step down for a poor one. */
    fun crowdMood(mood: Mood, fit: Float): Mood {
        val step = when {
            fit >= FIT_GOOD -> -1
            fit < FIT_POOR -> 1
            else -> 0
        }
        return Mood.entries[(mood.ordinal + step).coerceIn(0, Mood.entries.size - 1)]
    }

    /** What the room does with a pick it takes as [mood], in [round]. */
    fun crowd(mood: Mood, round: Int): CrowdReaction? = when {
        round == 1 -> when (mood) {
            Mood.LOVE -> CrowdReaction(CrowdCue.ROAR, 1.0f)
            Mood.LIKE -> CrowdReaction(CrowdCue.CHEER, 0.9f)
            Mood.FINE -> CrowdReaction(CrowdCue.MURMUR, 0.6f)
            Mood.DOUBT -> CrowdReaction(CrowdCue.BOO, 0.7f)
            Mood.HATE -> CrowdReaction(CrowdCue.BOO, 1.0f)
        }
        round <= 3 -> when (mood) {
            Mood.LOVE -> CrowdReaction(CrowdCue.CHEER, 0.85f)
            Mood.LIKE -> CrowdReaction(CrowdCue.CHEER, 0.6f)
            Mood.FINE -> CrowdReaction(CrowdCue.MURMUR, 0.4f)
            Mood.DOUBT -> CrowdReaction(CrowdCue.MURMUR, 0.55f)
            Mood.HATE -> CrowdReaction(CrowdCue.BOO, 0.7f)
        }
        else -> when (mood) {
            Mood.LOVE -> CrowdReaction(CrowdCue.CHEER, 0.5f)
            Mood.HATE -> CrowdReaction(CrowdCue.GROAN, 0.4f)
            else -> null
        }
    }

    /** The analyst, the same voice in every league. */
    val analyst: String by lazy {
        val (first, last) = NameGenerator.fullName(SplitMixRng(ANALYST_SEED).split("analyst"))
        "$first $last"
    }

    /** What the podium says when the user's club comes on the clock. */
    val onTheClock: String get() = book.templates.getValue("draft.clock").first()

    /**
     * [pick] of [prospect] by [club] - from [from] if the slot was traded -
     * with its [grade], as draft night hears it.
     */
    fun call(
        seed: Long, year: Int, pick: DraftPick, prospect: Player, club: Team, from: Team?, grade: DraftGrades.Grade?,
    ): Call {
        val rng = SplitMixRng(seed).split("draft-call|$year|${pick.overallPick}")
        val slots = arrayOf(
            "ordinal" to ordinal(pick.overallPick), "pick" to pick.overallPick, "year" to year,
            "club" to club.nickname, "name" to prospect.name, "position" to prospect.position.label,
            "college" to prospect.college, "from" to (from?.nickname ?: club.nickname),
            "rank" to ordinal(grade?.consensusRank ?: pick.overallPick),
        )
        val announcement = book.write(if (from != null) "draft.announce.traded" else "draft.announce", rng.split("announce"), *slots)
        val mood = mood(grade?.letter)
        val positive = mood == Mood.LOVE || mood == Mood.LIKE
        val negative = mood == Mood.DOUBT || mood == Mood.HATE
        val reasons = buildList {
            if (grade == null) return@buildList
            // Value and a reach are what move a verdict off even, so only a verdict that moved names them.
            when {
                grade.value >= 1f + VALUE_MARGIN && positive -> add("draft.reason.value")
                grade.value <= 1f - VALUE_MARGIN && negative -> add("draft.reason.reach")
            }
            when {
                grade.need >= NEED_FROM && !negative -> add("draft.reason.need")
                grade.need < DEEP_UNDER && negative -> add("draft.reason.deep")
            }
            when {
                grade.fit >= FIT_GOOD && !negative -> add("draft.reason.fit_good")
                grade.fit < FIT_POOR && !positive -> add("draft.reason.fit_bad")
            }
        }.take(MAX_REASONS)
        // The analyst's lines name nobody, so each is one recording, said exactly as written.
        val said = (listOf("draft.verdict.${mood.key}") + reasons).map { key ->
            val ways = book.templates.getValue(key)
            val i = rng.split(key).nextInt(ways.size)
            ways[i] to "${key.substringAfter("draft.").replace('.', '_')}_$i"
        }
        val crowdMood = crowdMood(mood, grade?.fit ?: 0.75f)
        val podium = listOf(
            if (pick.overallPick <= TEAMS) "lead_${pick.overallPick}" else "round_${pick.round.coerceIn(2, ROUNDS)}",
            "club_${club.abbrev.lowercase()}",
            "pos_${prospect.position.name.lowercase()}",
        )
        return Call(
            pick.overallPick, pick.round, announcement, said.joinToString(" ") { it.first }, mood, crowdMood,
            crowd(crowdMood, pick.round), podiumClips = podium, analystClips = said.map { it.second },
        )
    }

    /** The recorded clip for the user's turn on the clock. */
    const val CLOCK_CLIP = "clock"

    /** The clip for a club with no recording of its own: a league of the user's own rosters. */
    const val ANY_CLUB_CLIP = "club_any"

    private const val TEAMS = 32
    private const val ROUNDS = 7

    /**
     * Every clip a call can name, with the words it says: what
     * tools/draft-voice records. [clubs] are the league's clubs by
     * abbreviation, city and nickname.
     */
    fun voiceClips(clubs: List<Triple<String, String, String>>): Map<String, String> = buildMap {
        (1..TEAMS).forEach { put("lead_$it", "With the ${spokenOrdinal(it)} pick in the draft,") }
        (2..ROUNDS).forEach { put("round_$it", "In round ${spokenNumber(it)},") }
        clubs.forEach { (abbrev, city, nickname) -> put("club_${abbrev.lowercase()}", "the $city $nickname select") }
        put(ANY_CLUB_CLIP, "the pick is in")
        com.nflsim.engine.model.Position.entries.forEach { put("pos_${it.name.lowercase()}", "${POSITION_WORDS.getValue(it)}.") }
        listOf("verdict.love", "verdict.like", "verdict.fine", "verdict.doubt", "verdict.hate",
            "reason.value", "reason.reach", "reason.need", "reason.deep", "reason.fit_good", "reason.fit_bad").forEach { key ->
            book.templates.getValue("draft.$key").forEachIndexed { i, line -> put("${key.replace('.', '_')}_$i", line) }
        }
        put(CLOCK_CLIP, book.templates.getValue("draft.clock").first())
    }

    /** A position as a commentator says it. */
    private val POSITION_WORDS = mapOf(
        com.nflsim.engine.model.Position.QB to "a quarterback",
        com.nflsim.engine.model.Position.RB to "a running back",
        com.nflsim.engine.model.Position.FB to "a fullback",
        com.nflsim.engine.model.Position.WR to "a wide receiver",
        com.nflsim.engine.model.Position.TE to "a tight end",
        com.nflsim.engine.model.Position.LT to "a left tackle",
        com.nflsim.engine.model.Position.LG to "a guard",
        com.nflsim.engine.model.Position.C to "a center",
        com.nflsim.engine.model.Position.RG to "a guard",
        com.nflsim.engine.model.Position.RT to "a right tackle",
        com.nflsim.engine.model.Position.DT to "a defensive tackle",
        com.nflsim.engine.model.Position.EDGE to "an edge rusher",
        com.nflsim.engine.model.Position.LB to "a linebacker",
        com.nflsim.engine.model.Position.CB to "a cornerback",
        com.nflsim.engine.model.Position.S to "a safety",
        com.nflsim.engine.model.Position.K to "a kicker",
        com.nflsim.engine.model.Position.P to "a punter",
        com.nflsim.engine.model.Position.LS to "a long snapper",
    )

    private val ONES = listOf("", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
    private val ORDINAL_ONES = listOf("", "first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth",
        "ninth", "tenth", "eleventh", "twelfth", "thirteenth", "fourteenth", "fifteenth", "sixteenth", "seventeenth",
        "eighteenth", "nineteenth")

    internal fun spokenNumber(n: Int): String = ONES[n]

    internal fun spokenOrdinal(n: Int): String = when {
        n < 20 -> ORDINAL_ONES[n]
        n % 10 == 0 -> if (n == 20) "twentieth" else "thirtieth"
        else -> (if (n < 30) "twenty-" else "thirty-") + ORDINAL_ONES[n % 10]
    }

    /** How many reasons the analyst gives at most. */
    private const val MAX_REASONS = 2

    private const val ANALYST_SEED = 0x44524146L

    internal fun ordinal(n: Int): String {
        val suffix = if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
        return "$n$suffix"
    }
}

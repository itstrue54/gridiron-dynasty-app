package com.nflsim.engine.narrative

import com.nflsim.engine.sim.PlayKind
import com.nflsim.engine.sim.PlayLog
import com.nflsim.engine.sim.Side

/** What a crowd does (SPEC 10): the cues the app gives a sound. */
enum class CrowdCue {
    /** A big play or a score for the home side, or a stop of the visitors'. */
    ROAR,
    /** Something small going the home side's way, or a flag on the visitors. */
    CHEER,
    /** A turnover, a sack, a score against the home side. */
    GROAN,
    /** A flag on the home side. */
    BOO,
    /** The visitors breaking a long one: the stadium catching its breath. */
    GASP,
    /** A close call going neither way: a first down for the visitors. */
    MURMUR,
    /** The final whistle, home side ahead. */
    WIN,
    /** The final whistle, home side behind. */
    LOSS,
}

/** A cue and how loud, 0..1: the play's size, carried by how loud the stadium is. */
data class CrowdReaction(val cue: CrowdCue, val level: Float)

/**
 * How the home crowd takes a game (SPEC 10): a pure reading of the play-by-play,
 * from the home fans' side of the field. The log keeps no structured result for
 * a snap, only its words, so the plays are read from them - as the play log's
 * own colouring does - and the tests run every line the game can write through
 * it. The visiting club's fans are not modelled: it is the home stadium's noise.
 *
 * Not a simulation coefficient: nothing here touches the game's draws.
 */
object CrowdReactions {

    /** The loudest a stadium's crowd is of its rating: a quiet one (0) is this share of a deafening one (100). */
    private const val QUIET_SHARE = 0.35f

    /** Yards from which a gain makes the crowd react. */
    const val BIG_PLAY_YARDS = 20

    /** How loud a stadium is, 0..1, from its crowd noise rating (0..100). */
    fun strength(crowdNoise: Int): Float = QUIET_SHARE + (1f - QUIET_SHARE) * crowdNoise.coerceIn(0, 100) / 100f

    /** Which side of the ball a flag falls on. */
    internal enum class FlagOn { OFFENSE, DEFENSE }

    /** True if the line is a flag thrown, on either side: the play log marks it in yellow. */
    fun isFlag(text: String): Boolean = flagOn(text) != null

    /** Whom a flag is on, by what the line says it is for; null if the line is not a flag. */
    internal fun flagOn(text: String): FlagOn? {
        val t = text.lowercase()
        return when {
            "false start" in t || "holding" in t || "moved early" in t || "flinch" in t -> FlagOn.OFFENSE
            "offside" in t || "interference" in t || "neutral zone" in t || "encroach" in t -> FlagOn.DEFENSE
            else -> null
        }
    }

    /** How a touchdown is said. */
    private val SCORED = listOf("touchdown", "six for", "six points", "six more", "he scores", "paydirt", "goal line")

    /** How a missed kick is said (the kick's own lines, narrative/plays.json). */
    private val MISSED = listOf("no good", "miss", "wide", "short", "cannot convert", "block")

    /** How a loss of yards is said, a sack or a run. */
    private val LOSS = listOf("for a loss", "loss of", "loses ", "drops him", "dropped for", "buried", "buries", "goes down for",
        "collapses", "swallowed", " lost.", "behind the line")

    /** How a run stopped at the line is said. */
    private val STUFFED = listOf("stuffed", "no gain", "stopped cold", "nowhere to go", "goes nowhere", "into a wall",
        "met at the line", "gets nothing", "nothing there")

    /** The yards a line says a play went for, if it says; null otherwise. */
    internal fun yardsOf(text: String): Int? {
        val patterns = listOf("gain of (\\d+)", "for (\\d+)", "(\\d+)-yard", "(\\d+) yards?")
        for (p in patterns) Regex(p).find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { if (it in 1..99) return it }
        return null
    }

    /**
     * The home crowd's reaction to [play], or null if it has none. [next] is the
     * line after it, when there is one, and says who scored (the log keeps the
     * score as the snap began).
     */
    fun forPlay(play: PlayLog, next: PlayLog?, crowdNoise: Int): CrowdReaction? {
        if (play.kind == PlayKind.NOTE) return null
        val text = play.text.lowercase()
        val homeBall = play.offense == Side.HOME
        val loud = strength(crowdNoise)
        fun react(cue: CrowdCue, base: Float) = CrowdReaction(cue, (base * loud).coerceIn(0f, 1f))
        fun forHome(good: CrowdCue, bad: CrowdCue, base: Float) = if (homeBall) react(good, base) else react(bad, base)
        fun againstHome(bad: CrowdCue, good: CrowdCue, base: Float) = if (homeBall) react(bad, base) else react(good, base)

        // Who scored, and for how much: the next line's score is the surest word.
        val dHome = next?.let { it.homeScore - play.homeScore } ?: 0
        val dAway = next?.let { it.awayScore - play.awayScore } ?: 0
        val touchdown = SCORED.any { it in text }
        if (dHome > 0 || dAway > 0) {
            val points = maxOf(dHome, dAway)
            val base = if (points >= 6) 1.0f else 0.65f
            return if (dHome > dAway) react(CrowdCue.ROAR, base) else react(CrowdCue.GROAN, base * 0.7f)
        }
        // A safety is the side without the ball scoring, against its offence.
        if ("safety" in text) return againstHome(CrowdCue.GROAN, CrowdCue.ROAR, 0.7f)
        if (touchdown) return forHome(CrowdCue.ROAR, CrowdCue.GROAN, if (homeBall) 1.0f else 0.7f)

        // A flag falls on the ball's side or not by what it is for.
        flagOn(text)?.let { on ->
            val onHome = if (on == FlagOn.OFFENSE) homeBall else !homeBall
            return if (onHome) react(CrowdCue.BOO, 0.75f) else react(CrowdCue.CHEER, 0.6f)
        }

        if ("intercept" in text || "fumble" in text || "turnover" in text || "strip" in text) {
            return againstHome(CrowdCue.GROAN, CrowdCue.ROAR, 0.85f)
        }

        when (play.kind) {
            PlayKind.FIELD_GOAL -> {
                val good = MISSED.none { it in text }
                return when {
                    "block" in text -> againstHome(CrowdCue.GROAN, CrowdCue.ROAR, 0.8f)
                    good -> if (homeBall) react(CrowdCue.CHEER, 0.6f) else react(CrowdCue.MURMUR, 0.35f)
                    else -> againstHome(CrowdCue.GROAN, CrowdCue.CHEER, 0.6f)
                }
            }
            PlayKind.PUNT -> return if ("block" in text) againstHome(CrowdCue.GROAN, CrowdCue.ROAR, 0.8f) else null
            PlayKind.KICKOFF -> {
                val big = "all the way" in text || "big return" in text || "long return" in text || "breaks it" in text
                // The kick's line is the receiving club's (PlayLog.offense).
                return if (big) forHome(CrowdCue.CHEER, CrowdCue.MURMUR, 0.6f) else null
            }
            else -> Unit
        }

        if (("extra point" in text || "point after" in text || "kick" in text) && ("no good" in text || "miss" in text || "wide" in text)) {
            return againstHome(CrowdCue.GROAN, CrowdCue.CHEER, 0.4f)
        }
        if ("sack" in text) return againstHome(CrowdCue.GROAN, CrowdCue.ROAR, 0.65f)
        // A loss of yards: a sack the line does not call one, or a run thrown back.
        if (LOSS.any { it in text }) return againstHome(CrowdCue.GROAN, CrowdCue.ROAR, 0.5f)
        if (STUFFED.any { it in text }) return againstHome(CrowdCue.GROAN, CrowdCue.CHEER, 0.3f)
        val yards = yardsOf(text)
        if (yards != null && yards >= BIG_PLAY_YARDS) {
            val size = (0.55f + (yards - BIG_PLAY_YARDS) / 60f).coerceAtMost(1f)
            return forHome(CrowdCue.ROAR, CrowdCue.GASP, if (homeBall) size else size * 0.7f)
        }
        if ("first down" in text) return forHome(CrowdCue.CHEER, CrowdCue.MURMUR, 0.3f)
        return null
    }

    /**
     * The strongest reaction among plays [from] until [until] (the line after
     * each still says who scored), for a batch the game ran between two looks.
     */
    fun strongest(plays: List<PlayLog>, from: Int, crowdNoise: Int, until: Int = plays.size): CrowdReaction? =
        (from.coerceAtLeast(0) until until.coerceAtMost(plays.size))
            .mapNotNull { forPlay(plays[it], plays.getOrNull(it + 1), crowdNoise) }
            .maxByOrNull { it.level }

    /** The final whistle: the home crowd's win, loss or shrug. */
    fun forFinal(homeScore: Int, awayScore: Int, crowdNoise: Int): CrowdReaction {
        val loud = strength(crowdNoise)
        return when {
            homeScore > awayScore -> CrowdReaction(CrowdCue.WIN, loud)
            homeScore < awayScore -> CrowdReaction(CrowdCue.LOSS, loud)
            else -> CrowdReaction(CrowdCue.MURMUR, 0.5f * loud)
        }
    }

    /**
     * The roar under the game, 0..1, between the reactions: louder in a loud
     * stadium, when the home defence needs a stop on third or fourth down, deep
     * in the red zone, and late in a close game.
     */
    fun ambient(play: PlayLog?, crowdNoise: Int): Float {
        val base = 0.12f + 0.28f * strength(crowdNoise)
        if (play == null) return base
        var level = base
        val homeDefence = play.offense == Side.AWAY
        if (homeDefence && play.down >= 3) level += 0.2f
        if (play.yardLine >= 80) level += 0.1f
        if (play.quarter >= 4 && kotlin.math.abs(play.homeScore - play.awayScore) <= 8) level += 0.1f
        return level.coerceIn(0f, 0.7f)
    }
}

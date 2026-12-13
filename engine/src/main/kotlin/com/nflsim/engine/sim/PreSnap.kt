package com.nflsim.engine.sim

import com.nflsim.engine.model.Player
import com.nflsim.engine.model.RatingId
import com.nflsim.engine.playbook.Playbooks
import com.nflsim.engine.ratings.Scheme
import com.nflsim.engine.rng.Rng
import com.nflsim.engine.tuning.TuningTable

/** How a defence hides what it is doing before the snap (SPEC 5.3). */
enum class Disguise(val label: String) {
    /** It shows what it plays. */
    NONE("look"),
    /** Shows two deep and plays one, or the reverse. */
    ROTATION("rotation"),
    /** Shows a blitz and drops out of it. */
    SIM("sim pressure"),
    /** Shows coverage and sends one more. */
    CREEPER("creeper"),
}

/** What a defence looks like from the line: its shell, how many are in the box, whether it is coming. */
data class Look(val coverage: Coverage, val box: Int, val blitzing: Boolean) {
    /** In words, for the play-by-play: "Cover 3", "Cover 1 with a blitz coming". */
    val words: String get() = coverage.label + if (blitzing) " with a blitz coming" else ""

    companion object {
        fun of(call: DefensivePlayCall) = Look(call.coverage, call.box, call.isBlitz)
    }
}

/**
 * What happened before the snap. [offense] and [defense] are the calls that
 * run - after any audible - and [stages] tells it, one line a stage.
 */
data class PreSnapResult(
    val offense: OffensivePlayCall,
    val defense: DefensivePlayCall,
    val disguise: Disguise,
    /** What the defence showed. */
    val shown: Look,
    /** What the quarterback took it for. */
    val qbRead: Look,
    val misread: Boolean,
    val audibled: Boolean,
    /** The defence's man at the line, if it had one on the field. */
    val leader: Player?,
    val leaderMisread: Boolean,
    /** The leader switched to one of his alternates. */
    val answered: Boolean,
    val stages: List<String>,
)

/**
 * The pre-snap stage of every snap (SPEC 5.3): the defence shows a look, the
 * quarterback reads it and may audible to one of his coordinator's two
 * audibles, and the defensive leader reads the offence and may switch to one
 * of his two. Both sides judge on one table, [fit].
 *
 * Every draw is from the stream passed in, a fixed number of them a snap, so
 * the same calls always draw the same way. The words come from the context's
 * narration stream and never move the play.
 */
object PreSnap {

    private const val OPTIONS = 3

    private val TWO_HIGH = setOf(Coverage.COVER_2_MAN, Coverage.COVER_2_ZONE, Coverage.COVER_4, Coverage.COVER_6, Coverage.TAMPA_2)

    /** The other shell: what a rotation shows. */
    private fun rotated(c: Coverage): Coverage = if (c in TWO_HIGH) Coverage.COVER_3 else Coverage.COVER_2_ZONE

    /**
     * How well [off] suits a defence that looks like [look]: positive is good
     * for the offence. A run likes a light box and a blitz; a quick pass likes
     * a blitz; a deep shot likes a single safety and hates a rush; a slant or
     * crosser beats man, a route that stops beats zone; a pass likes a stacked
     * box a little.
     */
    fun fit(off: OffensivePlayCall, look: Look, t: TuningTable.PreSnap): Float = when (off) {
        is OffensivePlayCall.Run ->
            (7 - look.box) * t.fitBoxPerMan + if (look.blitzing) t.fitRunVsBlitz else 0f
        is OffensivePlayCall.Pass -> {
            val c = off.concept
            val deep = c.airYards >= t.deepAirYards
            var f = (look.box - 7) * t.fitBoxPerMan * t.passBoxShare
            if (look.blitzing) {
                if (c.quick) f += t.fitQuickVsBlitz
                if (deep) f -= t.fitDeepVsBlitz
            }
            if (deep) f += (2 - look.coverage.deepDefenders) * t.fitDeepPerSafety
            if (look.coverage.man && (c == PassConcept.SLANT || c == PassConcept.CROSSER)) f += t.fitCoverageBeater
            if (!look.coverage.man && c.stop) f += t.fitCoverageBeater
            f
        }
        else -> 0f
    }

    /**
     * The defence's man at the line: its linebacker or safety highest in Play
     * Recognition and Awareness; a lineman or corner only when neither is on.
     */
    fun leaderOf(defense: DefenseUnit, scheme: Scheme): Player? =
        (defense.linebackers + defense.safeties).ifEmpty { defense.frontSeven + defense.corners }
            .maxByOrNull { rate(it, RatingId.PLAY_RECOGNITION, scheme) + rate(it, RatingId.AWARENESS, scheme) }

    fun resolve(
        ctx: PlayContext,
        offense: OffensivePlayCall,
        offAudibles: List<OffensivePlayCall>,
        defense: DefensivePlayCall,
        defAudibles: List<DefensivePlayCall>,
        rng: Rng,
    ): PreSnapResult {
        val real = Look.of(defense)
        if (offense !is OffensivePlayCall.Run && offense !is OffensivePlayCall.Pass) {
            return PreSnapResult(offense, defense, Disguise.NONE, real, real, misread = false, audibled = false,
                leader = null, leaderMisread = false, answered = false, stages = emptyList())
        }
        val t = ctx.tuning.preSnap
        val os = ctx.offense.scheme
        val ds = ctx.defense.scheme

        // A fixed number of draws a snap, whatever happens.
        val disguiseRoll = rng.nextFloat()
        val kindRoll = rng.nextFloat()
        val readRoll = rng.nextFloat()
        val qbNoise = List(OPTIONS) { rng.gaussian(0f, 1f) }
        val leaderRoll = rng.nextFloat()
        val leaderNoise = List(OPTIONS) { rng.gaussian(0f, 1f) }

        // ---- the look ----------------------------------------------------
        val secondary = ctx.defense.secondary
        val dRating = (secondary.averageRating(RatingId.DISCIPLINE, ds) + secondary.averageRating(RatingId.PLAY_RECOGNITION, ds)) / 2f
        val disguiseChance = (t.disguiseBase + (dRating - 70f) * t.disguiseRating).coerceIn(0f, t.disguiseMax)
        val strength = ((dRating - 50f) / 50f).coerceIn(0f, 1f)
        val disguise = when {
            disguiseRoll >= disguiseChance -> Disguise.NONE
            defense.isBlitz -> Disguise.CREEPER
            kindRoll < t.simShare -> Disguise.SIM
            else -> Disguise.ROTATION
        }
        val shown = when (disguise) {
            Disguise.NONE -> real
            Disguise.ROTATION -> real.copy(coverage = rotated(real.coverage))
            Disguise.SIM -> real.copy(box = real.box + 1, blitzing = true)
            Disguise.CREEPER -> real.copy(blitzing = false)
        }

        // ---- the quarterback's read --------------------------------------
        val qb = ctx.offense.quarterback
        val qbAwareness = rate(qb, RatingId.AWARENESS, os)
        val qbSkill = (rate(qb, RatingId.PLAY_RECOGNITION, os) + qbAwareness) / 2f
        val readRight = if (disguise == Disguise.NONE) readRoll < t.undisguisedReadRate
            else readRoll < logistic(t.readBase + (qbSkill - 70f) * t.readSkill - strength * t.disguiseWeight)
        val qbRead = when {
            readRight -> real
            disguise == Disguise.NONE -> real.copy(coverage = rotated(real.coverage))
            else -> shown
        }

        // ---- his audible -------------------------------------------------
        val options = listOf(offense) + offAudibles.filter { it != offense }.distinct().take(OPTIONS - 1)
        val qbSd = t.judgmentNoise * (100 - qbAwareness) / 30f
        val seen = options.mapIndexed { i, o -> fit(o, qbRead, t) + qbNoise[i] * qbSd }
        val bestAudible = (1 until options.size).maxByOrNull { seen[it] }
        val audibled = bestAudible != null && seen[bestAudible] - seen[0] > t.audibleBar
        val close = !audibled && bestAudible != null && seen[bestAudible] - seen[0] > t.audibleBar / 2
        val finalOffense = if (audibled) options[bestAudible!!] else offense

        // ---- the leader's answer -----------------------------------------
        val leader = leaderOf(ctx.defense, ds)
        val defOptions = listOf(defense) + defAudibles.filter { it != defense }.distinct().take(OPTIONS - 1)
        var leaderMisread = false
        var finalDefense = defense
        if (leader != null && defOptions.size > 1) {
            val leaderAwareness = rate(leader, RatingId.AWARENESS, ds)
            val leaderSkill = (rate(leader, RatingId.PLAY_RECOGNITION, ds) + leaderAwareness) / 2f
            leaderMisread = leaderRoll >= logistic(t.leaderReadBase + (leaderSkill - qbAwareness) * t.leaderSkill)
            // Fooled, he takes the offence for what it was before the audible -
            // or, with none, for the other of run and pass.
            val seenOffense = when {
                !leaderMisread -> finalOffense
                audibled -> offense
                else -> options.firstOrNull { (it is OffensivePlayCall.Run) != (offense is OffensivePlayCall.Run) } ?: offense
            }
            val leaderSd = t.judgmentNoise * (100 - leaderAwareness) / 30f
            val judged = defOptions.mapIndexed { i, d -> fit(seenOffense, Look.of(d), t) + leaderNoise[i] * leaderSd }
            val best = (1 until defOptions.size).minByOrNull { judged[it] }
            if (best != null && judged[0] - judged[best] > t.leaderBar) finalDefense = defOptions[best]
        }
        val answered = finalDefense != defense

        // ---- the words ---------------------------------------------------
        val words = ctx.words
        val stages = buildList {
            if (disguise != Disguise.NONE) {
                add(if (readRight) PlayLines.write("presnap.read", words, "qb" to qb.lastName, "look" to real.words)
                    else PlayLines.write("presnap.fooled", words, "qb" to qb.lastName, "shown" to shown.words, "look" to real.words))
            }
            if (audibled) add(PlayLines.write("presnap.audible", words, "qb" to qb.lastName, "play" to playName(finalOffense, os)))
            else if (close) add(PlayLines.write("presnap.stay", words, "qb" to qb.lastName))
            if (answered && leader != null) {
                add(PlayLines.write("presnap.answer", words, "leader" to leader.lastName, "play" to defenseName(finalDefense, ds)))
            }
        }

        return PreSnapResult(finalOffense, finalDefense, disguise, shown, qbRead, !readRight, audibled,
            leader, leaderMisread, answered, stages)
    }

    /** The play's name on the sheet - "HB Inside Zone" - or what it is. */
    private fun playName(call: OffensivePlayCall, scheme: Scheme): String =
        runCatching { Playbooks.nameOf(Playbooks.forScheme(scheme.id), call)?.second?.name }.getOrNull()
            ?: when (call) {
                is OffensivePlayCall.Run -> "the ${call.concept.label}"
                is OffensivePlayCall.Pass -> "the ${call.concept.label}"
                else -> "another play"
            }

    private fun defenseName(call: DefensivePlayCall, scheme: Scheme): String =
        runCatching { Playbooks.nameOf(Playbooks.forScheme(scheme.id), call)?.second?.name }.getOrNull()
            ?: call.coverage.label
}

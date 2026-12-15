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
     * How well [off] suits a defence that looks like [look] on this down and
     * distance, in tenths of a chance of a successful play: positive is good
     * for the offence. Each part of the look counts against how often it
     * comes (a blitz against blitzRate, man against manRate, the deep
     * defenders against deepDefenders), so the table weighs what is unusual
     * about this look rather than favouring one kind of play on every snap.
     *
     * There is no term for what a kind of play is worth on any look: the
     * coordinator's call already prices that, and a quarterback who rated
     * every quick throw below a run would check out of most of them.
     *
     * A run likes a light box, a blitz and a short distance a down; a quick
     * throw likes a blitz; a deep shot
     * likes a thin shell and hates a rush; a slant or crosser beats man, a
     * route that stops beats zone; a pass likes a stacked box a little.
     */
    fun fit(off: OffensivePlayCall, look: Look, t: TuningTable.PreSnap, down: Int = 1, distance: Int = 10): Float {
        val blitz = (if (look.blitzing) 1f else 0f) - t.blitzRate
        val man = (if (look.coverage.man) 1f else 0f) - t.manRate
        return when (off) {
            is OffensivePlayCall.Run -> {
                val needed = (distance / (4 - down.coerceIn(1, 3)).toFloat()).coerceAtMost(t.runYardsCap)
                (blockers(off.personnel) - look.box) * t.fitBoxPerMan + blitz * t.fitRunVsBlitz +
                    (t.runYardsFree - needed) * t.fitRunPerYardNeeded
            }
            is OffensivePlayCall.Pass -> {
                val c = off.concept
                val deep = c.airYards >= t.deepAirYards
                var f = (look.box - blockers(off.personnel)) * t.fitBoxPerMan * t.passBoxShare
                if (c.quick) f += blitz * t.fitQuickVsBlitz
                if (deep) f += -blitz * t.fitDeepVsBlitz + (t.deepDefenders - look.coverage.deepDefenders) * t.fitDeepPerSafety
                if (c == PassConcept.SLANT || c == PassConcept.CROSSER) f += man * t.fitCoverageBeater
                if (c.stop) f -= man * t.fitCoverageBeater
                f
            }
            else -> 0f
        }
    }

    /**
     * How many men a run can block: the five linemen, the tight ends and every
     * back but the ball carrier. A box of that many is even; more is a run into
     * a man nobody blocks, fewer is a light box. In 11 personnel a nickel's six
     * is even, a base front's seven is one too many.
     */
    fun blockers(personnel: Personnel): Int = 5 + personnel.tightEnds + (personnel.backs - 1).coerceAtLeast(0)

    /**
     * What a caller's audibles for [call] come to (SnapCaller.offenseAudibles):
     * each must be a run or pass in [call]'s personnel, or the coordinator's
     * [suggested] stand; then the call itself and repeats are dropped, and two
     * at most go to the line. An empty list is the caller's own: none.
     */
    fun offered(call: OffensivePlayCall, given: List<OffensivePlayCall>, suggested: List<OffensivePlayCall>): List<OffensivePlayCall> =
        if (given.all { (it is OffensivePlayCall.Run || it is OffensivePlayCall.Pass) && it.personnel == call.personnel })
            given.filter { it != call }.distinct().take(OPTIONS - 1)
        else suggested

    /** The same rule for the defence's alternates, in [call]'s front. */
    fun offered(call: DefensivePlayCall, given: List<DefensivePlayCall>, suggested: List<DefensivePlayCall>): List<DefensivePlayCall> =
        if (given.all { it.front == call.front }) given.filter { it != call }.distinct().take(OPTIONS - 1)
        else suggested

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
        // A staff that has read the offence's tendency (SPEC 5.4) and called
        // for it does so knowingly: it hides the load - a man more in the box
        // against a club that runs, a blitz against one that throws - more
        // often and better. How far it has read the tendency, -1 (pass) to 1
        // (run), already scaled by its head coach's adjustments.
        val boxWindow = ctx.tuning.adaptation.boxWindow
        val expectRun = if (boxWindow > 0f) (ctx.adaptBox / boxWindow).coerceIn(-1f, 1f) else 0f
        val loadedForRun = expectRun > 0f && defense.boxAdd > 0 && !defense.isBlitz
        val knowing = when {
            loadedForRun -> expectRun
            expectRun < 0f && defense.isBlitz -> -expectRun
            else -> 0f
        }
        val disguiseChance = ((t.disguiseBase + (dRating - 70f) * t.disguiseRating).coerceIn(0f, t.disguiseMax) +
            knowing * t.adaptDisguise).coerceAtMost(1f)
        val strength = ((dRating - t.disguiseFloor) / t.disguiseRange).coerceIn(0f, 1f) + knowing * t.adaptStrength
        val disguise = when {
            disguiseRoll >= disguiseChance -> Disguise.NONE
            defense.isBlitz -> Disguise.CREEPER
            // The man loaded for the run stays out of the box until late.
            loadedForRun -> Disguise.ROTATION
            kindRoll < t.simShare -> Disguise.SIM
            else -> Disguise.ROTATION
        }
        val shown = when (disguise) {
            Disguise.NONE -> real
            Disguise.ROTATION -> real.copy(coverage = rotated(real.coverage), box = if (loadedForRun) real.box - 1 else real.box)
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
        val qbSd = t.judgmentNoise * (100 - qbAwareness) / t.judgmentNoiseRange
        val seen = options.mapIndexed { i, o -> fit(o, qbRead, t, ctx.state.down, ctx.state.distance) + qbNoise[i] * qbSd }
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
            // A staff that has read the tendency has its leader waiting for the
            // check out of it: he reads it better and answers it sooner.
            val outOfTendency = when {
                expectRun > 0f -> offense is OffensivePlayCall.Run && finalOffense !is OffensivePlayCall.Run
                expectRun < 0f -> offense is OffensivePlayCall.Pass && finalOffense !is OffensivePlayCall.Pass
                else -> false
            }
            val primed = if (outOfTendency) kotlin.math.abs(expectRun) else 0f
            leaderMisread = leaderRoll >= logistic(t.leaderReadBase + (leaderSkill - qbAwareness) * t.leaderSkill +
                primed * t.adaptLeaderRead)
            // Fooled, he takes the offence for what it was before the audible -
            // or, with none, for the other of run and pass.
            val seenOffense = when {
                !leaderMisread -> finalOffense
                audibled -> offense
                else -> options.firstOrNull { (it is OffensivePlayCall.Run) != (offense is OffensivePlayCall.Run) } ?: offense
            }
            val leaderSd = t.judgmentNoise * (100 - leaderAwareness) / t.judgmentNoiseRange
            val judged = defOptions.mapIndexed { i, d -> fit(seenOffense, Look.of(d), t, ctx.state.down, ctx.state.distance) + leaderNoise[i] * leaderSd }
            val best = (1 until defOptions.size).minByOrNull { judged[it] }
            if (best != null && judged[0] - judged[best] > t.leaderBar - primed * t.adaptLeaderBar) finalDefense = defOptions[best]
        }
        val answered = finalDefense != defense

        // ---- the words ---------------------------------------------------
        val words = ctx.words
        val stages = buildList {
            if (disguise != Disguise.NONE) {
                add(if (readRight) PlayLines.write("presnap.read", words, "qb" to qb.lastName, "look" to real.words)
                    else PlayLines.write("presnap.fooled", words, "qb" to qb.lastName, "shown" to shown.words, "look" to real.words))
            } else if (!readRight) {
                // An honest look he still gets wrong costs him the same, so it is told too.
                add(PlayLines.write("presnap.misread", words, "qb" to qb.lastName, "thought" to qbRead.words, "look" to real.words))
            }
            if (audibled) add(PlayLines.write("presnap.audible", words, "qb" to qb.lastName, "play" to playName(finalOffense, os)))
            else if (close) add(PlayLines.write("presnap.stay", words, "qb" to qb.lastName))
            if (answered && leader != null) {
                // "Too" and "the check" only follow an audible; a leader can answer the formation itself.
                add(PlayLines.write(if (audibled) "presnap.answer.after" else "presnap.answer", words,
                    "leader" to leader.lastName, "play" to defenseName(finalDefense, ds)))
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

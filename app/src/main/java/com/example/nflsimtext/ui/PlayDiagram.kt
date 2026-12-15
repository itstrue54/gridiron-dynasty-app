package com.example.nflsimtext.ui

import com.nflsim.engine.playbook.Formation
import com.nflsim.engine.playbook.Play
import com.nflsim.engine.playbook.Playbooks
import com.nflsim.engine.sim.Coverage
import com.nflsim.engine.sim.DefensiveFront
import com.nflsim.engine.sim.DefensivePlayCall
import com.nflsim.engine.sim.OffensivePlayCall
import com.nflsim.engine.sim.PassConcept
import com.nflsim.engine.sim.Personnel
import com.nflsim.engine.sim.ReadOrder
import com.nflsim.engine.sim.RunConcept

/**
 * The play above the play call, drawn: a formation and a play on the sheet
 * turned into men, lines and zones. The engine keeps personnel and concepts,
 * not spots, so the alignment is a picture read from the personnel group and
 * the formation's name (Shotgun, Pistol, I-Form, Trips, Bunch, ...). What it
 * must get right is the call: the first read is the man the engine throws to
 * (`skillPlayers`: receivers, then tight ends, then backs), and the blockers,
 * rushers and deep men are the call's.
 */
object PlayDiagram {

    enum class Kind { LINEMAN, QB, BACK, TIGHT_END, RECEIVER, DEFENDER }

    /** [x] across the field, 0..1; [y] yards from the line of scrimmage, + downfield for the offence. */
    data class Spot(val x: Float, val y: Float)

    /** [read]: his place in the quarterback's progression, 1-4, on a pass; null otherwise. */
    data class Man(val at: Spot, val kind: Kind, val key: Boolean = false, val read: Int? = null)

    enum class LineKind { ROUTE, RUN, BLOCK, FAKE, BLITZ, MAN }

    data class Line(val points: List<Spot>, val kind: LineKind, val key: Boolean = false)

    data class Zone(val at: Spot, val rx: Float, val ry: Float)

    data class Drawing(
        val offense: List<Man>,
        val defense: List<Man>,
        val lines: List<Line>,
        val zones: List<Zone>,
        val caption: String,
    )

    /** The widest the drawn field gets, in dp: past it a wide window centres it. */
    const val FIELD_MAX_WIDTH = 480f

    /** Width to height of the drawn field, the same on a phone and a tablet. */
    private const val FIELD_ASPECT = 1.7f

    /** The field's width and height in dp for [availableWidth] dp of card. */
    fun fieldSize(availableWidth: Float): Pair<Float, Float> {
        val width = minOf(availableWidth, FIELD_MAX_WIDTH)
        return width to width / FIELD_ASPECT
    }

    /**
     * The coordinator's call as the sheet's [play] it reads as (`Playbooks.nameOf`
     * is the nearest play), with the details he actually chose: his target,
     * blockers and fake are his own, not the sheet's.
     */
    fun asCalled(play: Play, call: OffensivePlayCall): Play = when (call) {
        is OffensivePlayCall.Pass -> play.copy(target = call.primaryTarget, protect = call.extraProtectors,
            playAction = call.playAction)
        is OffensivePlayCall.Run -> play.copy(playAction = call.playAction)
        else -> play
    }

    /** The same for a defensive call: his rushers, box and bracket. */
    fun asCalled(play: Play, call: DefensivePlayCall): Play =
        play.copy(rushers = call.extraRushers, box = call.boxAdd, bracket = call.doubledTarget)

    // ---- offence ---------------------------------------------------------

    /** Where the eleven stand: the skill men in the engine's target order. */
    private class Lineup(
        val line: List<Spot>,
        val qb: Spot,
        val receivers: List<Spot>,
        val tightEnds: List<Spot>,
        val backs: List<Spot>,
    ) {
        val skill: List<Pair<Kind, Spot>> get() = receivers.map { Kind.RECEIVER to it } +
            tightEnds.map { Kind.TIGHT_END to it } + backs.map { Kind.BACK to it }
    }

    private const val ON_LINE = -0.6f
    private const val OFF_LINE = -1.6f

    private fun lineUp(personnel: Personnel, name: String): Lineup {
        val n = name.lowercase()
        val line = (0 until 5).map { Spot(0.5f + (it - 2) * 0.052f, ON_LINE) }
        val shotgun = "shotgun" in n || "empty" in n
        val pistol = "pistol" in n
        val qb = Spot(0.5f, if (shotgun) -5f else if (pistol) -4f else -1.2f)

        // With the receivers bunched to the right, the first tight end balances it on the left.
        val strongRight = listOf("trips", "bunch", "quads").any { it in n }
        val tightEnds = buildList {
            val wing = "wing" in n
            val yOff = "y-off" in n
            repeat(personnel.tightEnds) { i ->
                val spot = when {
                    i == 0 && wing -> Spot(0.69f, OFF_LINE)
                    i == 0 && yOff -> Spot(0.62f, -2.2f)
                    i == 0 -> Spot(0.655f, ON_LINE)
                    i == 1 -> Spot(0.345f, ON_LINE)
                    else -> Spot(0.70f, OFF_LINE)
                }
                add(if (strongRight && i < 2) Spot(1f - spot.x, spot.y) else spot)
            }
        }

        val count = personnel.receivers
        val right = when {
            "trips" in n || "bunch" in n -> minOf(3, count)
            "quads" in n -> minOf(4, count)
            "twins" in n -> minOf(2, count)
            else -> count / 2
        }
        val left = count - right
        val bunch = "bunch" in n
        val receivers = buildList {
            // Outside men first, so WR1 and WR2 are the split ends, as a book reads.
            val rightSpots = if (bunch) listOf(Spot(0.72f, ON_LINE), Spot(0.765f, OFF_LINE), Spot(0.69f, -2.4f))
            else sideSpots(+1)
            val leftSpots = sideSpots(-1)
            val l = leftSpots.take(left)
            val r = rightSpots.take(right)
            val outside = listOfNotNull(l.firstOrNull(), r.firstOrNull())
            addAll(outside)
            addAll(l.drop(1) + r.drop(1))
        }

        // The tailback first: skillPlayers lists RB1 before the fullback (Lineup.kt).
        val backs = buildList {
            val iForm = listOf("i-form", "power i", "strong i").any { it in n } || n == "goal line"
            val proSet = "pro set" in n
            when {
                "empty" in n -> {
                    // The back splits out, beside the receivers on the open side.
                    val used = receivers.count { it.x < 0.5f }
                    repeat(personnel.backs) { add(sideSpots(-1)[minOf(used + it, 3)]) }
                }
                personnel.backs >= 2 && proSet -> { add(Spot(0.44f, -5f)); add(Spot(0.56f, -5f)) }
                personnel.backs >= 2 && iForm -> {
                    add(Spot(0.5f, -7f))
                    add(Spot(if ("strong" in n) 0.555f else 0.5f, -4f))
                }
                shotgun -> {
                    add(Spot(0.565f, -5f))
                    if (personnel.backs >= 2) add(Spot(0.435f, -5f))
                }
                pistol -> {
                    add(Spot(0.5f, -7f))
                    if (personnel.backs >= 2) add(Spot(0.56f, -4f))
                }
                else -> {
                    add(Spot(0.5f, -6.5f))
                    if (personnel.backs >= 2) add(Spot(0.5f, -4f))
                }
            }
        }
        return Lineup(line, qb, receivers, tightEnds, backs)
    }

    /** A side's receiver spots, outside in. */
    private fun sideSpots(side: Int): List<Spot> {
        val xs = listOf(0.06f, 0.17f, 0.26f, 0.33f)
        return xs.mapIndexed { i, x -> Spot(if (side > 0) 1f - x else x, if (i == 0) ON_LINE else OFF_LINE) }
    }

    /** The drawing for an offensive [formation], with [play] run from it if one is picked. */
    fun offense(formation: Formation, play: Play?): Drawing {
        val personnel = formation.personnel ?: error("${formation.name} is not an offensive formation")
        val lineup = lineUp(personnel, formation.name)
        val skill = lineup.skill
        val lines = mutableListOf<Line>()
        var keyIndex = -1
        var caption = formation.name
        // Each eligible man's place in the progression, as the engine reads it.
        var readOf: Map<Int, Int> = emptyMap()

        if (play?.run != null) {
            val concept = play.run!!
            val carrier = if (concept == RunConcept.QB_SNEAK || concept == RunConcept.QB_KEEP) lineup.qb
            else lineup.backs.firstOrNull() ?: lineup.qb
            lines += Line(runPath(concept, carrier), LineKind.RUN, key = true)
            if (concept == RunConcept.POWER || concept == RunConcept.COUNTER || concept == RunConcept.TRAP) {
                // The backside guard pulls to lead it.
                val guard = lineup.line[1]
                lines += Line(listOf(guard, Spot(guard.x + 0.04f, guard.y - 1f), Spot(0.6f, 0.4f)), LineKind.BLOCK)
            }
            if (concept == RunConcept.QB_KEEP) lineup.backs.firstOrNull()?.let { rb ->
                lines += Line(listOf(lineup.qb, Spot(rb.x, rb.y + 1f)), LineKind.FAKE)
            }
            caption = "${formation.name} · ${play.name} - ${concept.label}"
        } else if (play?.pass != null) {
            val concept = play.pass!!
            keyIndex = play.target.coerceIn(0, skill.size - 1)
            val call = Playbooks.offense(formation, play) as OffensivePlayCall.Pass
            // Kept in to block and the read order: the engine's own rules (ReadOrder).
            val blockers = ReadOrder.blockers(call, personnel)
            readOf = ReadOrder.forCall(call, personnel).withIndex().associate { (i, r) -> r.slot to i + 1 }
            skill.forEachIndexed { i, (kind, at) ->
                when {
                    i == keyIndex -> lines += Line(route(concept, at), LineKind.ROUTE, key = true)
                    i in blockers -> lines += Line(listOf(at, Spot(at.x, at.y + 1.4f)), LineKind.BLOCK)
                    else -> lines += Line(route(complement(concept, kind, at), at), LineKind.ROUTE)
                }
            }
            if (play.playAction) {
                val rb = lineup.backs.first()
                lines += Line(listOf(lineup.qb, Spot(rb.x, rb.y + 1f)), LineKind.FAKE)
            }
            val bits = buildList {
                add(concept.label)
                if (play.playAction) add("play action")
                if (play.protect > 0) add("${play.protect} kept in to block")
                add("first read ${roleName(skill, keyIndex)}")
            }
            caption = "${formation.name} · ${play.name} - ${bits.joinToString(", ")}"
        }

        val men = lineup.line.map { Man(it, Kind.LINEMAN) } + Man(lineup.qb, Kind.QB) +
            skill.mapIndexed { i, (kind, at) -> Man(at, kind, key = i == keyIndex, read = readOf[i]) }
        return Drawing(men, emptyList(), lines, emptyList(), caption)
    }

    /** "WR1", "TE", "TE2", "RB": the man as a call sheet names him. */
    private fun roleName(skill: List<Pair<Kind, Spot>>, index: Int): String {
        val kind = skill[index].first
        val sameKind = skill.count { it.first == kind }
        val nth = skill.take(index + 1).count { it.first == kind }
        val base = when (kind) {
            Kind.RECEIVER -> "WR"
            Kind.TIGHT_END -> "TE"
            else -> if (sameKind > 1 && nth == 2) "FB" else "RB"
        }
        return when {
            kind == Kind.RECEIVER -> "$base$nth"
            kind == Kind.TIGHT_END && sameKind > 1 -> "$base$nth"
            else -> base
        }
    }

    private fun clampX(x: Float) = x.coerceIn(0.03f, 0.97f)

    /** A route from [at] for [concept]: out is toward his sideline, in toward the ball. */
    private fun route(concept: PassConcept, at: Spot): List<Spot> {
        val out = if (at.x >= 0.5f) 1f else -1f
        val x = at.x
        fun s(dx: Float, y: Float) = Spot(clampX(x + dx), y)
        return when (concept) {
            PassConcept.SCREEN -> listOf(at, s(out * 0.05f, at.y - 1.5f))
            PassConcept.FLAT -> listOf(at, s(out * 0.03f, 1.5f), Spot(if (out > 0) 0.88f else 0.12f, 2.5f))
            PassConcept.SLANT -> listOf(at, s(0f, 2f), s(-out * 0.14f, 6f))
            PassConcept.STICK -> listOf(at, s(0f, 6f), s(-out * 0.03f, 5.5f))
            PassConcept.CROSSER -> listOf(at, s(0f, 3f), s(-out * 0.42f, 7f))
            PassConcept.CURL -> listOf(at, s(0f, 12f), s(-out * 0.02f, 10.5f))
            PassConcept.DIG -> listOf(at, s(0f, 14f), s(-out * 0.28f, 14f))
            PassConcept.OUT -> listOf(at, s(0f, 12f), s(out * 0.12f, 12f))
            PassConcept.CORNER -> listOf(at, s(0f, 11f), s(out * 0.14f, 18f))
            PassConcept.POST -> listOf(at, s(0f, 12f), s(-out * 0.14f, 19.5f))
            PassConcept.GO -> listOf(at, s(0f, 20f))
            PassConcept.SEAM -> listOf(at, s(-out * 0.02f, 19f))
        }
    }

    /** What a man who is not the first read runs, so the picture reads as one play. */
    private fun complement(key: PassConcept, kind: Kind, at: Spot): PassConcept {
        val outside = at.x <= 0.07f || at.x >= 0.93f
        return when (kind) {
            Kind.BACK -> PassConcept.FLAT
            Kind.TIGHT_END -> if (key.airYards <= 6) PassConcept.STICK else PassConcept.FLAT
            else -> when {
                outside -> if (key == PassConcept.GO) PassConcept.CURL else PassConcept.GO
                key.airYards <= 6 -> if (key == PassConcept.SLANT) PassConcept.STICK else PassConcept.SLANT
                key.airYards <= 15 -> if (key == PassConcept.CURL) PassConcept.DIG else PassConcept.CURL
                else -> if (key == PassConcept.DIG) PassConcept.CURL else PassConcept.DIG
            }
        }
    }

    private fun runPath(concept: RunConcept, from: Spot): List<Spot> = when (concept) {
        RunConcept.INSIDE_ZONE -> listOf(from, Spot(0.54f, -1f), Spot(0.55f, 5f))
        RunConcept.OUTSIDE_ZONE -> listOf(from, Spot(0.62f, -2f), Spot(0.72f, 0f), Spot(0.76f, 5f))
        RunConcept.POWER -> listOf(from, Spot(0.56f, -1f), Spot(0.57f, 5f))
        RunConcept.COUNTER -> listOf(from, Spot(from.x - 0.05f, from.y + 0.5f), Spot(0.57f, 0f), Spot(0.6f, 5f))
        RunConcept.DUO -> listOf(from, Spot(0.48f, -1f), Spot(0.47f, 5f))
        RunConcept.TRAP -> listOf(from, Spot(0.5f, 0f), Spot(0.5f, 5f))
        RunConcept.DRAW -> listOf(from, Spot(from.x, from.y - 0.6f), Spot(0.5f, 0f), Spot(0.52f, 6f))
        RunConcept.TOSS -> listOf(from, Spot(0.75f, from.y + 0.5f), Spot(0.82f, 0f), Spot(0.85f, 5f))
        RunConcept.QB_SNEAK -> listOf(from, Spot(0.5f, 2f))
        RunConcept.QB_KEEP -> listOf(from, Spot(0.66f, from.y + 1f), Spot(0.74f, 0f), Spot(0.78f, 5f))
    }

    // ---- defence ---------------------------------------------------------

    private enum class Role { LINE, BACKER, CORNER, SAFETY }

    private data class Defender(val at: Spot, val role: Role)

    private fun counts(front: DefensiveFront): Triple<Int, Int, Int> = when (front) {
        DefensiveFront.FOUR_THREE_OVER, DefensiveFront.FOUR_THREE_UNDER -> Triple(4, 3, 4)
        DefensiveFront.THREE_FOUR_TWO_GAP, DefensiveFront.THREE_FOUR_ONE_GAP -> Triple(3, 4, 4)
        DefensiveFront.NICKEL_FOUR_TWO -> Triple(4, 2, 5)
        DefensiveFront.DIME_FOUR_ONE -> Triple(4, 1, 6)
        DefensiveFront.THREE_THREE_FIVE -> Triple(3, 3, 5)
        DefensiveFront.GOAL_LINE -> Triple(6, 2, 3)
    }

    private fun spread(n: Int, from: Float, to: Float): List<Float> =
        if (n == 1) listOf((from + to) / 2) else List(n) { from + (to - from) * it / (n - 1) }

    private fun deepSpots(n: Int): List<Spot> = when (n) {
        1 -> listOf(Spot(0.5f, 13f))
        2 -> listOf(Spot(0.3f, 12f), Spot(0.7f, 12f))
        3 -> listOf(Spot(0.15f, 11f), Spot(0.5f, 13f), Spot(0.85f, 11f))
        4 -> listOf(Spot(0.12f, 11f), Spot(0.37f, 12f), Spot(0.63f, 12f), Spot(0.88f, 11f))
        else -> emptyList()
    }

    /** The drawing for a defensive [formation] (a front), with [play] (a coverage or pressure) if picked. */
    fun defense(formation: Formation, play: Play?): Drawing {
        val front = formation.front ?: error("${formation.name} is not a defensive formation")
        val (dl, lb, db) = counts(front)
        val shade = when (front) {
            DefensiveFront.FOUR_THREE_OVER -> 0.02f
            DefensiveFront.FOUR_THREE_UNDER -> -0.02f
            else -> 0f
        }
        val lineWidth = if (dl >= 6) 0.15f else 0.1f
        val threeFour = front == DefensiveFront.THREE_FOUR_ONE_GAP || front == DefensiveFront.THREE_FOUR_TWO_GAP
        val safetySpots = listOf(Spot(0.35f, 8f), Spot(0.65f, 8f), Spot(0.2f, 5f), Spot(0.8f, 5f))
        val base: List<Defender> =
            spread(dl, 0.5f - lineWidth, 0.5f + lineWidth).map { Defender(Spot(it + shade, 1.8f), Role.LINE) } +
                (if (threeFour) {
                    listOf(Defender(Spot(0.33f, 2f), Role.BACKER), Defender(Spot(0.67f, 2f), Role.BACKER)) +
                        spread(lb - 2, 0.45f, 0.55f).map { Defender(Spot(it, 5f), Role.BACKER) }
                } else {
                    spread(lb, 0.4f, 0.6f).map { Defender(Spot(it, 5f), Role.BACKER) }
                }) +
                listOf(Defender(Spot(0.06f, 6f), Role.CORNER), Defender(Spot(0.94f, 6f), Role.CORNER)) +
                List(db - 2) { Defender(safetySpots[it], Role.SAFETY) }
        // Men are picked by index: two can stand on the same spot only by accident.
        fun indicesOf(role: Role) = base.indices.filter { base[it].role == role }
        val safeties = indicesOf(Role.SAFETY)
        val backers = indicesOf(Role.BACKER)
        val corners = indicesOf(Role.CORNER)

        val coverage = play?.coverage
        val reference = lineUp(Personnel.P_11, "Shotgun Doubles")
        val lines = mutableListOf<Line>()
        val zones = mutableListOf<Zone>()

        val deepCount = coverage?.deepDefenders ?: minOf(2, safeties.size)
        val deepOrder = when {
            coverage == Coverage.TAMPA_2 ->
                safeties.take(2) + backers.sortedBy { kotlin.math.abs(base[it].at.x - 0.5f) }.take(1) + corners
            deepCount >= 3 -> corners + safeties
            else -> safeties + corners
        }
        // A thin secondary (goal line) fills the last deep spots with backers.
        val deep = (deepOrder + backers.filter { it !in deepOrder }).take(deepCount)
        val moved = deep.zip(deepSpots(deepCount)).toMap().toMutableMap()

        // A box add rolls a safety down, or with none to spare brings a backer up;
        // a box less drops a backer.
        val boxSafety = safeties.firstOrNull { it !in deep }
        if (play != null && play.box > 0) {
            if (boxSafety != null) moved[boxSafety] = Spot(0.5f, 7f)
            else backers.firstOrNull { it !in deep }?.let { moved[it] = Spot(base[it].at.x, 3.2f) }
        }
        if (play != null && play.box < 0) backers.firstOrNull { it !in deep }?.let { moved[it] = Spot(base[it].at.x, 7f) }
        val men = base.mapIndexed { i, d -> moved[i]?.let { d.copy(at = it) } ?: d }

        if (play != null) {
            val rushers = (backers + safeties + corners).filter { it !in deep }.take(play.rushers)
            rushers.forEach { r ->
                val at = men[r].at
                lines += Line(listOf(at, Spot(0.5f + (at.x - 0.5f) * 0.3f, -3f)), LineKind.BLITZ)
            }

            val cover = men.indices.filter { men[it].role != Role.LINE && it !in deep && it !in rushers }
            val targets = reference.skill.map { it.second }
            if (coverage != null && coverage.man) {
                // Paired left to right, so no two assignments cross; spare men are the
                // ones nearest the ball (backs first), spare defenders sit in the middle.
                val covered = targets.sortedBy { kotlin.math.abs(it.x - 0.5f) }.drop(maxOf(0, targets.size - cover.size))
                    .sortedBy { it.x }
                val covering = cover.sortedBy { if (men[it].role == Role.BACKER) 1 else 0 }.take(covered.size)
                    .sortedBy { men[it].at.x }
                covering.zip(covered).forEach { (d, t) -> lines += Line(listOf(men[d].at, Spot(t.x, 2f)), LineKind.MAN) }
            } else if (coverage != null) {
                deep.forEach { zones += Zone(Spot(men[it].at.x, men[it].at.y + 2f), 0.5f / deepCount.coerceAtLeast(1) * 0.9f, 4f) }
                cover.forEach { zones += Zone(Spot(men[it].at.x, maxOf(men[it].at.y, 5f)), 0.08f, 2.5f) }
            }
            if (play.bracket != null) {
                val top = targets[play.bracket!!.coerceIn(0, targets.size - 1)]
                (cover + deep).sortedBy { kotlin.math.abs(men[it].at.x - top.x) }.take(2).forEach { d ->
                    lines += Line(listOf(men[d].at, Spot(top.x, 3f)), LineKind.MAN, key = true)
                }
            }
        }

        val caption = if (play == null) formation.name else {
            val bits = buildList {
                coverage?.let { add(it.label) }
                if (play.rushers > 0) add("${play.rushers} extra rusher" + if (play.rushers > 1) "s" else "")
                if (play.box > 0) add(if (boxSafety != null) "a safety in the box" else "an extra man in the box")
                if (play.box < 0) add("a lighter box")
                // doubledTarget indexes the offence's own order, whatever its personnel:
                // its first target, a tight end against goal-line personnel.
                if (play.bracket != null) add(if (play.bracket == 0) "bracket on their top target"
                    else "bracket on their No. ${play.bracket!! + 1} target")
            }
            "${formation.name} · ${play.name}" + if (bits.isEmpty()) "" else " - ${bits.joinToString(", ")}"
        }
        val offense = reference.line.map { Man(it, Kind.LINEMAN) } + Man(reference.qb, Kind.QB) +
            reference.skill.map { (kind, at) -> Man(at, kind) }
        return Drawing(offense, men.map { Man(it.at, Kind.DEFENDER) }, lines, zones, caption)
    }
}

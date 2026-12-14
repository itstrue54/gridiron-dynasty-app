package com.nflsim.engine.sim

import com.nflsim.engine.model.Player
import com.nflsim.engine.model.Position
import com.nflsim.engine.model.RatingId
import com.nflsim.engine.rng.Rng
import kotlin.math.roundToInt

internal object PassResolution {

    private fun weightedRusher(
        rushers: List<Player>,
        scheme: com.nflsim.engine.ratings.Scheme,
        rng: Rng,
    ): Player? {
        if (rushers.isEmpty()) return null
        val weights = rushers.map {
            (rate(it, RatingId.FINESSE_MOVES, scheme) + rate(it, RatingId.POWER_MOVES, scheme))
                .toFloat()
        }
        var roll = rng.nextFloat() * weights.sum()
        weights.forEachIndexed { i, w ->
            roll -= w
            if (roll <= 0f) return rushers[i]
        }
        return rushers.last()
    }


    fun resolve(
        ctx: PlayContext,
        call: OffensivePlayCall.Pass,
        def: DefensivePlayCall,
        rng: Rng,
        /** What happened before the snap; null plays as a clean read (direct callers, old tests). */
        preSnap: PreSnapResult? = null,
    ): PlayResult {
        val t = ctx.tuning
        val off = ctx.offense.scheme
        val dfs = ctx.defense.scheme
        val qb = ctx.offense.quarterback
        val values = mutableMapOf<String, Float>()

        // ---- protection -------------------------------------------------
        val blockers = 5 + call.extraProtectors
        val linePass = ctx.offense.line.averageRating(RatingId.PASS_BLOCK, off)
        val rushers = ctx.defense.passRushers.take(def.rushers.coerceAtLeast(1))
        val rushPower = rushers.averageRating(RatingId.POWER_MOVES, dfs)
        val rushFinesse = rushers.averageRating(RatingId.FINESSE_MOVES, dfs)
        val rushStrength = maxOf(rushPower, rushFinesse) * t.passing.rushBlendStrong + minOf(rushPower, rushFinesse) * t.passing.rushBlendWeak

        val numbers = (blockers - def.rushers) * t.blocking.extraBlockerValue
        val actionHelp = if (call.playAction) t.passing.playActionProtection else 0f
        val quickRelease = if (call.concept.quick) 9f else 0f

        // Road offences fire late because they cannot hear the snap count.
        val noiseCost = (ctx.crowdNoise / 100f) * t.blocking.crowdNoiseProtectionCost

        val protection = linePass - rushStrength + numbers + actionHelp + quickRelease - noiseCost
        values["protection"] = protection

        val pressureChance = logistic(-protection / t.passing.pressureScale)
        val pressured = rng.nextFloat() < pressureChance
        values["pressureChance"] = pressureChance

        // ---- sack, scramble or throw under duress ------------------------
        if (pressured) {
            val escape = rate(qb, RatingId.BREAK_SACK, off)
            val sackChance = t.passing.sackGivenPressure * (t.passing.sackEscapeBase - escape / t.passing.sackEscapeScale)
            if (rng.nextFloat() < sackChance) {
                // Real sacks average about 7 and essentially never pass 15.
                // An uncapped exponential draw produced a 27 yard loss.
                val rawLoss = (t.passing.sackLossBase + rng.exponential(t.passing.sackLossMean)).coerceAtMost(15f).roundToInt()
                val loss = -minOf(rawLoss, (ctx.state.yardLine - 1).coerceAtLeast(1))
                // Weighted by rush skill rather than always the best man, or
                // one edge rusher finishes the season with 62 sacks.
                val sacker = weightedRusher(rushers, dfs, rng)
                // Strip-sack: the ball comes out and the defence has it.
                if (rng.nextFloat() < t.passing.stripSackLost) {
                    return PlayResult(
                        outcome = PlayOutcome.SACK,
                        yards = loss,
                        clockRunoff = t.gameFlow.runPlayClockRunoff,
                        passer = qb.id, ballCarrier = qb.id, tackler = sacker?.id,
                        turnover = true,
                        log = SimLog(values + ("sackChance" to sackChance),
                            PlayLines.write("pass.sack.fumble", ctx.words,
                                "qb" to qb.name, "sacker" to (sacker?.lastName ?: "the rush"))),
                    )
                }
                return PlayResult(
                    outcome = PlayOutcome.SACK,
                    yards = loss,
                    clockRunoff = t.gameFlow.runPlayClockRunoff,
                    passer = qb.id, ballCarrier = qb.id, tackler = sacker?.id,
                    log = SimLog(values + ("sackChance" to sackChance),
                        if (sacker != null) PlayLines.write("pass.sack", ctx.words,
                            "sacker" to sacker.lastName, "qb" to qb.name, "loss" to -loss)
                        else PlayLines.write("pass.sack.team", ctx.words, "qb" to qb.name, "loss" to -loss)),
                )
            }

            val scrambleUrge = rate(qb, RatingId.SCRAMBLING, off) / 99f
            if (rng.nextFloat() < scrambleUrge * t.passing.scrambleRate) {
                val gain = (rng.gaussian(t.passing.scrambleMean, t.passing.scrambleSpread) +
                    (rate(qb, RatingId.SPEED, off) - 70) * t.passing.scrambleSpeed)
                    .roundToInt().coerceIn(-3, ctx.state.yardsToGoal)
                return PlayResult(
                    outcome = PlayOutcome.SCRAMBLE, yards = gain,
                    clockRunoff = t.gameFlow.runPlayClockRunoff,
                    passer = qb.id, ballCarrier = qb.id,
                    log = SimLog(values,
                        if (gain > 0) PlayLines.write("pass.scramble", ctx.words, "qb" to qb.name, "gain" to gain)
                        else PlayLines.write("pass.scramble.stopped", ctx.words, "qb" to qb.name)),
                )
            }

            if (rng.nextFloat() < t.passing.throwawayRate * (rate(qb, RatingId.AWARENESS, off) / 99f)) {
                return PlayResult(
                    outcome = PlayOutcome.THROWAWAY, yards = 0,
                    clockRunoff = t.gameFlow.incompleteClockRunoff, passer = qb.id,
                    log = SimLog(values, PlayLines.write("pass.throwaway", ctx.words, "qb" to qb.name)),
                )
            }
        }

        // ---- the progression ----------------------------------------------
        val targets = ctx.offense.skillPlayers
        if (targets.isEmpty()) {
            return PlayResult(PlayOutcome.INCOMPLETE, 0, t.gameFlow.incompleteClockRunoff,
                passer = qb.id, log = SimLog(values, PlayLines.write("pass.nobody_open", ctx.words)))
        }
        val reads = ReadOrder.forCall(call, call.personnel)
            .map { Read(it.slot.coerceIn(0, targets.size - 1), it.airYards) }
            .distinctBy { it.slot }

        /** How open [read]'s man is against his cover man: today's matchup, at that route's depth. */
        fun openness(read: Read): Pair<Float, Player> {
            val receiver = targets[read.slot]
            val air = read.airYards
            val routeRating = when {
                air <= 6 -> RatingId.ROUTE_SHORT
                air <= 16 -> RatingId.ROUTE_MID
                else -> RatingId.ROUTE_DEEP
            }
            val defender = coverageDefenderFor(ctx, receiver, read.slot)
            val coverageSkill = if (def.coverage.man)
                rate(defender, RatingId.MAN_COVERAGE, dfs) else rate(defender, RatingId.ZONE_COVERAGE, dfs)
            var win = rate(receiver, routeRating, off) +
                rate(receiver, RatingId.RELEASE, off) * t.coverage.releaseWeight -
                coverageSkill * t.coverage.coverageWeight +
                ctx.offEdge - ctx.defEdge
            if (!def.coverage.man) win += t.coverage.zoneCushion
            if (def.isBlitz) win += def.extraRushers * t.coverage.blitzCoverageCost
            if (def.doubledTarget == read.slot) win -= t.coverage.doubleTeamPenalty
            // Deep shots into a loaded shell are harder than the raw matchup says.
            if (air >= 18) win -= (def.coverage.deepDefenders - 1) * t.coverage.deepHelp
            // The red zone is hard because the field runs out. Safeties who would
            // be playing twenty yards deep are now standing on the goal line.
            if (ctx.state.yardsToGoal <= 20) {
                win -= (20 - ctx.state.yardsToGoal) * t.coverage.redZoneCompression
            }
            return win to defender
        }

        // How far he gets: a clean pocket gives him time to work it, the rush
        // cuts it short, and a quick processor gets through more.
        val awareness = rate(qb, RatingId.AWARENESS, off)
        val processing = (awareness + rate(qb, RatingId.PLAY_RECOGNITION, off)) / 2f
        val budget = ((if (pressured) t.passing.pressuredReads else t.passing.cleanReads) +
            (processing - 70f) * t.passing.readsPerProcessing + rng.nextFloat())
            .toInt().coerceIn(1, reads.size)
        val lockChance = t.passing.lockOnBase * ((t.passing.lockOnNone - processing) / t.passing.lockOnRange).coerceIn(0f, 1f)
        val wouldLock = reads.size > 1 && rng.nextFloat() < lockChance
        val noise = t.passing.readNoise * (100f - awareness) / t.passing.readNoiseRange
        val cushion = if (preSnap?.misread == true) t.coverage.misreadCushion else 0f
        val lateDown = ctx.state.down >= 3

        val looks = mutableListOf<Pair<Float, Player>>()
        var thrownAt = -1
        var bestAt = 0
        var bestSeen = Float.NEGATIVE_INFINITY
        var lockedOn = false
        for (i in 0 until budget) {
            val o = openness(reads[i])
            looks += o
            var seen = o.first + cushion + rng.gaussian(0f, noise)
            if (lateDown && reads[i].airYards < ctx.state.distance) seen -= t.passing.shortOfSticks
            if (seen > bestSeen) { bestSeen = seen; bestAt = i }
            if (seen >= t.passing.openBar) { thrownAt = i; break }
            // He never comes off his first look - when he had another look to come off to.
            if (i == 0 && wouldLock && budget > 1) { thrownAt = 0; lockedOn = true; break }
        }
        val forced = thrownAt < 0
        if (forced) thrownAt = bestAt
        // He threw it because the misread made a covered man look open.
        val fooled = cushion > 0f && !forced && !lockedOn && looks[thrownAt].first < t.passing.openBar
        val read = reads[thrownAt]
        val receiver = targets[read.slot]
        var (routeWin, defender) = looks[thrownAt]
        val air0 = read.airYards
        val first = thrownAt == 0
        val stop = if (first) call.concept.stop else air0 <= t.passing.checkdownAirYards
        val routeWord = when {
            first -> call.concept.label
            air0 <= t.passing.checkdownAirYards -> "checkdown"
            air0 <= 9 -> "underneath route"
            air0 <= 16 -> "intermediate route"
            else -> "deep route"
        }

        val accuracy = when {
            air0 <= 6 -> rate(qb, RatingId.THROW_ACC_SHORT, off)
            air0 <= 16 -> rate(qb, RatingId.THROW_ACC_MID, off)
            else -> rate(qb, RatingId.THROW_ACC_DEEP, off)
        }

        // An underneath defender who reads it breaks on the throw.
        var jumped = false
        if (!def.coverage.man && air0 in t.coverage.jumpMinAirYards..t.coverage.jumpMaxAirYards) {
            val jumper = ctx.defense.linebackers.ifEmpty { ctx.defense.safeties }
                .maxByOrNull { rate(it, RatingId.PLAY_RECOGNITION, dfs) }
            if (jumper != null) {
                val chance = (t.coverage.jumpBase +
                    (rate(jumper, RatingId.PLAY_RECOGNITION, dfs) - accuracy) * t.coverage.jumpPerPoint)
                    .coerceIn(0f, t.coverage.jumpMax)
                if (rng.nextFloat() < chance) {
                    jumped = true
                    routeWin -= t.coverage.jumpPenalty
                    defender = jumper
                }
            }
        }

        values["routeWin"] = routeWin
        values["readThrown"] = (thrownAt + 1).toFloat()
        values["readsSeen"] = looks.size.toFloat()
        // How many reads he had: the summary's "Read N of M" counts these, not the sheet's order.
        values["readsOrdered"] = reads.size.toFloat()
        // How open his first read was, thrown to or not: what the bar is set against.
        values["read1Win"] = looks[0].first
        if (lockedOn) values["lockedOn"] = 1f
        if (forced) values["forced"] = 1f
        if (jumped) values["jumped"] = 1f
        if (fooled) values["fooled"] = 1f

        // The stages: only what changed the story. A routine first read says nothing.
        val stages = buildList {
            when {
                lockedOn -> add(PlayLines.write("read.locked", ctx.words, "qb" to qb.lastName, "receiver" to receiver.lastName))
                // Forced only when he worked through reads and found nothing; one
                // look under pressure is just a throw.
                forced && looks.size > 1 -> add(PlayLines.write("read.forced", ctx.words, "qb" to qb.lastName, "receiver" to receiver.lastName))
                !first -> add(PlayLines.write("read.progress", ctx.words, "qb" to qb.lastName,
                    "first" to targets[reads[0].slot].lastName, "receiver" to receiver.lastName,
                    "nth" to ORDINALS[thrownAt.coerceAtMost(ORDINALS.size - 1)]))
            }
        }
        // A jumped route is told once the throw's fate is known: broken up or
        // picked, the defender won; caught anyway, he was a step late.
        fun told(caught: Boolean): List<String> = if (!jumped) stages else
            stages + PlayLines.write(if (caught) "read.jumped.late" else "read.jumped", ctx.words,
                "defender" to defender.lastName, "receiver" to receiver.lastName)

        var completion = t.passing.baseCompletion +
            ((accuracy - 70) * t.passing.accuracyWeight + routeWin * t.passing.separationWeight) / t.passing.completionScale -
            t.passing.depthPenaltyPerYard * air0.coerceAtLeast(0) -
            ctx.weather.passPenalty(air0, t.weather)
        if (pressured) completion *= t.passing.pressureCompletionMult *
            (t.passing.poiseBase + rate(qb, RatingId.THROW_UNDER_PRESSURE, off) / t.passing.poiseScale)
        completion = completion.coerceIn(t.passing.completionMin, t.passing.completionMax)
        values["completionChance"] = completion

        // ---- interception -----------------------------------------------
        val intChance = (t.passing.interceptionBase +
            t.passing.interceptionCoverageScale * (-routeWin / t.passing.interceptionCoverageRange).coerceAtLeast(0f) +
            (70 - awareness) * t.passing.interceptionAwareness +
            (if (fooled) t.coverage.fooledInterception else 0f))
            .coerceIn(t.passing.interceptionMin, t.passing.interceptionMax) * (if (pressured) t.passing.interceptionPressure else 1f)
        values["interceptionChance"] = intChance

        if (rng.nextFloat() < intChance) {
            return PlayResult(
                outcome = PlayOutcome.INTERCEPTION, yards = 0,
                clockRunoff = t.gameFlow.incompleteClockRunoff,
                passer = qb.id, target = receiver.id, tackler = defender.id, turnover = true, coverage = defender.id,
                log = SimLog(values, PlayLines.write("pass.interception", ctx.words,
                    "defender" to defender.name, "concept" to routeWord, "qb" to qb.lastName), told(caught = false)),
            )
        }

        if (rng.nextFloat() >= completion) {
            return PlayResult(
                outcome = PlayOutcome.INCOMPLETE, yards = 0,
                clockRunoff = t.gameFlow.incompleteClockRunoff,
                passer = qb.id, target = receiver.id, coverage = defender.id,
                log = SimLog(values, PlayLines.write("pass.incomplete", ctx.words,
                    "qb" to qb.lastName, "concept" to routeWord, "receiver" to receiver.lastName), told(caught = false)),
            )
        }

        // ---- caught ------------------------------------------------------
        var thrown = air0 * t.passing.airYardsScale + rng.gaussian(0f, t.passing.airYardsSpread)
        // A receiver who gets behind his man is thrown to where he is: only
        // ever further, and further on a deeper route. Not in the red zone,
        // where there is no behind.
        if (t.passing.airYardsTail > 0f && air0 > 0 && !stop && ctx.state.yardsToGoal > 20)
            thrown += rng.exponential(air0 * t.passing.airYardsTail)
        val air = thrown.roundToInt()
        val tackling = ctx.defense.secondary.averageRating(RatingId.TACKLE, dfs)
        val yacBase = (rate(receiver, RatingId.ELUSIVENESS, off) +
            rate(receiver, RatingId.BREAK_TACKLE, off)) / 2f
        var yac = (rng.exponential(t.passing.yacMean) + (yacBase - tackling) * t.passing.yacTackling) * t.passing.yacScale
        if (first && call.concept == PassConcept.SCREEN) yac += rng.exponential(t.passing.screenYac)
        if (!def.coverage.man) yac += t.passing.zoneYac
        // Caught in stride with room to run: the long plays a game turns on.
        val openField = (rate(receiver, RatingId.ELUSIVENESS, off) + rate(receiver, RatingId.SPEED, off)) / 2f
        val breakChance = (t.passing.yacBreakawayBase +
            (openField - 70f) * t.passing.yacBreakawayElusiveness -
            (tackling - 70f) * t.passing.yacBreakawayTackling).coerceIn(0f, t.passing.yacBreakawayMax) *
            (if (stop) t.passing.stopRouteBreakaway else 1f)
        val broke = t.passing.yacBreakawayBase > 0f && rng.nextFloat() < breakChance
        if (broke) {
            val extra = rng.exponential(t.passing.yacBreakawayYards)
            yac += extra
            values["yacBreakawayYards"] = extra
        }
        values["yacBreakChance"] = breakChance

        val total = (air + yac).roundToInt().coerceIn(-4, ctx.state.yardsToGoal)
        values["airYards"] = air.toFloat()
        values["yardsAfterCatch"] = yac

        // The man in coverage makes most of these; the rest are pursuit, which
        // is why a corner does not lead the league in tackles.
        val stopper = if (rng.nextFloat() < t.tackling.coverageShare) defender
        else RunResolution.tacklerFor(ctx, total, rng) ?: defender
        val helper = RunResolution.assisterFor(ctx, total, rng, stopper)

        // A catch can be lost, too: ball security, as on a carry. Not once he
        // is in the end zone.
        val catchFumble = t.passing.catchFumbleBase *
            (t.rushing.fumbleSecurityBase - rate(receiver, RatingId.BALL_SECURITY, off) / 99f) *
            ctx.weather.fumbleFactor(t.weather)
        values["catchFumbleChance"] = catchFumble
        if (total < ctx.state.yardsToGoal && rng.nextFloat() < catchFumble) {
            return PlayResult(
                outcome = PlayOutcome.COMPLETION, yards = total,
                clockRunoff = t.gameFlow.completionClockRunoff,
                passer = qb.id, target = receiver.id, ballCarrier = receiver.id, tackler = stopper.id,
                turnover = true, coverage = defender.id,
                log = SimLog(values, PlayLines.write("pass.complete.fumble", ctx.words,
                    "qb" to qb.lastName, "receiver" to receiver.name, "yards" to total), told(caught = true)),
            )
        }

        return PlayResult(
            outcome = PlayOutcome.COMPLETION, yards = total,
            clockRunoff = t.gameFlow.completionClockRunoff,
            passer = qb.id, target = receiver.id, ballCarrier = receiver.id, tackler = stopper.id,
            assister = helper?.id, coverage = defender.id,
            log = SimLog(values, PlayLines.write(
                when {
                    broke && total >= t.passing.catchAndRunYards -> "pass.catch_and_run"
                    total > 0 -> "pass.complete"
                    else -> "pass.complete.nothing"
                }, ctx.words,
                "qb" to qb.lastName, "receiver" to receiver.name, "concept" to routeWord,
                "yards" to total, "yardage" to PlayLines.yardage(total)), told(caught = true)),
        )
    }

    private val ORDINALS = listOf("first", "second", "third", "fourth")

    /**
     * Who is actually covering him. Receivers draw corners, backs and tight
     * ends draw linebackers and safeties - which is the whole reason a
     * receiving back is worth something.
     */
    private fun coverageDefenderFor(ctx: PlayContext, receiver: Player, index: Int): Player {
        val pool = when (receiver.position) {
            Position.WR -> ctx.defense.corners.ifEmpty { ctx.defense.safeties }
            Position.TE -> (ctx.defense.safeties + ctx.defense.linebackers)
            else -> (ctx.defense.linebackers + ctx.defense.safeties)
        }.ifEmpty { ctx.defense.secondary }.ifEmpty { ctx.defense.frontSeven }

        return pool[index.coerceIn(0, pool.size - 1)]
    }
}

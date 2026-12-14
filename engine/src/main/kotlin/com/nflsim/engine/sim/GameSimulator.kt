package com.nflsim.engine.sim

import com.nflsim.engine.model.RatingId
import com.nflsim.engine.model.Position
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.Team
import com.nflsim.engine.model.TeamId
import com.nflsim.engine.ratings.Scheme
import com.nflsim.engine.rng.Rng
import com.nflsim.engine.stats.BoxScore
import com.nflsim.engine.stats.StatBuilder
import com.nflsim.engine.stats.TeamStats
import com.nflsim.engine.tuning.TuningTable
import kotlin.math.abs

/** A team ready to play: roster, schemes, and depth charts for each side. */
class GameTeam(
    val team: Team,
    val roster: List<Player>,
    val offScheme: Scheme,
    val defScheme: Scheme,
    /** Head coach fourth-down aggression, 0..1. */
    val aggression: Float = 0.5f,
    /** The staff's tendencies (gen.Tendencies.of). The club's own game plan goes over them. */
    val staffPlan: com.nflsim.engine.model.GamePlan = com.nflsim.engine.model.GamePlan(),
    /** The head coach's in-game adjustments rating, 0..100: how far the staff adapts to what it sees (SPEC 5.4). */
    val adjustments: Int = 50,
    /** The head coach's discipline, 0..100: how often his men are flagged (SPEC 5.8). Null is a league-average staff. */
    val discipline: Int? = null,
    /** The coordinators' game plans, 0..100 (SPEC 4.7): their side's edge on every play, and the kicking units'. Null is a league-average coach. */
    val offGameplan: Int? = null,
    val defGameplan: Int? = null,
    val stGameplan: Int? = null,
    /**
     * The emergency third quarterback (season.GameDay.emergencyQuarterback):
     * on the 53 but not dressed, he comes in only if both quarterbacks who
     * are have been hurt in this game. Not one of the 47 or 48.
     */
    val emergencyQb: com.nflsim.engine.model.Player? = null,
) {
    val offDepth: DepthChart = DepthChart.auto(roster, offScheme, team.depthPins)
    val defDepth: DepthChart = DepthChart.auto(roster, defScheme, team.depthPins)
    val id: TeamId get() = team.id

    /** The same club in the same game, its depth chart re-pinned (a coach's change between snaps). */
    fun withPins(pins: com.nflsim.engine.model.DepthPins): GameTeam = GameTeam(
        team.copy(depthPins = pins), roster, offScheme, defScheme, aggression, staffPlan,
        adjustments, discipline, offGameplan, defGameplan, stGameplan, emergencyQb,
    )

    /** What this club calls from: its game plan, then its staff's tendencies, then its schemes. */
    val plan: com.nflsim.engine.model.GamePlan = team.gamePlan.over(staffPlan)
}

/** An injury that costs games: who, his club, how many, and the quarter it came in. */
@kotlinx.serialization.Serializable
data class Injury(val player: Int, val team: Int, val gamesOut: Int, val quarter: Int) {
    companion object {
        /** More games than a season has left: out until the offseason heals him. */
        const val SEASON_ENDING = 30

        /** Games an injury costs, on pro football's spread (TuningTable.Injuries): most one or two, a few the season. */
        fun gamesOut(i: com.nflsim.engine.tuning.TuningTable.Injuries, rng: com.nflsim.engine.rng.Rng): Int {
            val u = rng.nextFloat()
            return when {
                u < i.oneGame -> 1
                u < i.oneGame + i.twoGames -> 2
                u < i.oneGame + i.twoGames + i.threeFour -> 3 + rng.nextInt(2)
                u < i.oneGame + i.twoGames + i.threeFour + i.fiveEight -> 5 + rng.nextInt(4)
                else -> SEASON_ENDING
            }
        }
    }
}

@kotlinx.serialization.Serializable
data class GameResult(
    val home: TeamId,
    val away: TeamId,
    val homeScore: Int,
    val awayScore: Int,
    val boxScore: BoxScore,
    val drives: List<Drive>,
    val playByPlay: List<PlayLog>,
    /** Injuries that cost games, and every player's scrimmage snaps - for the week that follows. */
    val injuries: List<Injury> = emptyList(),
    val snaps: Map<Int, Int> = emptyMap(),
    /** The weather it was played in (SPEC 5.10). */
    val weather: Weather = Weather.INDOORS,
) {
    val winner: TeamId? get() = when {
        homeScore > awayScore -> home
        awayScore > homeScore -> away
        else -> null
    }
    val isTie: Boolean get() = homeScore == awayScore
    val margin: Int get() = abs(homeScore - awayScore)
    val totalPlays: Int get() = boxScore.home.plays + boxScore.away.plays
}

/**
 * A full game, snap to final whistle.
 *
 * Structure: the outer loop runs drives, the inner loop runs plays until the
 * possession ends. Everything that touches the clock lives here rather than
 * being spread through the resolution functions, because clock bugs produce
 * 45 point games and are miserable to chase once drives depend on them
 * (docs/SPEC.md 5.10).
 */
class GameSimulator(
    private val home: GameTeam,
    private val away: GameTeam,
    private val tuning: TuningTable = TuningTable.REALISTIC,
    /** Who calls [callerSide]'s snaps; null leaves both clubs to their coordinators. */
    private val caller: SnapCaller? = null,
    private val callerSide: Side? = null,
    /**
     * The overtime a game level after four quarters goes to (SPEC 5.10): the
     * regular season's, or the playoffs'. Null, a tie after regulation stands.
     */
    private val overtime: Overtime? = null,
    /** The weather at kickoff (SPEC 5.10): the season draws it from the home stadium and the week. */
    private val weather: Weather = Weather.INDOORS,
) {

    private val stats = StatBuilder()
    private val drives = mutableListOf<Drive>()
    private val playByPlay = mutableListOf<PlayLog>()
    private var homeStats = TeamStats()
    private var awayStats = TeamStats()

    // ---- fatigue and rotation (SPEC 5.5), this game only ----
    private val fatigue = mutableMapOf<Int, Float>()
    private val resting = mutableSetOf<Int>()
    /** Quarterbacks and linemen play every snap, as they do in pro football. */
    private val rotates = setOf(
        Position.RB, Position.FB, Position.WR, Position.TE,
        Position.EDGE, Position.DT, Position.LB, Position.CB, Position.S,
    )
    /** Scrimmage snaps each player was on the field for, and each club's snaps on each side. */
    val snaps = mutableMapOf<Int, Int>()
    val offenseSnaps = mutableMapOf<TeamId, Int>()
    val defenseSnaps = mutableMapOf<TeamId, Int>()

    // ---- injuries (SPEC 5.5): once hurt, out for the rest of this game ----
    private val out = mutableSetOf<Int>()
    /** The clubs as they take each snap: the caller's re-pinned when its coach changes his depth chart mid-game. */
    private var homeNow = home
    private var awayNow = away

    val injuries = mutableListOf<Injury>()
    private var injuryRng: Rng = com.nflsim.engine.rng.SplitMixRng(0L)
    /** Whether a play ends out of bounds (SPEC 5.10): its own stream, so it moves the clock and nothing else. */
    private var sideline: Rng = com.nflsim.engine.rng.SplitMixRng(0L)

    /** How the plays are worded (SPEC 10.4): its own stream, so words never move a snap. */
    private var words: Rng = com.nflsim.engine.rng.SplitMixRng(0L)

    /**
     * The line before each snap (SPEC 5.3): disguises, reads, audibles. Its
     * own stream, so the coordinators' calls draw as they always have and a
     * caller taking every suggestion plays the game draw for draw.
     */
    private var presnap: Rng = com.nflsim.engine.rng.SplitMixRng(0L)

    /** What happened at the line and in the progressions, for calibration (SPEC 13.2). */
    internal var preSnapTally: PreSnapTally = PreSnapTally()
        private set

    fun simulate(rng: Rng): GameResult {
        // Its own stream, so a game nobody is hurt in plays exactly as before.
        injuryRng = rng.split("injuries")
        words = rng.split("narration")
        sideline = rng.split("out-of-bounds")
        presnap = rng.split("presnap")
        // Coin toss. The team that defers gets the ball out of the half.
        val awayReceivesFirst = rng.nextBoolean()
        val firstReceiver = if (awayReceivesFirst) Side.AWAY else Side.HOME

        var state = GameState(home.id, away.id, possession = firstReceiver)
        // Outdoors, the conditions open the play-by-play.
        if (!weather.indoors) log(state, PlayLines.write("weather", words, "conditions" to weather.description), PlayKind.NOTE)
        state = openWithKickoff(state, firstReceiver, rng)

        secondHalfStarted = false

        while (!state.isOver) {
            val before = state
            state = simulateDrive(state, rng)
            recover(tuning.fatigue.driveRecovery)

            // Halftime: the other team gets the ball.
            if (state.quarter == 3 && !secondHalfStarted) {
                secondHalfStarted = true
                recover(tuning.fatigue.halftimeRecovery)
                val receiver = firstReceiver.other()
                state = openWithKickoff(
                    // Three timeouts a side each half: the rules.
                    state.copy(possession = receiver, down = 1, distance = 10,
                        homeTimeouts = HALF_TIMEOUTS, awayTimeouts = HALF_TIMEOUTS), receiver, rng)
            }

            // Safety valve. A drive that consumes nothing means a bug, and an
            // infinite game is worse than a wrong one.
            if (state == before) break
        }

        if (overtime != null) state = playOvertime(state, overtime, rng)

        return GameResult(
            home = home.id, away = away.id,
            homeScore = state.homeScore, awayScore = state.awayScore,
            boxScore = BoxScore(homeStats.copy(points = state.homeScore),
                                awayStats.copy(points = state.awayScore),
                                stats.snapshot()),
            drives = drives.toList(),
            playByPlay = playByPlay.toList(),
            injuries = injuries.toList(),
            snaps = snaps.toMap(),
            weather = weather,
        )
    }

    /**
     * Overtime under [rules] (SPEC 5.10): each period with a toss, a kickoff
     * and two timeouts a side. Both clubs get the ball once; after that the
     * next score wins. A period that runs out with the game decided - one
     * club ahead, the other's answer cut short by the clock - ends it; one
     * that runs out level brings another, up to the rules' limit, and past
     * that the game ends level.
     */
    private fun playOvertime(regulation: GameState, rules: Overtime, rng: Rng): GameState {
        var state = regulation
        val hadTheBall = mutableSetOf<Side>()
        while (state.isOver && state.homeScore == state.awayScore && state.periods < 4 + rules.maxPeriods) {
            val period = state.periods + 1
            val receiver = if (rng.nextBoolean()) Side.AWAY else Side.HOME
            state = state.copy(periods = period, quarter = period, secondsLeft = rules.periodSeconds,
                homeTimeouts = OVERTIME_TIMEOUTS, awayTimeouts = OVERTIME_TIMEOUTS)
            state = openWithKickoff(state, receiver, rng)
            while (!state.isOver) {
                val before = state
                val offense = state.possession
                otherHadTheBall = offense.other() in hadTheBall
                state = simulateDrive(state, rng)
                recover(tuning.fatigue.driveRecovery)
                hadTheBall += offense
                if (hadTheBall.size == 2 && state.homeScore != state.awayScore) {
                    // Decided: the whistle goes now, whatever is left on the clock.
                    state = state.copy(quarter = period + 1, secondsLeft = 0)
                    break
                }
                if (state == before) break
            }
        }
        otherHadTheBall = false
        return state
    }

    /**
     * Overtime, and the other club has had its possession: a score that puts
     * this one ahead ends the game, so a touchdown that does has no try after
     * it. That includes the second club's first possession when the first
     * one came away with nothing. A touchdown that only draws level, or
     * leaves it short, still has its try.
     */
    private var otherHadTheBall = false

    // ---------------------------------------------------------------

    /** Yards a return gains or loses on the two special teams coordinators (SPEC 4.7). */
    private fun returnEdge(receiving: GameTeam, kicking: GameTeam): Float =
        coachEdge(receiving.stGameplan, tuning.staff.returnYards, tuning.staff) -
            coachEdge(kicking.stGameplan, tuning.staff.returnYards, tuning.staff)

    /**
     * A club's special teams as they stand: its units from the men dressed and
     * not hurt today. Built once a game and again only when somebody is hurt,
     * since the men out are the only thing that changes them.
     */
    private fun units(team: GameTeam): SpecialTeamsUnits {
        val hurt = team.roster.count { it.id.v in out }
        val cached = unitCache[team.id]
        if (cached != null && cached.first == hurt) return cached.second
        return SpecialTeamsUnits.of(team, tuning.specialTeams, out).also { unitCache[team.id] = hurt to it }
    }
    private val unitCache = mutableMapOf<com.nflsim.engine.model.TeamId, Pair<Int, SpecialTeamsUnits>>()

    private fun openWithKickoff(state: GameState, receiver: Side, rng: Rng): GameState {
        val receiving = teamFor(receiver)
        val kicking = teamFor(receiver.other())
        val returner = SpecialTeams.returnerFor(receiving.offDepth, receiving.offScheme, st = tuning.specialTeams)
        val kick = SpecialTeams.kickoff(
            returner,
            receiving.offScheme, rng, st = tuning.specialTeams,
            edge = returnEdge(receiving, kicking),
            kicker = SpecialTeams.kickerFor(kicking.offDepth), kickScheme = kicking.offScheme,
            matchup = KickMatchup(returnEdge = units(receiving).kickReturnEdge(units(kicking), tuning.specialTeams)),
            narration = words)
        val said = kickedOff(state)
        // Fielded near the goal line, so the return is about the spot it reaches.
        // A kick the game never plays (worked out only to keep the draws) is
        // nobody's return and nobody's tackle.
        if (!kick.touchback && said) creditReturn(returner, kick.spot, punt = false, units(kicking).kickCoverage, rng)
        val next = state.copy(possession = receiver, yardLine = kick.spot, down = 1, distance = 10)
        // In the play-by-play as the receiving club's, where it leaves the ball: first and ten.
        if (said) log(next, kick.narrative, PlayKind.KICKOFF)
        return next
    }

    /** Whether the second half has kicked off: until it has, a score that ends the half is followed by no kickoff. */
    private var secondHalfStarted = false

    /**
     * Whether a kickoff at [state] is one the game plays. A score as the half
     * or the game runs out, or one that decides overtime, is followed by none:
     * the sim still works one out, so every draw is where it was, but it is
     * not said.
     */
    private fun kickedOff(state: GameState): Boolean = when {
        state.isOver -> false
        state.quarter == 3 && !secondHalfStarted -> false
        state.inOvertime && otherHadTheBall && state.homeScore != state.awayScore -> false
        else -> true
    }

    /** Kicks returned so far: each picks its tackler from a stream of its own. */
    private var returnsSoFar = 0

    /**
     * A returned kick in the box score: the returner's return and yards, and
     * the tackle to a man on the [coverage] - the better cover men more often.
     * The tackler is drawn from a stream of the return's own, so the game's
     * other draws are as they were.
     */
    private fun creditReturn(returner: Player?, yards: Int, punt: Boolean, coverage: List<Player>, rng: Rng) {
        val id = returner?.id ?: return
        stats.update(id) {
            if (punt) it.copy(puntReturns = it.puntReturns + 1, puntReturnYards = it.puntReturnYards + yards)
            else it.copy(kickReturns = it.kickReturns + 1, kickReturnYards = it.kickReturnYards + yards)
        }
        if (coverage.isEmpty()) return
        val own = rng.split("return-tackle|${returnsSoFar++}")
        val weights = coverage.map { p ->
            val scheme = if (p.position.isOffense) teamFor(sideOf(p)).offScheme else teamFor(sideOf(p)).defScheme
            val v = SpecialTeamsUnits.value(p, StRole.COVERAGE, scheme, tuning.specialTeams)
            (v - 40f).coerceAtLeast(1f).let { it * it }
        }
        var roll = own.nextFloat() * weights.sum()
        val tackler = coverage.indices.firstOrNull { i -> roll -= weights[i]; roll <= 0f }?.let { coverage[it] } ?: coverage.last()
        stats.update(tackler.id) { it.copy(specialTeamsTackles = it.specialTeamsTackles + 1) }
    }

    /** Which side a dressed man plays for in this game. */
    private fun sideOf(p: Player): Side =
        if (home.roster.any { it.id == p.id } || home.emergencyQb?.id == p.id) Side.HOME else Side.AWAY

    private fun simulateDrive(start: GameState, rng: Rng): GameState {
        var state = start
        val offense = state.possession
        val driveStartQuarter = state.quarter
        val driveStartClock = state.secondsLeft
        val driveStartYard = state.yardLine
        var plays = 0
        var yards = 0
        var seconds = 0
        var points = 0
        var ending = DriveEnding.END_OF_HALF
        var reachedRedZone = false
        // Every second the clock runs while this drive has the ball is its
        // possession: the snaps, and the punt, kick or try that ends it.
        fun runClock(runoff: Int) {
            seconds += minOf(runoff, state.secondsLeft)
            state = advanceClock(state, runoff)
        }

        while (true) {
            if (state.quarter > state.periods) { ending = DriveEnding.END_OF_GAME; break }

            if (!reachedRedZone && state.yardLine >= 80) {
                reachedRedZone = true
                addTeam(offense) { it.copy(redZoneTrips = it.redZoneTrips + 1) }
            }

            // Fourth down is a decision, not a play - and so is any down with
            // the clock out and a kick that ties or wins (FourthDown.lastKick).
            val kickNow = state.down < 4 && lastKick(state, offense)
            if (state.down == 4 || kickNow) {
                val decision = if (kickNow) lastKickCall(state, offense) else fourthDown(state, offense, rng)
                when (decision) {
                    FourthDownChoice.PUNT -> {
                        val punting = teamFor(offense)
                        val receivingTeam = teamFor(offense.other())
                        val kickers = units(punting)
                        val returners = units(receivingTeam)
                        val st = tuning.specialTeams
                        val punt = SpecialTeams.punt(
                            SpecialTeams.punterFor(punting.offDepth),
                            SpecialTeams.returnerFor(receivingTeam.offDepth, receivingTeam.offScheme, punt = true, st = tuning.specialTeams),
                            state.yardLine, punting.offScheme, receivingTeam.offScheme, rng, st = st,
                            narration = words, edge = returnEdge(receivingTeam, punting),
                            matchup = KickMatchup(
                                returnEdge = returners.puntReturnEdge(kickers, st),
                                gunnerEdge = returners.gunnerEdge(kickers, st),
                                blockEdge = returners.blockEdge(kickers, st),
                                snapEdge = kickers.snapRating - st.snapAnchor,
                            ))
                        log(state, punt.narrative, PlayKind.PUNT)
                        if (punt.returnYards > 0) {
                            creditReturn(SpecialTeams.returnerFor(receivingTeam.offDepth, receivingTeam.offScheme, punt = true, st = tuning.specialTeams),
                                punt.returnYards, punt = true, kickers.gunners + kickers.puntCoverage, rng)
                        }
                        val landing = (state.yardLine + punt.netYards).coerceIn(1, 99)
                        runClock(tuning.gameFlow.puntClockRunoff)
                        state = state.copy(
                            possession = offense.other(),
                            yardLine = (100 - landing).coerceIn(1, 99),
                            down = 1, distance = 10)
                        ending = DriveEnding.PUNT
                        break
                    }
                    FourthDownChoice.FIELD_GOAL -> {
                        val kicking = teamFor(offense)
                        val kickers = units(kicking)
                        val kick = SpecialTeams.fieldGoal(
                            SpecialTeams.kickerFor(kicking.offDepth),
                            100 - state.yardLine, kicking.offScheme,
                            home.team.stadium.altitudeFt, rng,
                            clutch = state.quarter >= 4 && abs(state.scoreDiff) <= 3, st = tuning.specialTeams,
                            narration = words, weather = weather, weatherTuning = tuning.weather,
                            matchup = KickMatchup(
                                blockEdge = units(teamFor(offense.other())).blockEdge(kickers, tuning.specialTeams),
                                snapEdge = kickers.snapRating - tuning.specialTeams.snapAnchor,
                            ))
                        log(state, kick.narrative, PlayKind.FIELD_GOAL)
                        runClock(tuning.gameFlow.fieldGoalClockRunoff)
                        if (kick.good) {
                            points += 3
                            state = addPoints(state, offense, 3)
                            ending = DriveEnding.FIELD_GOAL
                            state = openWithKickoff(state, offense.other(), rng)
                        } else {
                            ending = DriveEnding.MISSED_FIELD_GOAL
                            state = state.copy(
                                possession = offense.other(),
                                yardLine = (100 - state.yardLine).coerceIn(1, 99),
                                down = 1, distance = 10)
                        }
                        break
                    }
                    FourthDownChoice.GO_FOR_IT -> {
                        if (state.down == 4) addTeam(offense) { it.copy(fourthDownAttempts = it.fourthDownAttempts + 1) }
                    }
                }
            }

            // ---- run a play ----
            val outcome = runPlay(state, offense, rng)
            val result = outcome.result
            plays++
            val outOfBounds = outOfBounds(state, offense, outcome)
            if (outOfBounds && ClockManagement.outOfBoundsStops(state)) {
                // Said where it matters: it stopped the clock.
                playByPlay[playByPlay.lastIndex] = playByPlay.last().let {
                    it.copy(text = it.text + " " + PlayLines.write("out_of_bounds", words))
                }
            }
            // His timeouts are his to call, when he is calling the game: the
            // coordinators' call is the suggestion (SnapCaller.timeout).
            val choice = if (caller != null && callerSide != null &&
                ClockManagement.canStop(state, callerSide, offense, result, tuning.gameFlow, outOfBounds)
            ) {
                val suggested = ClockManagement.after(state, offense, result, tuning.gameFlow, outOfBounds = outOfBounds).timeout == callerSide
                callerSide to caller.timeout(Snap(state, callerSide, playByPlay.toList()), suggested)
            } else null
            val clock = ClockManagement.after(state, offense, result, tuning.gameFlow, choice, outOfBounds)
            runClock(clock.runoff)
            clock.timeout?.let { side ->
                state = if (side == Side.HOME) state.copy(homeTimeouts = state.homeTimeouts - 1)
                    else state.copy(awayTimeouts = state.awayTimeouts - 1)
                log(state, PlayLines.write("timeout", words, "team" to teamFor(side).team.name,
                    "left" to timeoutsLeft(state.timeoutsFor(side))), PlayKind.NOTE)
            }

            val applied = applyResult(state, offense, result, outcome.wasPass)
            yards += applied.yardsGained
            state = applied.state

            if (applied.touchdown) {
                val ledBefore = state.scoreFor(offense) > state.scoreFor(offense.other())
                points += 6
                state = addPoints(state, offense, 6)
                val kicking = teamFor(offense)
                val walkOff = otherHadTheBall && state.scoreFor(offense) > state.scoreFor(offense.other())
                val kicker = SpecialTeams.kickerFor(kicking.offDepth)
                val extraPoint = !walkOff && SpecialTeams.extraPoint(kicker,
                        kicking.offScheme, rng, st = tuning.specialTeams,
                        snapEdge = units(kicking).snapRating - tuning.specialTeams.snapAnchor)
                if (extraPoint) {
                    points += 1
                    state = addPoints(state, offense, 1)
                }
                // Said on the snap that scored: the touchdown, louder when it
                // wins the game or takes the lead, and how the try went.
                val team = kicking.team.nickname
                val ahead = state.scoreFor(offense) > state.scoreFor(offense.other())
                call(when {
                    walkOff -> PlayLines.write("touchdown.walkoff", words, "team" to team)
                    // Going ahead of a club that has scored: the opening score of a game is just a touchdown.
                    ahead && !ledBefore && state.scoreFor(offense.other()) > 0 -> PlayLines.write("touchdown.lead", words, "team" to team)
                    else -> PlayLines.write("touchdown", words, "team" to team)
                })
                if (!walkOff) call(PlayLines.write(if (extraPoint) "pat.good" else "pat.miss", words,
                    "kicker" to (kicker?.lastName ?: "an emergency kicker")))
                if (reachedRedZone) {
                    addTeam(offense) { it.copy(redZoneTouchdowns = it.redZoneTouchdowns + 1) }
                }
                ending = DriveEnding.TOUCHDOWN
                runClock(tuning.gameFlow.tryClockRunoff)
                state = openWithKickoff(state, offense.other(), rng)
                break
            }

            if (applied.turnover) {
                call(PlayLines.write("turnover", words, "team" to teamFor(offense.other()).team.nickname))
                ending = if (result.outcome == PlayOutcome.INTERCEPTION)
                    DriveEnding.INTERCEPTION else DriveEnding.FUMBLE
                break
            }
            if (applied.safety) {
                call(PlayLines.write("safety", words, "team" to teamFor(offense.other()).team.nickname))
                state = addPoints(state, offense.other(), 2)
                ending = DriveEnding.SAFETY
                state = state.copy(possession = offense.other(), yardLine = 40, down = 1, distance = 10)
                break
            }
            if (applied.turnoverOnDowns) {
                call(PlayLines.write("downs", words, "team" to teamFor(offense.other()).team.nickname))
                ending = DriveEnding.DOWNS
                break
            }
            if (state.quarter > state.periods) { ending = DriveEnding.END_OF_GAME; break }
            if (state.quarter == 3 && driveStartQuarter <= 2) { ending = DriveEnding.END_OF_HALF; break }
        }

        drives += Drive(
            offense = offense,
            startQuarter = driveStartQuarter,
            startClock = driveStartClock,
            startYardLine = driveStartYard,
            ending = ending,
            plays = plays, yards = yards, seconds = seconds, points = points,
            endYardLine = state.yardLine,
        )
        addTeam(offense) {
            it.copy(drives = it.drives + 1, possessionSeconds = it.possessionSeconds + seconds)
        }
        return state
    }

    // ---------------------------------------------------------------

    /** What each side has shown this game: its offense's calls, and its defense's boxes and blitzes. */
    private class Shown {
        var runs = 0; var passes = 0
        var defSnaps = 0; var boxSum = 0; var blitzes = 0
    }
    private val shown = mapOf(Side.HOME to Shown(), Side.AWAY to Shown())

    private fun watch(offense: Side, off: OffensivePlayCall, def: DefensivePlayCall) {
        val o = shown.getValue(offense)
        when (off) {
            is OffensivePlayCall.Run -> o.runs++
            is OffensivePlayCall.Pass -> o.passes++
            else -> Unit
        }
        val d = shown.getValue(offense.other())
        d.defSnaps++; d.boxSum += def.boxAdd; if (def.extraRushers > 0) d.blitzes++
    }

    private fun adaptation(offense: Side, offTeam: GameTeam, defTeam: GameTeam): Adaptation.Shift {
        val theirOffense = shown.getValue(offense)
        val theirDefense = shown.getValue(offense.other())
        return Adaptation.of(theirOffense.runs, theirOffense.passes, theirDefense.boxSum, theirDefense.defSnaps,
            offTeam.adjustments, defTeam.adjustments, tuning.adaptation)
    }

    private data class PlayOutcomeBundle(val result: PlayResult, val wasPass: Boolean, val call: OffensivePlayCall)

    /**
     * Whether the ball carrier ends the play out of bounds (SPEC 5.10): a
     * run to the outside or a catch on a sideline route more often than
     * one up the middle. Late, a club chasing the game heads for the
     * sideline and one protecting a lead stays in. A score, a turnover or
     * a flag settles the clock without it.
     */
    private fun outOfBounds(state: GameState, offense: Side, outcome: PlayOutcomeBundle): Boolean {
        val r = outcome.result
        if (r.outcome != PlayOutcome.RUN && r.outcome != PlayOutcome.SCRAMBLE && r.outcome != PlayOutcome.COMPLETION) return false
        if (r.turnover || r.penalty != null || r.yards >= 100 - state.yardLine) return false
        val f = tuning.gameFlow
        var chance = when (val call = outcome.call) {
            is OffensivePlayCall.Run -> if (call.concept.outside) f.outOfBoundsOutsideRun else f.outOfBoundsInsideRun
            is OffensivePlayCall.Pass -> when {
                r.outcome == PlayOutcome.SCRAMBLE -> f.outOfBoundsScramble
                call.concept.sideline -> f.outOfBoundsSidelineCatch
                else -> f.outOfBoundsCatch
            }
            else -> return false
        }
        if (ClockManagement.outOfBoundsStops(state)) {
            val lead = state.scoreFor(offense) - state.scoreFor(offense.other())
            if (lead < 0 || (lead == 0 && state.secondsLeft <= ClockManagement.TWO_MINUTE_WARNING) || state.quarter == 2) chance *= f.outOfBoundsChasing
            else if (lead > 0 && state.quarter >= 4) chance *= f.outOfBoundsProtecting
        }
        return sideline.nextFloat() < chance.coerceAtMost(1f)
    }

    private fun runPlay(state: GameState, offense: Side, rng: Rng): PlayOutcomeBundle {
        repin()
        val offTeam = teamFor(offense)
        val defTeam = teamFor(offense.other())
        val playState = state.toPlayState()
        val offDepth = offTeam.offDepth.rested(resting, fatigue, out, emergencyQb = offTeam.emergencyQb)
        val defDepth = defTeam.defDepth.rested(resting, fatigue, out)

        // Build a neutral context to get the calls, then rebuild with the
        // personnel and front those calls actually asked for.
        val probe = PlayContext(
            offense = OffenseUnit.from(offDepth, Personnel.P_11, offTeam.offScheme),
            defense = DefenseUnit.from(defDepth, DefensiveFront.FOUR_THREE_OVER, defTeam.defScheme),
            state = playState,
            tuning = tuning,
            crowdNoise = if (offense == Side.AWAY) home.team.stadium.crowdNoise else 0,
            weather = weather,
            offPlan = offTeam.plan,
            defPlan = defTeam.plan,
            offFlags = coachFlags(offTeam.discipline, tuning.penalties),
            defFlags = coachFlags(defTeam.discipline, tuning.penalties),
            offEdge = coachEdge(offTeam.offGameplan, tuning.staff.gameplanPoints, tuning.staff),
            defEdge = coachEdge(defTeam.defGameplan, tuning.staff.gameplanPoints, tuning.staff),
            carries = stats::carries,
            narration = words,
        )
        // The coordinators call both sides first, from the game's stream, so
        // the suggestion a caller sees is exactly what would have been played.
        // What each staff has seen of the other so far, and how far it moves (SPEC 5.4).
        val seen = adaptation(offense, offTeam, defTeam)
        val adapted = probe.copy(adaptPass = seen.pass, adaptBlitz = seen.blitz, adaptBox = seen.box)
        val suggestedOff = PlayCaller.offense(adapted, rng)
        val suggestedDef = PlayCaller.defense(adapted, rng)
        val snap = if (caller != null && callerSide != null) Snap(state, callerSide, playByPlay.toList()) else null
        val calledOff = if (snap != null && offense == callerSide) caller!!.offense(snap, suggestedOff) else suggestedOff
        val calledDef = if (snap != null && offense != callerSide) caller!!.defense(snap, suggestedDef) else suggestedDef

        // Each call goes to the line with two audibles from its own formation or front (SPEC 5.3).
        val offAudibles = audibles(offTeam.team.offenseScheme, calledOff, playState).let { suggested ->
            if (snap != null && offense == callerSide) caller!!.offenseAudibles(snap, calledOff, suggested)
                .takeIf { it.all { a -> (a is OffensivePlayCall.Run || a is OffensivePlayCall.Pass) && a.personnel == calledOff.personnel } }
                ?: suggested
            else suggested
        }
        val defAudibles = alternates(defTeam.team.defenseScheme, calledDef, playState).let { suggested ->
            if (snap != null && offense != callerSide) caller!!.defenseAudibles(snap, calledDef, suggested)
                .takeIf { it.all { a -> a.front == calledDef.front } }
                ?: suggested
            else suggested
        }
        val atLine = adapted.copy(
            offense = OffenseUnit.from(offDepth, calledOff.personnel, offTeam.offScheme),
            defense = DefenseUnit.from(defDepth, calledDef.front, defTeam.defScheme),
        )
        val pre = PreSnap.resolve(atLine, calledOff, offAudibles, calledDef, defAudibles, presnap)
        val offCall = pre.offense
        val defCall = pre.defense

        val ctx = adapted.copy(
            offense = OffenseUnit.from(offDepth, offCall.personnel, offTeam.offScheme),
            defense = DefenseUnit.from(defDepth, defCall.front, defTeam.defScheme),
        )
        watch(offense, offCall, defCall)
        val result = PlaySimulator.simPlay(ctx, offCall, defCall, rng, pre)
        if (result.penalty?.type?.preSnap != true && (offCall is OffensivePlayCall.Run || offCall is OffensivePlayCall.Pass))
            preSnapTally = preSnapTally.add(pre, result)
        val hurtBefore = injuries.size
        snap(ctx, offTeam, defTeam, state.quarter)
        val standout = PlayReport.standout(result, result.penalty?.type?.onOffense == false, tuning.passing)
        // His rep in the box score, for the tally a coach reads (sacks and
        // interceptions are counted with the play).
        standout?.let { (id, what) ->
            stats.update(com.nflsim.engine.model.PlayerId(id)) {
                when (what) {
                    DefenderPlay.COVERED -> it.copy(coverageWins = it.coverageWins + 1)
                    DefenderPlay.STUFF -> it.copy(stuffs = it.stuffs + 1)
                    DefenderPlay.BEATEN -> it.copy(timesBeaten = it.timesBeaten + 1)
                    DefenderPlay.FLAG -> it.copy(defensiveFlags = it.defensiveFlags + 1)
                    DefenderPlay.SACK, DefenderPlay.INTERCEPTION -> it
                }
            }
        }
        log(
            state, result.log.narrative + (result.penalty?.let { " (${it.description})" } ?: ""),
            offenseCall = PlayReport.offenseCall(offCall, offTeam.team.offenseScheme),
            defenseCall = PlayReport.defenseCall(defCall, defTeam.team.defenseScheme),
            defender = standout,
            injured = injuries.drop(hurtBefore),
            // A flag before the snap stops it before anybody reads anything.
            stages = if (result.penalty?.type?.preSnap == true) emptyList() else pre.stages + result.log.stages,
            summary = if (result.penalty?.type?.preSnap == true) null
                else PlayReport.summary(pre, result, offTeam.team.offenseScheme),
        )
        return PlayOutcomeBundle(result, offCall is OffensivePlayCall.Pass, offCall)
    }

    /** Everyone on the field tires, everyone else rests, and the tired come out (SPEC 5.5). */
    private fun snap(ctx: PlayContext, offTeam: GameTeam, defTeam: GameTeam, quarter: Int) {
        val f = tuning.fatigue
        val onField = (ctx.offense.onField + ctx.defense.frontSeven + ctx.defense.secondary).map { it.id.v }.toSet()
        offenseSnaps[offTeam.id] = (offenseSnaps[offTeam.id] ?: 0) + 1
        defenseSnaps[defTeam.id] = (defenseSnaps[defTeam.id] ?: 0) + 1
        // An emergency quarterback who has come in plays, tires and can be hurt like anyone.
        for (p in offTeam.roster + defTeam.roster + listOfNotNull(offTeam.emergencyQb)) {
            val id = p.id.v
            val now = fatigue[id] ?: 0f
            val next = if (id in onField) {
                snaps[id] = (snaps[id] ?: 0) + 1
                (now + f.perSnap(p.position) * (f.staminaFactor - p.ratings[RatingId.STAMINA] / 100f)).coerceIn(0f, 100f)
            } else {
                (now - f.sidelineRecovery).coerceAtLeast(0f)
            }
            fatigue[id] = next
            // Wear and tear: a snap on the field can cost games, more so the
            // more tired and worn the player is.
            if (id in onField && id !in out && injuryRng.nextFloat() < injuryRisk(p, next)) {
                out += id
                resting -= id
                injuries += Injury(id, p.teamId?.v ?: 0, gamesOut(), quarter)
            }
            if (p.position in rotates) {
                if (next >= f.subOutAt && id !in resting && freshBackupAsGood(p, next, offTeam, defTeam)) resting += id
                else if (next <= f.backInAt) resting -= id
            }
        }
    }

    /** A snap's chance of an injury that costs games, for this player at this fatigue. */
    private fun injuryRisk(p: com.nflsim.engine.model.Player, fatigue: Float): Float {
        val i = tuning.injuries
        val proneness = i.pronenessBase + i.pronenessRange * p.traits.injuryProneness / 100f
        val resistance = i.resistBase - i.resistRange * p.ratings[RatingId.INJURY_RESIST] / 100f
        return i.perSnap(p.position) * i.scale * (1f + i.fatigueRisk * fatigue / 100f) *
            (1f + i.wearRisk * p.wear / 100f) * proneness * resistance *
            (1f + i.loadRisk * ((snaps[p.id.v] ?: 0) / i.loadSnaps - i.loadCentre)).coerceAtLeast(i.loadFloor)
    }

    /** Games an injury costs, on pro football's spread. */
    private fun gamesOut(): Int = Injury.gamesOut(tuning.injuries, injuryRng)

    /**
     * A coach spells a tired player only for a teammate who, fresh, plays at
     * least as well as he does tired: the next man up at his position, not
     * resting or hurt, by scheme-adjusted overall against the tired player's
     * overall less the fatigue penalty. Good depth rotates; weak depth leaves
     * the starter out there.
     */
    private fun freshBackupAsGood(p: com.nflsim.engine.model.Player, fatigue: Float, offTeam: GameTeam, defTeam: GameTeam): Boolean {
        val team = if (p.teamId == offTeam.id) offTeam else defTeam
        val offense = p.position.isOffense
        val chart = if (offense) team.offDepth else team.defDepth
        val scheme = if (offense) team.offScheme else team.defScheme
        val list = chart.at(p.position)
        val after = list.indexOfFirst { it.id == p.id }
        val next = list.drop(after + 1).firstOrNull { it.id != p.id && it.id.v !in resting && it.id.v !in out }
            ?: return false
        val tired = com.nflsim.engine.ratings.overall(p, scheme) * (1f - scheme.ratings.maxFatiguePenalty * fatigue / 100f)
        return com.nflsim.engine.ratings.overall(next, scheme) >= tired
    }

    /** The break between drives, or halftime. */
    private fun recover(amount: Float) {
        for (id in fatigue.keys.toList()) {
            val next = (fatigue.getValue(id) - amount).coerceAtLeast(0f)
            fatigue[id] = next
            if (next <= tuning.fatigue.backInAt) resting -= id
        }
    }

    private data class Applied(
        val state: GameState,
        val yardsGained: Int,
        val touchdown: Boolean = false,
        val turnover: Boolean = false,
        val turnoverOnDowns: Boolean = false,
        val safety: Boolean = false,
    )

    private fun applyResult(
        state: GameState,
        offense: Side,
        result: PlayResult,
        wasPass: Boolean,
    ): Applied {
        recordStats(state, offense, result, wasPass)

        val penalty = result.penalty
        if (penalty != null && penalty.type.negatesPlay) {
            val newLine = (state.yardLine + penalty.yards).coerceIn(1, 99)
            val automaticFirst = !penalty.type.onOffense &&
                (penalty.type == PenaltyType.DEFENSIVE_HOLDING ||
                 penalty.type == PenaltyType.PASS_INTERFERENCE)
            val newDown = if (automaticFirst) 1 else state.down
            val newDistance = if (automaticFirst) minOf(10, 100 - newLine)
                              else (state.distance - penalty.yards).coerceIn(1, 99)
            if (automaticFirst) addTeam(offense) { it.copy(firstDowns = it.firstDowns + 1) }
            return Applied(
                state.copy(yardLine = newLine, down = newDown, distance = newDistance),
                yardsGained = 0,
            )
        }

        val gained = result.yards
        val newLine = state.yardLine + gained

        // The turnover first. A carry fumbled at the goal line can carry its
        // yards to it, and that is the defence's ball, not a touchdown - or,
        // fumbled behind it, a safety - for the club that lost it.
        if (result.turnover) {
            return Applied(
                state.copy(
                    possession = offense.other(),
                    yardLine = (100 - newLine).coerceIn(1, 99),
                    down = 1, distance = 10),
                gained, turnover = true,
            )
        }

        if (newLine >= 100) return Applied(state.copy(yardLine = 99), gained, touchdown = true)
        if (newLine <= 0) return Applied(state.copy(yardLine = 1), gained, safety = true)

        val gotFirstDown = gained >= state.distance
        if (gotFirstDown) {
            addTeam(offense) { it.copy(firstDowns = it.firstDowns + 1) }
            if (state.down == 3) addTeam(offense) {
                it.copy(thirdDownConversions = it.thirdDownConversions + 1)
            }
            if (state.down == 4) addTeam(offense) {
                it.copy(fourthDownConversions = it.fourthDownConversions + 1)
            }
            return Applied(
                state.copy(yardLine = newLine, down = 1,
                    distance = minOf(10, 100 - newLine)),
                gained,
            )
        }

        if (state.down >= 4) {
            return Applied(
                state.copy(
                    possession = offense.other(),
                    yardLine = (100 - newLine).coerceIn(1, 99),
                    down = 1, distance = 10),
                gained, turnoverOnDowns = true,
            )
        }

        return Applied(
            state.copy(yardLine = newLine, down = state.down + 1, distance = state.distance - gained),
            gained,
        )
    }

    // ---------------------------------------------------------------

    private fun recordStats(state: GameState, offense: Side, result: PlayResult, wasPass: Boolean) {
        // The flag first. A snap wiped out by penalty is not an offensive play
        // by pro football convention and must not be counted as one - counting it made
        // plays per game read six higher than the offence actually ran, which
        // in turn made the clock look correctly tuned when it was not.
        result.penalty?.let { p ->
            val side = if (p.type.onOffense) offense else offense.other()
            addTeam(side) {
                it.copy(penalties = it.penalties + 1, penaltyYards = it.penaltyYards + abs(p.yards))
            }
            if (p.type.negatesPlay) return
        }

        addTeam(offense) { it.copy(plays = it.plays + 1) }
        if (state.down == 3) addTeam(offense) {
            it.copy(thirdDownAttempts = it.thirdDownAttempts + 1)
        }

        val td = state.yardLine + result.yards >= 100

        when (result.outcome) {
            PlayOutcome.RUN, PlayOutcome.SCRAMBLE -> {
                addTeam(offense) {
                    it.copy(rushAttempts = it.rushAttempts + 1,
                        rushYards = it.rushYards + result.yards,
                        totalYards = it.totalYards + result.yards,
                        rushesForLoss = it.rushesForLoss + if (result.yards < 0) 1 else 0,
                        rushesOfTwentyPlus = it.rushesOfTwentyPlus + if (result.yards >= 20) 1 else 0)
                }
                stats.update(result.ballCarrier) {
                    it.copy(carries = it.carries + 1, rushYards = it.rushYards + result.yards,
                        rushTouchdowns = it.rushTouchdowns + if (td) 1 else 0)
                }
            }
            PlayOutcome.COMPLETION -> {
                addTeam(offense) {
                    it.copy(passAttempts = it.passAttempts + 1, completions = it.completions + 1,
                        passYards = it.passYards + result.yards,
                        totalYards = it.totalYards + result.yards)
                }
                stats.update(result.passer) {
                    it.copy(passAttempts = it.passAttempts + 1, completions = it.completions + 1,
                        passYards = it.passYards + result.yards,
                        passTouchdowns = it.passTouchdowns + if (td) 1 else 0)
                }
                stats.update(result.target) {
                    it.copy(targets = it.targets + 1, receptions = it.receptions + 1,
                        receivingYards = it.receivingYards + result.yards,
                        receivingTouchdowns = it.receivingTouchdowns + if (td) 1 else 0)
                }
                // Caught, then lost.
                if (result.turnover) {
                    addTeam(offense) { it.copy(turnovers = it.turnovers + 1, fumblesLost = it.fumblesLost + 1) }
                    stats.update(result.target) { it.copy(fumblesLost = it.fumblesLost + 1) }
                }
            }
            PlayOutcome.INCOMPLETE, PlayOutcome.THROWAWAY -> {
                addTeam(offense) { it.copy(passAttempts = it.passAttempts + 1) }
                stats.update(result.passer) { it.copy(passAttempts = it.passAttempts + 1) }
                stats.update(result.target) { it.copy(targets = it.targets + 1) }
            }
            PlayOutcome.INTERCEPTION -> {
                addTeam(offense) {
                    it.copy(passAttempts = it.passAttempts + 1, turnovers = it.turnovers + 1,
                        passInterceptions = it.passInterceptions + 1)
                }
                stats.update(result.passer) {
                    it.copy(passAttempts = it.passAttempts + 1,
                        interceptionsThrown = it.interceptionsThrown + 1)
                }
                stats.update(result.tackler) { it.copy(interceptions = it.interceptions + 1) }
            }
            PlayOutcome.SACK -> {
                addTeam(offense) {
                    it.copy(sacksAllowed = it.sacksAllowed + 1,
                        sackYards = it.sackYards + result.yards,
                        totalYards = it.totalYards + result.yards)
                }
                stats.update(result.passer) { it.copy(timesSacked = it.timesSacked + 1) }
                stats.update(result.tackler) { it.copy(sacks = it.sacks + 1) }
                // A strip-sack: the quarterback lost it.
                if (result.turnover) {
                    addTeam(offense) { it.copy(turnovers = it.turnovers + 1, fumblesLost = it.fumblesLost + 1) }
                    stats.update(result.passer) { it.copy(fumblesLost = it.fumblesLost + 1) }
                }
            }
            PlayOutcome.FUMBLE_LOST -> {
                addTeam(offense) {
                    it.copy(rushAttempts = it.rushAttempts + 1, turnovers = it.turnovers + 1,
                        fumblesLost = it.fumblesLost + 1, rushFumblesLost = it.rushFumblesLost + 1)
                }
                stats.update(result.ballCarrier) {
                    it.copy(carries = it.carries + 1, fumblesLost = it.fumblesLost + 1)
                }
            }
            else -> {}
        }
        if (result.outcome != PlayOutcome.INCOMPLETE) {
            stats.update(result.tackler) { it.copy(tackles = it.tackles + 1) }
            stats.update(result.assister) { it.copy(assists = it.assists + 1) }
        }
    }

    /**
     * Runs the clock. A quarter ends when its clock does: a play that runs
     * past zero takes nothing from the next quarter, which starts full.
     */
    private fun advanceClock(state: GameState, seconds: Int): GameState {
        val left = state.secondsLeft - seconds
        if (left > 0) return state.copy(secondsLeft = left)
        val quarter = state.quarter + 1
        return state.copy(quarter = quarter, secondsLeft = if (quarter <= state.periods) GameState.QUARTER_SECONDS else 0)
    }

    private fun addPoints(state: GameState, side: Side, points: Int): GameState =
        if (side == Side.HOME) state.copy(homeScore = state.homeScore + points)
        else state.copy(awayScore = state.awayScore + points)

    private fun fourthDown(state: GameState, offense: Side, rng: Rng): FourthDownChoice {
        val t = teamFor(offense)
        val suggested = FourthDown.decide(
            state, SpecialTeams.kickerFor(t.offDepth), t.offScheme,
            home.team.stadium.altitudeFt, t.plan.fourthDownAggression ?: t.aggression, rng, tuning.fourthDown,
            weather.kickRangeLoss(tuning.weather))
        return if (caller != null && offense == callerSide) {
            caller.fourthDown(Snap(state, offense, playByPlay.toList()), suggested)
        } else suggested
    }

    private fun lastKick(state: GameState, offense: Side): Boolean {
        val t = teamFor(offense)
        return FourthDown.lastKick(state, SpecialTeams.kickerFor(t.offDepth), t.offScheme,
            home.team.stadium.altitudeFt, tuning.gameFlow.runPlayClockRunoff, tuning.fourthDown,
            weather.kickRangeLoss(tuning.weather))
    }

    /**
     * The coordinators kick; a user calling his offense is asked, as on
     * fourth down. Before fourth down a punt is not on the table: anything
     * but the kick plays the down.
     */
    private fun lastKickCall(state: GameState, offense: Side): FourthDownChoice {
        if (caller == null || offense != callerSide) return FourthDownChoice.FIELD_GOAL
        return when (caller.fourthDown(Snap(state, offense, playByPlay.toList()), FourthDownChoice.FIELD_GOAL)) {
            FourthDownChoice.FIELD_GOAL -> FourthDownChoice.FIELD_GOAL
            else -> FourthDownChoice.GO_FOR_IT
        }
    }

    private fun teamFor(side: Side): GameTeam = if (side == Side.HOME) homeNow else awayNow

    /**
     * Before a snap, the caller's club takes any change its coach made to its
     * depth chart since the last one (SnapCaller.depthPins). The men out hurt
     * stay out whatever the chart says; the next snap uses the new order.
     */
    private fun repin() {
        val side = callerSide ?: return
        val pins = caller?.depthPins() ?: return
        val now = teamFor(side)
        if (pins == now.team.depthPins) return
        val next = now.withPins(pins)
        if (side == Side.HOME) homeNow = next else awayNow = next
        unitCache.remove(now.id)
    }

    private fun addTeam(side: Side, block: (TeamStats) -> TeamStats) {
        if (side == Side.HOME) homeStats = block(homeStats) else awayStats = block(awayStats)
    }

    /**
     * Adds [line] to the snap just played - a touchdown, a turnover - so the
     * moment is said where it happened. A timeout called after the snap may
     * have been logged since, so it is the last snap's line, not the last line.
     */
    private fun call(line: String) {
        val i = playByPlay.indexOfLast { it.kind == PlayKind.SNAP }
        if (i < 0 || line.isBlank()) return
        playByPlay[i] = playByPlay[i].let { it.copy(text = it.text + " " + line) }
    }

    private fun log(
        state: GameState,
        text: String,
        kind: PlayKind = PlayKind.SNAP,
        offenseCall: String? = null,
        defenseCall: String? = null,
        defender: Pair<Int, DefenderPlay>? = null,
        injured: List<Injury> = emptyList(),
        stages: List<String> = emptyList(),
        summary: String? = null,
    ) {
        if (text.isBlank()) return
        playByPlay += PlayLog(
            quarter = state.quarter, clock = state.secondsLeft, offense = state.possession,
            down = state.down, distance = state.distance, yardLine = state.yardLine,
            homeScore = state.homeScore, awayScore = state.awayScore, text = text, kind = kind,
            offenseCall = offenseCall, defenseCall = defenseCall,
            defender = defender?.first, defenderPlay = defender?.second, injured = injured,
            stages = stages, summary = summary,
        )
    }

    /** A club's audibles for [call], from its book; none when the scheme has no book or the call isn't on it. */
    private fun audibles(scheme: String, call: OffensivePlayCall, state: PlayState): List<OffensivePlayCall> =
        runCatching { com.nflsim.engine.playbook.Audibles.offense(com.nflsim.engine.playbook.Playbooks.forScheme(scheme), call, state, tuning.calling) }
            .getOrDefault(emptyList())

    private fun alternates(scheme: String, call: DefensivePlayCall, state: PlayState): List<DefensivePlayCall> =
        runCatching { com.nflsim.engine.playbook.Audibles.defense(com.nflsim.engine.playbook.Playbooks.forScheme(scheme), call, state, tuning.calling) }
            .getOrDefault(emptyList())

    companion object {
        /** The rules, not a tuning: two timeouts a side in each overtime period, three each half. */
        const val OVERTIME_TIMEOUTS = 2
        const val HALF_TIMEOUTS = 3

        private fun timeoutsLeft(n: Int): String = when (n) {
            0 -> "none left"
            1 -> "one left"
            else -> "$n left"
        }
    }
}

/**
 * How a head coach's discipline scales his side's flags (SPEC 5.8): 1 at the
 * league's mean, more under it and fewer over it. Never below a tenth, so a
 * table pushed to an extreme still flags somebody.
 */
internal fun coachFlags(discipline: Int?, t: com.nflsim.engine.tuning.TuningTable.Penalties): Float =
    if (discipline == null) 1f
    else (1f + t.coachDisciplineScale * (t.coachDisciplineMean - discipline) / 100f).coerceAtLeast(0.1f)

/**
 * What a coach's rating is worth over a league-average one (SPEC 4.7): [per100]
 * for every 100 points over the mean, as much off under it, and nothing for
 * an empty chair.
 */
internal fun coachEdge(rating: Int?, per100: Float, t: com.nflsim.engine.tuning.TuningTable.Staff): Float =
    if (rating == null) 0f else per100 * (rating - t.coachMean) / 100f

/** Counts from the line and the progressions over a game, for calibration (SPEC 13.2). */
internal data class PreSnapTally(
    val snaps: Int = 0,
    val audibles: Int = 0,
    val answers: Int = 0,
    val disguised: Int = 0,
    val misreads: Int = 0,
    val throws: Int = 0,
    val readsSeen: Int = 0,
    val pastFirstRead: Int = 0,
) {
    fun add(pre: PreSnapResult, result: PlayResult): PreSnapTally {
        val thrown = result.log["readThrown"]?.toInt() ?: 0
        val seen = result.log["readsSeen"]?.toInt()
        return copy(
            snaps = snaps + 1,
            audibles = audibles + if (pre.audibled) 1 else 0,
            answers = answers + if (pre.answered) 1 else 0,
            disguised = disguised + if (pre.disguise != Disguise.NONE) 1 else 0,
            misreads = misreads + if (pre.disguise != Disguise.NONE && pre.misread) 1 else 0,
            throws = throws + if (thrown >= 1 && seen != null) 1 else 0,
            readsSeen = readsSeen + if (thrown >= 1 && seen != null) seen else 0,
            pastFirstRead = pastFirstRead + if (thrown > 1) 1 else 0,
        )
    }

    operator fun plus(o: PreSnapTally) = PreSnapTally(snaps + o.snaps, audibles + o.audibles, answers + o.answers,
        disguised + o.disguised, misreads + o.misreads, throws + o.throws, readsSeen + o.readsSeen, pastFirstRead + o.pastFirstRead)
}

package com.nflsim.engine.sim

import com.nflsim.engine.model.League
import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.rng.SplitMixRng
import com.nflsim.engine.tuning.TuningTable
import kotlin.math.abs

/**
 * The single calibration authority: every band in docs/SPEC.md 13.2, measured
 * from real simulated games.
 *
 * There used to be a second harness that fed synthetic situations straight into
 * simPlay. It sampled field position uniformly from the 5 to the 94, which put
 * 17% of its snaps inside the twenty against roughly 8% in a real game. When
 * red zone difficulty was tuned, that harness reported the league had broken
 * while game-level statistics said it was perfect. Both could not be right, and
 * the one measuring situations that do not occur at that frequency was wrong.
 *
 * One harness. Measure what actually happens.
 */

data class CalibrationMetric(
    val group: String,
    val name: String,
    val value: Double,
    val low: Double,
    val high: Double,
    val format: String = "%.2f",
    /** Reported for context, not scored. */
    val diagnostic: Boolean = false,
) {
    val passing: Boolean get() = diagnostic || value in low..high

    /** How far outside the band, as a fraction of the band's width. 0 when passing. */
    val miss: Double get() = when {
        passing -> 0.0
        value < low -> (low - value) / (high - low)
        else -> (value - high) / (high - low)
    }
}

data class CalibrationReport(
    val plays: Int,
    val carries: Int,
    val attempts: Int,
    val metrics: List<CalibrationMetric>,
) {
    private val scored: List<CalibrationMetric> get() = metrics.filterNot { it.diagnostic }
    val passing: Int get() = scored.count { it.passing }
    val total: Int get() = scored.size
    val failures: List<CalibrationMetric> get() = scored.filterNot { it.passing }

    fun table(): String = buildString {
        var group = ""
        metrics.forEach { m ->
            if (m.group != group) {
                if (group.isNotEmpty()) appendLine()
                appendLine(m.group)
                group = m.group
            }
            val verdict = if (m.diagnostic) "" else if (m.passing) "PASS" else "OUT"
            appendLine("  %-28s %8s   %s".format(
                m.name, m.format.format(m.value),
                if (m.diagnostic) "" else "target %s-%s   %s".format(
                    m.format.format(m.low), m.format.format(m.high), verdict)))
        }
        appendLine()
        appendLine("$passing of $total bands passing.")
    }
}

object GameCalibration {

    fun run(
        league: League,
        games: Int = 200,
        seed: Long = 2026L,
        tuning: TuningTable = league.tuning,
    ): CalibrationReport {
        val rng = SplitMixRng(seed)
        val teams = league.teams.map { team ->
            val offence = SchemeCatalog.tuned(team.offenseScheme, tuning)
            val defence = SchemeCatalog.tuned(team.defenseScheme, tuning)
            GameTeam(
                team = team,
                // A real game dresses 47 or 48 of the 53 (GameDay).
                roster = com.nflsim.engine.season.GameDay.actives(league.roster(team.id), offence, defence, st = tuning.specialTeams),
                offScheme = offence,
                defScheme = defence,
                aggression = 0.35f + rng.nextFloat() * 0.4f,
                staffPlan = com.nflsim.engine.gen.Tendencies.of(team.staff, league.coaches),
                adjustments = league.coaches[team.staff.headCoach]?.ratings?.adjustments ?: 50,
                discipline = league.coaches[team.staff.headCoach]?.ratings?.discipline,
                offGameplan = com.nflsim.engine.offseason.SchemeKnowledge.plan(league, team, offense = true),
                defGameplan = com.nflsim.engine.offseason.SchemeKnowledge.plan(league, team, offense = false),
                stGameplan = league.coaches[team.staff.stCoordinator]?.ratings?.gameplan,
            )
        }

        var points = 0; var plays = 0; var yards = 0
        var carries = 0; var rushYards = 0; var rushLoss = 0; var rushBig = 0; var fumbles = 0
        var attempts = 0; var completions = 0; var passYards = 0; var sacks = 0; var picks = 0
        var thirdAtt = 0; var thirdConv = 0
        var rzTrips = 0; var rzTd = 0
        var homeWins = 0; var decided = 0; var closeGames = 0
        var homePoints = 0; var awayPoints = 0
        var driveCount = 0; var rzTripCount = 0
        var fgMade = 0; var fgAttempts = 0; var punts = 0; var downsLost = 0; var tds = 0
        var homeYards = 0; var awayYards = 0
        var homePenalties = 0; var awayPenalties = 0
        var turnovers = 0; var penalties = 0
        var passTds = 0; var carryFumbles = 0
        var fourthAtt = 0; var tdPlays = 0; var longTds = 0; var gains20 = 0; var gains40 = 0
        var played = 0
        var line = PreSnapTally()
        // Who the ball goes to: targets by position, and the most-targeted
        // man's share of his club's targets in each team-game.
        var targetsWr = 0; var targetsTe = 0; var targetsRb = 0; var targetsAll = 0
        var topShareSum = 0.0; var topShareGames = 0

        repeat(games) {
            val h = rng.nextInt(teams.size)
            var a = rng.nextInt(teams.size)
            if (a == h) a = (a + 1) % teams.size

            // Measured as the regular season plays: a tie goes to its overtime.
            // And in the weather a season brings: every week of it, in turn.
            val stream = rng.split("game=$it")
            val sim = GameSimulator(teams[h], teams[a], tuning, overtime = Overtime.REGULAR_SEASON,
                weather = Weather.draw(teams[h].team.stadium, it % 18 + 1, stream.split("weather")))
            val result = sim.simulate(stream)
            line += sim.preSnapTally

            played++
            result.drives.forEach { d ->
                driveCount++
                when (d.ending) {
                    DriveEnding.FIELD_GOAL -> { fgMade++; fgAttempts++ }
                    DriveEnding.MISSED_FIELD_GOAL -> fgAttempts++
                    DriveEnding.PUNT -> punts++
                    DriveEnding.DOWNS -> downsLost++
                    DriveEnding.TOUCHDOWN -> tds++
                    else -> {}
                }
            }
            rzTripCount += result.boxScore.home.redZoneTrips + result.boxScore.away.redZoneTrips
            listOf(result.boxScore.home, result.boxScore.away).forEach { b ->
                carries += b.rushAttempts; rushYards += b.rushYards
                rushLoss += b.rushesForLoss; rushBig += b.rushesOfTwentyPlus
                fumbles += b.fumblesLost; carryFumbles += b.rushFumblesLost
                attempts += b.passAttempts; completions += b.completions
                passYards += b.passYards; sacks += b.sacksAllowed
                picks += b.passInterceptions
            }
            passTds += result.boxScore.players.values.sumOf { it.passTouchdowns }
            result.boxScore.players.entries.filter { it.value.targets > 0 }
                .map { (id, line) -> league.player(com.nflsim.engine.model.PlayerId(id)) to line.targets }
                .also { targeted ->
                    targeted.forEach { (p, n) ->
                        targetsAll += n
                        when (p.position) {
                            com.nflsim.engine.model.Position.WR -> targetsWr += n
                            com.nflsim.engine.model.Position.TE -> targetsTe += n
                            com.nflsim.engine.model.Position.RB, com.nflsim.engine.model.Position.FB -> targetsRb += n
                            else -> {}
                        }
                    }
                    targeted.groupBy { it.first.teamId }.values.forEach { club ->
                        val total = club.sumOf { it.second }
                        if (total > 0) { topShareSum += club.maxOf { it.second }.toDouble() / total; topShareGames++ }
                    }
                }
            // Long plays, read off the log: a snap's gain is the next snap's
            // spot, and a touchdown's length is where it started.
            result.playByPlay.zipWithNext().forEach { (a, b) ->
                if (a.down !in 1..4) return@forEach
                val scored = if (a.offense == Side.HOME) b.homeScore - a.homeScore else b.awayScore - a.awayScore
                if (scored in 6..8) {
                    tdPlays++
                    if (100 - a.yardLine >= 20) longTds++
                } else if (b.offense == a.offense && b.quarter == a.quarter) {
                    val gain = b.yardLine - a.yardLine
                    if (gain >= 20) gains20++
                    if (gain >= 40) gains40++
                }
            }
            points += result.homeScore + result.awayScore
            plays += result.boxScore.home.plays + result.boxScore.away.plays
            yards += result.boxScore.home.totalYards + result.boxScore.away.totalYards
            thirdAtt += result.boxScore.home.thirdDownAttempts + result.boxScore.away.thirdDownAttempts
            thirdConv += result.boxScore.home.thirdDownConversions + result.boxScore.away.thirdDownConversions
            rzTrips += result.boxScore.home.redZoneTrips + result.boxScore.away.redZoneTrips
            rzTd += result.boxScore.home.redZoneTouchdowns + result.boxScore.away.redZoneTouchdowns
            fourthAtt += result.boxScore.home.fourthDownAttempts + result.boxScore.away.fourthDownAttempts
            turnovers += result.boxScore.home.turnovers + result.boxScore.away.turnovers
            penalties += result.boxScore.home.penalties + result.boxScore.away.penalties
            homePoints += result.homeScore; awayPoints += result.awayScore
            homeYards += result.boxScore.home.totalYards
            awayYards += result.boxScore.away.totalYards
            homePenalties += result.boxScore.home.penalties
            awayPenalties += result.boxScore.away.penalties
            if (!result.isTie) { decided++; if (result.winner == result.home) homeWins++ }
            if (abs(result.homeScore - result.awayScore) <= 3) closeGames++
        }

        val teamGames = played * 2.0
        val metrics = listOf(
            // SPEC 13.2's per-team volumes: how often a club runs and throws, and
            // what comes of it. Rates alone let the balance drift unseen.
            CalibrationMetric("RUSHING", "carries per team per game", carries / teamGames, 25.0, 28.0, "%.1f"),
            CalibrationMetric("RUSHING", "fumbles lost per team per game", fumbles / teamGames, 0.5, 0.8, "%.2f"),
            CalibrationMetric("PASSING", "attempts per team per game", attempts / teamGames, 32.0, 36.0, "%.1f"),
            CalibrationMetric("PASSING", "passing touchdowns per team per game", passTds / teamGames, 1.3, 1.7, "%.2f"),
            CalibrationMetric("PASSING", "sacks per team per game", sacks / teamGames, 2.1, 2.6, "%.2f"),
            CalibrationMetric("RUSHING", "yards per carry", rushYards.toDouble() / carries, 4.1, 4.6),
            CalibrationMetric("RUSHING", "carries losing yardage", rushLoss.toDouble() / carries, 0.08, 0.18),
            CalibrationMetric("RUSHING", "carries of 20+", rushBig.toDouble() / carries, 0.008, 0.030, "%.3f"),
            CalibrationMetric("RUSHING", "fumbles per carry", carryFumbles.toDouble() / carries, 0.004, 0.014, "%.3f"),
            CalibrationMetric("PASSING", "completion percentage", completions.toDouble() / attempts, 0.63, 0.68),
            CalibrationMetric("PASSING", "yards per attempt", passYards.toDouble() / attempts, 6.8, 7.5),
            CalibrationMetric("PASSING", "interception rate", picks.toDouble() / attempts, 0.020, 0.028, "%.3f"),
            CalibrationMetric("PASSING", "sack rate", sacks.toDouble() / (attempts + sacks), 0.055, 0.085, "%.3f"),
            CalibrationMetric("DISCIPLINE", "penalties per snap", penalties.toDouble() / plays, 0.06, 0.12, "%.3f"),
            CalibrationMetric("SCORING", "points per team per game", points / teamGames, 21.0, 24.5, "%.1f"),
            CalibrationMetric("SCORING", "yards per team per game", yards / teamGames, 320.0, 360.0, "%.0f"),
            CalibrationMetric("SCORING", "plays per team per game", plays / teamGames, 62.0, 67.0, "%.1f"),
            CalibrationMetric("EFFICIENCY", "third down conversion", thirdConv.toDouble() / thirdAtt, 0.37, 0.42),
            CalibrationMetric("EFFICIENCY", "red zone touchdown rate", rzTd.toDouble() / rzTrips, 0.53, 0.60),
            CalibrationMetric("EFFICIENCY", "turnovers per team per game", turnovers / teamGames, 1.0, 1.8, "%.2f"),
            CalibrationMetric("EFFICIENCY", "penalties per team per game", penalties / teamGames, 5.5, 7.0, "%.1f"),
            CalibrationMetric("OUTCOMES", "home win rate", homeWins.toDouble() / decided, 0.52, 0.60),
            CalibrationMetric("OUTCOMES", "games decided by 3 or less", closeGames.toDouble() / played, 0.18, 0.26),
        )
        // Diagnostics rather than bands: when the home win rate is wrong, these
        // say whether home field is failing to apply or applying backwards.
        val diagnostics = listOf(
            CalibrationMetric("HOME FIELD", "home points per game", homePoints / played.toDouble(), 0.0, 99.0, "%.1f", diagnostic = true),
            CalibrationMetric("HOME FIELD", "away points per game", awayPoints / played.toDouble(), 0.0, 99.0, "%.1f", diagnostic = true),
            CalibrationMetric("HOME FIELD", "home yards per game", homeYards / played.toDouble(), 0.0, 999.0, "%.0f", diagnostic = true),
            CalibrationMetric("HOME FIELD", "away yards per game", awayYards / played.toDouble(), 0.0, 999.0, "%.0f", diagnostic = true),
            CalibrationMetric("HOME FIELD", "home penalties per game", homePenalties / played.toDouble(), 0.0, 99.0, "%.2f", diagnostic = true),
            CalibrationMetric("HOME FIELD", "away penalties per game", awayPenalties / played.toDouble(), 0.0, 99.0, "%.2f", diagnostic = true),
            CalibrationMetric("DRIVES", "drives per team per game", driveCount / teamGames, 0.0, 99.0, "%.1f", diagnostic = true),
            CalibrationMetric("DRIVES", "red zone trips per team per game", rzTripCount / teamGames, 0.0, 99.0, "%.2f", diagnostic = true),
            CalibrationMetric("DRIVES", "touchdown drives per team", tds / teamGames, 0.0, 99.0, "%.2f", diagnostic = true),
            CalibrationMetric("DRIVES", "field goals made-attempted", fgMade / teamGames, 0.0, 99.0, "%.2f", diagnostic = true),
            CalibrationMetric("DRIVES", "field goal attempts per team", fgAttempts / teamGames, 0.0, 99.0, "%.2f", diagnostic = true),
            CalibrationMetric("DRIVES", "punts per team per game", punts / teamGames, 0.0, 99.0, "%.2f", diagnostic = true),
            CalibrationMetric("EXPLOSIVE", "plays of 20+ per team per game", gains20 / teamGames, 0.0, 99.0, "%.2f", diagnostic = true),
            CalibrationMetric("EXPLOSIVE", "plays of 40+ per team per game", gains40 / teamGames, 0.0, 99.0, "%.2f", diagnostic = true),
            CalibrationMetric("EXPLOSIVE", "touchdowns from 20+ yards", longTds.toDouble() / tdPlays.coerceAtLeast(1), 0.0, 1.0, "%.2f", diagnostic = true),
            CalibrationMetric("DRIVES", "fourth-down attempts per team", fourthAtt / teamGames, 0.0, 99.0, "%.2f", diagnostic = true),
            CalibrationMetric("DRIVES", "turnovers on downs per team", downsLost / teamGames, 0.0, 99.0, "%.2f", diagnostic = true),
        )
        val all = targetsAll.coerceAtLeast(1).toDouble()
        val targets = listOf(
            CalibrationMetric("TARGETS", "share to WR", targetsWr / all, 0.0, 1.0, "%.3f", diagnostic = true),
            CalibrationMetric("TARGETS", "share to TE", targetsTe / all, 0.0, 1.0, "%.3f", diagnostic = true),
            CalibrationMetric("TARGETS", "share to RB", targetsRb / all, 0.0, 1.0, "%.3f", diagnostic = true),
            CalibrationMetric("TARGETS", "top target's share", topShareSum / topShareGames.coerceAtLeast(1), 0.0, 1.0, "%.3f", diagnostic = true),
            CalibrationMetric("PRESNAP", "audible rate", line.audibles / line.snaps.coerceAtLeast(1).toDouble(), 0.0, 1.0, "%.3f", diagnostic = true),
            CalibrationMetric("PRESNAP", "leader answer rate", line.answers / line.snaps.coerceAtLeast(1).toDouble(), 0.0, 1.0, "%.3f", diagnostic = true),
            CalibrationMetric("PRESNAP", "disguise rate", line.disguised / line.snaps.coerceAtLeast(1).toDouble(), 0.0, 1.0, "%.3f", diagnostic = true),
            CalibrationMetric("PRESNAP", "misread share of disguises", line.misreads / line.disguised.coerceAtLeast(1).toDouble(), 0.0, 1.0, "%.3f", diagnostic = true),
            CalibrationMetric("PRESNAP", "mean reads seen", line.readsSeen / line.throws.coerceAtLeast(1).toDouble(), 0.0, 4.0, "%.2f", diagnostic = true),
            CalibrationMetric("PRESNAP", "share thrown past read 1", line.pastFirstRead / line.throws.coerceAtLeast(1).toDouble(), 0.0, 1.0, "%.3f", diagnostic = true),
        )
        return CalibrationReport(plays, carries, attempts, metrics + diagnostics + targets)
    }
}

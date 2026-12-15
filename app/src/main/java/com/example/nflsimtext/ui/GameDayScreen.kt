package com.example.nflsimtext.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.example.nflsimtext.ui.components.Direction
import com.example.nflsimtext.ui.components.DriveTracker
import com.example.nflsimtext.ui.components.PlayEvent
import com.example.nflsimtext.ui.components.PlayLogEntry
import com.example.nflsimtext.ui.components.PrimaryButton
import com.example.nflsimtext.ui.components.Scoreboard
import com.example.nflsimtext.ui.components.SecondaryButton
import com.example.nflsimtext.ui.components.Situation
import com.example.nflsimtext.ui.components.SituationBlock
import com.example.nflsimtext.ui.components.TeamScore
import com.example.nflsimtext.ui.theme.NdTheme
import com.example.nflsimtext.ui.theme.reducedMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.nflsim.engine.model.Team
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.sim.PlayLog
import com.nflsim.engine.sim.Side as EngineSide
import com.example.nflsimtext.ui.components.Side as BoardSide

/**
 * The game, one play at a time. The engine has already played it - the whole
 * week runs at once, because a league needs every other result too - so this
 * screen walks its play-by-play rather than simulating anything itself. Next
 * play shows one; sim drive runs to the change of possession; sim to end
 * jumps to the final.
 */
@Composable
fun GameDayScreen(dynasty: Dynasty, onBoxScore: () -> Unit = {}, onBack: () -> Unit = {}) {
    val c = NdTheme.colors
    val game = dynasty.lastGame
    if (game == null || game.playByPlay.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(NdTheme.spacing.xl)) {
            Text("No game to watch yet.", style = NdTheme.type.title, color = c.chalk)
            Text(
                "Play a week from the hub and the game lands here.",
                style = NdTheme.type.body, color = c.chalkDim,
            )
            SecondaryButton("Back to the hub", onBack, Modifier.padding(top = NdTheme.spacing.m))
        }
        return
    }

    val home = dynasty.league.team(game.home)
    val away = dynasty.league.team(game.away)
    val plays = game.playByPlay
    // A game that has been played opens at the final whistle, every play in
    // the log; watching it from the kickoff is a choice, not the only view.
    var shown by remember(plays) { mutableStateOf(plays.size) }
    // A play that was watched animates; a state that was jumped to does not
    // (docs/DESIGN.md 7).
    var animate by remember(plays) { mutableStateOf(false) }
    var scored by remember(plays) { mutableStateOf(false) }
    val motion = NdTheme.motion
    val haptic = LocalHapticFeedback.current
    val hapticsOn = LocalHaptics.current
    val scope = rememberCoroutineScope()
    val still = reducedMotion()
    // A watched play is told in beats: its result - and the noise it makes -
    // comes after the read, the audible and the progression.
    // What waits on a stepped-to play's result - the crowd, the haptics, the
    // score's flourish - waits on the play the Last play card tells for
    // [shownNow] plays, and goes as soon as its result line is up: a tap that
    // shows the whole play releases it at once.
    suspend fun awaitResultOf(shownNow: Int) {
        if (still) return
        val p = lastPlays(plays, shownNow).first?.let { plays[it] } ?: return
        StageReveal.awaitResult(p.stages.size, RevealMemory.app.start(p, System.currentTimeMillis()),
            motion.beat.toLong(), { RevealMemory.app.allShown(p) })
    }
    // A haptic still waiting on one play is dropped when the next is stepped to.
    val hapticNext = remember(plays) { LatestOnly() }
    // The snap that comes next: the board and the field show the game as it
    // stands now, after the last play. A kickoff is not a snap: the board
    // shows where it leaves the ball. While a stepped-to play is still being
    // told, they stand at its snap, so they don't tell its ending first.
    val revealedAt = lastPlays(plays, shown).first
    val resultUp = rememberResultUp(revealedAt?.let { plays[it] }, animate)
    val boardAt = StageReveal.boardShown(shown, revealedAt, animate, resultUp)
    val now = plays.drop(boardAt).firstOrNull { it.kind != com.nflsim.engine.sim.PlayKind.KICKOFF } ?: plays.last()

    LaunchedEffect(shown, animate) {
        // The end zone takes the pylon, holds, and gives it back.
        if (animate && shown > 0 && eventOf(plays, shown - 1) == PlayEvent.SCORE) {
            awaitResultOf(shown)
            scored = true
            delay(motion.signature.toLong() + 150L)
            scored = false
        } else {
            scored = false
        }
    }
    val done = shown >= plays.size
    val boardDone = boardAt >= plays.size
    // The home crowd (SPEC 10) reacts as he steps through the game, not to a
    // game opened already at the final whistle.
    val crowd = rememberCrowd()
    val crowdNoise = home.stadium.crowdNoise
    var crowdActed by remember(plays) { mutableStateOf(false) }
    var crowdFrom by remember(plays) { mutableStateOf(shown) }
    androidx.compose.runtime.LaunchedEffect(shown, crowdActed) {
        if (!crowdActed) return@LaunchedEffect
        if (animate && shown > 0) awaitResultOf(shown)
        if (shown > crowdFrom) {
            // What he skipped past counts: the strongest of the plays since the last look.
            com.nflsim.engine.narrative.CrowdReactions.strongest(plays, crowdFrom, crowdNoise, until = shown)?.let(crowd::play)
        }
        crowdFrom = shown
        crowd.bed(if (shown >= plays.size) 0f else com.nflsim.engine.narrative.CrowdReactions.ambient(plays.getOrNull(shown - 1), crowdNoise))
        if (shown >= plays.size) crowd.play(com.nflsim.engine.narrative.CrowdReactions.forFinal(game.homeScore, game.awayScore, crowdNoise))
    }
    val offenseIsHome = now.offense == EngineSide.HOME
    val offense = if (offenseIsHome) home else away
    val defense = if (offenseIsHome) away else home
    // The ball changing hands says so on the field: the opening kickoff, and
    // after that whatever handed it over.
    val change = if (boardDone) null
        else possessionChange(plays.take(boardAt), now.offense, now.quarter, now.homeScore, now.awayScore)

    ScreenList {
        item {
            Scoreboard(
                away = TeamScore(away.abbrev, away.name, if (boardDone) game.awayScore else now.awayScore),
                home = TeamScore(home.abbrev, home.name, if (boardDone) game.homeScore else now.homeScore),
                quarter = now.quarter,
                clock = now.clockText,
                animate = animate,
                possession = if (boardDone) null else if (offenseIsHome) BoardSide.HOME else BoardSide.AWAY,
                status = if (boardDone) "Final" else null,
                venue = home.stadium.name,
            )
        }

        item { LastPlayOf(plays, shown, dynasty.league, home, away, reveal = animate) }

        if (!boardDone) {
            item {
                SituationBlock(
                    "${downAndDistance(now)} at ${spot(now, defense)}",
                    situation = situationOf(now),
                    meta = "${offense.abbrev} ball",
                ) {
                    DriveTracker(
                        ballOn = now.yardLine,
                        lineToGain = (now.yardLine + now.distance).coerceAtMost(100),
                        direction = Direction.RIGHT,
                        ballLabel = spot(now, defense),
                        gainLabel = spotOf((now.yardLine + now.distance).coerceAtMost(100), defense),
                        scored = scored,
                        animate = animate,
                        banner = change?.let { possessionBanner(it, offense.abbrev) },
                    )
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
                if (!done) {
                    PrimaryButton(
                        "Next play",
                        {
                            val next = shown
                            crowdActed = true
                            animate = true
                            shown = next + 1
                            if (hapticsOn) hapticNext.launch(scope) {
                                awaitResultOf(next + 1)
                                when (eventOf(plays, next)) {
                                    PlayEvent.SCORE, PlayEvent.TURNOVER ->
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    PlayEvent.FIRST_DOWN, PlayEvent.PENALTY ->
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    null -> Unit
                                }
                            }
                        },
                        Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
                        // The sim buttons show the end state, and skip the play.
                        SecondaryButton("Sim drive", {
                            crowdActed = true
                            animate = false
                            shown = endOfDrive(plays, shown)
                        })
                        SecondaryButton("Sim to end", {
                            crowdActed = true
                            animate = false
                            shown = plays.size
                        })
                    }
                } else {
                    PrimaryButton("See the box score", onBoxScore, Modifier.fillMaxWidth())
                    SecondaryButton("Watch it play by play", {
                        crowdFrom = 0
                        animate = false
                        shown = 0
                    }, Modifier.fillMaxWidth())
                    SecondaryButton("Back to the hub", onBack, Modifier.fillMaxWidth())
                }
            }
        }

        if (done) {
            item {
                RecapBlock(dynasty.seed, plays, home, away, game.homeScore, game.awayScore)
            }
        }

        item {
            SituationBlock("Play log", meta = "$shown of ${plays.size}") {
                // Newest first, and everything shown so far - the whole game
                // once it is over.
                (shown - 1 downTo 0).forEach { i -> key(i) {
                    val entry = @Composable { PlayLogRow(plays[i], eventOf(plays, i)) }
                    // The newest entry expands in at the top; the rest sit still.
                    if (i == shown - 1 && animate && !reducedMotion()) {
                        val state = remember(i) { MutableTransitionState(false) }
                            .apply { targetState = true }
                        AnimatedVisibility(
                            visibleState = state,
                            enter = expandVertically(motion.standardSpec()) +
                                fadeIn(motion.standardSpec()),
                        ) { entry() }
                    } else {
                        entry()
                    }
                } }
            }
        }
    }
}

/** Colour follows the situation, and the down and distance says it in words. */
private fun situationOf(play: PlayLog): Situation = when {
    play.clock <= 120 && (play.quarter == 2 || play.quarter >= 4) -> Situation.TWO_MINUTE
    play.yardLine >= 80 -> Situation.RED_ZONE
    play.down >= 3 -> Situation.THIRD_DOWN
    else -> Situation.NORMAL
}

/** "MEM 34" past midfield, "own 34" before it - the way a broadcast says it. */
private fun spot(play: PlayLog, defense: Team): String = spotOf(play.yardLine, defense)

private fun spotOf(yardLine: Int, defense: Team): String = when {
    yardLine >= 100 -> "the goal line"
    yardLine > 50 -> "${defense.abbrev} ${100 - yardLine}"
    yardLine == 50 -> "midfield"
    else -> "own $yardLine"
}

/**
 * How many plays are shown once the drive under way ends: every snap of the
 * club that has the ball now, so the field turns to the new possession.
 */
internal fun endOfDrive(plays: List<PlayLog>, from: Int): Int {
    if (from >= plays.size) return plays.size
    val side = plays[from].offense
    var i = from
    while (i < plays.size && plays[i].offense == side) i++
    return i
}

/**
 * The last play among the first [shown] of [plays] - a note between plays,
 * the weather or a timeout, is not one - at the top of the game.
 */
@Composable
internal fun LastPlayOf(
    plays: List<PlayLog>, shown: Int, league: com.nflsim.engine.model.League, home: Team, away: Team,
    reveal: Boolean = false,
) {
    val (i, kick) = lastPlays(plays, shown)
    val play = i?.let { plays[it] }
    LastPlay(play, i?.let { eventOf(plays, it) }, play?.let { playDetail(it, league, home, away) },
        then = kick?.let { plays[it] }, reveal = reveal)
}

/**
 * A line of the play-by-play. A snap with stages (the read at the line, the
 * audible, the progression) keeps them folded under its result; a tap
 * unfolds them.
 */
@Composable
internal fun PlayLogRow(play: PlayLog, event: PlayEvent?) {
    val c = NdTheme.colors
    if (play.stages.isEmpty()) {
        PlayLogEntry(downDistance = downAndDistance(play), text = play.text, event = event)
        return
    }
    var open by rememberSaveable(play) { mutableStateOf(false) }
    Column(Modifier.clickable(onClickLabel = if (open) "Fold the snap" else "Show how the snap unfolded") { open = !open }) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.Top) {
            PlayLogEntry(downDistance = downAndDistance(play), text = play.text, event = event, modifier = Modifier.weight(1f))
            Text(if (open) "▾" else "▸", style = NdTheme.type.body, color = c.chalkDim,
                modifier = Modifier.padding(start = NdTheme.spacing.xs, top = NdTheme.spacing.xs))
        }
        if (open) Column(Modifier.padding(start = STAGE_INDENT, bottom = NdTheme.spacing.xs)) {
            play.stages.forEach { Text(it, style = NdTheme.type.caption, color = c.chalkDim) }
            play.summary?.let { Text(it, style = NdTheme.type.caption, color = c.chalk) }
        }
    }
}

/** Stage lines sit under the play's text, past the edge and the down-and-distance column. */
private val STAGE_INDENT = 3.dp + 8.dp + 88.dp

/**
 * Which of the first [shown] of [plays] the Last play box shows: the last
 * play, and the kickoff after it when it was a score. A score and its
 * kickoff come in one go, so the box leads with the score and says how the
 * kick went under it; a kickoff after no score - the game's first, the
 * second half's - stands alone.
 */
internal fun lastPlays(plays: List<PlayLog>, shown: Int): Pair<Int?, Int?> {
    fun before(n: Int) = (n - 1 downTo 0).firstOrNull { plays[it].kind != com.nflsim.engine.sim.PlayKind.NOTE }
    val i = before(shown) ?: return null to null
    if (plays[i].kind != com.nflsim.engine.sim.PlayKind.KICKOFF) return i to null
    val scored = before(i)?.takeIf { j -> plays[i].homeScore > plays[j].homeScore || plays[i].awayScore > plays[j].awayScore }
    return if (scored != null) scored to i else i to null
}

/** Beyond a play's line: what each side called, and the defender it turned on, good or bad. */
internal data class PlayDetail(val calls: List<String>, val defender: String?, val good: Boolean?, val injuries: List<String> = emptyList())

/** How long a man hurt in a game is out, in words. */
internal fun injuryLength(gamesOut: Int): String = when {
    gamesOut >= com.nflsim.engine.sim.Injury.SEASON_ENDING -> "out for the season"
    gamesOut == 1 -> "out 1 game"
    else -> "out $gamesOut games"
}

/**
 * What [play] says beyond its line, for the clubs in it: each side's call
 * ("LV ran Shotgun Doubles - Double Slants"), and the defender the snap turned
 * on by position, name and club, with what he did ("CB Owen Talley, CLE: beaten
 * in coverage"). Null for a kick, a note, or a line logged before plays
 * kept their calls.
 */
internal fun playDetail(play: PlayLog, league: com.nflsim.engine.model.League, home: Team, away: Team): PlayDetail? {
    val offense = if (play.offense == com.nflsim.engine.sim.Side.HOME) home else away
    val defense = if (play.offense == com.nflsim.engine.sim.Side.HOME) away else home
    val calls = listOfNotNull(
        play.offenseCall?.let { "${offense.abbrev} ran $it" },
        play.defenseCall?.let { "${defense.abbrev} played $it" },
    )
    val man = play.defender?.let { league.playersById[com.nflsim.engine.model.PlayerId(it)] }
    val defender = play.defenderPlay?.let { what ->
        man?.let { "${it.position.label} ${it.name}, ${defense.abbrev}: ${what.label}" }
    }
    // Who was hurt on the snap, either side, and for how long.
    val injuries = play.injured.mapNotNull { hurt ->
        val p = league.playersById[com.nflsim.engine.model.PlayerId(hurt.player)] ?: return@mapNotNull null
        val club = if (hurt.team == home.id.v) home else away
        "${p.position.label} ${p.name}, ${club.abbrev}: ${injuryLength(hurt.gamesOut)}"
    }
    if (calls.isEmpty() && defender == null && injuries.isEmpty()) return null
    return PlayDetail(calls, defender, if (defender == null) null else play.defenderPlay?.good, injuries)
}

/**
 * Whether [play]'s result line is up, for what waits on it outside the Last
 * play card - the scoreboard, the field, the crowd. Read from [RevealMemory],
 * as the card's reveal is, so both agree; true at once when [reveal] is off,
 * motion is reduced, or a tap showed it all.
 */
@Composable
internal fun rememberResultUp(play: PlayLog?, reveal: Boolean): Boolean {
    val instant = play == null || !reveal || reducedMotion()
    val step = NdTheme.motion.beat.toLong()
    fun due(): Boolean = instant || play == null || StageReveal.resultDue(play.stages.size,
        RevealMemory.app.start(play, System.currentTimeMillis()), System.currentTimeMillis(), step, RevealMemory.app.allShown(play))
    var up by remember(play, instant) { mutableStateOf(due()) }
    LaunchedEffect(play, instant) {
        while (!due()) delay(RESULT_POLL_MS)
        up = true
    }
    return up
}

/** How often what waits on a result line looks again (a tap can show it early). */
private const val RESULT_POLL_MS = 100L

/**
 * The last play at the top of the game, the way a broadcast puts the result
 * up: its down and distance, and what happened. Before the first snap, the
 * kickoff.
 *
 * With [reveal] - a play just stepped to, or just played after his call -
 * the snap is told in beats (the reads design): the read at the line, the
 * audible, each read, then the result, [com.example.nflsimtext.ui.theme.NdMotion.beat] apart; a tap shows it
 * all. The start is kept by the play ([RevealMemory]), so scrolling the box
 * away and back, opening a panel or another tab, or opening it again, never
 * tells it twice.
 */
@Composable
internal fun LastPlay(play: PlayLog?, event: PlayEvent?, detail: PlayDetail? = null, then: PlayLog? = null, reveal: Boolean = false) {
    val c = NdTheme.colors
    val stages = play?.stages.orEmpty()
    val step = NdTheme.motion.beat.toLong()
    val instant = !reveal || reducedMotion()
    // Held in RevealMemory, not the card: the card leaves the screen when a panel or another tab
    // opens, and a play already told comes back told.
    val startedAt = remember(play) { play?.let { RevealMemory.app.start(it, System.currentTimeMillis()) } ?: 0L }
    var all by remember(play) { mutableStateOf(instant || (play != null && RevealMemory.app.allShown(play))) }
    var now by remember(play) { mutableLongStateOf(System.currentTimeMillis()) }
    // The stages and then the result, one line a beat.
    val lines = stages.size + 1
    val visible = StageReveal.visible(lines, startedAt, now, step, all)
    val resultShown = StageReveal.resultShown(stages.size, visible)
    LaunchedEffect(play, all) {
        while (!all && StageReveal.visible(lines, startedAt, now, step, false) < lines) {
            delay(step - (System.currentTimeMillis() - startedAt) % step)
            now = System.currentTimeMillis()
        }
    }
    SituationBlock("Last play", meta = if (play == null) "Kickoff" else null) {
      Column(Modifier.clickable(enabled = !resultShown, onClickLabel = "Show the whole play") { all = true; play?.let { RevealMemory.app.showAll(it) } }) {
        if (play == null) {
            Text("The game is about to kick off.", style = NdTheme.type.body, color = c.chalk)
        } else {
            stages.take(visible).forEach { Text(it, style = NdTheme.type.body, color = c.chalkDim) }
            // The log's own line, so a score or a turnover carries the same edge here as there.
            if (resultShown) {
                PlayLogEntry(downDistance = downAndDistance(play), text = play.text, event = event)
                play.summary?.let { Text(it, style = NdTheme.type.caption, color = c.chalk) }
            }
        }
        if (play != null && !resultShown) return@Column
        detail?.calls?.forEach { Text(it, style = NdTheme.type.caption, color = c.chalkDim) }
        detail?.injuries?.forEach { line ->
            Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                modifier = Modifier.padding(top = NdTheme.spacing.xs),
            ) {
                com.example.nflsimtext.ui.components.StatusTag("Injury", com.example.nflsimtext.ui.components.TagTone.URGENT)
                Text(line, style = NdTheme.type.caption, color = c.chalk, modifier = Modifier.padding(start = NdTheme.spacing.s))
            }
        }
        detail?.defender?.let { line ->
            // Who won or lost the snap, so a weak link shows up play after play.
            Row(
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                modifier = Modifier.padding(top = NdTheme.spacing.xs),
            ) {
                com.example.nflsimtext.ui.components.StatusTag(
                    if (detail.good == true) "Good play" else "Lost the rep",
                    if (detail.good == true) com.example.nflsimtext.ui.components.TagTone.INFO
                    else com.example.nflsimtext.ui.components.TagTone.URGENT,
                )
                Text(
                    line,
                    style = NdTheme.type.caption, color = c.chalk,
                    modifier = Modifier.padding(start = NdTheme.spacing.s),
                )
            }
        }
        // The kickoff that followed the score.
        then?.let { kick ->
            Column(Modifier.padding(top = NdTheme.spacing.s)) {
                PlayLogEntry(downDistance = downAndDistance(kick), text = kick.text, event = null)
            }
        }
      }
    }
}

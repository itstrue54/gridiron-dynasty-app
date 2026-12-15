package com.example.nflsimtext.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.example.nflsimtext.ui.components.Chip
import com.example.nflsimtext.ui.components.Direction
import com.example.nflsimtext.ui.components.DriveTracker
import com.example.nflsimtext.ui.components.PlayLogEntry
import com.example.nflsimtext.ui.components.PrimaryButton
import com.example.nflsimtext.ui.components.Scoreboard
import com.example.nflsimtext.ui.components.SecondaryButton
import com.example.nflsimtext.ui.components.Situation
import com.example.nflsimtext.ui.components.SituationBlock
import com.example.nflsimtext.ui.components.TeamScore
import com.example.nflsimtext.ui.theme.reducedMotion
import com.example.nflsimtext.ui.theme.NdTheme
import com.nflsim.engine.model.Team
import com.nflsim.engine.playbook.Formation
import com.nflsim.engine.playbook.Play
import com.nflsim.engine.playbook.Playbook
import com.nflsim.engine.playbook.Playbooks
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.sim.FourthDownChoice
import com.nflsim.engine.sim.GameState
import com.nflsim.engine.sim.OffensivePlayCall
import com.nflsim.engine.sim.PlayLog
import com.nflsim.engine.sim.Side as EngineSide
import com.example.nflsimtext.ui.components.Side as BoardSide

/**
 * Calling the user's game (SPEC 5.4): the scoreboard and the ball, and at
 * each of his snaps the coordinator's call or one of his own - a formation
 * first, then a play from it. Either side goes back to the coordinator with
 * a tap, and the game with it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveGameScreen(dynasty: Dynasty, store: DynastyStore, onDone: () -> Unit) {
    val c = NdTheme.colors
    val game = store.live
    // The home crowd (SPEC 10): the stadium sets how loud it is, and what the
    // game runs between his looks at it - a flag, a punt, a score - is what it
    // reacts to. Before any early return, so it is not cut off by a panel.
    val crowd = rememberCrowd()
    val crowdHome = game?.matchup?.first
        ?: dynasty.schedule.week(dynasty.week).firstOrNull { it.involves(dynasty.userTeamId) }?.home
    val crowdNoise = crowdHome?.let { dynasty.league.team(it).stadium.crowdNoise } ?: 70
    val playsNow = (game?.ask?.snap ?: game?.last)?.plays.orEmpty()
    var crowdSeen by remember { mutableStateOf(0) }
    val still = reducedMotion()
    val beat = NdTheme.motion.beat.toLong()
    androidx.compose.runtime.LaunchedEffect(playsNow.size, game?.matchup) {
        if (playsNow.size < crowdSeen) crowdSeen = 0
        // The snap he just called is told in beats: the crowd waits for its result line.
        lastPlays(playsNow, playsNow.size).first?.takeIf { StageReveal.isHisSnap(it, game?.calledAt) }
            ?.let { playsNow[it] }?.takeIf { !still }?.let { p ->
            val start = RevealMemory.app.start(p, System.currentTimeMillis())
            while (!StageReveal.resultDue(p.stages.size, start, System.currentTimeMillis(), beat, RevealMemory.app.allShown(p)))
                kotlinx.coroutines.delay(100L)
        }
        com.nflsim.engine.narrative.CrowdReactions.strongest(playsNow, crowdSeen, crowdNoise)?.let(crowd::play)
        crowd.bed(if (game == null || game.finalScore != null) 0f
            else com.nflsim.engine.narrative.CrowdReactions.ambient(playsNow.lastOrNull(), crowdNoise))
        crowdSeen = playsNow.size
    }
    androidx.compose.runtime.LaunchedEffect(game?.finalScore) {
        game?.finalScore?.let { (h, a) ->
            crowd.bed(0f)
            crowd.play(com.nflsim.engine.narrative.CrowdReactions.forFinal(h, a, crowdNoise))
        }
    }
    // Once the game in hand has been seen, its end is the way out.
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(game) { if (game != null) seen = true else if (seen) onDone() }
    // Back hands the rest to the coordinators rather than walking out on it.
    BackHandler(enabled = game != null) { game?.finish() }
    // The depth chart or the roster, opened from the game: it waits at his
    // snap while he looks, and back returns to it.
    var panel by remember { mutableStateOf<GamePanel?>(null) }
    BackHandler(enabled = panel != null) { panel = null }
    val scope = rememberCoroutineScope()
    if (game == null) {
        Column(Modifier.padding(NdTheme.spacing.xl)) {
            Text("Getting the game ready.", style = NdTheme.type.body, color = c.chalkDim)
        }
        return
    }
    val ask = game.ask
    val snap = ask?.snap ?: game.last
    val state = snap?.state
    // A playoff game says who is in it when it kicks off; a regular-season
    // one is the week's. Before the first playoff kickoff - the rest of the
    // bracket playing ahead of his game - there is nothing to show yet.
    val (homeId, awayId) = game.matchup ?: dynasty.schedule.week(dynasty.week)
        .firstOrNull { it.involves(dynasty.userTeamId) }?.let { it.home to it.away }
        ?: run {
            Column(Modifier.padding(NdTheme.spacing.xl)) {
                Text("The rest of the bracket is playing. Your game is next.", style = NdTheme.type.body, color = c.chalkDim)
            }
            return
        }
    val home = dynasty.league.team(homeId)
    val away = dynasty.league.team(awayId)

    if (ask is LiveGame.Ask.Kickoff) {
        Kickoff(ask, game, dynasty)
        return
    }

    // His game is over but the week is not: the rest of the league is still
    // playing. Say so, rather than leave the last snap on the board.
    game.finalScore?.let { (homeScore, awayScore) ->
        val shown = store.progress
        ScreenList {
            item {
                Scoreboard(
                    away = TeamScore(away.abbrev, away.name, awayScore),
                    home = TeamScore(home.abbrev, home.name, homeScore),
                    quarter = 4, clock = "00:00", status = "Final",
                    venue = home.stadium.name,
                )
            }
            item {
                SituationBlock("Final", meta = if (game.matchup == null) "Finishing the week" else "Postseason") {
                    Text(
                        if (shown == null) "Your game is over. The rest of the league is still playing; the box score comes next."
                        else "Your game is over. The rest of the league is still playing: game ${shown.first} of ${shown.second}.",
                        style = NdTheme.type.body, color = c.chalkDim,
                    )
                    if (shown != null) {
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { shown.first.toFloat() / shown.second },
                            modifier = Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s),
                        )
                    }
                }
            }
        }
        return
    }

    // Who has been hurt in this game, for the depth chart and the roster to show.
    val hurtNow = snap?.plays.orEmpty().flatMap { it.injured }.filter { it.team == dynasty.userTeam }.map { it.player }.toSet()
    when (panel) {
        GamePanel.DEPTH -> {
            DepthChartScreen(dynasty, store, scope, inGame = true, hurtNow = hurtNow) { panel = null }
            return
        }
        GamePanel.ROSTER -> {
            val ours = if (homeId == dynasty.userTeamId) EngineSide.HOME else EngineSide.AWAY
            RosterScreen(
                dynasty, onDepthChart = { panel = GamePanel.DEPTH }, onBackToGame = { panel = null }, hurtNow = hurtNow,
                today = defenderTally(snap?.plays.orEmpty(), ours),
            )
            return
        }
        null -> Unit
    }

    // While the snap just played is told in beats, the board and the field
    // stand at its snap, so they don't give its ending away first.
    val playedNow = snap?.plays.orEmpty()
    val revealedAt = lastPlays(playedNow, playedNow.size).first
    // Only the snap he called is told in beats; the other club's show whole.
    val hisSnap = StageReveal.isHisSnap(revealedAt, game.calledAt)
    val resultUp = rememberResultUp(revealedAt?.let { playedNow[it] }, reveal = hisSnap)
    val heldAt = if (StageReveal.boardShown(playedNow.size, revealedAt, hisSnap, resultUp) < playedNow.size)
        revealedAt?.let { playedNow[it] } else null
    val board = heldAt ?: state?.let(::logOf)
    ScreenList {
        item {
            Scoreboard(
                away = TeamScore(away.abbrev, away.name, board?.awayScore ?: 0),
                home = TeamScore(home.abbrev, home.name, board?.homeScore ?: 0),
                quarter = board?.quarter ?: 1,
                clock = board?.let { "%d:%02d".format(it.clock / 60, it.clock % 60) } ?: "15:00",
                possession = board?.let { if (it.offense == EngineSide.HOME) BoardSide.HOME else BoardSide.AWAY },
                venue = home.stadium.name,
            )
        }
        game.title?.let { title ->
            item { Text(title, style = NdTheme.type.label, color = c.chalkDim) }
        }
        // What just happened, at the top; the log of the game stays at the foot.
        val played = snap?.plays.orEmpty()
        // The snap he called is told in beats; a snap the other club ran
        // since shows whole, as do the plays listed in between.
        item { LastPlayOf(played, played.size, dynasty.league, home, away, reveal = hisSnap) }
        // The game stops only for his snaps: whatever the other club ran in
        // between (a third down, then the punt or the kick) is listed here.
        val (lastAt, thenAt) = lastPlays(played, played.size)
        val between = (minOf(game.playsSeen, played.size) until played.size)
            .filter { it != lastAt && it != thenAt && played[it].kind != com.nflsim.engine.sim.PlayKind.NOTE && (lastAt == null || it < lastAt) }
            .takeLast(8)
        if (between.isNotEmpty()) item {
            SituationBlock("Since your last call", meta = if (between.size == 1) "1 play" else "${between.size} plays") {
                between.forEach { i ->
                    PlayLogEntry(downDistance = downAndDistance(played[i]), text = played[i].text, event = eventOf(played, i))
                }
            }
        }
        // A man hurt or struggling: move his backup up between snaps.
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
                SecondaryButton("Depth chart", { panel = GamePanel.DEPTH }, Modifier.weight(1f))
                SecondaryButton("Roster", { panel = GamePanel.ROSTER }, Modifier.weight(1f))
            }
        }
        if (board != null) {
            val offense = if (board.offense == EngineSide.HOME) home else away
            val defense = if (board.offense == EngineSide.HOME) away else home
            // The ball changing hands says so on the field, once the play that handed it over has been told.
            val change = if (heldAt != null) null
                else possessionChange(played, board.offense, board.quarter, board.homeScore, board.awayScore)
            item {
                SituationBlock(
                    "${downAndDistance(board)} at ${spotAt(board.yardLine, defense)}",
                    meta = "${offense.abbrev} ball",
                    situation = when {
                        board.yardLine >= 80 -> Situation.RED_ZONE
                        board.down >= 3 -> Situation.THIRD_DOWN
                        else -> Situation.NORMAL
                    },
                ) {
                    DriveTracker(
                        ballOn = board.yardLine,
                        lineToGain = (board.yardLine + board.distance).coerceAtMost(100),
                        direction = Direction.RIGHT,
                        ballLabel = spotAt(board.yardLine, defense),
                        gainLabel = spotAt((board.yardLine + board.distance).coerceAtMost(100), defense),
                        animate = false,
                        banner = change?.let { possessionBanner(it, offense.abbrev) },
                    )
                }
            }
        }

        item {
            when (ask) {
                null -> SituationBlock("On the field", meta = "Coordinators calling") {
                    Text("The play is running.", style = NdTheme.type.body, color = c.chalkDim)
                }
                is LiveGame.Ask.FourthDown -> FourthDownCall(ask, game)
                is LiveGame.Ask.Offense -> OffenseCall(ask, game, game.offense)
                is LiveGame.Ask.Defense -> DefenseCall(ask, game, game.defense)
                is LiveGame.Ask.Kickoff -> Unit
            }
        }

        item {
            SituationBlock("Who calls it") {
                Column(verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                        verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
                        Chip("Offense: you", game.callOffense, role = Role.RadioButton) { game.callOffense = true }
                        Chip("Offense: coordinator", !game.callOffense, role = Role.RadioButton) { game.handOff(true) }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                        verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
                        Chip("Defense: you", game.callDefense, role = Role.RadioButton) { game.callDefense = true }
                        Chip("Defense: coordinator", !game.callDefense, role = Role.RadioButton) { game.handOff(false) }
                    }
                    // His own timeouts: armed ahead, taken when the next snap
                    // leaves the clock running (SPEC 5.10).
                    val left = snap?.let { it.state.timeoutsFor(it.side) } ?: 0
                    if (left > 0 || game.timeoutArmed) {
                        Chip(
                            if (game.timeoutArmed) "Timeout after this play: called"
                            else "Timeout after this play ($left left)",
                            game.timeoutArmed,
                            role = Role.Checkbox,
                        ) { game.timeoutArmed = !game.timeoutArmed }
                    }
                    SecondaryButton("Let the coordinators finish the game", { game.finish() }, Modifier.fillMaxWidth())
                }
            }
        }

        val plays = snap?.plays.orEmpty()
        if (plays.isNotEmpty()) {
            item {
                SituationBlock("Play log", meta = if (plays.size == 1) "1 play" else "${plays.size} plays") {
                    (plays.size - 1 downTo maxOf(0, plays.size - 12)).forEach { i ->
                        androidx.compose.runtime.key(i) { PlayLogRow(plays[i], eventOf(plays, i)) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FourthDownCall(ask: LiveGame.Ask.FourthDown, game: LiveGame) {
    val c = NdTheme.colors
    val label = mapOf(
        FourthDownChoice.GO_FOR_IT to "Go for it",
        FourthDownChoice.PUNT to "Punt",
        FourthDownChoice.FIELD_GOAL to "Kick the field goal",
    )
    // Before fourth down this is the last-second kick: the clock is nearly
    // out and a field goal ties or wins it. Kick now, or play the down.
    val early = ask.snap.state.down < 4
    val choices = if (early) mapOf(FourthDownChoice.FIELD_GOAL to "Kick the field goal now",
        FourthDownChoice.GO_FOR_IT to "Run a play") else label
    SituationBlock(if (early) "Clock running out" else "Fourth down", meta = "Your call", situation = Situation.RED_ZONE) {
        Text("Coordinator: ${choices.getValue(ask.suggested).lowercase()}.", style = NdTheme.type.body, color = c.chalk)
        Column(Modifier.padding(top = NdTheme.spacing.s), verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
            choices.forEach { (choice, text) ->
                if (choice == ask.suggested) PrimaryButton(text, { game.answer(choice) }, Modifier.fillMaxWidth())
                else SecondaryButton(text, { game.answer(choice) }, Modifier.fillMaxWidth())
            }
        }
    }
}

/**
 * Before each of his playoff games: the one just finished, if there was one,
 * and the one about to start - his to call, or the coordinators'.
 */
@Composable
private fun Kickoff(ask: LiveGame.Ask.Kickoff, game: LiveGame, dynasty: Dynasty) {
    val c = NdTheme.colors
    val home = dynasty.league.team(ask.home)
    val away = dynasty.league.team(ask.away)
    ScreenList {
        game.previous?.let { f ->
            item {
                val us = dynasty.userTeamId
                val mine = if (f.home == us) f.homeScore else f.awayScore
                val theirs = if (f.home == us) f.awayScore else f.homeScore
                val them = dynasty.league.team(if (f.home == us) f.away else f.home)
                SituationBlock(f.title, meta = "Final") {
                    Text(
                        "${if (mine > theirs) "Beat" else "Lost to"} ${them.name}, $mine–$theirs.",
                        style = NdTheme.type.body, color = c.chalk,
                    )
                }
            }
        }
        item {
            SituationBlock(ask.title, meta = "Up next", situation = Situation.TWO_MINUTE) {
                Column(verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
                    Text("${away.name} at ${home.name}", style = NdTheme.type.title, color = c.chalk)
                    PrimaryButton("Kick off", { game.kickOff(true) }, Modifier.fillMaxWidth())
                    SecondaryButton("Let the coordinators play this one", { game.kickOff(false) }, Modifier.fillMaxWidth())
                    SecondaryButton("Let them play the rest of the postseason", { game.finishPostseason() }, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OffenseCall(ask: LiveGame.Ask.Offense, game: LiveGame, book: Playbook) {
    val c = NdTheme.colors
    val named = Playbooks.nameOf(book, ask.suggested)
    // A clock call (kneel, spike) has its own row, not a formation of the book's.
    var formation by remember(ask) { mutableStateOf(named?.first?.takeIf { it != Playbooks.CLOCK } ?: book.formations.first()) }
    // A play picked from the chips waits for "Run this play"; the window draws it.
    var picked by remember(ask) { mutableStateOf<Play?>(null) }
    // His call drawn as he made it: the sheet's nearest play with his own details.
    val coordinators = named?.second?.takeIf { named.first == formation }?.let { PlayDiagram.asCalled(it, ask.suggested) }
    val late = ask.snap.state.let { it.quarter >= 4 || (it.quarter == 2 && it.secondsLeft <= 120) }
    val state = remember(ask) { ask.snap.state.toPlayState() }
    // The two audibles that go to the line with the call: his coordinator's
    // with his call; with his own pick, the same rule's two, his to change.
    val theirs = remember(ask) { named?.let { (f, p) -> PlayCallChoice.audibles(f, p, state, game.calling) }.orEmpty() }
    var mine by remember(ask, formation, picked) {
        mutableStateOf(picked?.let { PlayCallChoice.audibles(formation, it, state, game.calling) }.orEmpty())
    }
    SituationBlock("Your call", meta = "Offense") {
        val shown = picked ?: coordinators
        PlayCallWindow(
            remember(formation, shown) { PlayDiagram.offense(formation, shown) },
            PlayCallChoice.windowTitle(picked, coordinators),
            picked, "Run this play",
            under = {
                val p = picked
                if (p != null) AudiblesRow(formation, p, mine) { mine = it }
                else if (coordinators != null) AudiblesRow(formation, named.second, theirs, onSwap = null)
            },
        ) { play -> game.answer(Playbooks.offense(formation, play), mine.map { Playbooks.offense(formation, it) }) }
        Text("Coordinator: " + (named?.let { "${it.first.name} - ${it.second.name}" } ?: "his own call"),
            style = NdTheme.type.body, color = c.chalk, modifier = Modifier.padding(top = NdTheme.spacing.m))
        val takeModifier = Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s).tourAnchor(TourAnchor.LIVE_TAKE)
        if (picked == null) PrimaryButton("Run the coordinator's call", { game.takeSuggestion() }, takeModifier)
        else SecondaryButton("Run the coordinator's call", { game.takeSuggestion() }, takeModifier)
        // At the end of a half or the game, the spike sits up top where a
        // hurried coach can find it: it stops the clock for a down.
        if (spikeable(ask.snap.state)) {
            SecondaryButton("Spike it - stop the clock", { game.answer(OffensivePlayCall.Spike()) },
                Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s))
            Text("Costs a down: the ball stays where it is and the clock stops.", style = NdTheme.type.caption,
                color = c.chalkDim)
        }
        Text("Or call it yourself: a formation, then a play.", style = NdTheme.type.caption, color = c.chalkDim,
            modifier = Modifier.padding(top = NdTheme.spacing.m))
        FormationChips(book.formations, formation) { picked = PlayCallChoice.afterFormationTap(formation, it, picked); formation = it }
        PlayChips("Runs", formation.plays.filter { it.isRun }.map { it.name }, picked?.name) { n ->
            picked = formation.plays.first { it.name == n }
        }
        PlayChips("Passes", formation.plays.filter { !it.isRun }.map { it.name }, picked?.name) { n ->
            picked = formation.plays.first { it.name == n }
        }
        if (late) {
            PlayChips("Clock", listOf("Kneel"), null, selects = false) { game.answer(OffensivePlayCall.Kneel()) }
        }
    }
}

/**
 * When the spike is offered: the last two minutes of the half or the game
 * (overtime too), before fourth down - a spike on fourth hands the ball over.
 */
internal fun spikeable(s: com.nflsim.engine.sim.GameState): Boolean =
    s.down < 4 && (s.quarter == 2 || s.quarter >= 4) && s.secondsLeft in 1..120

@Composable
private fun DefenseCall(ask: LiveGame.Ask.Defense, game: LiveGame, book: Playbook) {
    val c = NdTheme.colors
    val named = Playbooks.nameOf(book, ask.suggested)
    var formation by remember(ask) { mutableStateOf(named?.first ?: book.formations.first()) }
    var picked by remember(ask) { mutableStateOf<Play?>(null) }
    // His call drawn as he made it: the sheet's nearest play with his own details.
    val coordinators = named?.second?.takeIf { named.first == formation }?.let { PlayDiagram.asCalled(it, ask.suggested) }
    val state = remember(ask) { ask.snap.state.toPlayState() }
    // The leader's two alternates: the coordinator's with his call, or his own pick's, his to change.
    val theirs = remember(ask) { named?.let { (f, p) -> PlayCallChoice.audibles(f, p, state, game.calling) }.orEmpty() }
    var mine by remember(ask, formation, picked) {
        mutableStateOf(picked?.let { PlayCallChoice.audibles(formation, it, state, game.calling) }.orEmpty())
    }
    SituationBlock("Your call", meta = "Defense") {
        val shown = picked ?: coordinators
        PlayCallWindow(
            remember(formation, shown) { PlayDiagram.defense(formation, shown) },
            PlayCallChoice.windowTitle(picked, coordinators),
            picked, "Play this call",
            under = {
                val p = picked
                if (p != null) AudiblesRow(formation, p, mine) { mine = it }
                else if (coordinators != null) AudiblesRow(formation, named.second, theirs, onSwap = null)
            },
        ) { play -> game.answer(Playbooks.defense(formation, play), mine.map { Playbooks.defense(formation, it) }) }
        Text("Coordinator: " + (named?.let { "${it.first.name} - ${it.second.name}" } ?: "his own call"),
            style = NdTheme.type.body, color = c.chalk, modifier = Modifier.padding(top = NdTheme.spacing.m))
        val takeModifier = Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s).tourAnchor(TourAnchor.LIVE_TAKE)
        if (picked == null) PrimaryButton("Play the coordinator's call", { game.takeSuggestion() }, takeModifier)
        else SecondaryButton("Play the coordinator's call", { game.takeSuggestion() }, takeModifier)
        Text("Or call it yourself: a front, then a coverage or pressure.", style = NdTheme.type.caption,
            color = c.chalkDim, modifier = Modifier.padding(top = NdTheme.spacing.m))
        FormationChips(book.formations, formation) { picked = PlayCallChoice.afterFormationTap(formation, it, picked); formation = it }
        PlayChips("Coverages", formation.plays.filter { it.rushers == 0 }.map { it.name }, picked?.name) { n ->
            picked = formation.plays.first { it.name == n }
        }
        PlayChips("Pressure", formation.plays.filter { it.rushers > 0 }.map { it.name }, picked?.name) { n ->
            picked = formation.plays.first { it.name == n }
        }
    }
}

/**
 * Under the play window: the two audibles that go to the line with [called].
 * With [onSwap] (his own call) a tap on one lists the formation's other plays
 * to swap it for; without (the coordinator's call) they are his coordinator's
 * and go with it as they are.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudiblesRow(formation: Formation, called: Play, audibles: List<Play>, onSwap: ((List<Play>) -> Unit)?) {
    val c = NdTheme.colors
    var swapping by remember(formation, called, audibles) { mutableStateOf<Int?>(null) }
    Column(Modifier.padding(top = NdTheme.spacing.s)) {
        if (audibles.isEmpty()) {
            Text("No audible from this formation.", style = NdTheme.type.caption, color = c.chalkDim)
            return@Column
        }
        if (onSwap == null) {
            Text("Audibles: " + audibles.joinToString(", ") { it.name }, style = NdTheme.type.caption, color = c.chalkDim)
            return@Column
        }
        Text("AUDIBLES - TAP ONE TO CHANGE IT", style = NdTheme.type.label, color = c.chalkDim,
            modifier = Modifier.padding(bottom = NdTheme.spacing.xs))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
            verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
            audibles.forEachIndexed { i, a ->
                Chip(a.name, swapping == i, role = Role.Button) { swapping = if (swapping == i) null else i }
            }
        }
        swapping?.let { at ->
            Text("Swap ${audibles[at].name} for", style = NdTheme.type.caption, color = c.chalkDim,
                modifier = Modifier.padding(top = NdTheme.spacing.s, bottom = NdTheme.spacing.xs))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
                PlayCallChoice.swapOptions(formation, called, audibles).forEach { option ->
                    Chip(option.name, false, role = Role.Button) {
                        onSwap(PlayCallChoice.swap(audibles, at, option, called))
                        swapping = null
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormationChips(formations: List<Formation>, chosen: Formation, onPick: (Formation) -> Unit) {
    FlowRow(
        Modifier.padding(top = NdTheme.spacing.s),
        horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
        verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
    ) {
        formations.forEach { f -> Chip(f.name, f == chosen, role = Role.RadioButton) { onPick(f) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayChips(title: String, names: List<String>, selected: String?, selects: Boolean = true, onPick: (String) -> Unit) {
    if (names.isEmpty()) return
    Text(title.uppercase(), style = NdTheme.type.label, color = NdTheme.colors.chalkDim,
        modifier = Modifier.padding(top = NdTheme.spacing.m, bottom = NdTheme.spacing.xs))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
        verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
    ) {
        names.forEach { n -> Chip(n, n == selected, role = if (selects) Role.RadioButton else Role.Button) { onPick(n) } }
    }
}

/** A game state as a log line, for the down-and-distance reader. */
private fun logOf(s: GameState) = PlayLog(s.quarter, s.secondsLeft, s.possession, s.down, s.distance, s.yardLine,
    s.homeScore, s.awayScore, "")

private fun spotAt(yardLine: Int, defense: Team): String = when {
    yardLine >= 100 -> "the goal line"
    yardLine > 50 -> "${defense.abbrev} ${100 - yardLine}"
    yardLine == 50 -> "midfield"
    else -> "own $yardLine"
}

/** What the game screen has open over the game. */
private enum class GamePanel { DEPTH, ROSTER }

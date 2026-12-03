package com.example.nflsimtext.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.example.nflsimtext.ui.components.Chip
import com.example.nflsimtext.ui.components.ColumnSpec
import com.example.nflsimtext.ui.components.DataTable
import com.example.nflsimtext.ui.components.FilterChipRow
import com.example.nflsimtext.ui.components.PrimaryButton
import com.example.nflsimtext.ui.components.RowData
import com.example.nflsimtext.ui.components.SecondaryButton
import com.example.nflsimtext.ui.components.Situation
import com.example.nflsimtext.ui.components.SituationBlock
import com.example.nflsimtext.ui.components.StatusTag
import com.example.nflsimtext.ui.components.TagTone
import com.example.nflsimtext.ui.theme.NdTheme
import com.nflsim.engine.model.Player
import com.nflsim.engine.offseason.Combine
import com.nflsim.engine.offseason.DraftInterview
import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.ratings.SchemeFitGrade
import com.nflsim.engine.ratings.Scouting
import com.nflsim.engine.ratings.overall
import com.nflsim.engine.ratings.schemeFit
import com.nflsim.engine.season.Dynasty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The draft, with the club in the room (SPEC 8.5). The board is what this club
 * believes, not what the prospects are: its scouts have watched the positions
 * it told them to watch, and everyone else is a guess. The combine's numbers
 * are the same for everyone; an interview tells the club how a man would sit
 * with its coach and scheme. Every other club picks through its own scouting,
 * and draft night plays each pick out live - from the podium, with the
 * analyst's take and the room's reaction - until the club is on the clock.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DraftRoomScreen(
    dynasty: Dynasty,
    store: DynastyStore,
    scope: CoroutineScope,
    onFinished: () -> Unit = {},
    onBack: () -> Unit = {},
    /** SPEC 8.4: trade picks and players before the first pick. */
    onTrade: () -> Unit = {},
) {
    val c = NdTheme.colors
    val room = store.draftRoom
    if (room == null) {
        Column(Modifier.fillMaxSize().padding(NdTheme.spacing.xl)) {
            Text("The draft has not opened.", style = NdTheme.type.title, color = c.chalk)
            Text(
                "Finish the season and open the draft room from the hub.",
                style = NdTheme.type.body, color = c.chalkDim,
            )
            SecondaryButton("Back to the hub", onBack, Modifier.padding(top = NdTheme.spacing.m))
        }
        return
    }

    val team = dynasty.team
    val league = dynasty.league
    val dept = Scouting.department(team, league)
    val focus = team.scoutingFocus
    val offense = SchemeCatalog.tuned(team.offenseScheme, league.tuning)
    val defense = SchemeCatalog.tuned(team.defenseScheme, league.tuning)
    fun scheme(p: Player) = if (p.position.isOffense) offense else defense
    fun lens(p: Player) = Scouting.lens(p.id.v, team.id.v, p.position, dept, focus, league.tuning.scouting)
    val clubs = league.teams.associateBy { it.id.v }
    val prospects = room.pause.prospectsById

    // Draft night: every pick made since the last one shown, played out live.
    val picks = room.board.picks
    val crowd = rememberCrowd()
    val voice = rememberDraftVoice()
    var stage by remember { mutableStateOf<StagePick?>(null) }
    // Skipping is for the picks on the board now: the next run of picks plays live again.
    var skipped by remember { mutableStateOf<Any?>(null) }
    val live = store.draftShown < picks.size
    val clock = room.onTheClock
    LaunchedEffect(room.board, skipped) {
        if (skipped === room.board && store.draftShown < picks.size) {
            voice.stop()
            store.draftShown = picks.size
            stage = null
            return@LaunchedEffect
        }
        if (store.draftShown < picks.size) crowd.bed(ROOM_BED)
        while (store.draftShown < picks.size) {
            val pick = picks[store.draftShown]
            val call = room.pause.call(pick, room.board.grades[pick.overallPick])
            val man = prospects[pick.player]
            if (call == null || man == null) { store.draftShown++; continue }
            val mine = pick.team == team.id.v
            val club = clubs[pick.team]
            var shown = StagePick(
                call, club?.nickname ?: "?", club?.abbrev ?: "?",
                "${man.position.label} ${man.name}",
                "${man.college} · ${man.heightIn / 12}'${man.heightIn % 12}\", ${man.weightLb} lb · ${man.archetype.label}",
                room.board.grades[pick.overallPick]?.letter, mine, judged = false,
            )
            stage = shown
            val reads = voice.audible && DraftShow.announces(call.round, mine, call.mood)
            if (reads) voice.play(call.podiumClips)
            else delay(DraftShow.beforeCrowdMs(call.round, mine))
            crowd.play(call.crowd)
            shown = shown.copy(judged = true)
            stage = shown
            val argues = voice.audible && DraftShow.argues(call.round, mine, call.mood)
            if (argues) voice.play(call.analystClips)
            delay(DraftShow.holdMs(call.round, mine, argues))
            store.draftShown++
        }
        crowd.bed(ROOM_BED_QUIET)
        if (clock != null && stage != null) {
            stage = null
            voice.play(listOf(com.nflsim.engine.narrative.DraftCommentary.CLOCK_CLIP))
        } else if (clock != null) stage = null
    }

    // The prospect whose report is open.
    var report by remember { mutableStateOf<Int?>(null) }
    var section by remember { mutableStateOf(BOARD) }
    var position by remember { mutableStateOf(ALL) }
    var drill by remember { mutableStateOf(Combine.Drill.FORTY) }
    val combine = room.pause.combine
    val canDraft = clock != null && !store.busy && !live
    val available = room.board.available
    val wanted = available.filter { com.example.nflsimtext.ui.components.PositionFilter.shows(position, it) }
    val board = wanted.sortedByDescending { lens(it).view(overall(it)).point }.take(BOARD_DEPTH)
    val slotView = position == com.nflsim.engine.model.PositionGroup.WR.name || position == com.nflsim.engine.model.PositionGroup.CB.name
    // Picks still to come before the club's: what "to your pick" counts.
    val toGo = if (clock == null) 0 else (picks.size - store.draftShown)

    ScreenList {
        // How the user's free-agency offers went, when he made them.
        store.message?.let { note ->
            item {
                SituationBlock("Free agency", situation = Situation.THIRD_DOWN) {
                    Text(note, style = NdTheme.type.body, color = c.chalk)
                    SecondaryButton("Clear", { store.dismissMessage() }, Modifier.padding(top = NdTheme.spacing.s))
                }
            }
        }
        item {
            Column {
                Text("Draft room", style = NdTheme.type.display, color = c.chalk)
                Text(
                    when {
                        live -> "Draft night is under way."
                        clock != null -> "You are on the clock with pick $clock overall."
                        else -> "Your picks are in. The rest of the class goes to the other clubs."
                    },
                    style = NdTheme.type.body, color = c.chalkDim,
                )
                Text(
                    (if (focus.isEmpty()) "Your scouts watched the whole board, thinly. "
                    else "Your scouts watched ${focus.joinToString(", ") { it.label }}. ") +
                        "${room.interviewsLeft} of ${DraftInterview.SLOTS} interviews left.",
                    style = NdTheme.type.caption, color = c.chalkDim,
                )
                // Before the first pick, the board can still be traded (SPEC 8.4).
                if (room.picks.isEmpty()) {
                    LaunchedEffect(room) { store.refreshTradeOffers() }
                    val calling = store.tradeOffers.size
                    SecondaryButton(if (calling > 0) "Trade picks or players ($calling calling)" else "Trade picks or players",
                        onTrade, Modifier.padding(top = NdTheme.spacing.s))
                }
            }
        }

        item {
            DraftStage(
                stage, live, toGo,
                onTheClock = when {
                    clock != null -> "You are on the clock: pick $clock. Take a man from the board, or let your GM pick."
                    else -> null
                },
                onSkip = { skipped = room.board },
            )
        }

        item { FilterChipRow(SECTIONS, section, { section = it }) }

        when (section) {
            BOARD -> {
                if (clock != null || available.isNotEmpty()) item {
                    SituationBlock(
                        "On the board", situation = if (clock != null && !live) Situation.THIRD_DOWN else Situation.NORMAL,
                        meta = if (position == ALL) "${available.size} left" else "${wanted.size} at $position",
                    ) {
                        com.example.nflsimtext.ui.components.PositionFilterRow(available, position, { position = it },
                            Modifier.padding(bottom = NdTheme.spacing.s))
                        DataTable(
                            columns = listOf(
                                ColumnSpec("Pos", 0.9f),
                                ColumnSpec("Prospect", 2.2f),
                                ColumnSpec("Ovr", 1.1f, numeric = true, tier = true),
                            ) + (if (slotView) listOf(ColumnSpec("Slot", 1.1f, numeric = true, tier = true)) else emptyList()) +
                                listOf(ColumnSpec("Fit", 0.6f, numeric = true), ColumnSpec("Comp", 0.8f, numeric = true)),
                            rows = board.map { p ->
                                RowData(
                                    listOf(p.position.label, p.name, lens(p).view(overall(p)).text) +
                                        (if (slotView) listOf(com.nflsim.engine.ratings.slotOverall(p)?.let { lens(p).view(it).text } ?: "") else emptyList()) +
                                        listOf(
                                            SchemeFitGrade.letter(schemeFit(p, scheme(p))),
                                            room.interviews[p.id.v]?.compatibility?.toString() ?: "–",
                                        ),
                                    highlight = p.id.v in room.interviews,
                                    onClick = { report = p.id.v },
                                )
                            },
                        )
                        Text(
                            "Tap a man for his report: his combine, an interview, and the button to draft him. " +
                                "Comp is how he would sit with your coach and scheme, once you have interviewed him.",
                            style = NdTheme.type.caption, color = c.chalkDim,
                            modifier = Modifier.padding(top = NdTheme.spacing.s),
                        )
                    }
                }
                if (clock != null) item {
                    Column(verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
                        // The GM drafts as the league's GMs do: the board as his scouts read it, the club's needs, its scheme.
                        PrimaryButton("Let the GM pick", { scope.launch { store.gmPick() } }, Modifier.fillMaxWidth(),
                            enabled = canDraft && available.isNotEmpty())
                        SecondaryButton("Let the GM make the rest", { scope.launch { store.gmPick(all = true) } },
                            Modifier.fillMaxWidth(), enabled = canDraft && available.isNotEmpty())
                    }
                }
            }

            COMBINE -> item {
                val pool = available.ifEmpty { prospects.values.toList() }
                    .filter { com.example.nflsimtext.ui.components.PositionFilter.shows(position, it) }
                val measured = pool.mapNotNull { p -> combine[p.id.v]?.takeIf { it.invited }?.let { p to it } }
                val ranked = measured.filter { (_, w) -> w[drill] != null }
                    .sortedBy { (_, w) -> if (drill.lowerIsBetter) w[drill]!! else -w[drill]!! }
                    .take(COMBINE_DEPTH)
                // Beside the ranked drill, the 40 - or, ranking by the 40, the vertical.
                val other = if (drill == Combine.Drill.FORTY) Combine.Drill.VERTICAL else Combine.Drill.FORTY
                SituationBlock("The combine", meta = "Best ${drill.short} first") {
                    Text(
                        "Every club sees the same numbers. Tap a drill to rank by it. The best prospects " +
                            "do not always work out - see who sat out, below.",
                        style = NdTheme.type.caption, color = c.chalkDim,
                    )
                    com.example.nflsimtext.ui.components.PositionFilterRow(pool, position, { position = it },
                        Modifier.padding(vertical = NdTheme.spacing.s))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                        verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                    ) {
                        Combine.Drill.entries.forEach { d -> Chip(d.short, d == drill) { drill = d } }
                    }
                    Text(drill.label, style = NdTheme.type.label, color = c.chalk,
                        modifier = Modifier.padding(top = NdTheme.spacing.s))
                    DataTable(
                        columns = listOf(
                            ColumnSpec("Pos", 0.9f), ColumnSpec("Prospect", 2.2f),
                            ColumnSpec(drill.short, 1.0f, numeric = true),
                            ColumnSpec(other.short, 1.0f, numeric = true), ColumnSpec("Ovr", 1.1f, numeric = true, tier = true),
                        ),
                        rows = ranked.map { (p, w) ->
                            RowData(
                                listOf(p.position.label, p.name, Combine.format(drill, w[drill]!!),
                                    w[other]?.let { Combine.format(other, it) } ?: "DNP",
                                    lens(p).view(overall(p)).text),
                                onClick = { report = p.id.v },
                            )
                        },
                        modifier = Modifier.padding(top = NdTheme.spacing.xs),
                    )
                    val sat = measured.filter { (_, w) -> w.absence != null }
                        .sortedBy { (p, _) -> room.pause.consensus[p.id.v] ?: Int.MAX_VALUE }.take(SAT_OUT)
                    if (sat.isNotEmpty()) {
                        Text("Sat out", style = NdTheme.type.label, color = c.chalk,
                            modifier = Modifier.padding(top = NdTheme.spacing.m))
                        sat.forEach { (p, w) ->
                            Text("${p.position.label} ${p.name}: ${Combine.note(w.absence!!)}",
                                style = NdTheme.type.caption, color = c.chalkDim,
                                modifier = Modifier.padding(top = NdTheme.spacing.xs))
                        }
                    }
                }
            }

            INTERVIEWS -> item {
                SituationBlock("Interviews", meta = "${room.interviewsLeft} of ${DraftInterview.SLOTS} left") {
                    Text(
                        "A sit-down tells you what tape cannot: how hard a man works, how he takes coaching, " +
                            "how quickly he thinks and how big his ego is - and from that, how compatible he is " +
                            "with your head coach and your scheme. Interviewers can be wrong. Open a prospect's " +
                            "report to interview him.",
                        style = NdTheme.type.caption, color = c.chalkDim,
                    )
                    if (room.interviews.isEmpty()) {
                        Text("No interviews yet.", style = NdTheme.type.body, color = c.chalk,
                            modifier = Modifier.padding(top = NdTheme.spacing.s))
                    } else {
                        DataTable(
                            columns = listOf(ColumnSpec("Pos", 0.9f), ColumnSpec("Prospect", 2.4f),
                                ColumnSpec("Comp", 0.9f, numeric = true), ColumnSpec("", 1.2f)),
                            rows = room.interviews.values.sortedByDescending { it.compatibility }.mapNotNull { r ->
                                val p = prospects[r.playerId] ?: return@mapNotNull null
                                val gone = picks.firstOrNull { it.player == r.playerId }
                                RowData(
                                    listOf(p.position.label, p.name, "${r.compatibility} ${r.letter}",
                                        gone?.let { "To ${clubs[it.team]?.abbrev ?: "?"}" } ?: "On board"),
                                    onClick = { report = p.id.v },
                                )
                            },
                            modifier = Modifier.padding(top = NdTheme.spacing.s),
                        )
                    }
                }
            }

            else -> {
                if (room.picks.isNotEmpty()) item {
                    // The class's grade once every pick is in; until then, each pick's.
                    val mine = room.picks.keys.mapNotNull { room.board.grades[it] }
                    val classGrade = if (clock == null) com.nflsim.engine.offseason.DraftGrades.classGrade(mine, league.tuning.ai) else null
                    SituationBlock("Your picks", meta = classGrade?.let { "Class grade $it" } ?: "${room.picks.size} made") {
                        room.picks.entries.sortedBy { it.key }.forEach { (overallPick, id) ->
                            val p = prospects[id]
                            val grade = room.board.grades[overallPick]
                            Row(Modifier.fillMaxWidth().padding(top = NdTheme.spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                                Text("$overallPick", style = NdTheme.type.label, color = c.chalkDim,
                                    modifier = Modifier.padding(end = NdTheme.spacing.s))
                                Text(if (p == null) "a prospect" else "${p.position.label} ${p.name}",
                                    style = NdTheme.type.data, color = c.chalk, modifier = Modifier.weight(1f))
                                grade?.let { StatusTag(it.letter, DraftShow.tone(it.letter)) }
                            }
                            grade?.let {
                                Text(it.why, style = NdTheme.type.caption, color = c.chalkDim,
                                    modifier = Modifier.padding(start = NdTheme.spacing.l, bottom = NdTheme.spacing.xs))
                            }
                        }
                        if (classGrade != null) Text(
                            "Your class: $classGrade, weighing the early picks most - value against where the league's boards had " +
                                "each man, with credit for needs filled and fits to your schemes.",
                            style = NdTheme.type.caption, color = c.chalkDim, modifier = Modifier.padding(top = NdTheme.spacing.s))
                    }
                }
                val made = picks.take(store.draftShown)
                    .filter { pick -> prospects[pick.player]?.let { com.example.nflsimtext.ui.components.PositionFilter.shows(position, it) } ?: true }
                    .takeLast(RECENT_PICKS).reversed()
                item {
                    SituationBlock("Off the board", meta = "Newest first") {
                        com.example.nflsimtext.ui.components.PositionFilterRow(
                            picks.take(store.draftShown).mapNotNull { prospects[it.player] }, position, { position = it },
                            Modifier.padding(bottom = NdTheme.spacing.s))
                        if (made.isEmpty()) Text("No picks yet.", style = NdTheme.type.body, color = c.chalk)
                        made.forEach { pick ->
                            val p = prospects[pick.player]
                            Row(Modifier.fillMaxWidth().padding(vertical = NdTheme.spacing.xs)) {
                                Text("R${pick.round}.${pick.overallPick}", style = NdTheme.type.label, color = c.chalkDim,
                                    modifier = Modifier.padding(end = NdTheme.spacing.s))
                                Text("${clubs[pick.team]?.abbrev ?: "?"} took " + (p?.let { "${it.position.label} ${it.name}" } ?: "a prospect"),
                                    style = NdTheme.type.data, color = c.chalk, modifier = Modifier.weight(1f))
                                room.board.grades[pick.overallPick]?.let { StatusTag(it.letter, DraftShow.tone(it.letter)) }
                            }
                        }
                    }
                }
            }
        }

        if (clock == null && !live) item {
            Column(verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
                Row { StatusTag("All your picks are in", TagTone.INFO) }
                PrimaryButton(
                    "On to camp and the cut to 53",
                    { scope.launch { voice.stop(); store.goToCamp(); if (store.cutdown != null) onFinished() } },
                    Modifier.fillMaxWidth(), enabled = !store.busy,
                )
            }
        }
    }

    report?.let { id -> prospects[id] }?.let { p ->
        val onBoard = available.any { it.id == p.id }
        ProspectReport(
            p, lens(p), scheme(p), dynasty.year,
            workout = combine[p.id.v],
            interview = room.interviews[p.id.v],
            interviewsLeft = room.interviewsLeft,
            onInterview = { store.interview(p.id.v) },
            canDraft = canDraft && onBoard,
            onDraft = { report = null; scope.launch { store.draftPlayer(p.id.v) } },
            onClose = { report = null },
        )
    }
}

/**
 * A prospect as the club knows him: his build, the read on him in general
 * and in the user's scheme, his combine, the interview if he has had one,
 * and the ratings his position is judged on most, each as a range where
 * the scouts are unsure. Drafted from here.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ProspectReport(
    p: Player,
    lens: com.nflsim.engine.ratings.ScoutingLens,
    scheme: com.nflsim.engine.ratings.Scheme,
    year: Int,
    workout: Combine.Workout?,
    interview: DraftInterview.Result?,
    interviewsLeft: Int,
    onInterview: () -> Unit,
    canDraft: Boolean,
    onDraft: () -> Unit,
    onClose: () -> Unit,
) {
    val c = NdTheme.colors
    val tall = (LocalConfiguration.current.screenHeightDp * 0.7f).dp
    com.example.nflsimtext.ui.components.ActionDialog("${p.position.label} ${p.name}", onDismiss = onClose) {
        Column(
            Modifier.heightIn(max = tall).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.xs),
        ) {
            Text(
                "${p.college}, age ${p.age(year)}, ${p.heightIn / 12}'${p.heightIn % 12}\", ${p.weightLb} lb, ${p.archetype.label}.",
                style = NdTheme.type.caption, color = c.chalkDim,
            )
            val ovr = lens.view(overall(p))
            val inScheme = lens.view(overall(p, scheme))
            Text("Overall ${ovr.text}. In your ${scheme.name}: ${inScheme.text}, fit ${SchemeFitGrade.letter(schemeFit(p, scheme))}.",
                style = NdTheme.type.body, color = c.chalk)

            Text("COMBINE", style = NdTheme.type.label, color = c.chalkDim, modifier = Modifier.padding(top = NdTheme.spacing.s))
            when {
                workout == null || !workout.invited -> Text(Combine.note(Combine.Absence.UNINVITED),
                    style = NdTheme.type.body, color = c.chalk)
                else -> {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.m),
                        verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.xs),
                    ) {
                        Combine.Drill.entries.forEach { d ->
                            val v = workout[d]
                            if (v != null || d in workout.skipped) Column {
                                Text(d.short, style = NdTheme.type.caption, color = c.chalkDim)
                                Text(v?.let { Combine.format(d, it) } ?: "DNP", style = NdTheme.type.data, color = c.chalk)
                            }
                        }
                    }
                    workout.absence?.let { Text(Combine.note(it), style = NdTheme.type.caption, color = c.chalkDim) }
                }
            }

            Text("INTERVIEW", style = NdTheme.type.label, color = c.chalkDim, modifier = Modifier.padding(top = NdTheme.spacing.s))
            if (interview == null) {
                Text(
                    if (interviewsLeft > 0) "Sit him down to learn his character and how compatible he is with your coach and scheme."
                    else "You have used all ${DraftInterview.SLOTS} interviews this draft.",
                    style = NdTheme.type.caption, color = c.chalkDim,
                )
                SecondaryButton("Interview him ($interviewsLeft left)", onInterview, Modifier.fillMaxWidth(),
                    enabled = interviewsLeft > 0)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Compatibility ${interview.compatibility}", style = NdTheme.type.title, color = c.chalk,
                        modifier = Modifier.weight(1f))
                    StatusTag(interview.letter, DraftShow.tone(interview.letter))
                }
                interview.answers.forEach { a ->
                    Text(a.question, style = NdTheme.type.caption, color = c.chalkDim,
                        modifier = Modifier.padding(top = NdTheme.spacing.xs))
                    Text(if (a.trait == "iq") a.answer else "“${a.answer}”", style = NdTheme.type.body, color = c.chalk)
                }
            }

            Text("SCOUTING", style = NdTheme.type.label, color = c.chalkDim, modifier = Modifier.padding(top = NdTheme.spacing.s))
            keyRatings(p.position).forEach { rating ->
                val view = lens.view(p.ratings[rating])
                com.example.nflsimtext.ui.components.AttributeBar(
                    ratingLabel(rating), view.point,
                    band = if (view.exact) null else view.low..view.high,
                    text = view.text,
                )
            }
        }
        PrimaryButton("Draft ${p.name}", onDraft, Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s), enabled = canDraft)
        SecondaryButton("Back to the board", onClose, Modifier.fillMaxWidth())
    }
}

/** The ratings a position is judged on most, most important first: what a scouting report leads with. */
internal fun keyRatings(position: com.nflsim.engine.model.Position): List<com.nflsim.engine.model.RatingId> =
    com.nflsim.engine.ratings.OverallWeights.forPosition(position).entries
        .sortedByDescending { it.value }.take(KEY_RATINGS).map { it.key }

/** How many ratings a scouting report shows. */
private const val KEY_RATINGS = 6

/** How much of the board to show at once. */
private const val BOARD_DEPTH = 20

/** How many of the combine's best to list. */
private const val COMBINE_DEPTH = 25

/** How many of the top prospects who sat out to name. */
private const val SAT_OUT = 8

/** How many picks of the league's draft to list. */
private const val RECENT_PICKS = 15

/** The room's air under draft night, and once the clock is the user's. */
private const val ROOM_BED = 0.35f
private const val ROOM_BED_QUIET = 0.15f

/** The draft board's filter for every position at once. */
private const val ALL = "All"

/** The draft room's sections. */
private const val BOARD = "Board"
private const val COMBINE = "Combine"
private const val INTERVIEWS = "Interviews"
private const val PICKS = "Picks"
private val SECTIONS = listOf(BOARD, COMBINE, INTERVIEWS, PICKS)

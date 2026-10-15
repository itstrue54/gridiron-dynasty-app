package com.example.nflsimtext.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.nflsimtext.ui.components.ColumnSpec
import com.example.nflsimtext.ui.components.DataTable
import com.example.nflsimtext.ui.components.PrimaryButton
import com.example.nflsimtext.ui.components.RowData
import com.example.nflsimtext.ui.components.SecondaryButton
import com.example.nflsimtext.ui.components.Situation
import com.example.nflsimtext.ui.components.FilterChipRow
import com.example.nflsimtext.ui.components.SituationBlock
import com.example.nflsimtext.ui.components.StatusTag
import com.example.nflsimtext.ui.components.TagTone
import com.example.nflsimtext.ui.theme.NdTheme
import com.nflsim.engine.model.Player
import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.ratings.SchemeFitGrade
import com.nflsim.engine.ratings.Scouting
import com.nflsim.engine.ratings.overall
import com.nflsim.engine.ratings.schemeFit
import com.nflsim.engine.season.Dynasty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The draft, with the club in the room (SPEC 8.5). The board is what this club
 * believes, not what the prospects are: its scouts have watched the positions
 * it told them to watch, and everyone else is a guess. Every other club is
 * picking through its own scouting at the same time.
 */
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
    val dept = com.nflsim.engine.ratings.Scouting.department(team, dynasty.league)
    val focus = team.scoutingFocus
    val offense = SchemeCatalog.tuned(team.offenseScheme, dynasty.league.tuning)
    val defense = SchemeCatalog.tuned(team.defenseScheme, dynasty.league.tuning)
    fun scheme(p: Player) = if (p.position.isOffense) offense else defense
    fun lens(p: Player) = Scouting.lens(p.id.v, team.id.v, p.position, dept, focus, dynasty.league.tuning.scouting)

    val clock = room.onTheClock
    // The prospect whose scouting report is open, before anyone is drafted.
    var report by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Int?>(null) }
    // The board by position: All, or one position's men, still best first by the scouts' read.
    // The board by position group, as every list of players is; the same filter narrows the picks made.
    var position by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(ALL) }
    val wanted = room.board.available.filter { com.example.nflsimtext.ui.components.PositionFilter.shows(position, it) }
    val board = wanted
        .sortedByDescending { lens(it).view(overall(it)).point }
        .take(BOARD_DEPTH)
    // Receivers and corners, on their own: what each would be in the slot, as the scouts read it.
    val slotView = position == com.nflsim.engine.model.PositionGroup.WR.name || position == com.nflsim.engine.model.PositionGroup.CB.name

    ScreenList {
        // How the user's free-agency offers went, when he made them.
        store.message?.let { note ->
            item {
                com.example.nflsimtext.ui.components.SituationBlock(
                    "Free agency", situation = com.example.nflsimtext.ui.components.Situation.THIRD_DOWN,
                ) {
                    Text(note, style = NdTheme.type.body, color = c.chalk)
                    SecondaryButton(
                        "Clear", { store.dismissMessage() },
                        Modifier.padding(top = NdTheme.spacing.s),
                    )
                }
            }
        }
        item {
            Column {
                Text("Draft room", style = NdTheme.type.display, color = c.chalk)
                Text(
                    if (clock != null) "You are on the clock with pick $clock overall."
                    else "Your picks are in. The rest of the class goes to the other clubs.",
                    style = NdTheme.type.body, color = c.chalkDim,
                )
                Text(
                    if (focus.isEmpty()) "Your scouts watched the whole board, thinly."
                    else "Your scouts watched ${focus.joinToString(", ") { it.label }}.",
                    style = NdTheme.type.caption, color = c.chalkDim,
                )
                // Before the first pick, the board can still be traded (SPEC 8.4).
                if (room.picks.isEmpty()) {
                    androidx.compose.runtime.LaunchedEffect(room) { store.refreshTradeOffers() }
                    val calling = store.tradeOffers.size
                    SecondaryButton(if (calling > 0) "Trade picks or players ($calling calling)" else "Trade picks or players",
                        onTrade, Modifier.padding(top = NdTheme.spacing.s))
                }
            }
        }

        if (clock != null) {
            item {
                SituationBlock(
                    "On the board",
                    situation = Situation.THIRD_DOWN,
                    meta = if (position == ALL) "${room.board.available.size} left" else "${wanted.size} at $position",
                ) {
                    com.example.nflsimtext.ui.components.PositionFilterRow(room.board.available, position, { position = it },
                        Modifier.padding(bottom = NdTheme.spacing.s))
                    DataTable(
                        columns = listOf(
                            ColumnSpec("Pos", 1.0f),
                            ColumnSpec("Prospect", 2.2f),
                            ColumnSpec("Ovr", 1.1f, numeric = true, tier = true),
                        ) + (if (slotView) listOf(ColumnSpec("Slot", 1.1f, numeric = true, tier = true)) else emptyList()) +
                            ColumnSpec("Fit", 0.6f, numeric = true),
                        rows = board.map { p ->
                            RowData(
                                listOf(
                                    p.position.label,
                                    p.name,
                                    lens(p).view(overall(p)).text,
                                ) + (if (slotView) listOf(com.nflsim.engine.ratings.slotOverall(p)?.let { lens(p).view(it).text } ?: "") else emptyList()) +
                                    SchemeFitGrade.letter(schemeFit(p, scheme(p))),
                                onClick = { report = p.id.v },
                            )
                        },
                    )
                    Text(
                        "Tap a man for his scouting report, and draft him from it. A range " +
                            "is what your scouts would put him between.",
                        style = NdTheme.type.caption, color = c.chalkDim,
                        modifier = Modifier.padding(top = NdTheme.spacing.s),
                    )
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
                    // The GM drafts as the league's GMs do: the board as his scouts read it, the club's needs, its scheme.
                    PrimaryButton(
                        "Let the GM pick",
                        { scope.launch { store.gmPick() } },
                        Modifier.fillMaxWidth(),
                        enabled = !store.busy && room.board.available.isNotEmpty(),
                    )
                    SecondaryButton(
                        "Let the GM make the rest",
                        { scope.launch { store.gmPick(all = true) } },
                        Modifier.fillMaxWidth(),
                        enabled = !store.busy && room.board.available.isNotEmpty(),
                    )
                }
            }
        }

        if (room.picks.isNotEmpty()) {
            item {
                // The class's grade once every pick is in; until then, each pick's.
                val mine = room.picks.keys.mapNotNull { room.board.grades[it] }
                val classGrade = if (clock == null) com.nflsim.engine.offseason.DraftGrades.classGrade(mine, dynasty.league.tuning.ai) else null
                SituationBlock("Your picks", meta = classGrade?.let { "Class grade $it" } ?: "${room.picks.size} made") {
                    val drafted = room.pause.prospectsById
                    room.picks.entries.sortedBy { it.key }.forEach { (overallPick, id) ->
                        val p = drafted[id]
                        val grade = room.board.grades[overallPick]
                        Row(
                            Modifier.fillMaxWidth().padding(top = NdTheme.spacing.xs),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            Text(
                                "$overallPick",
                                style = NdTheme.type.label, color = c.chalkDim,
                                modifier = Modifier.padding(end = NdTheme.spacing.s),
                            )
                            Text(
                                if (p == null) "a prospect" else "${p.position.label} ${p.name}",
                                style = NdTheme.type.data, color = c.chalk,
                                modifier = Modifier.weight(1f),
                            )
                            grade?.let { StatusTag(it.letter, gradeTone(it.letter)) }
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
        }

        val recent = room.board.picks
            .filter { pick -> room.pause.prospectsById[pick.player]?.let { com.example.nflsimtext.ui.components.PositionFilter.shows(position, it) } ?: true }
            .takeLast(RECENT_PICKS).reversed()
        if (room.board.picks.isNotEmpty()) {
            item {
                SituationBlock("Off the board", meta = "Newest first") {
                    // Once the draft is done the board, and its filter, are gone; the picks carry their own.
                    if (clock == null) {
                        com.example.nflsimtext.ui.components.PositionFilterRow(
                            room.board.picks.mapNotNull { room.pause.prospectsById[it.player] }, position, { position = it },
                            Modifier.padding(bottom = NdTheme.spacing.s))
                    }
                    recent.forEach { pick ->
                        val club = dynasty.league.teams.firstOrNull { it.id.v == pick.team }
                        val p = room.pause.prospectsById[pick.player]
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = NdTheme.spacing.xs),
                        ) {
                            Text(
                                "R${pick.round}.${pick.overallPick}",
                                style = NdTheme.type.label, color = c.chalkDim,
                                modifier = Modifier.padding(end = NdTheme.spacing.s),
                            )
                            Text(
                                "${club?.abbrev ?: "?"} took " +
                                    (p?.let { "${it.position.label} ${it.name}" } ?: "a prospect"),
                                style = NdTheme.type.data, color = c.chalk,
                                modifier = Modifier.weight(1f),
                            )
                            room.board.grades[pick.overallPick]?.let { StatusTag(it.letter, gradeTone(it.letter)) }
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
                if (clock == null) {
                    Row {
                        StatusTag("All your picks are in", TagTone.INFO)
                    }
                    PrimaryButton(
                        "On to camp and the cut to 53",
                        { scope.launch { store.goToCamp(); if (store.cutdown != null) onFinished() } },
                        Modifier.fillMaxWidth(),
                        enabled = !store.busy,
                    )
                }
            }
        }
    }

    report?.let { id -> board.firstOrNull { it.id.v == id } ?: room.board.available.firstOrNull { it.id.v == id } }?.let { p ->
        ScoutingReport(
            p, lens(p), scheme(p), dynasty.year,
            canDraft = clock != null && !store.busy,
            onDraft = { report = null; scope.launch { store.draftPlayer(p.id.v) } },
            onClose = { report = null },
        )
    }
}

/**
 * A prospect as the scouts see him: his build, the read on him in general
 * and in the user's scheme, and the ratings his position is judged on most,
 * each as a range where they are unsure. Drafted from here.
 */
@Composable
private fun ScoutingReport(
    p: Player,
    lens: com.nflsim.engine.ratings.ScoutingLens,
    scheme: com.nflsim.engine.ratings.Scheme,
    year: Int,
    canDraft: Boolean,
    onDraft: () -> Unit,
    onClose: () -> Unit,
) {
    val c = NdTheme.colors
    com.example.nflsimtext.ui.components.ActionDialog("${p.position.label} ${p.name}", onDismiss = onClose) {
        Column(verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.xs)) {
            Text(
                "${p.college}, age ${p.age(year)}, ${p.heightIn / 12}'${p.heightIn % 12}\", ${p.weightLb} lb, ${p.archetype.label}.",
                style = NdTheme.type.caption, color = c.chalkDim,
            )
            val ovr = lens.view(overall(p))
            val inScheme = lens.view(overall(p, scheme))
            Text("Overall ${ovr.text}. In your ${scheme.name}: ${inScheme.text}, fit ${SchemeFitGrade.letter(schemeFit(p, scheme))}.",
                style = NdTheme.type.body, color = c.chalk)
            keyRatings(p.position).forEach { rating ->
                val view = lens.view(p.ratings[rating])
                com.example.nflsimtext.ui.components.AttributeBar(
                    ratingLabel(rating), view.point,
                    band = if (view.exact) null else view.low..view.high,
                    text = view.text,
                )
            }
            PrimaryButton("Draft ${p.name}", onDraft, Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s), enabled = canDraft)
            SecondaryButton("Back to the board", onClose, Modifier.fillMaxWidth())
        }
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

/** How many picks of the league's draft to list. */
private const val RECENT_PICKS = 12

/** The draft board's filter for every position at once. */
private const val ALL = "All"

/** A grade's colour: an A is good news, a D or F is not. */
private fun gradeTone(letter: String): TagTone = when (letter.first()) {
    'A' -> TagTone.INFO
    'D', 'F' -> TagTone.URGENT
    else -> TagTone.NEUTRAL
}

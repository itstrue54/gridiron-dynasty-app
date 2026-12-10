package com.example.nflsimtext.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.nflsimtext.ui.components.ActionDialog
import com.example.nflsimtext.ui.components.Chip
import com.example.nflsimtext.ui.components.ColumnSpec
import com.example.nflsimtext.ui.components.DataTable
import com.example.nflsimtext.ui.components.PrimaryButton
import com.example.nflsimtext.ui.components.RowData
import com.example.nflsimtext.ui.components.STACK_FONT_SCALE
import com.example.nflsimtext.ui.components.SecondaryButton
import com.example.nflsimtext.ui.components.Situation
import com.example.nflsimtext.ui.components.SituationBlock
import com.example.nflsimtext.ui.theme.NdTheme
import com.nflsim.data.roster.Edit
import com.nflsim.data.roster.LeagueFields
import com.nflsim.data.roster.LeagueImport
import com.nflsim.data.roster.PlayerFields
import com.nflsim.data.roster.RosterDraft
import com.nflsim.engine.model.Conference
import com.nflsim.engine.model.TeamSeed
import com.nflsim.engine.season.Transactions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the editor is: its front page, the league's names, the clubs, one club, one player. */
private enum class Page { HOME, LEAGUE, CLUBS, CLUB, PLAYER }

/**
 * The draft is read and written one call at a time, in order, off the main
 * thread, and outside the screen's own scope: an edit made just before
 * leaving the editor is still written, and a draft loaded on coming back
 * reads after it.
 */
private val draftIo = Dispatchers.IO.limitedParallelism(1)
private val draftWriter = CoroutineScope(SupervisorJob() + draftIo)

/** What the editor saves as, and the template too. */
private const val FILE_NAME = "fourth-and-forever-rosters.json"

/**
 * Making a roster file (SPEC 9.4, "Roster editor"): the file itself, a field
 * at a time, over a [RosterDraft]. Whatever the maker leaves blank stays the
 * game's default, shown greyed beside it. The draft is kept on the phone as he
 * goes; Save writes it to Downloads, Check reads it as the game will.
 */
@Composable
fun RosterEditorScreen(onBack: () -> Unit) {
    val c = NdTheme.colors
    val context = LocalContext.current
    val dir = context.filesDir
    val scope = rememberCoroutineScope()

    var draft by remember { mutableStateOf<RosterDraft?>(null) }
    // Said once, when the draft on the phone would not open and was kept aside; kept through a rotation.
    var notice by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val loaded = withContext(draftIo) { RosterDraftFile.load(dir) }
        draft = loaded.draft
        if (loaded.notice != null) notice = loaded.notice
    }
    var saveFailed by remember { mutableStateOf<String?>(null) }

    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    var slot by rememberSaveable { mutableStateOf<String?>(null) }
    // The player open on the form; null adds one.
    var playerIndex by rememberSaveable { mutableStateOf<Int?>(null) }

    // A screen inside the editor goes back to the one it came from; the front page, to the title.
    BackHandler(enabled = page != Page.HOME) {
        page = when (page) {
            Page.PLAYER -> Page.CLUB
            Page.CLUB -> Page.CLUBS
            else -> Page.HOME
        }
    }

    val current = draft
    if (current == null) {
        Box(Modifier.fillMaxWidth().padding(NdTheme.spacing.xl)) {
            Text("Opening your draft", style = NdTheme.type.body, color = c.chalkDim)
        }
        return
    }

    /** Every edit: shown at once, and kept on the phone. */
    fun change(next: RosterDraft) {
        if (next == draft) return
        draft = next
        draftWriter.launch {
            saveFailed = runCatching { RosterDraftFile.save(dir, next) }.exceptionOrNull()
                ?.let { "Your draft would not keep on this phone: ${it.message ?: it::class.simpleName}" }
        }
    }

    when (page) {
        Page.HOME -> EditorHome(
            current, ::change, scope, listOfNotNull(notice, saveFailed),
            onLeague = { page = Page.LEAGUE },
            onClubs = { page = Page.CLUBS },
            onStartOver = {
                draft = RosterDraft.empty()
                notice = null
                saveFailed = null
                draftWriter.launch { runCatching { RosterDraftFile.clear(dir) } }
            },
            onBack = onBack,
        )
        Page.LEAGUE -> LeaguePage(current, { draft }, ::change) { page = Page.HOME }
        Page.CLUBS -> ClubsPage(current, onClub = { slot = it; page = Page.CLUB }) { page = Page.HOME }
        Page.CLUB -> {
            val s = slot?.takeIf { s -> RosterDraft.slots.any { it.abbrev == s } }
            if (s == null) LaunchedEffect(Unit) { page = Page.CLUBS }
            else ClubPage(s, current, { draft }, ::change,
                onPlayer = { playerIndex = it; page = Page.PLAYER }) { page = Page.CLUBS }
        }
        Page.PLAYER -> {
            val s = slot?.takeIf { s -> RosterDraft.slots.any { it.abbrev == s } }
            if (s == null) LaunchedEffect(Unit) { page = Page.CLUBS }
            else PlayerPage(s, playerIndex, current, ::change) { page = Page.CLUB }
        }
    }
}

// ---------------------------------------------------------------------------
// The front page
// ---------------------------------------------------------------------------

@Composable
private fun EditorHome(
    draft: RosterDraft,
    change: (RosterDraft) -> Unit,
    scope: CoroutineScope,
    /** What went wrong keeping the draft on the phone, one line each. */
    problems: List<String>,
    onLeague: () -> Unit,
    onClubs: () -> Unit,
    onStartOver: () -> Unit,
    onBack: () -> Unit,
) {
    val c = NdTheme.colors
    val context = LocalContext.current
    val league = draft.league
    val empty = draft == RosterDraft.empty()

    // What Check found, for the draft it checked: an edit since makes it stale, and it goes.
    var checked by remember { mutableStateOf<Pair<RosterDraft, List<String>>?>(null) }
    var checking by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<String?>(null) }
    // What opening a file said: its notes, or why it would not open.
    var opened by remember { mutableStateOf<Pair<Boolean, List<String>>?>(null) }
    var confirmOpen by remember { mutableStateOf(false) }
    var confirmStartOver by remember { mutableStateOf(false) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
            }
            if (text == null) { opened = false to listOf("The phone would not read that file."); return@launch }
            val result = withContext(Dispatchers.Default) { RosterDraft.open(text) }
            // A file that will not open leaves the draft as it was.
            val next = result.draft
            if (next == null) opened = false to result.errors
            else {
                change(next)
                opened = true to result.notes.ifEmpty { listOf("Opened. Everything in it is yours to change.") }
            }
            saved = null
        }
    }
    val openFile = { pick.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }

    ScreenList {
        item {
            Column {
                Text("Make a roster file", style = NdTheme.type.display, color = c.chalk)
                Text(
                    "Name the league and its clubs, and list players. Anything you leave alone stays the game's " +
                        "default, and the file holds only what you changed. Your draft is kept on this phone as you go.",
                    style = NdTheme.type.body, color = c.chalkDim,
                )
            }
        }
        problems.forEach { why -> item { Text(why, style = NdTheme.type.body, color = c.pylonText) } }
        item {
            val conferences = listOf(
                league.americanName.isNotBlank() || league.americanShort.isNotBlank(),
                league.continentalName.isNotBlank() || league.continentalShort.isNotBlank(),
            ).count { it }
            val rounds = listOf(league.wildCard, league.divisional, league.conferenceChampionship, league.championship)
                .count { it.isNotBlank() }
            SituationBlock("Your file") {
                DataTable(
                    columns = listOf(ColumnSpec("Part", 1.3f, wrap = true), ColumnSpec("Now", 2.2f, wrap = true)),
                    rows = listOf(
                        RowData(listOf("League", league.name.ifBlank { "default: unnamed" }), onClick = onLeague),
                        RowData(listOf("Conferences", if (conferences == 0) "default" else "$conferences named"), onClick = onLeague),
                        RowData(listOf("Playoff rounds", if (rounds == 0) "default" else "$rounds named"), onClick = onLeague),
                        RowData(listOf("Clubs", "${draft.changedSlots.size} of ${RosterDraft.slots.size} changed"), onClick = onClubs),
                    ),
                )
            }
        }
        draft.notShown.takeIf { it.isNotEmpty() }?.let { kept ->
            item {
                SituationBlock("Kept, not shown", meta = "${kept.size}") {
                    Text("The editor keeps these in the file as they were, but does not show them.",
                        style = NdTheme.type.caption, color = c.chalkDim)
                    kept.forEach { Text("· $it", style = NdTheme.type.body, color = c.chalk) }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
                SecondaryButton("Check", {
                    checking = true
                    val looked = draft
                    scope.launch {
                        val lines = withContext(Dispatchers.Default) {
                            try {
                                val result = LeagueImport.build(looked.toJson(), DynastyStore.YEAR, 1L)
                                val summary = DynastyStore.importSummaryLines(result)
                                if (result.league == null) listOf("The game would not load this file.") + summary
                                else listOf("The game loads this file.") + summary
                            } catch (e: Exception) {
                                listOf("The game would not load this file: ${e.message ?: e::class.simpleName}")
                            }
                        }
                        checked = looked to lines
                        checking = false
                    }
                }, Modifier.fillMaxWidth(), enabled = !empty && !checking)
                PrimaryButton("Save to Downloads", {
                    val json = draft
                    scope.launch {
                        saved = withContext(Dispatchers.IO) {
                            try {
                                "Saved to " + Downloads.write(context, FILE_NAME, "application/json", json.toJson()) +
                                    ". On the title screen, Start with my own rosters loads it."
                            } catch (e: Exception) {
                                "It would not save: ${e.message ?: e::class.simpleName}"
                            }
                        }
                    }
                }, Modifier.fillMaxWidth(), enabled = !empty)
                SecondaryButton("Open a file", { if (empty) openFile() else confirmOpen = true }, Modifier.fillMaxWidth())
                SecondaryButton("Start over", { confirmStartOver = true }, Modifier.fillMaxWidth(), enabled = !empty)
                if (empty) Text("Change something first: there is nothing to check or save yet.",
                    style = NdTheme.type.caption, color = c.chalkDim)
            }
        }
        saved?.let { line ->
            item { Text(line, style = NdTheme.type.body, color = c.chalk, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        }
        if (checking) item { Text("Checking", style = NdTheme.type.body, color = c.chalkDim) }
        checked?.takeIf { it.first == draft }?.let { (_, lines) ->
            item {
                SituationBlock("Check", meta = "As the game reads it", modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    lines.forEach { Text(it, style = NdTheme.type.caption, color = c.chalkDim) }
                }
            }
        }
        opened?.let { (ok, lines) ->
            item {
                SituationBlock("The file you opened", meta = if (ok) "Opened" else "Not opened",
                    situation = if (ok) Situation.NORMAL else Situation.RED_ZONE) {
                    lines.forEach { Text(it, style = NdTheme.type.body, color = c.chalk) }
                    if (!ok) Text("Your draft is as it was.", style = NdTheme.type.caption, color = c.chalkDim)
                }
            }
        }
        item { SecondaryButton("Back", onBack, Modifier.fillMaxWidth()) }
    }

    if (confirmOpen) ActionDialog("Open a file over this draft?", onDismiss = { confirmOpen = false }) {
        Text("The file takes the draft's place. Save this draft to Downloads first to keep it.",
            style = NdTheme.type.body, color = c.chalk)
        PrimaryButton("Open a file", { confirmOpen = false; openFile() }, Modifier.padding(top = NdTheme.spacing.s))
        SecondaryButton("Keep this draft", { confirmOpen = false })
    }
    if (confirmStartOver) ActionDialog("Start over?", onDismiss = { confirmStartOver = false }, situation = Situation.RED_ZONE) {
        Text("Everything in this draft goes. A file you saved to Downloads stays there.",
            style = NdTheme.type.body, color = c.chalk)
        PrimaryButton("Start over", {
            confirmStartOver = false
            checked = null; saved = null; opened = null
            onStartOver()
        }, Modifier.padding(top = NdTheme.spacing.s))
        SecondaryButton("Keep this draft", { confirmStartOver = false })
    }
}

// ---------------------------------------------------------------------------
// The league's names
// ---------------------------------------------------------------------------

@Composable
private fun LeaguePage(draft: RosterDraft, latest: () -> RosterDraft?, change: (RosterDraft) -> Unit, onBack: () -> Unit) {
    val c = NdTheme.colors
    val l = draft.league
    /** One league field, written at each keystroke. */
    fun edit(set: LeagueFields.(String) -> LeagueFields): (String) -> String? = { v ->
        latest()?.let { d -> change(d.withLeague(d.league.set(v))) }
        null
    }
    // What the game will call each conference, read as the importer reads the block.
    val names = draft.names()
    val american = names.conference(Conference.AMERICAN)
    val continental = names.conference(Conference.CONTINENTAL)
    /** A field's default: what the game calls it with that field left blank - a conference's other name, if it has one. */
    fun blank(clear: LeagueFields.() -> LeagueFields) = draft.withLeague(l.clear()).names()

    ScreenList {
        item {
            Column {
                Text("The league", style = NdTheme.type.display, color = c.chalk)
                Text("Leave a field blank to keep the game's own name, shown beside it.",
                    style = NdTheme.type.body, color = c.chalkDim)
            }
        }
        item {
            SituationBlock("League") {
                DraftField("Name", l.name, "unnamed", "league.name", onChange = edit { copy(name = it) })
                DraftField("Short name", l.short, "the name", "league.short", onChange = edit { copy(short = it) })
            }
        }
        item {
            SituationBlock("Conferences") {
                DraftField("American conference", l.americanName, blank { copy(americanName = "") }.conferenceFull(Conference.AMERICAN), "league.americanName",
                    onChange = edit { copy(americanName = it) })
                DraftField("American short name", l.americanShort, blank { copy(americanShort = "") }.conference(Conference.AMERICAN), "league.americanShort",
                    onChange = edit { copy(americanShort = it) })
                DraftField("Continental conference", l.continentalName, blank { copy(continentalName = "") }.conferenceFull(Conference.CONTINENTAL), "league.continentalName",
                    onChange = edit { copy(continentalName = it) })
                DraftField("Continental short name", l.continentalShort, blank { copy(continentalShort = "") }.conference(Conference.CONTINENTAL), "league.continentalShort",
                    onChange = edit { copy(continentalShort = it) })
            }
        }
        item {
            SituationBlock("Playoff rounds") {
                DraftField("Wild card", l.wildCard, "Wild card round", "league.wildCard", onChange = edit { copy(wildCard = it) })
                DraftField("Divisional", l.divisional, "Divisional round", "league.divisional", onChange = edit { copy(divisional = it) })
                DraftField("Conference championship", l.conferenceChampionship,
                    "$american championship, $continental championship", "league.conferenceChampionship",
                    onChange = edit { copy(conferenceChampionship = it) })
                Text("{conference} in it stands for each conference's short name.",
                    style = NdTheme.type.caption, color = c.chalkDim, modifier = Modifier.padding(bottom = NdTheme.spacing.s))
                DraftField("Title game", l.championship, "The championship", "league.championship",
                    onChange = edit { copy(championship = it) })
            }
        }
        item { SecondaryButton("Back", onBack, Modifier.fillMaxWidth()) }
    }
}

// ---------------------------------------------------------------------------
// The clubs
// ---------------------------------------------------------------------------

/** "American East", under the names the game will read from the draft. */
private fun divisionName(draft: RosterDraft, seed: TeamSeed): String = draft.names().division(seed.conference, seed.division)

/** The club in [seed]'s slot as the draft has it: its own names, else the slot's. */
private fun clubName(draft: RosterDraft, seed: TeamSeed): String {
    val club = draft.club(seed.abbrev)
    return "${club.city.ifBlank { seed.city }} ${club.nickname.ifBlank { seed.nickname }}"
}

@Composable
private fun ClubsPage(draft: RosterDraft, onClub: (String) -> Unit, onBack: () -> Unit) {
    val c = NdTheme.colors
    val changed = draft.changedSlots
    ScreenList {
        item {
            Column {
                Text("Clubs", style = NdTheme.type.display, color = c.chalk)
                Text("${changed.size} of ${RosterDraft.slots.size} changed. Each club keeps its place in the league; " +
                    "tap one to name it or list its players.", style = NdTheme.type.body, color = c.chalkDim)
            }
        }
        RosterDraft.slots.groupBy { it.conference to it.division }.forEach { (_, seeds) ->
            item {
                SituationBlock(divisionName(draft, seeds.first())) {
                    DataTable(
                        columns = listOf(
                            ColumnSpec("Slot", 0.9f),
                            ColumnSpec("Club", 2.4f, wrap = true),
                            ColumnSpec("Changed", 1.4f, wrap = true),
                        ),
                        rows = seeds.map { s ->
                            val club = draft.club(s.abbrev)
                            val players = draft.players(s.abbrev).size
                            val what = listOfNotNull(
                                "named".takeIf { listOf(club.abbrev, club.city, club.nickname, club.stadium).any(String::isNotBlank) },
                                "$players listed".takeIf { players > 0 },
                            )
                            RowData(
                                listOf(s.abbrev, "${club.abbrev.ifBlank { s.abbrev }} ${clubName(draft, s)}", what.joinToString(", ")),
                                highlight = s.abbrev in changed,
                                onClick = { onClub(s.abbrev) },
                            )
                        },
                    )
                }
            }
        }
        item { SecondaryButton("Back", onBack, Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun ClubPage(
    slot: String,
    draft: RosterDraft,
    latest: () -> RosterDraft?,
    change: (RosterDraft) -> Unit,
    onPlayer: (Int?) -> Unit,
    onBack: () -> Unit,
) {
    val c = NdTheme.colors
    val seed = RosterDraft.slots.first { it.abbrev == slot }
    val club = draft.club(slot)
    /** One club field, tried at each keystroke: written, or the reason it is not. */
    fun edit(set: com.nflsim.data.roster.ClubFields.(String) -> com.nflsim.data.roster.ClubFields): (String) -> String? = { v ->
        latest()?.let { d ->
            when (val e = d.withClub(d.club(slot).set(v))) {
                is Edit.Ok -> { change(e.draft); null }
                is Edit.Refused -> e.why
            }
        }
    }
    // The players by position, each keeping its place in the file for the form.
    val order = RosterDraft.positions
    val players = draft.players(slot).withIndex()
        .sortedWith(compareBy({ order.indexOf(it.value.position).let { i -> if (i < 0) order.size else i } }, { it.value.name }))
    val listed = players.size
    val limit = Transactions.ROSTER_LIMIT

    ScreenList {
        item {
            Column {
                Text("Club: slot $slot", style = NdTheme.type.display, color = c.chalk)
                Text("${divisionName(draft, seed)}. Leave a field blank to keep the default beside it.",
                    style = NdTheme.type.body, color = c.chalkDim)
            }
        }
        item {
            SituationBlock("Club") {
                DraftField("Abbreviation", club.abbrev, seed.abbrev, "$slot.abbrev",
                    capitalization = KeyboardCapitalization.Characters, upper = true, onChange = edit { copy(abbrev = it) })
                DraftField("City", club.city, seed.city, "$slot.city", onChange = edit { copy(city = it) })
                DraftField("Nickname", club.nickname, seed.nickname, "$slot.nickname", onChange = edit { copy(nickname = it) })
                DraftField("Stadium", club.stadium, seed.stadium.name, "$slot.stadium", onChange = edit { copy(stadium = it) })
            }
        }
        item {
            SituationBlock("Players", meta = "$listed listed") {
                Text(
                    if (listed >= limit) "$listed listed, a full roster: the game adds nobody to it."
                    else "$listed listed · ${limit - listed} open spots, the game fills these.",
                    style = NdTheme.type.body, color = c.chalkDim,
                )
                if (players.isNotEmpty()) DataTable(
                    columns = listOf(
                        ColumnSpec("Pos", 0.8f),
                        ColumnSpec("#", 0.6f, numeric = true),
                        ColumnSpec("Name", 2.4f, wrap = true),
                        ColumnSpec("Age", 0.6f, numeric = true),
                        ColumnSpec("Ovr", 0.6f, numeric = true),
                    ),
                    rows = players.map { (i, p) ->
                        RowData(
                            listOf(p.position, p.number?.toString().orEmpty(), p.name, p.age?.toString().orEmpty(), p.overall?.toString().orEmpty()),
                            onClick = { onPlayer(i) },
                        )
                    },
                    modifier = Modifier.padding(top = NdTheme.spacing.s),
                )
                PrimaryButton("Add player", { onPlayer(null) }, Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s))
            }
        }
        item { SecondaryButton("Back", onBack, Modifier.fillMaxWidth()) }
    }
}

// ---------------------------------------------------------------------------
// One player
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerPage(slot: String, index: Int?, draft: RosterDraft, change: (RosterDraft) -> Unit, onDone: () -> Unit) {
    val c = NdTheme.colors
    val seed = RosterDraft.slots.first { it.abbrev == slot }
    val was = index?.let { draft.players(slot).getOrNull(it) }
    val key = "$slot.${index ?: "new"}"
    var name by rememberSaveable(key) { mutableStateOf(was?.name.orEmpty()) }
    var position by rememberSaveable(key) { mutableStateOf(was?.position.orEmpty()) }
    var overall by rememberSaveable(key) { mutableStateOf(was?.overall?.toString().orEmpty()) }
    var number by rememberSaveable(key) { mutableStateOf(was?.number?.toString().orEmpty()) }
    var age by rememberSaveable(key) { mutableStateOf(was?.age?.toString().orEmpty()) }
    var why by remember(key) { mutableStateOf<String?>(null) }
    var confirmRemove by remember(key) { mutableStateOf(false) }

    fun save() {
        // A number that is not one is the form's to say; the draft judges the rest.
        val bad = listOf("Overall" to overall, "Number" to number, "Age" to age)
            .firstOrNull { (_, v) -> v.isNotBlank() && v.trim().toIntOrNull() == null }
        if (bad != null) { why = "${bad.first} must be a number."; return }
        val p = PlayerFields(name, position, overall.trim().toIntOrNull(), number.trim().toIntOrNull(), age.trim().toIntOrNull())
        when (val e = draft.withPlayer(slot, if (was == null) null else index, p)) {
            is Edit.Ok -> { change(e.draft); onDone() }
            is Edit.Refused -> why = e.why
        }
    }

    val club = draft.club(slot)
    val clubLabel = "${club.abbrev.ifBlank { seed.abbrev }} ${clubName(draft, seed)}"
    val positions = RosterDraft.positions.let { if (position.isNotBlank() && position !in it) it + position else it }

    ScreenList {
        item {
            Column {
                Text(if (was == null) "Add player" else "Edit player", style = NdTheme.type.display, color = c.chalk)
                Text("$clubLabel. A name and a position are all a player needs; the game makes up the rest.",
                    style = NdTheme.type.body, color = c.chalkDim)
            }
        }
        item {
            SituationBlock("Player") {
                Field("Name", name, "required", { name = it; why = null })
                Text("Position", style = NdTheme.type.body, color = c.chalk, modifier = Modifier.padding(top = NdTheme.spacing.s))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                    verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                    modifier = Modifier.padding(vertical = NdTheme.spacing.s),
                ) {
                    positions.forEach { pos ->
                        Chip(pos, pos == position, role = Role.RadioButton) { position = pos; why = null }
                    }
                }
                Field("Overall", overall, "the game decides, 40-99", { overall = it; why = null }, number = true)
                Field("Number", number, "none, 0-99", { number = it; why = null }, number = true)
                Field("Age", age, "the game decides, 20-45", { age = it; why = null }, number = true)
                Refusal(why)
                PrimaryButton(if (was == null) "Add player" else "Save player", ::save,
                    Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s))
                SecondaryButton("Cancel", onDone, Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s))
                if (was != null) SecondaryButton("Remove player", { confirmRemove = true },
                    Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s))
            }
        }
    }

    if (confirmRemove && was != null) {
        ActionDialog("Remove ${was.name}?", onDismiss = { confirmRemove = false }, situation = Situation.RED_ZONE) {
            Text("He comes off the club's list; the game fills his spot.", style = NdTheme.type.body, color = c.chalk)
            PrimaryButton("Remove him", {
                confirmRemove = false
                change(draft.withoutPlayer(slot, index))
                onDone()
            }, Modifier.padding(top = NdTheme.spacing.s))
            SecondaryButton("Keep him", { confirmRemove = false })
        }
    }
}

// ---------------------------------------------------------------------------
// Fields
// ---------------------------------------------------------------------------

/**
 * A field of the draft, tried at each keystroke: [onChange] writes it and
 * returns null, or returns why it was refused. What the field shows is what
 * the draft holds, or a refusal is under it saying what the file keeps
 * instead: both are kept through a rotation or the app being closed in the
 * background, and leaving the page starts the field again from the draft.
 * [key] names the field, so its text starts again from the draft on another club.
 */
@Composable
private fun DraftField(
    label: String,
    current: String,
    default: String,
    key: String,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Words,
    upper: Boolean = false,
    onChange: (String) -> String?,
) {
    var text by rememberSaveable(key) { mutableStateOf(current) }
    var why by rememberSaveable(key) { mutableStateOf<String?>(null) }
    Field(label, text, "default $default", { v ->
        val shown = if (upper) v.uppercase() else v
        text = shown
        // Refused, the draft still holds what it held as this keystroke came: [current].
        why = onChange(shown)?.let { refusal(it, current, default) }
    }, capitalization = capitalization)
    Refusal(why)
}

/** A refused edit's reason, and what the file keeps in its place: the draft's value, or the default. */
internal fun refusal(why: String, kept: String, default: String): String =
    "$why The file keeps ${kept.trim().ifEmpty { "the default, $default" }}."

/** A labelled text box; [hint] shows greyed beside the label and in the empty box. */
@Composable
private fun Field(
    label: String,
    value: String,
    hint: String,
    onChange: (String) -> Unit,
    number: Boolean = false,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Words,
) {
    val c = NdTheme.colors
    val big = LocalConfiguration.current.fontScale > STACK_FONT_SCALE
    Column(Modifier.fillMaxWidth().padding(vertical = NdTheme.spacing.xs)) {
        // Big type: the hint goes under the label, as a block's meta does.
        if (big) {
            Text(label, style = NdTheme.type.body, color = c.chalk)
            Text(hint, style = NdTheme.type.caption, color = c.chalkDim)
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = NdTheme.type.body, color = c.chalk, modifier = Modifier.weight(1f))
            Text(hint, style = NdTheme.type.caption, color = c.chalkDim, textAlign = TextAlign.End,
                modifier = Modifier.weight(1.4f).padding(start = NdTheme.spacing.s))
        }
        Box(
            Modifier.fillMaxWidth().padding(top = NdTheme.spacing.xs)
                .defaultMinSize(minHeight = NdTheme.spacing.minTouch)
                .border(BorderStroke(1.dp, c.turfLine), NdTheme.shapes.tag)
                .padding(horizontal = NdTheme.spacing.m),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) Text(hint, style = NdTheme.type.body, color = c.chalkDim)
            BasicTextField(
                value, onChange, singleLine = true,
                textStyle = NdTheme.type.body.copy(color = c.chalk),
                cursorBrush = SolidColor(c.chalk),
                keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number)
                    else KeyboardOptions(capitalization = capitalization),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "$label, $hint" },
            )
        }
    }
}

/** Why an edit was refused, under the field it was made in; read out when it appears. */
@Composable
private fun Refusal(why: String?) {
    if (why == null) return
    Text(why, style = NdTheme.type.caption, color = NdTheme.colors.pylonText,
        modifier = Modifier.padding(bottom = NdTheme.spacing.xs).semantics { liveRegion = LiveRegionMode.Polite })
}

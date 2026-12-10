package com.example.nflsimtext.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import com.example.nflsimtext.ui.components.PrimaryButton
import com.example.nflsimtext.ui.components.SecondaryButton
import com.example.nflsimtext.ui.theme.NdTheme
import com.example.nflsimtext.ui.theme.ThemeSetting
import kotlinx.coroutines.launch

/**
 * The user's last playoff game of the year just finished, once the season is over; null
 * before it ends or when his club was not in the postseason.
 */
internal fun lastPlayoffGame(d: com.nflsim.engine.season.Dynasty): com.nflsim.engine.model.ArchivedGame? =
    if (d.phase != com.nflsim.engine.season.DynastyPhase.OFFSEASON) null
    else d.league.history.games.lastOrNull { g ->
        g.year == d.year && g.week > com.nflsim.engine.season.Schedule.WEEKS &&
            (g.home == d.userTeam || g.away == d.userTeam)
    }

enum class Tab(val label: String) {
    HUB("Hub"),
    STANDINGS("Standings"),
    ROSTER("Roster"),
    SCHEDULE("Schedule"),
    /** The cap sheet, and after a season the offseason report: named for what a new GM comes for. */
    OFFSEASON("Salary cap"),
    BOX("Box"),
    /** SPEC 12: behind the Hub's Advanced button, not on the bar. */
    TUNING("Tuning"),
    /** SPEC 5.5: from the Roster tab, not on the bar. */
    DEPTH("Depth chart"),
    /** SPEC 5.4: behind the Hub's Game plan button, not on the bar. */
    PLAN("Game plan"),
    /** docs/DESIGN.md: the component gallery, behind the Hub. */
    GALLERY("Design"),
    /** One player, from a tap on the roster. */
    PLAYER("Player"),
    /** The week's game, play by play, after the hub plays it. */
    GAME("Game day"),
    /** SPEC 4.6: where the club points its scouts, behind the Hub. */
    SCOUTING("Scouting"),
    /** SPEC 8.5: the draft, with the club in the room. */
    DRAFT("Draft room"),
    /** SPEC 10: what the league remembers, behind the Hub. */
    HISTORY("History"),
    /** SPEC 4.7: who coaches the club, behind the Hub. */
    STAFF("Staff"),
    /** SPEC 4.7: one job on the staff, and in the spring its pool, behind Staff. */
    STAFF_JOB("Staff job"),
    /** SPEC 7: the market between markets, behind the Hub. */
    MARKET("Free agents"),
    /** SPEC 4.7: the transactions wire, behind the Hub. */
    WIRE("Transactions"),
    NEWS("News"),
    SETTINGS("Settings"),
    GLOSSARY("Glossary"),
    /** SPEC 8.4: trades, behind the Hub to the deadline and in the draft room before the first pick. */
    TRADES("Trades"),
    /** SPEC 10.1: men who have noticed what they are paid, behind the Hub. */
    DEMANDS("Demands"),
    /** SPEC 9.1: five slots and the autosaves, behind the Hub. */
    SAVES("Saves"),
    /** SPEC 7 phases 5-6: the club's own expiring players, before the draft. */
    CONTRACTS("Contracts"),
    /** SPEC 7 phase 7: the club's own free-agency offers. */
    FREE_AGENCY("Free agency"),
    /** SPEC 7 phases 10-11: the club's own camp and cut to 53. */
    CUTDOWN("Camp"),
    /** SPEC 5.4: the user's game, with the user calling it. */
    LIVE("Live"),
    /** SPEC 10.5: every player in the league, to pick one to edit, behind Settings. */
    EDIT_FIND("Edit players"),
    /** SPEC 10.5: one player's true ratings, traits and position. */
    EDIT_PLAYER("Edit player"),
    /** The season's league leaders, behind the Hub. */
    LEADERS("Leaders"),
    /** A season's awards, All-Pro, Pro Bowl and All-Rookie teams, behind the Hub. */
    HONOURS("Honours"),
    /** Everything on the club that waits on the user, grouped, from the hub's Needs attention. */
    ATTENTION("Needs attention"),
    /** The five-page tutorial, from the welcome card and Help. */
    TUTORIAL("Tutorial"),
    /** The reference: every topic, the tutorial and the tips switch. */
    HELP("Help"),
    /** The version, the privacy policy in short, and support: behind Settings. */
    ABOUT("About"),
}

@Composable
fun DynastyApp(
    store: DynastyStore,
    theme: ThemeSetting,
    onTheme: (ThemeSetting) -> Unit,
    haptics: Boolean,
    onHaptics: (Boolean) -> Unit,
) {
    // Which screen he was on survives the Activity being rebuilt.
    var tab by rememberSaveable { mutableStateOf(Tab.HUB) }
    // A fresh launch opens on the start screen, even with a dynasty still in
    // memory; a rotation or a trip to another app does not.
    var started by rememberSaveable { mutableStateOf(false) }
    // The roster editor (SPEC 9.4), from the title screen: no dynasty needed.
    var editingRosters by rememberSaveable { mutableStateOf(false) }
    val begin = { started = true; tab = Tab.HUB }
    var player by remember { mutableStateOf<Int?>(null) }
    // The club the roster shows: kept while a card is open, so back returns to it.
    var rosterClub by remember { mutableStateOf<com.nflsim.engine.model.TeamId?>(null) }
    // The player being edited, and the screen the editor goes back to.
    var editing by remember { mutableStateOf<Int?>(null) }
    var editFrom by remember { mutableStateOf(Tab.EDIT_FIND) }
    // The depth chart opens from the roster or the hub's Where to go, and back returns there.
    var depthFrom by remember { mutableStateOf(Tab.ROSTER) }
    // A player's card opens from the roster or from Needs attention, and back returns there.
    var cardFrom by remember { mutableStateOf(Tab.ROSTER) }
    // The glossary opens from the hub, Settings or Help, and back returns there.
    var glossaryFrom by remember { mutableStateOf(Tab.HUB) }
    var lastTab by remember { mutableStateOf(Tab.HUB) }
    androidx.compose.runtime.LaunchedEffect(tab) { if (tab == Tab.GLOSSARY && lastTab != Tab.GLOSSARY) glossaryFrom = lastTab; lastTab = tab }
    // The staff job open behind Staff; null is the general manager's chair.
    var staffJob by remember { mutableStateOf<com.nflsim.engine.offseason.StaffJob?>(null) }
    // A game opened from the schedule; null is the one just played.
    var boxGame by remember { mutableStateOf<com.nflsim.engine.model.ArchivedGame?>(null) }
    val scope = rememberCoroutineScope()
    val dynasty = store.dynasty

    // Play's in-app review (ReviewPrompt): a week played is counted, a good
    // moment noted, and the sheet asked for once he is back on the hub.
    val appContext = androidx.compose.ui.platform.LocalContext.current
    var reviewMoment by remember { mutableStateOf<ReviewPrompt.Moment?>(null) }
    var lastDynasty by remember { mutableStateOf(dynasty) }
    androidx.compose.runtime.LaunchedEffect(dynasty) {
        val before = lastDynasty
        lastDynasty = dynasty
        // The same dynasty moved on by playing - not a save loaded or a new one started.
        if (before == null || dynasty == null || before.seed != dynasty.seed || before.userTeamId != dynasty.userTeamId) return@LaunchedEffect
        if (dynasty.week > before.week || dynasty.phase != before.phase) {
            if (before.phase == com.nflsim.engine.season.DynastyPhase.REGULAR_SEASON) ReviewPrompt.countWeek(appContext)
            ReviewPrompt.momentOf(before, dynasty)?.let { reviewMoment = it }
        }
    }
    androidx.compose.runtime.LaunchedEffect(tab, reviewMoment, store.busy, store.live) {
        val moment = reviewMoment ?: return@LaunchedEffect
        if (tab != Tab.HUB || store.busy || store.live != null) return@LaunchedEffect
        // Let the hub settle first; a sheet over a screen still drawing reads as a glitch.
        kotlinx.coroutines.delay(1500)
        reviewMoment = null
        ReviewPrompt.maybeAsk(appContext, moment)
    }

    // The system back button belongs to the app's own navigation: from a
    // screen behind the hub it goes back, not out of the dynasty.
    // Back from choosing a club returns to where he chose to start one.
    BackHandler(enabled = store.pendingLeague != null) { store.cancelPreview() }
    // Back from the roster editor's front page returns to the title screen; its
    // own pages go back within it first.
    BackHandler(enabled = editingRosters && store.pendingLeague == null && (dynasty == null || !started)) { editingRosters = false }
    // Back from the hub goes to the title screen, where Continue picks the
    // dynasty up again; back from the title screen leaves the app.
    // Back from the hub would leave the dynasty for the title screen: it asks
    // first, offering the title screen or leaving the app (ExitDialog).
    var confirmFromHub by remember { mutableStateOf(false) }
    BackHandler(enabled = dynasty != null && started && store.pendingLeague == null && tab == Tab.HUB && !confirmFromHub) {
        confirmFromHub = true
    }
    BackHandler(enabled = dynasty != null && started && store.pendingLeague == null && tab != Tab.HUB) {
        tab = when (tab) {
            Tab.DEPTH -> depthFrom
            Tab.PLAYER -> cardFrom
            Tab.BOX -> if (boxGame != null) Tab.SCHEDULE else Tab.HUB
            Tab.TRADES -> if (store.draftRoom != null) Tab.DRAFT else Tab.HUB
            Tab.TUNING, Tab.GALLERY, Tab.SAVES, Tab.EDIT_FIND, Tab.ABOUT -> Tab.SETTINGS
            Tab.EDIT_PLAYER -> editFrom
            Tab.STAFF_JOB -> Tab.STAFF
            Tab.GLOSSARY -> glossaryFrom
            else -> Tab.HUB
        }
    }

    // The title screen is a night game in either theme, and so is the frame
    // around it, under the status and navigation bars.
    val onTitle = store.pendingLeague == null && !editingRosters && (dynasty == null || !started)
    // Back from the title screen leaves the app, so it asks first: a stray
    // press of the system back gesture should not close a dynasty mid-thought.
    var confirmExit by remember { mutableStateOf(false) }
    BackHandler(enabled = onTitle && !confirmExit) { confirmExit = true }
    // The tour (Tour.kt): controls report where they are, and the overlay spotlights them.
    val tour = remember { TourRegistry() }
    androidx.compose.runtime.CompositionLocalProvider(LocalTour provides tour) {
    Box(Modifier.fillMaxSize()) {
    // No tabs while choosing a club: they lead to the dynasty being left behind.
    // Nor while a called game is waiting on him: it would be left mid-snap.
    val showTabs = dynasty != null && started && store.pendingLeague == null && tab != Tab.LIVE
    val selectTab: (Tab) -> Unit = { boxGame = null; tab = it }
    // A wide window - a phone on its side, a tablet, a foldable open - has the
    // tabs down the side and the screen's content centred (SPEC 10.1).
    val rail = Adaptive.sideRail(windowWidthDp())
    Scaffold(
        containerColor = if (onTitle) com.example.nflsimtext.ui.theme.NightColors.turf else NdTheme.colors.turf,
        // On its side, a phone's camera cutout is at one edge: nothing goes under it.
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
        bottomBar = { if (showTabs && !rail) BottomBar(tab, selectTab) },
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
        if (showTabs && rail) SideRail(tab, selectTab)
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            // The title screen's art runs edge to edge and caps its own content.
            Box(if (onTitle) Modifier.fillMaxSize() else Modifier.widthIn(max = Adaptive.CONTENT_MAX).fillMaxSize()) {
            when {
                // Choosing a club takes the whole screen, whether or not a
                // dynasty is already in hand.
                store.pendingLeague != null ->
                    TeamPickerScreen(store.pendingLeague!!, store, scope) { begin() }
                editingRosters && (dynasty == null || !started) -> RosterEditorScreen { editingRosters = false }
                dynasty == null || !started -> StartScreen(store, scope, onMakeRosters = { editingRosters = true }) { begin() }
                else -> when (tab) {
                    Tab.HUB -> HubScreen(dynasty, store, scope, onNavigate = { if (it == Tab.DEPTH) depthFrom = Tab.HUB; tab = it },
                        // The postseason played without him calling it: straight to his last playoff game, if he had one.
                        onPostseason = { d -> lastPlayoffGame(d)?.let { boxGame = it; tab = Tab.BOX } })
                    Tab.STANDINGS -> StandingsScreen(dynasty)
                    Tab.ROSTER -> RosterScreen(
                        dynasty,
                        onDepthChart = { depthFrom = Tab.ROSTER; tab = Tab.DEPTH },
                        onPlayer = { player = it; cardFrom = Tab.ROSTER; tab = Tab.PLAYER },
                        // A club from another save's league falls back to the user's.
                        club = rosterClub?.takeIf { id -> dynasty.league.teamsById.containsKey(id) } ?: dynasty.userTeamId,
                        onClub = { rosterClub = it },
                        message = store.message,
                        onDismiss = { store.dismissMessage() },
                    )
                    Tab.SCHEDULE -> ScheduleScreen(dynasty) { boxGame = it; tab = Tab.BOX }
                    Tab.OFFSEASON -> OffseasonScreen(dynasty)
                    Tab.BOX -> BoxScoreScreen(dynasty, boxGame)
                    Tab.TUNING -> TuningScreen(dynasty, store, scope) { tab = Tab.SETTINGS }
                    Tab.DEPTH -> DepthChartScreen(dynasty, store, scope) { tab = depthFrom }
                    Tab.PLAN -> GamePlanScreen(dynasty, store, scope) { tab = Tab.HUB }
                    Tab.GALLERY -> DesignGallery { tab = Tab.SETTINGS }
                    Tab.PLAYER -> PlayerCardScreen(dynasty, player, store, scope, rosterMoves = true,
                        onEdit = { editing = it; editFrom = Tab.PLAYER; tab = Tab.EDIT_PLAYER },
                        backLabel = if (cardFrom == Tab.ATTENTION) "Back to Needs attention" else "Back to the roster") { tab = cardFrom }
                    Tab.HELP -> HelpScreen(onNavigate = { if (it == Tab.DEPTH) depthFrom = Tab.HELP; tab = it }) { tab = Tab.HUB }
                    Tab.TUTORIAL -> TutorialScreen(onShowMe = { tab = it }) { tab = Tab.HUB }
                    Tab.ATTENTION -> NeedsAttentionScreen(dynasty, store, scope,
                        onNavigate = { if (it == Tab.DEPTH) depthFrom = Tab.ATTENTION; tab = it },
                        onPlayer = { player = it; cardFrom = Tab.ATTENTION; tab = Tab.PLAYER }) { tab = Tab.HUB }
                    Tab.EDIT_FIND -> PlayerFinderScreen(dynasty,
                        onEdit = { editing = it; editFrom = Tab.EDIT_FIND; tab = Tab.EDIT_PLAYER }) { tab = Tab.SETTINGS }
                    Tab.EDIT_PLAYER -> PlayerEditScreen(dynasty, editing, store, scope) { tab = editFrom }
                    Tab.ABOUT -> AboutScreen { tab = Tab.SETTINGS }
                    Tab.SCOUTING -> ScoutingScreen(dynasty, store, scope) { tab = Tab.HUB }
                    Tab.HISTORY -> HistoryScreen(dynasty) { tab = Tab.HUB }
                    Tab.LEADERS -> LeadersScreen(dynasty, store, scope) { tab = Tab.HUB }
                    Tab.HONOURS -> HonoursScreen(dynasty, store, scope) { tab = Tab.HUB }
                    Tab.STAFF -> {
                        // In the window, the staff with the men the user agreed to
                        // hire in their jobs; once the offseason is under way, as
                        // its first step has it - those men joined, and the front
                        // office's hires in the jobs left open (offseason.Staffing).
                        val open = store.staffingOpen
                        val spring = remember(dynasty, open) { if (open) com.nflsim.engine.offseason.Staffing.spring(dynasty) else null }
                        // A coordinator another club promotes away, by the job he leaves.
                        val leaving = spring?.let { com.nflsim.engine.offseason.Staffing.leavingNotes(dynasty, it) } ?: emptyMap()
                        val shown = remember(dynasty, open, spring) {
                            when {
                                spring != null -> com.nflsim.engine.offseason.Staffing.withPending(dynasty, spring.league)
                                dynasty.phase == com.nflsim.engine.season.DynastyPhase.OFFSEASON -> dynasty.copy(
                                    league = com.nflsim.engine.offseason.Staffing.settle(
                                        com.nflsim.engine.offseason.Staffing.market(dynasty), dynasty))
                                else -> dynasty
                            }
                        }
                        val joining = if (open) dynasty.pendingHires.map { com.nflsim.engine.model.CoachId(it.coach) }.toSet() else emptySet()
                        StaffScreen(shown, open, joining, leaving, onJob = { staffJob = it; tab = Tab.STAFF_JOB }) { tab = Tab.HUB }
                    }
                    Tab.STAFF_JOB -> StaffJobScreen(dynasty, staffJob, store, scope) { tab = Tab.STAFF }
                    Tab.MARKET -> FreeAgentsScreen(dynasty, store, scope) { tab = Tab.HUB }
                    Tab.WIRE -> TransactionsScreen(dynasty) { tab = Tab.HUB }
                    Tab.NEWS -> NewsScreen(dynasty) { tab = Tab.HUB }
                    Tab.DEMANDS -> DemandsScreen(dynasty, store, scope) { tab = Tab.HUB }
                    Tab.SAVES -> SavesScreen(store, scope) { tab = Tab.SETTINGS }
                    Tab.GLOSSARY -> GlossaryScreen { tab = glossaryFrom }
                    Tab.SETTINGS -> SettingsScreen(theme, onTheme, haptics, onHaptics,
                        editPlayers = dynasty.editPlayers,
                        onEditPlayers = { on -> scope.launch { store.setEditPlayers(on) } },
                        onNavigate = { tab = it }, onTitle = { started = false }, onBack = { tab = Tab.HUB })
                    Tab.CONTRACTS -> ContractsScreen(
                        dynasty, store, scope,
                        onDraft = { tab = Tab.FREE_AGENCY },
                        onBack = { tab = Tab.HUB },
                    )
                    Tab.FREE_AGENCY -> FreeAgencyScreen(
                        dynasty, store, scope,
                        onDraft = { tab = Tab.DRAFT },
                        onBack = { tab = Tab.HUB },
                    )
                    Tab.CUTDOWN -> CutdownScreen(
                        dynasty, store, scope,
                        onDone = { tab = Tab.OFFSEASON },
                        onBack = { tab = Tab.HUB },
                    )
                    Tab.DRAFT -> DraftRoomScreen(
                        dynasty, store, scope,
                        onFinished = { tab = Tab.CUTDOWN },
                        onBack = { tab = Tab.HUB },
                        onTrade = { tab = Tab.TRADES },
                    )
                    Tab.TRADES -> TradeScreen(dynasty, store, scope)
                    Tab.LIVE -> LiveGameScreen(dynasty, store) {
                        // A week ends on the game just played; a postseason on his last playoff game.
                        boxGame = store.dynasty?.let(::lastPlayoffGame)
                        tab = Tab.BOX
                    }
                    Tab.GAME -> GameDayScreen(
                        dynasty,
                        onBoxScore = { boxGame = null; tab = Tab.BOX },
                        onBack = { tab = Tab.HUB },
                    )
                }
            }
            }
            }

            if (store.busy) {
                Box(
                    // The scrim is the turf colour, so in the day theme it has to be
                    // nearly opaque to veil the screen at all.
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.88f)),
                    contentAlignment = Alignment.Center,
                ) {
                    // A week says how far along it is; anything else spins (SPEC 11).
                    val shown = store.progress
                    if (shown == null) CircularProgressIndicator()
                    else Column(
                        Modifier.fillMaxWidth(0.7f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { shown.first.toFloat() / shown.second },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            // After the last game come the news and the save.
                            if (shown.first == shown.second) "Finishing the week"
                            else "Game ${shown.first} of ${shown.second}",
                            style = NdTheme.type.caption, color = NdTheme.colors.chalk,
                            modifier = Modifier.padding(top = NdTheme.spacing.s),
                        )
                    }
                }
            }
        }
        }
    }
    // Over everything but the title screen and a week being played.
    TourOverlay(tab, enabled = !onTitle && store.pendingLeague == null && !store.busy, registry = tour)
    if (confirmExit) ExitDialog(hasDynasty = dynasty != null, onStay = { confirmExit = false })
    if (confirmFromHub) ExitDialog(hasDynasty = true, onStay = { confirmFromHub = false },
        onTitle = { confirmFromHub = false; started = false })
    }
    }
}

/** Asked before Back leaves the app from the title screen, or leaves the dynasty from the hub. */
@Composable
private fun ExitDialog(hasDynasty: Boolean, onStay: () -> Unit, onTitle: (() -> Unit)? = null) {
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    com.example.nflsimtext.ui.components.ActionDialog("Leave Fourth & Forever?", onDismiss = onStay) {
        Text(
            if (hasDynasty) "Your dynasty is saved as you play. Continue picks it up right where you left off."
            else "Everything is saved as you play, so nothing is lost when you leave.",
            style = NdTheme.type.body, color = NdTheme.colors.chalk,
        )
        com.example.nflsimtext.ui.components.PrimaryButton("Stay", onStay,
            Modifier.fillMaxWidth().padding(top = NdTheme.spacing.m))
        com.example.nflsimtext.ui.components.SecondaryButton("Leave the app", { onStay(); activity?.finish() },
            Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s))
        // From inside a dynasty, the title screen is the other way out: saves and a new dynasty.
        if (onTitle != null) com.example.nflsimtext.ui.components.SecondaryButton("Go to the title screen", onTitle,
            Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s))
    }
}

/** The five tabs along the foot on a phone, down the side on a wide window. */
private val MAIN_TABS = listOf(Tab.HUB, Tab.ROSTER, Tab.SCHEDULE, Tab.STANDINGS, Tab.OFFSEASON)

@Composable
private fun BottomBar(current: Tab, onSelect: (Tab) -> Unit) {
    Surface(color = NdTheme.colors.turfRaised, tonalElevation = 0.dp) {
        // Still scrolls, so a large font size cannot push a tab off the edge.
        Row(
            Modifier.fillMaxWidth()
                .tourAnchor(TourAnchor.BOTTOM_BAR)
                // Edge to edge: without this the bar sits under the system
                // gesture bar and its tabs cannot be tapped.
                .navigationBarsPadding()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 4.dp, horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Five tabs that fit across a phone, in the order a GM reaches
            // for them. Everything else is a tile on the hub's Where to go.
            MAIN_TABS.forEach { t ->
                TextButton(onClick = { onSelect(t) }) {
                    Text(
                        t.label,
                        style = NdTheme.type.label,
                        color = if (t == current) NdTheme.colors.pylonText else NdTheme.colors.chalkDim,
                    )
                }
            }
        }
    }
}

/** The same five tabs as [BottomBar], down the side of a wide window. */
@Composable
private fun SideRail(current: Tab, onSelect: (Tab) -> Unit) {
    Surface(color = NdTheme.colors.turfRaised, tonalElevation = 0.dp, modifier = Modifier.fillMaxHeight()) {
        // Scrolls, so a large font size on a short window cannot push a tab off the foot.
        Column(
            Modifier.fillMaxHeight()
                .width(IntrinsicSize.Max)
                .tourAnchor(TourAnchor.BOTTOM_BAR)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp, horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            MAIN_TABS.forEach { t ->
                TextButton(onClick = { onSelect(t) }, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        t.label,
                        style = NdTheme.type.label,
                        color = if (t == current) NdTheme.colors.pylonText else NdTheme.colors.chalkDim,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun StartScreen(
    store: DynastyStore,
    scope: kotlinx.coroutines.CoroutineScope,
    onMakeRosters: () -> Unit,
    onStarted: () -> Unit,
) =
    // The art is a night game, so the title screen is too, whatever the
    // theme: a day-theme fade washed the stadium out.
    com.example.nflsimtext.ui.theme.NdTheme(dark = true) { TitleScreen(store, scope, onMakeRosters, onStarted) }

@Composable
private fun TitleScreen(
    store: DynastyStore,
    scope: kotlinx.coroutines.CoroutineScope,
    onMakeRosters: () -> Unit,
    onStarted: () -> Unit,
) {
    val c = NdTheme.colors
    val darkBars = com.example.nflsimtext.ui.theme.LocalDarkBars.current
    androidx.compose.runtime.DisposableEffect(Unit) {
        darkBars(true)
        onDispose { darkBars(false) }
    }
    Box(Modifier.fillMaxSize().background(c.turf)) {
        // The night stadium (docs/DESIGN.md 11), fading to plain navy under the
        // buttons so they read on the ground and not on the art.
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(com.example.nflsimtext.R.drawable.title_background),
            contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.fillMaxSize().background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    0.0f to c.turf.copy(alpha = 0.15f),
                    0.45f to c.turf.copy(alpha = 0.35f),
                    0.72f to c.turf.copy(alpha = 0.92f),
                    1.0f to c.turf,
                ),
            ),
        )
        // At least a screen tall, so the title sits up top and the actions at
        // the foot; taller at big font sizes, and then it scrolls.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val screen = maxHeight
        Column(
            Modifier
                // On a tablet the mark and buttons would balloon to the window's width.
                .widthIn(max = Adaptive.TITLE_MAX)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = screen)
                .padding(horizontal = 24.dp)
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(72.dp))
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(com.example.nflsimtext.R.drawable.title_mark),
                contentDescription = null,
                modifier = Modifier.fillMaxWidth(0.42f),
            )
            Spacer(Modifier.height(20.dp))
            // The wordmark is type, so it reads to a screen reader as the name.
            Text("FOURTH &", style = NdTheme.type.scoreboard.copy(
                fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, fontSize = 64.sp, lineHeight = 60.sp),
                color = c.chalk)
            Text("FOREVER", style = NdTheme.type.scoreboard.copy(
                fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, fontSize = 64.sp, lineHeight = 60.sp),
                color = c.pylonText)
            Box(Modifier.padding(top = 10.dp).fillMaxWidth(0.5f).height(3.dp).background(c.accent))
            Spacer(Modifier.height(12.dp))
            Text(
                "32 teams. 1,696 players. Nobody you have heard of.",
                style = NdTheme.type.body,
                color = c.chalkDim,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
          }
          Column(Modifier.fillMaxWidth().padding(top = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {

            // A dynasty still in memory - an offseason half done included - is
            // picked up where it was, not reloaded from its save.
            store.dynasty?.let { d ->
                PrimaryButton(
                    "Continue: ${d.team.name}, ${d.year}" +
                        if (d.phase == com.nflsim.engine.season.DynastyPhase.REGULAR_SEASON) " week ${d.week}" else "",
                    onStarted,
                    Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
            }

            // What is already on the phone, in the slots it is in (SPEC 9.1).
            var cards by remember { mutableStateOf<List<Saves.Card>>(emptyList()) }
            LaunchedEffect(Unit) { cards = store.cards() }
            // Each slot loads with a tap, and can be deleted from here too - no need
            // to open a dynasty just to reach the Saves screen.
            var deleting by remember { mutableStateOf<Saves.Card?>(null) }
            // Big type: Delete goes under its save. Beside it, the save's name
            // had a word a line.
            val stackSlots = androidx.compose.ui.platform.LocalConfiguration.current.fontScale >
                com.example.nflsimtext.ui.components.STACK_FONT_SCALE
            cards.filterNot { it.auto }.forEach { card ->
                if (stackSlots) {
                    SecondaryButton(
                        "Slot ${card.slot}: ${card.summary}",
                        { scope.launch { if (store.load(card.slot)) onStarted() } },
                        Modifier.fillMaxWidth(),
                        enabled = !store.busy,
                    )
                    SecondaryButton("Delete", { deleting = card }, Modifier.padding(top = 4.dp), enabled = !store.busy)
                } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SecondaryButton(
                        "Slot ${card.slot}: ${card.summary}",
                        { scope.launch { if (store.load(card.slot)) onStarted() } },
                        Modifier.weight(1f),
                        enabled = !store.busy,
                    )
                    Spacer(Modifier.width(8.dp))
                    SecondaryButton("Delete", { deleting = card }, enabled = !store.busy)
                }
                Spacer(Modifier.height(8.dp))
            }
            deleting?.let { card ->
                com.example.nflsimtext.ui.components.ActionDialog(
                    "Delete ${card.label}?",
                    onDismiss = { deleting = null },
                    situation = com.example.nflsimtext.ui.components.Situation.RED_ZONE,
                ) {
                    Text(
                        "${card.summary} is in there. Nothing brings it back.",
                        style = NdTheme.type.body, color = c.chalk,
                    )
                    PrimaryButton(
                        "Delete it",
                        {
                            scope.launch {
                                // Deleting the dynasty in hand closes it too (DynastyStore.deleteSave).
                                store.deleteSave(card)
                                cards = store.cards()
                            }
                            deleting = null
                        },
                        Modifier.padding(top = 8.dp),
                    )
                    SecondaryButton("Keep it", { deleting = null })
                }
            }
            val fresh = {
                scope.launch {
                    val free = (1..Saves.SLOTS).firstOrNull { n -> cards.none { !it.auto && it.slot == n } }
                    // The league first, so the user can choose which club to take over.
                    store.previewLeague(into = free ?: 1)
                }
                Unit
            }
            if (store.dynasty == null) PrimaryButton("Start a new dynasty", fresh, Modifier.fillMaxWidth())
            else SecondaryButton("Start a new dynasty", fresh, Modifier.fillMaxWidth())

            // His own rosters (SPEC 9.4): a JSON or CSV file he brings, never
            // one the game ships. The phone's own picker finds it.
            val context = androidx.compose.ui.platform.LocalContext.current
            val pick = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri != null) scope.launch {
                    val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        }.getOrNull()
                    }
                    val free = (1..Saves.SLOTS).firstOrNull { n -> cards.none { !it.auto && it.slot == n } }
                    if (text != null) store.previewImport(text, into = free ?: 1)
                }
            }
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Start with my own rosters", {
                pick.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
            }, Modifier.fillMaxWidth())
            // Or make one here, a field at a time (SPEC 9.4, "Roster editor").
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Make a roster file", onMakeRosters, Modifier.fillMaxWidth())
            var saved by remember { mutableStateOf<String?>(null) }
            androidx.compose.material3.TextButton({
                saved = try {
                    "Template saved to " + Downloads.write(context, "fourth-and-forever-rosters.json", "application/json",
                        com.nflsim.data.roster.RosterJson.template())
                } catch (e: Exception) {
                    e.message ?: "The template would not save."
                }
            }) { Text("Save a roster template", style = NdTheme.type.label, color = c.pylonText) }
            saved?.let { Text(it, style = NdTheme.type.caption, color = c.chalkDim) }
            if (cards.none { !it.auto } && store.hasSave) {
                Spacer(Modifier.height(12.dp))
                SecondaryButton("Load the saved dynasty", { scope.launch { if (store.load()) onStarted() } },
                    Modifier.fillMaxWidth())
            }
            store.message?.let {
                Spacer(Modifier.height(20.dp))
                // Notices and failures alike; the words say which.
                Text(it, style = NdTheme.type.body, color = c.chalk,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            Spacer(Modifier.height(28.dp))
          }
        }
        }
    }
}

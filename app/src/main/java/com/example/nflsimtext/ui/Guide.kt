package com.example.nflsimtext.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.nflsimtext.ui.components.PrimaryButton
import com.example.nflsimtext.ui.components.SecondaryButton
import com.example.nflsimtext.ui.components.SituationBlock
import com.example.nflsimtext.ui.theme.NdTheme
import com.nflsim.engine.season.InjuredReserve
import com.nflsim.engine.season.PracticeSquads

// ---------------------------------------------------------------------------
// The tutorial: five short pages, each with a way to go and see it.
// ---------------------------------------------------------------------------

/** One page of the tutorial, and the screen its "Show me" opens (null for none). */
data class TutorialPage(val title: String, val points: List<String>, val showMe: Tab?, val showMeLabel: String = "Show me")

val TUTORIAL: List<TutorialPage> = listOf(
    TutorialPage("You are the general manager", listOf(
        "You run a pro football club: who plays, who gets paid, who stays and who goes.",
        "Your coaches call the games from the plan you give them - or you call the plays yourself.",
        "A season is seventeen games, then the playoffs, then an offseason of contracts, the draft and free agency.",
    ), showMe = null),
    TutorialPage("How a week works", listOf(
        "Everything starts on the hub. Play week plays every game of the week; you get the recap and box score.",
        "Call the plays yourself plays the same week, but stops at each of your snaps.",
        "Needs attention on the hub lists what waits on you: injuries, open spots, contract demands.",
    ), showMe = Tab.HUB, showMeLabel = "Show me the hub"),
    TutorialPage("Your players", listOf(
        "The roster is your 53 players and the practice squad. Tap anyone for his card.",
        "Ratings are what your scouts believe, shown as a range that narrows the longer a man is with you.",
        "The depth chart decides who starts. Leave it to the staff, or pin the men you want.",
    ), showMe = Tab.ROSTER, showMeLabel = "Show me the roster"),
    TutorialPage("Building the team", listOf(
        "Every contract counts against the salary cap. Release a man and his guaranteed money still counts.",
        "Trade with any club until the deadline, and sign free agents to fill open spots.",
        "After the season: re-sign your own players, bid in free agency, then run the draft room.",
    ), showMe = Tab.MARKET, showMeLabel = "Show me free agents"),
    TutorialPage("When you need help", listOf(
        "The first time you open a screen, a few tips point out what it is for.",
        "Help, under Where to go on the hub, explains every part of the game, and the glossary explains the words.",
        "You can replay the tips or this tutorial from Help at any time.",
    ), showMe = Tab.HELP, showMeLabel = "Show me Help"),
)

/** The tutorial, a page at a time: back, next, or go and see what the page is about. */
@Composable
fun TutorialScreen(onShowMe: (Tab) -> Unit, onDone: () -> Unit) {
    val c = NdTheme.colors
    val context = LocalContext.current
    var page by rememberSaveable { mutableStateOf(0) }
    val p = TUTORIAL[page]
    val last = page == TUTORIAL.lastIndex
    // "Show me" opens the screen with its tips shown again, so the tutorial hands over to the tour.
    val show = { tab: Tab -> TourPrefs.unsee(context, tab.name); onShowMe(tab) }
    ScreenList {
        item {
            Column {
                Text("Tutorial", style = NdTheme.type.label, color = c.chalkDim)
                Text(p.title, style = NdTheme.type.display, color = c.chalk)
                ProgressDots(page, TUTORIAL.size, Modifier.padding(top = NdTheme.spacing.s))
            }
        }
        item {
            SituationBlock("Step ${page + 1} of ${TUTORIAL.size}") {
                p.points.forEach {
                    Text("· $it", style = NdTheme.type.body, color = c.chalk,
                        modifier = Modifier.padding(bottom = NdTheme.spacing.s))
                }
                p.showMe?.let { tab ->
                    SecondaryButton(p.showMeLabel, { show(tab) }, Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s))
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
                SecondaryButton(if (page == 0) "Skip" else "Back",
                    { if (page == 0) onDone() else page-- }, Modifier.weight(1f))
                PrimaryButton(if (last) "Start playing" else "Next",
                    { if (last) { TutorialPrefs.markDone(context); onDone() } else page++ }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ProgressDots(page: Int, total: Int, modifier: Modifier) {
    val c = NdTheme.colors
    Row(modifier.semantics { contentDescription = "Page ${page + 1} of $total" },
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(total) { i ->
            Box(Modifier.width(if (i == page) 24.dp else 8.dp).height(8.dp)
                .background(if (i <= page) c.accent else c.turfLine, androidx.compose.foundation.shape.RoundedCornerShape(4.dp)))
        }
    }
}

/** Whether the tutorial was finished once; the welcome card stops offering it. */
object TutorialPrefs {
    private const val PREFS = "call_sheet"
    private const val KEY = "tutorial_done"
    fun done(c: android.content.Context) = c.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getBoolean(KEY, false)
    fun markDone(c: android.content.Context) =
        c.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().putBoolean(KEY, true).apply()
}

// ---------------------------------------------------------------------------
// Help: the reference, a topic at a time.
// ---------------------------------------------------------------------------

/** One question and its answer. */
data class HelpEntry(val q: String, val a: String)

/** A topic: its entries, and the screen where it happens (null if it is everywhere). */
data class HelpTopic(val title: String, val entries: List<HelpEntry>, val goTo: Tab? = null, val goLabel: String = "")

val HELP: List<HelpTopic> = listOf(
    HelpTopic("Getting started", listOf(
        HelpEntry("What do I do each week?", "On the hub, tap Play week. Every game of the week is played, your coordinators calling yours from your game plan, and you land on the game's recap and box score."),
        HelpEntry("What is Call the plays yourself?", "The same week, but your game stops at each of your snaps so you choose the play. The rest of the league plays as usual."),
        HelpEntry("Where is everything?", "The bottom bar has the hub, roster, schedule, standings and salary cap. Every other screen is a tile under Where to go on the hub, with a line on what it is for."),
        HelpEntry("What does Needs attention mean?", "It lists what waits on you: injured reserve calls, hurt players, contract demands, contracts ending and open practice squad places. Tap it for the full list; tap a player there for what you can do."),
    ), goTo = Tab.HUB, goLabel = "Go to the hub"),
    HelpTopic("Game day and calling plays", listOf(
        HelpEntry("How do my coordinators call the game?", "From your game plan: how often you pass, blitz and go for it on fourth down. You can set a plan for this week's opponent."),
        HelpEntry("How do I call a play?", "Take the coordinator's call, or pick a formation and then a run or pass from it. On defence, a front and then a coverage or pressure."),
        HelpEntry("How do I stop the clock?", "Arm Timeout after this play, and it is taken after the next snap that leaves the clock running. In the last two minutes of a half, Spike it stops the clock for a down."),
        HelpEntry("What does the yellow flag mean?", "A penalty was called on that play. The line says what it was and who it was on."),
        HelpEntry("Can I stop calling plays?", "Yes. Who calls it hands the offence, the defence or the rest of the game to your coordinators. Back does the same."),
    ), goTo = Tab.PLAN, goLabel = "Open the game plan"),
    HelpTopic("Roster and depth chart", listOf(
        HelpEntry("How big is the roster?", "53 players, plus a practice squad of ${PracticeSquads.SIZE}, of whom no more than ${PracticeSquads.VETERANS} may be veterans."),
        HelpEntry("Why are ratings shown as ranges?", "They are what your scouts believe. The range narrows the longer a player is with your club and the better your scouting department."),
        HelpEntry("Who decides who starts?", "The depth chart. The staff order it; move a player to pin him and everyone above him."),
        HelpEntry("What can I do with a player?", "From his card: release him, move him between the 53 and the practice squad, put him on the trade block, or restructure his contract."),
    ), goTo = Tab.ROSTER, goLabel = "Open the roster"),
    HelpTopic("Injuries and injured reserve", listOf(
        HelpEntry("Should I put a hurt player on injured reserve?", "Reserve frees his place on the 53 so you can sign someone. He misses at least ${InjuredReserve.MIN_GAMES} games."),
        HelpEntry("How does he come back?", "Designate him to return, then activate him within ${InjuredReserve.WINDOW_WEEKS} weeks, or his season is over. The club has ${InjuredReserve.DESIGNATIONS} designations a season."),
        HelpEntry("Can the staff handle it?", "Yes. Let the staff decide a player, or tell the front office to handle injuries for the whole roster."),
    ), goTo = Tab.ATTENTION, goLabel = "Open Needs attention"),
    HelpTopic("Contracts and the salary cap", listOf(
        HelpEntry("What is the salary cap?", "The most a club may spend on players in a year. Every contract counts against it; the Salary cap tab shows where you stand."),
        HelpEntry("What is dead money?", "Guaranteed money still owed to a player you released. It counts against the cap though he is gone."),
        HelpEntry("A player is demanding a new deal.", "Answer him from Player demands: pay the market rate, or refuse and accept a hit to his morale every week it waits."),
        HelpEntry("What if I go over the cap?", "You cannot sign anyone until you are under. Restructure a contract from a player's card or release someone before your next game."),
    ), goTo = Tab.OFFSEASON, goLabel = "Open the salary cap"),
    HelpTopic("Trades and free agents", listOf(
        HelpEntry("When can I trade?", "Until the trade deadline - the hub's season calendar counts down to it - and again in the draft room before the first pick."),
        HelpEntry("Other clubs are calling.", "Their offers are on the Trades screen. Take one, work from it, or turn it down."),
        HelpEntry("How do I fill an open spot?", "Sign a free agent. During the season anyone left signs for the league minimum for one year."),
    ), goTo = Tab.MARKET, goLabel = "Open free agents"),
    HelpTopic("The offseason", listOf(
        HelpEntry("What happens after the season?", "In order: hire and fire your staff, decide your expiring contracts, free agency, the draft, then training camp and the cut to 53."),
        HelpEntry("How does free agency work?", "Tap a player to talk to him and see what he thinks of your club. Put offers on the table for the ten days, or sign him now by meeting his agent's price."),
        HelpEntry("How does the draft work?", "Draft night plays out live until you are on the clock - skip to your pick if you like. Pick a man or let your GM pick. Scout grades are opinions, and every pick is graded."),
        HelpEntry("What are the combine and interviews?", "The combine measures the top of the class in six drills; some stars sit out. You get ${com.nflsim.engine.offseason.DraftInterview.SLOTS} interviews a draft, each showing a man's character and his compatibility with your coach and scheme."),
        HelpEntry("What is the franchise tag?", "A one-year deal at a set price that keeps a player whose contract has ended from reaching free agency."),
    )),
    HelpTopic("Staff and scouting", listOf(
        HelpEntry("What do coaches do?", "They set your offensive and defensive schemes and develop your players. A head coach knows one side of the ball better, so a good coordinator on the other side matters."),
        HelpEntry("When can I change the staff?", "Each spring, before the offseason starts."),
        HelpEntry("What is scouting for?", "Point your scouts at the positions you need: their reports on those prospects are sharper."),
    ), goTo = Tab.STAFF, goLabel = "Open the staff"),
    HelpTopic("Saves and settings", listOf(
        HelpEntry("How is my game saved?", "Your dynasty saves as you play. Five save slots plus autosaves are under Settings, Saves."),
        HelpEntry("What can I change?", "The theme, vibration, crowd sound, player editing and the game's tuning, all in Settings."),
    ), goTo = Tab.SETTINGS, goLabel = "Open settings"),
)

/** Help: the tutorial, the tips switch, and every topic, each opened with a tap. */
@Composable
fun HelpScreen(onNavigate: (Tab) -> Unit, onBack: () -> Unit) {
    val c = NdTheme.colors
    val context = LocalContext.current
    var tipsOn by remember { mutableStateOf(!TourPrefs.off(context)) }
    var replayed by remember { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    ScreenList {
        item {
            Column {
                Text("Help", style = NdTheme.type.display, color = c.chalk)
                Text("How the game works, a topic at a time. Tap a topic to open it.",
                    style = NdTheme.type.body, color = c.chalkDim)
            }
        }
        item {
            SituationBlock("Learn the game") {
                PrimaryButton("Take the tutorial", { onNavigate(Tab.TUTORIAL) }, Modifier.fillMaxWidth())
                SecondaryButton("Screen tips: ${if (tipsOn) "On" else "Off"}",
                    { tipsOn = !tipsOn; TourPrefs.setOff(context, !tipsOn) },
                    Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s))
                SecondaryButton(if (replayed) "Tips will show again" else "Show every screen's tips again",
                    { TourPrefs.replay(context); tipsOn = true; replayed = true },
                    Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s), enabled = !replayed)
                SecondaryButton("Glossary of terms", { onNavigate(Tab.GLOSSARY) },
                    Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s))
            }
        }
        HELP.forEach { topic ->
            item(key = topic.title) {
                val expanded = open == topic.title
                SituationBlock(topic.title, meta = if (expanded) "−" else "+",
                    onClick = { open = if (expanded) null else topic.title }) {
                    if (!expanded) {
                        Text(topic.entries.joinToString(" · ") { it.q }, style = NdTheme.type.caption, color = c.chalkDim,
                            maxLines = 2, modifier = Modifier.semantics { stateDescription = "Collapsed" })
                    } else {
                        topic.entries.forEach { e ->
                            Column(Modifier.fillMaxWidth().padding(vertical = NdTheme.spacing.xs)) {
                                Text(e.q, style = NdTheme.type.data.copy(fontWeight = FontWeight.W600), color = c.chalk)
                                Text(e.a, style = NdTheme.type.body, color = c.chalkDim)
                            }
                        }
                        topic.goTo?.let { SecondaryButton(topic.goLabel, { onNavigate(it) },
                            Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s)) }
                    }
                }
            }
        }
        item { SecondaryButton("Back to the hub", onBack, Modifier.fillMaxWidth()) }
    }
}

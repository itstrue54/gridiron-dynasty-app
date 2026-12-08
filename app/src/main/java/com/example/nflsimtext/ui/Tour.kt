package com.example.nflsimtext.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.nflsimtext.ui.components.PrimaryButton
import com.example.nflsimtext.ui.components.SecondaryButton
import com.example.nflsimtext.ui.theme.NdTheme
import kotlinx.coroutines.delay

/**
 * The tour: the first time he opens a screen, a few tips on what it is for,
 * each one spotlighting the control it is about. Progressive disclosure - the
 * hub explains the hub, and the draft room waits until he is in the draft
 * room. Seen tips stay seen; Help can replay them or turn them off.
 */

/** Where the tips stand on this install. An app preference, not part of a save. */
object TourPrefs {
    private const val PREFS = "call_sheet"
    private const val OFF = "tour_off"
    private const val SEEN = "tour_seen_"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun off(c: Context): Boolean = prefs(c).getBoolean(OFF, false)
    fun setOff(c: Context, off: Boolean) = prefs(c).edit().putBoolean(OFF, off).apply()
    fun seen(c: Context, screen: String): Boolean = prefs(c).getBoolean(SEEN + screen, false)
    fun markSeen(c: Context, screen: String) = prefs(c).edit().putBoolean(SEEN + screen, true).apply()
    /** One screen's tips shown again on its next visit, with tips turned back on. */
    fun unsee(c: Context, screen: String) = prefs(c).edit().remove(SEEN + screen).putBoolean(OFF, false).apply()

    /** Every screen's tips shown again, from the next visit. */
    fun replay(c: Context) {
        val p = prefs(c)
        p.edit().apply { p.all.keys.filter { it.startsWith(SEEN) }.forEach { remove(it) } }.putBoolean(OFF, false).apply()
    }
}

/** One tip: the control it spotlights (null for a tip about the whole screen), and what to say. */
data class TourStep(val anchor: String?, val title: String, val text: String)

/** Anchor names, so a screen and its tips cannot drift apart by a typo. */
object TourAnchor {
    const val HUB_PLAY = "hub.play"
    const val HUB_CALL = "hub.call"
    const val BOTTOM_BAR = "bar"
    const val ROSTER_DEPTH = "roster.depth"
    const val LIVE_TAKE = "live.take"
}

/** Each screen's tips, in the order they are shown. A screen not here has none. */
val TOURS: Map<Tab, List<TourStep>> = mapOf(
    Tab.HUB to listOf(
        TourStep(TourAnchor.HUB_PLAY, "Play the week",
            "This plays every game of the week. Your coordinators call your game from your game plan, and you get the recap and box score."),
        TourStep(TourAnchor.HUB_CALL, "Or call it yourself",
            "The same week, but your game stops at each of your snaps so you pick the play."),
        TourStep(TourAnchor.BOTTOM_BAR, "Your main screens",
            "Roster, schedule, standings and the salary cap are always one tap away on this bar."),
        TourStep(null, "Everything else",
            "Scroll the hub for Needs attention, the news, and Where to go: every screen in the game, each with a line on what it is for. Help is there too."),
    ),
    Tab.ROSTER to listOf(
        TourStep(null, "Your roster",
            "Tap any player for his card: ratings as your scouts see them, his contract, and what you can do with him - release, practice squad, trade block."),
        TourStep(TourAnchor.ROSTER_DEPTH, "Who starts",
            "The depth chart decides who plays. The staff set it; move a man up to make it your call."),
    ),
    Tab.LIVE to listOf(
        TourStep(TourAnchor.LIVE_TAKE, "Your call",
            "Take your coordinator's call, or pick a formation and then a play from it. Late in a half you can spike the ball to stop the clock."),
        TourStep(null, "Hand it back any time",
            "Who calls it lets the coordinators take the offence, the defence or the rest of the game. Back does the same."),
    ),
    Tab.DEPTH to listOf(
        TourStep(null, "The depth chart",
            "Move a player to pin him and everyone above him. Anyone below the pins is the staff's to order by what they see in practice."),
    ),
    Tab.PLAN to listOf(
        TourStep(null, "Your game plan",
            "These sliders are how your coordinators call your games: how often you pass, blitz and go for it on fourth down. Set a plan for this week's opponent, or leave the staff's."),
    ),
    Tab.ATTENTION to listOf(
        TourStep(null, "What waits on you",
            "Everyone who needs a decision, grouped by what they need. Tap a player for what you can do about him right here."),
    ),
    Tab.MARKET to listOf(
        TourStep(null, "Free agents",
            "Players nobody has signed. Sign them to fill an open spot on the 53 or the practice squad - they cost cap room, so check the salary cap first."),
    ),
    Tab.TRADES to listOf(
        TourStep(null, "Trades",
            "Offer players and picks to any club until the deadline. Clubs call with their own offers too: take one, work from it, or turn it down."),
    ),
    Tab.OFFSEASON to listOf(
        TourStep(null, "The salary cap",
            "What every contract costs this year and what room you have. Release a man and his guaranteed money still counts - that is dead money."),
    ),
    Tab.DRAFT to listOf(
        TourStep(null, "Draft night",
            "Every pick before yours plays out live: the podium, an analyst who agrees or disagrees, and a crowd that cheers or boos. Skip to your pick any time, and turn the voice on or off."),
        TourStep(null, "Know who you are drafting",
            "Scout grades are your scouts' opinions, not the truth. The Combine tab has everyone's numbers; open a prospect to interview him and learn how compatible he is with your coach and scheme."),
    ),
    Tab.FREE_AGENCY to listOf(
        TourStep(null, "The free agent market",
            "Tap a player to talk to him. His mood says what he thinks of your club - your scheme, your record - and how much that is worth against other clubs' money."),
        TourStep(null, "Making offers",
            "Put offers on the table and open the market, or sign a man now by meeting his agent's price. Filter to the players who would start for you."),
    ),
    Tab.CONTRACTS to listOf(
        TourStep(null, "Your expiring contracts",
            "Re-sign, tag or let go each player whose deal has run out. Anyone you let go reaches free agency, where other clubs can bid."),
    ),
    Tab.STAFF to listOf(
        TourStep(null, "Your staff",
            "Your coaches set the schemes and develop the players. Each spring you can hire and fire; a coordinator brings his own scheme."),
    ),
)

/** The tips a screen can show now: those about the whole screen, and those whose control is on screen. */
fun tourSteps(tab: Tab, onScreen: Set<String>): List<TourStep> =
    TOURS[tab].orEmpty().filter { it.anchor == null || it.anchor in onScreen }

/** Where each spotlightable control sits, in the app window's coordinates. */
class TourRegistry {
    val anchors = mutableStateMapOf<String, Rect>()
}

val LocalTour = staticCompositionLocalOf { TourRegistry() }

/** Marks a control the tour can spotlight. */
fun Modifier.tourAnchor(id: String): Modifier = composed {
    val tour = LocalTour.current
    DisposableEffect(id) { onDispose { tour.anchors.remove(id) } }
    onGloballyPositioned { tour.anchors[id] = it.boundsInRoot() }
}

/**
 * Over the whole app: on a screen with tips he has not seen, once it has
 * settled, the screen dims and each tip in turn spotlights its control.
 */
@Composable
fun TourOverlay(tab: Tab, enabled: Boolean, registry: TourRegistry) {
    val context = LocalContext.current
    var showing by remember { mutableStateOf<List<TourStep>?>(null) }
    var index by remember { mutableStateOf(0) }
    var origin by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(tab, enabled) {
        showing = null
        if (!enabled || TourPrefs.off(context) || TourPrefs.seen(context, tab.name) || TOURS[tab] == null) return@LaunchedEffect
        // A new player's first hub has the welcome card to read first; the hub's tips wait for his next visit.
        if (tab == Tab.HUB && !WelcomeStore.seen(context)) return@LaunchedEffect
        // Let the screen lay out first, so its controls have reported where they are.
        delay(700)
        val steps = tourSteps(tab, registry.anchors.keys)
        if (steps.isNotEmpty()) { index = 0; showing = steps; TourPrefs.markSeen(context, tab.name) }
    }

    val steps = showing ?: return
    val step = steps[index]
    val close: () -> Unit = { showing = null }
    val next: () -> Unit = { if (index < steps.lastIndex) index++ else showing = null }
    BackHandler { close() }

    BoxWithConstraints(
        Modifier.fillMaxSize()
            .onGloballyPositioned { origin = it.boundsInRoot().topLeft }
            // The dimmed screen takes every tap: one moves the tour on.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { next() },
    ) {
        val density = LocalDensity.current
        val pad = with(density) { 8.dp.toPx() }
        val target = step.anchor?.let { registry.anchors[it] }?.translate(-origin)?.inflate(pad)
        val accent = NdTheme.colors.accent
        Canvas(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
            drawRect(Color.Black.copy(alpha = 0.72f))
            if (target != null) {
                val r = CornerRadius(pad, pad)
                drawRoundRect(Color.Black, target.topLeft, Size(target.width, target.height), r, blendMode = BlendMode.Clear)
                drawRoundRect(accent, target.topLeft, Size(target.width, target.height), r, style = Stroke(width = pad / 3))
            }
        }
        val heightPx = with(density) { maxHeight.toPx() }
        val widthPx = with(density) { maxWidth.toPx() }
        val card = Modifier.padding(horizontal = 16.dp).widthIn(max = 480.dp).fillMaxWidth()
        when (tourCardPlace(target?.top, target?.bottom, target?.right, heightPx, widthPx)) {
            TourCardPlace.CENTER -> TourCard(step, index, steps.size, next, close, context, card.align(Alignment.Center))
            TourCardPlace.BESIDE -> TourCard(step, index, steps.size, next, close, context,
                Modifier.align(Alignment.CenterStart)
                    .padding(start = with(density) { target!!.right.toDp() } + 16.dp, end = 16.dp)
                    .widthIn(max = 480.dp).fillMaxWidth())
            TourCardPlace.BELOW -> TourCard(step, index, steps.size, next, close, context,
                card.align(Alignment.TopCenter).offset { IntOffset(0, (target!!.bottom + pad).toInt()) })
            TourCardPlace.ABOVE -> TourCard(step, index, steps.size, next, close, context,
                card.align(Alignment.BottomCenter).offset { IntOffset(0, -(heightPx - target!!.top + pad).toInt()) })
        }
    }
}

/** Where a tip's card goes, relative to the control it spotlights. */
enum class TourCardPlace { CENTER, BESIDE, BELOW, ABOVE }

/**
 * Centred for a tip about the screen; beside a narrow control that runs most
 * of the screen's height (the side rail on a wide screen), since neither under
 * nor over it has room; under a control in the top half, over one in the bottom.
 */
fun tourCardPlace(top: Float?, bottom: Float?, right: Float?, height: Float, width: Float): TourCardPlace = when {
    top == null || bottom == null || right == null -> TourCardPlace.CENTER
    bottom - top > height / 2 && right < width / 3 -> TourCardPlace.BESIDE
    bottom - top > height / 2 -> TourCardPlace.CENTER
    (top + bottom) / 2 < height / 2 -> TourCardPlace.BELOW
    else -> TourCardPlace.ABOVE
}

@Composable
private fun TourCard(
    step: TourStep, index: Int, total: Int,
    next: () -> Unit, close: () -> Unit, context: Context, modifier: Modifier,
) {
    val c = NdTheme.colors
    Column(
        modifier
            .background(c.turfRaised, NdTheme.shapes.block)
            .border(1.dp, c.accent, NdTheme.shapes.block)
            // Taps on the card itself are its buttons', not the scrim's.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .padding(NdTheme.spacing.l)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(if (total > 1) "TIP ${index + 1} OF $total" else "TIP", style = NdTheme.type.label, color = c.chalkDim)
        Text(step.title, style = NdTheme.type.headline, color = c.chalk, modifier = Modifier.padding(top = NdTheme.spacing.xs))
        Text(step.text, style = NdTheme.type.body, color = c.chalk, modifier = Modifier.padding(top = NdTheme.spacing.s))
        Row(Modifier.fillMaxWidth().padding(top = NdTheme.spacing.m)) {
            SecondaryButton("No more tips", { TourPrefs.setOff(context, true); close() }, Modifier.weight(1f))
            Spacer(Modifier.padding(start = NdTheme.spacing.s))
            PrimaryButton(if (index < total - 1) "Next" else "Got it", next, Modifier.weight(1f))
        }
    }
}

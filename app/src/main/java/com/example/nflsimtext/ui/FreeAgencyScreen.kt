package com.example.nflsimtext.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import com.nflsim.engine.offseason.FreeAgency
import com.nflsim.engine.offseason.FreeAgencyPause
import com.nflsim.engine.offseason.FreeAgentTalk
import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.ratings.SchemeFitGrade
import com.nflsim.engine.ratings.schemeFit
import com.nflsim.engine.ratings.overall
import com.nflsim.engine.season.Dynasty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Free agency (SPEC 7 phase 7), the club's own offers. The market is one
 * list: tap a man to talk to him, see what he thinks of the club, and put an
 * offer on the table. An offer stands for all ten days against every other
 * club's, and a man takes the most appealing package that clears his asking
 * price - money first, but he notices who wins and who runs his kind of
 * scheme, which is what he says on the phone - and asks a little less each
 * day he waits.
 */
@Composable
fun FreeAgencyScreen(
    dynasty: Dynasty,
    store: DynastyStore,
    scope: CoroutineScope,
    onDraft: () -> Unit,
    onBack: () -> Unit,
) {
    val c = NdTheme.colors
    val pause = store.freeAgency
    if (pause == null) {
        Column(Modifier.padding(NdTheme.spacing.xl)) {
            Text("Free agency has not opened.", style = NdTheme.type.title, color = c.chalk)
            Text(
                "It opens in the offseason, after you decide your expiring contracts. " +
                    "During the season, unsigned players are under Free agents on the hub.",
                style = NdTheme.type.body, color = c.chalkDim,
            )
            SecondaryButton("Back to the hub", onBack, Modifier.padding(top = NdTheme.spacing.m))
        }
        return
    }
    // Keyed to the dynasty, not the pause: talking to an agent makes a new
    // pause, and the offers on the table should survive it.
    val offers = remember(dynasty) { mutableStateMapOf<Int, FreeAgency.Offer>() }
    // How far to match each transition-tagged man's offer sheet; the suggestion until changed.
    val matches = remember(dynasty) { mutableStateMapOf<Int, Int>() }
    // What each man has been asked, in the order asked.
    val talked = remember(dynasty) { mutableStateMapOf<Int, List<FreeAgentTalk.Topic>>() }
    // A man signed before the market opens is no longer anyone to bid on.
    val onMarket = pause.candidates.map { it.player.id.v }.toSet()
    LaunchedEffect(onMarket) { offers.keys.filter { it !in onMarket }.forEach { offers.remove(it) } }
    var position by remember { mutableStateOf(ALL) }
    var who by remember { mutableStateOf(EVERYONE) }
    val committed = offers.values.sumOf { it.annual }
    val offence = SchemeCatalog.tuned(dynasty.team.offenseScheme, dynasty.league.tuning)
    val defence = SchemeCatalog.tuned(dynasty.team.defenseScheme, dynasty.league.tuning)
    fun scheme(p: com.nflsim.engine.model.Player) = if (p.position.isOffense) offence else defence
    fun go(list: List<FreeAgency.Offer>?) {
        scope.launch { store.runFreeAgency(list, matches.toMap()); if (store.draftRoom != null) onDraft() }
    }
    // What each man thinks of the club: worked out once a market.
    val reads = remember(pause.candidates) { mutableStateMapOf<Int, FreeAgentTalk.Read>() }
    fun read(cand: FreeAgencyPause.Candidate) = reads.getOrPut(cand.player.id.v) { pause.interest(cand) }
    val starts = remember(pause.candidates) { mutableStateMapOf<Int, Boolean>() }
    fun startsHere(cand: FreeAgencyPause.Candidate) = starts.getOrPut(cand.player.id.v) { pause.situation(cand).starts }

    val shown = pause.candidates
        .filter { com.example.nflsimtext.ui.components.PositionFilter.shows(position, it.player) }
        .filter {
            when (who) {
                STARTERS -> startsHere(it)
                INTERESTED -> read(it).interest.let { i -> i == FreeAgentTalk.Interest.KEEN || i == FreeAgentTalk.Interest.OPEN }
                OFFERED -> it.player.id.v in offers
                else -> true
            }
        }
        .take(SHOWN)
    val abbrev = dynasty.league.teams.associate { it.id to it.abbrev }

    // A man's card, over the market; the offers wait underneath.
    var card by remember { mutableStateOf<Int?>(null) }
    // The man whose sheet is open: talk, interest and offer.
    var open by remember { mutableStateOf<Int?>(null) }
    androidx.activity.compose.BackHandler(enabled = card != null) { card = null }
    card?.let { id ->
        val cand = pause.candidates.firstOrNull { it.player.id.v == id }
        if (cand != null) {
            PlayerCardScreen(
                dynasty, id, players = mapOf(id to cand.player), backLabel = "Back to free agency",
                readAs = lensOf(dynasty, cand.player, cand.from),
            ) { card = null }
            return
        }
        card = null
    }
    val cut = (FreeAgency.dailyCut(dynasty.league.tuning.ai) * 100).toInt()

    ScreenList {
        item {
            Column {
                Text("Free agency", style = NdTheme.type.display, color = c.chalk)
                Text(
                    "Tap a player to talk to him and make an offer. Offers stand for all ten days against " +
                        "every other club's; asking prices fall about $cut% a day, so waiting can land a bargain " +
                        "- or lose him to a contender.",
                    style = NdTheme.type.body, color = c.chalkDim,
                )
            }
        }

        item {
            SituationBlock(
                "Your offers", meta = "${offers.size}",
                situation = if (committed > pause.capSpace) Situation.RED_ZONE else Situation.NORMAL,
            ) {
                Text(
                    "${dealMoney(pause.capSpace)} of room, ${pause.roster.size} on the roster. " +
                        if (offers.isEmpty()) "No offers yet."
                        else "Offers come to ${dealMoney(committed)} a year; any that no longer fit once others sign are withdrawn.",
                    style = NdTheme.type.data, color = c.chalk,
                )
                offers.values.forEach { o ->
                    val man = pause.candidates.firstOrNull { it.player.id.v == o.player }?.player ?: return@forEach
                    Text(
                        "${man.position.label} ${man.name}: ${o.years} ${if (o.years == 1) "year" else "years"} at ${dealMoney(o.annual)} ›",
                        style = NdTheme.type.caption, color = c.chalkDim,
                        modifier = Modifier.padding(top = NdTheme.spacing.xs).clickableRow("Open ${man.name}") { open = o.player },
                    )
                }
                FlowRow(
                    Modifier.padding(top = NdTheme.spacing.s),
                    horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                    verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                ) {
                    PrimaryButton(
                        if (offers.isEmpty()) "Open free agency with no offers" else "Open free agency",
                        { go(offers.values.toList()) }, enabled = !store.busy,
                    )
                    SecondaryButton("Let the front office bid", { go(null) }, enabled = !store.busy)
                }
            }
        }

        if (pause.tagged.isNotEmpty()) {
            item {
                SituationBlock("Your transition tags", meta = "${pause.tagged.size}") {
                    Text(
                        "Another club may make him an offer sheet; you can match it and keep him. Say now how far " +
                            "you would go. Hand free agency to the front office and it matches whatever fits.",
                        style = NdTheme.type.body, color = c.chalkDim,
                    )
                    pause.tagged.forEach { t ->
                        val man = t.candidate.player
                        val id = man.id.v
                        val chosen = matches[id] ?: t.advice.upTo
                        Text(
                            "${man.position.label} ${man.name}, worth ${dealMoney(t.candidate.market)} a year",
                            style = NdTheme.type.data, color = c.chalk,
                            modifier = Modifier.padding(top = NdTheme.spacing.s),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                            verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                        ) {
                            t.options.forEach { o -> Chip(o.label, chosen == o.upTo) { matches[id] = o.upTo } }
                        }
                        Text("Best: ${t.advice.label}", style = NdTheme.type.caption, color = c.chalk)
                        Text(t.why, style = NdTheme.type.caption, color = c.chalkDim)
                    }
                }
            }
        }

        store.message?.let { note ->
            item {
                SituationBlock("Signed", situation = Situation.THIRD_DOWN) {
                    Text(note, style = NdTheme.type.body, color = c.chalk)
                    SecondaryButton("Clear", { store.dismissMessage() }, Modifier.padding(top = NdTheme.spacing.s))
                }
            }
        }

        item {
            SituationBlock("The market", meta = "${pause.candidates.size} unsigned") {
                FilterChipRow(WHO, who, { who = it })
                com.example.nflsimtext.ui.components.PositionFilterRow(pause.candidates.map { it.player }, position,
                    { position = it }, Modifier.padding(vertical = NdTheme.spacing.s))
                if (shown.isEmpty()) {
                    Text("Nobody here. Try another filter.", style = NdTheme.type.body, color = c.chalk)
                } else {
                    DataTable(
                        columns = listOf(
                            ColumnSpec("Pos", 0.7f), ColumnSpec("Player", 2.0f), ColumnSpec("Age", 0.6f, numeric = true),
                            ColumnSpec("Ovr", 1.1f, numeric = true, tier = true), ColumnSpec("Fit", 0.5f, numeric = true),
                            ColumnSpec("Asks", 1.2f, numeric = true), ColumnSpec("Mood", 1.3f),
                        ),
                        rows = shown.map { cand ->
                            val p = cand.player
                            RowData(
                                listOf(
                                    p.position.label, p.name, "${p.age(pause.year)}",
                                    // Only the user's own expiring men read as his staff knows them (SPEC 4.6).
                                    lensOf(dynasty, p, cand.from).view(overall(p, scheme(p))).text,
                                    SchemeFitGrade.letter(schemeFit(p, scheme(p))),
                                    shortMoney(cand.opening),
                                    read(cand).interest.label,
                                ),
                                highlight = p.id.v in offers,
                                onClick = { open = p.id.v },
                            )
                        },
                    )
                }
                Text(
                    "Showing up to $SHOWN, most valuable first. Highlighted: you have an offer on him. " +
                        "Mood is what he thinks of your club - your scheme, your record, and whether he played here.",
                    style = NdTheme.type.caption, color = c.chalkDim,
                    modifier = Modifier.padding(top = NdTheme.spacing.s),
                )
            }
        }
        item { SecondaryButton("Back to the hub", onBack, Modifier.fillMaxWidth()) }
    }

    open?.let { id -> pause.candidates.firstOrNull { it.player.id.v == id } }?.let { cand ->
        FreeAgentSheet(
            dynasty, pause, cand, scheme(cand.player), read(cand),
            offer = offers[cand.player.id.v],
            onOffer = { o -> if (o == null) offers.remove(cand.player.id.v) else offers[cand.player.id.v] = o },
            asked = talked[cand.player.id.v].orEmpty(),
            onAsk = { topic -> talked[cand.player.id.v] = talked[cand.player.id.v].orEmpty() + topic },
            reply = store.agentReply?.takeIf { it.first == cand.player.id.v }?.second,
            onNegotiate = { annual, years -> store.negotiate(cand.player.id.v, annual, years) },
            busy = store.busy,
            lastClub = cand.from?.let { abbrev[it] },
            onCard = { open = null; card = cand.player.id.v },
            onClose = { open = null },
        )
    }
}

/**
 * One free agent: what he thinks of the club and why, a conversation with
 * him, and the offer - on the table for the auction, or to his agent now.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FreeAgentSheet(
    dynasty: Dynasty,
    pause: FreeAgencyPause,
    cand: FreeAgencyPause.Candidate,
    scheme: com.nflsim.engine.ratings.Scheme,
    read: FreeAgentTalk.Read,
    offer: FreeAgency.Offer?,
    onOffer: (FreeAgency.Offer?) -> Unit,
    asked: List<FreeAgentTalk.Topic>,
    onAsk: (FreeAgentTalk.Topic) -> Unit,
    reply: String?,
    onNegotiate: (Int, Int) -> Unit,
    busy: Boolean,
    lastClub: String?,
    onCard: () -> Unit,
    onClose: () -> Unit,
) {
    val c = NdTheme.colors
    val p = cand.player
    val id = p.id.v
    val age = p.age(pause.year)
    val tall = (LocalConfiguration.current.screenHeightDp * 0.72f).dp
    val advice = pause.advice(cand)
    val defaultYears = if (age > dynasty.league.tuning.ai.payThroughAge) 1 else cand.years
    com.example.nflsimtext.ui.components.ActionDialog("${p.position.label} ${p.name}", onDismiss = onClose) {
        Column(Modifier.heightIn(max = tall).verticalScroll(rememberScrollState())) {
            Text(
                "Age $age" + (lastClub?.let { ", last with $it" } ?: "") + ". " +
                    "Your read: ${lensOf(dynasty, p, cand.from).view(overall(p, scheme)).text}, " +
                    "fit ${SchemeFitGrade.letter(schemeFit(p, scheme))} in your ${scheme.name}. " +
                    "Worth ${dealMoney(cand.market)} a year; asks ${dealMoney(cand.opening)} to start.",
                style = NdTheme.type.body, color = c.chalk,
            )
            Row(Modifier.padding(top = NdTheme.spacing.s), verticalAlignment = Alignment.CenterVertically) {
                Text("His interest in you", style = NdTheme.type.label, color = c.chalkDim, modifier = Modifier.weight(1f))
                StatusTag(read.interest.label, interestTone(read.interest))
            }
            Text(interestLine(read), style = NdTheme.type.caption, color = c.chalkDim)

            Text("TALK TO HIM", style = NdTheme.type.label, color = c.chalkDim,
                modifier = Modifier.padding(top = NdTheme.spacing.m))
            asked.forEach { topic ->
                val ex = pause.ask(cand, topic)
                Text("You: ${ex.question}", style = NdTheme.type.caption, color = c.chalkDim,
                    modifier = Modifier.padding(top = NdTheme.spacing.xs))
                Text("“${ex.answer}”", style = NdTheme.type.body, color = c.chalk)
            }
            val left = FreeAgentTalk.Topic.entries.filter { it !in asked }
            if (left.isNotEmpty()) {
                Column(Modifier.padding(top = NdTheme.spacing.xs), verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.xs)) {
                    left.forEach { topic ->
                        SecondaryButton(pause.ask(cand, topic).question, { onAsk(topic) }, Modifier.fillMaxWidth())
                    }
                }
            }

            Text("YOUR OFFER", style = NdTheme.type.label, color = c.chalkDim,
                modifier = Modifier.padding(top = NdTheme.spacing.m))
            Text("Best: ${advice.headline}", style = NdTheme.type.data, color = c.chalk)
            Text(advice.why, style = NdTheme.type.caption, color = c.chalkDim)
            FlowRow(
                Modifier.padding(top = NdTheme.spacing.s),
                horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
            ) {
                Chip("No offer", offer == null) { onOffer(null) }
                OFFER_SHARES.forEach { (share, label) ->
                    val annual = (cand.market * share).toInt().coerceAtLeast(FreeAgencyPause.MIN_OFFER)
                    Chip("$label ${dealMoney(annual)}", offer?.annual == annual) {
                        onOffer(FreeAgency.Offer(id, annual, offer?.years ?: defaultYears))
                    }
                }
            }
            offer?.let { o ->
                FlowRow(
                    Modifier.padding(top = NdTheme.spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                    verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                ) {
                    (1..com.nflsim.engine.offseason.ContractOptions.MAX_YEARS).forEach { y ->
                        Chip("${y}y", o.years == y) { onOffer(o.copy(years = y)) }
                    }
                }
            }

            // Haggling: an offer to his agent now, before anyone else can bid.
            val talksLeft = pause.talksLeft(id)
            Text("OR SIGN HIM NOW", style = NdTheme.type.label, color = c.chalkDim,
                modifier = Modifier.padding(top = NdTheme.spacing.m))
            reply?.let { Text(it, style = NdTheme.type.body, color = c.chalk) }
            Text(
                if (talksLeft == 0) "His agent is done talking: it is the market or nothing."
                else "Make his agent an offer before the market opens. He signs on the spot if it clears what he " +
                    "will take; if not, you learn his floor. $talksLeft ${if (talksLeft == 1) "offer" else "offers"} left.",
                style = NdTheme.type.caption, color = c.chalkDim,
            )
            if (talksLeft > 0) {
                FlowRow(
                    Modifier.padding(top = NdTheme.spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                    verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                ) {
                    TALK_SHARES.forEach { share ->
                        val annual = (cand.market * share).toInt()
                        SecondaryButton("Offer ${dealMoney(annual)} now", { onNegotiate(annual, offer?.years ?: defaultYears) },
                            enabled = !busy)
                    }
                }
            }
        }
        FlowRow(
            Modifier.padding(top = NdTheme.spacing.s),
            horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
            verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
        ) {
            PrimaryButton("Done", onClose)
            SecondaryButton("See his card", onCard)
        }
    }
}

/** Money for a narrow column: $66M, $4.2M, $840k. */
internal fun shortMoney(thousands: Int): String = when {
    thousands >= 10_000 -> "$${(thousands / 1000f).roundToInt()}M"
    thousands >= 1_000 -> "$${(thousands / 100f).roundToInt() / 10f}M"
    else -> "$${thousands}k"
}

/** What his interest means for an offer, in a line. */
internal fun interestLine(read: FreeAgentTalk.Read): String {
    val pct = (abs(read.edge) * 100).roundToInt()
    return when {
        pct == 0 -> "You are an ordinary club to him: the money will decide it."
        read.edge > 0 -> "Another club would have to pay about $pct% more than you to win him."
        else -> "You would have to pay about $pct% more than an ordinary club to win him."
    }
}

private fun interestTone(i: FreeAgentTalk.Interest): TagTone = when (i) {
    FreeAgentTalk.Interest.KEEN -> TagTone.INFO
    FreeAgentTalk.Interest.OPEN -> TagTone.NEUTRAL
    FreeAgentTalk.Interest.LUKEWARM -> TagTone.CAUTION
    FreeAgentTalk.Interest.COLD -> TagTone.URGENT
}

/** A line of text that opens something when tapped. */
private fun Modifier.clickableRow(label: String, onClick: () -> Unit): Modifier =
    clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = label, onClick = onClick)

/** Offers to an agent before the market, as shares of what the man is worth. */
private val TALK_SHARES = listOf(0.95f, 1.0f, 1.1f)

/** The offers a club puts on the table, as shares of what the man is worth. */
private val OFFER_SHARES = listOf(0.9f to "Under", 1.0f to "Market", 1.15f to "Over")

private const val ALL = "All"
private const val SHOWN = 60

/** Who the market list shows. */
private const val EVERYONE = "Everyone"
private const val STARTERS = "Would start"
private const val INTERESTED = "Interested"
private const val OFFERED = "My offers"
private val WHO = listOf(EVERYONE, STARTERS, INTERESTED, OFFERED)

package com.example.nflsimtext.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.example.nflsimtext.ui.components.ActionDialog
import com.example.nflsimtext.ui.components.PrimaryButton
import com.example.nflsimtext.ui.components.SecondaryButton
import com.example.nflsimtext.ui.components.Situation
import com.example.nflsimtext.ui.components.SituationBlock
import com.example.nflsimtext.ui.components.StatusTag
import com.example.nflsimtext.ui.components.TagTone
import com.example.nflsimtext.ui.theme.NdTheme
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.PlayerStatus
import com.nflsim.engine.season.ContractDisputes
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyPhase
import com.nflsim.engine.season.InjuredReserve
import com.nflsim.engine.season.PracticeSquads
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Why a man is on the list, which decides the group he is in and what the list offers to do. */
internal enum class AttentionKind { RESERVE_CALL, HURT, DEMAND, EXPIRING }

/** One man and, in a line, what about him needs an answer. */
internal data class AttentionItem(val player: Player, val detail: String, val urgent: Boolean = false)

internal data class AttentionGroup(val kind: AttentionKind, val title: String, val about: String, val items: List<AttentionItem>)

/**
 * Everything on the user's club that waits on him, grouped by what it needs:
 * reserve calls the rules will make for him if he does not, men hurt, men
 * asking for a new deal, and contracts that run out after the season. A man
 * in a reserve call is not listed again as hurt. Empty groups are left out.
 */
internal fun needsAttention(dynasty: Dynasty): List<AttentionGroup> {
    val league = dynasty.league
    val team = dynasty.team
    val roster = league.roster(team.id)
    val ir = InjuredReserve
    val inSeason = dynasty.phase == DynastyPhase.REGULAR_SEASON

    // The same calls the hub raises (Screens.kt): a designated man's last week, and a healed man waiting for a designation.
    val calls = if (!inSeason) emptyList() else roster.filter {
        ir.onReserve(it) && it.id.v !in dynasty.staffInjuryCalls && !dynasty.frontOfficeRoster
    }
    val closing = calls.filter { ir.designated(it) && it.returnWindow == 0 }
    val waiting = calls.filter {
        it.status == PlayerStatus.IR && !it.seasonEnding && it.returnWindow == null && it.injuryWeeks == 0 &&
            it.reserveGames >= ir.MIN_GAMES && ir.designateRefusal(league, team.id, it) == null
    }
    val reserve = closing.map { AttentionItem(it, "Last week to activate him, or his season is over", urgent = true) } +
        waiting.map { AttentionItem(it, "Healthy: designate him to return (${ir.designationsLeft(league, team.id)} of ${ir.DESIGNATIONS} left)") }
    val inCall = reserve.map { it.player.id }.toSet()

    val hurt = roster.filter { it.injuryWeeks > 0 && it.id !in inCall }
        .sortedByDescending { it.injuryWeeks }
        .map { p ->
            val where = if (ir.onReserve(p)) ", ${ir.listName(p)}" else ", on the 53"
            AttentionItem(p, injuryLabel(p.injuryWeeks, dynasty) + where, urgent = p.injuryWeeks > 4 && !ir.onReserve(p))
        }

    val demands = ContractDisputes.pending(league, team.id, dynasty.playerStats).map {
        AttentionItem(it.player, "Wants ${capMoney(it.market)} a year for ${it.years} ${if (it.years == 1) "year" else "years"}" +
            " (paid ${capMoney(it.paid)})", urgent = true)
    }
    val asking = demands.map { it.player.id }.toSet()

    val expiring = roster.filter { p ->
        p.id !in asking && (p.contract?.let { it.signedYear + it.years - 1 <= dynasty.year } ?: false)
    }.sortedByDescending { yearPay(it, dynasty.year) }
        .map { AttentionItem(it, "Contract ends after ${dynasty.year}: ${capMoney(yearPay(it, dynasty.year))} this year") }

    return listOf(
        AttentionGroup(AttentionKind.RESERVE_CALL, "Injured reserve calls",
            "The rules decide these for you if you don't.", reserve),
        AttentionGroup(AttentionKind.HURT, "Hurt", "Sitting out. Put a long injury on reserve to free his spot.", hurt),
        AttentionGroup(AttentionKind.DEMAND, "Asking for a new contract",
            "Every week you leave a demand unanswered costs him morale.", demands),
        AttentionGroup(AttentionKind.EXPIRING, "Contracts ending after the season",
            "You decide whether to keep them when the offseason starts.", expiring),
    ).filter { it.items.isNotEmpty() }
}

/** This season's base salary on his deal, in thousands. */
private fun yearPay(p: Player, year: Int): Int = p.contract?.let { c ->
    c.baseSalary.getOrNull((year - c.signedYear).coerceIn(0, c.baseSalary.lastIndex)) ?: 0
} ?: 0

/**
 * The hub's Needs attention, opened up: each man by what he needs, and a tap
 * on one offers what can be done about him - the reserve moves themselves,
 * or the screen where the rest of it is done.
 */
@Composable
fun NeedsAttentionScreen(
    dynasty: Dynasty,
    store: DynastyStore,
    scope: CoroutineScope,
    onNavigate: (Tab) -> Unit,
    onPlayer: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val c = NdTheme.colors
    val groups = needsAttention(dynasty)
    val squadShort = PracticeSquads.SIZE - dynasty.team.practiceSquad.size
    var asking by remember { mutableStateOf<Pair<AttentionKind, AttentionItem>?>(null) }

    ScreenList {
        item {
            Column {
                Text("Needs attention", style = NdTheme.type.display, color = c.chalk)
                Text(
                    if (groups.isEmpty() && squadShort <= 0) "Nothing is waiting on you. Your roster is in order."
                    else "Everything on your club that waits on you. Tap a player to see what you can do.",
                    style = NdTheme.type.body, color = c.chalkDim,
                )
            }
        }
        store.message?.let { note ->
            item {
                SituationBlock("Done", situation = Situation.THIRD_DOWN) {
                    Text(note, style = NdTheme.type.body, color = c.chalk)
                    SecondaryButton("Clear", { store.dismissMessage() }, Modifier.padding(top = NdTheme.spacing.s))
                }
            }
        }
        groups.forEach { g ->
            item {
                SituationBlock(
                    g.title,
                    meta = "${g.items.size}",
                    situation = if (g.items.any { it.urgent }) Situation.RED_ZONE else Situation.NORMAL,
                ) {
                    Text(g.about, style = NdTheme.type.caption, color = c.chalkDim,
                        modifier = Modifier.padding(bottom = NdTheme.spacing.xs))
                    g.items.forEach { item -> AttentionRow(item) { asking = g.kind to item } }
                }
            }
        }
        if (squadShort > 0) {
            item {
                SituationBlock("Practice squad", meta = "${dynasty.team.practiceSquad.size} of ${PracticeSquads.SIZE}") {
                    Text("$squadShort ${if (squadShort == 1) "place is" else "places are"} open. Sign players to it in Free agents.",
                        style = NdTheme.type.body, color = c.chalkDim)
                    SecondaryButton("Go to Free agents", { onNavigate(Tab.MARKET) }, Modifier.padding(top = NdTheme.spacing.s))
                }
            }
        }
        item { SecondaryButton("Back to the hub", onBack, Modifier.fillMaxWidth()) }
    }

    asking?.let { (kind, item) ->
        // Read him afresh: a move made from this dialog changes him, and the dialog closes on it.
        val p = dynasty.league.playersById[item.player.id] ?: item.player
        PlayerActions(dynasty, store, scope, kind, p, item.detail,
            onDone = { asking = null },
            go = { tab -> asking = null; onNavigate(tab) },
            card = { asking = null; onPlayer(p.id.v) })
    }
}

@Composable
private fun AttentionRow(item: AttentionItem, onClick: () -> Unit) {
    val c = NdTheme.colors
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = "What to do about ${item.player.name}", onClick = onClick)
            .padding(vertical = NdTheme.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${item.player.position.label} ${item.player.name}", style = NdTheme.type.data, color = c.pylonText)
            Text(item.detail, style = NdTheme.type.caption, color = c.chalkDim)
        }
        if (item.urgent) StatusTag("Act now", TagTone.URGENT, Modifier.padding(start = NdTheme.spacing.s))
        Text("›", style = NdTheme.type.headline, color = c.chalkDim, modifier = Modifier.padding(start = NdTheme.spacing.s))
    }
}

/** What can be done about one man, by why he is on the list. */
@Composable
private fun PlayerActions(
    dynasty: Dynasty,
    store: DynastyStore,
    scope: CoroutineScope,
    kind: AttentionKind,
    p: Player,
    detail: String,
    onDone: () -> Unit,
    go: (Tab) -> Unit,
    card: () -> Unit,
) {
    val c = NdTheme.colors
    val ir = InjuredReserve
    ActionDialog("${p.position.label} ${p.name}", onDismiss = onDone,
        situation = if (kind == AttentionKind.RESERVE_CALL || kind == AttentionKind.DEMAND) Situation.RED_ZONE else Situation.NORMAL) {
        Text(detail + ".", style = NdTheme.type.body, color = c.chalk)

        // The reserve moves themselves, as his card offers them (SPEC 6.1), when he is hurt or on reserve.
        if (kind == AttentionKind.RESERVE_CALL || kind == AttentionKind.HURT) {
            val staffs = p.id.v in dynasty.staffInjuryCalls || dynasty.frontOfficeRoster
            ir.options(dynasty.league, dynasty.userTeamId, p, dynasty.weeksLeft)
                .filter { it.move != InjuredReserve.Move.STAFF }
                .forEach { o ->
                    val label = when (o.move) {
                        InjuredReserve.Move.PLACE_ON_IR -> "Place on injured reserve"
                        InjuredReserve.Move.DESIGNATE -> "Designate to return"
                        InjuredReserve.Move.ACTIVATE -> "Activate to the 53"
                        else -> "Rule him out for the season"
                    } + if (o.suggested) " (staff's pick)" else ""
                    val action: suspend () -> Unit = when (o.move) {
                        InjuredReserve.Move.PLACE_ON_IR -> { { store.placeOnReserve(p.id.v) } }
                        InjuredReserve.Move.DESIGNATE -> { { store.designateToReturn(p.id.v) } }
                        InjuredReserve.Move.ACTIVATE -> { { store.activateFromReserve(p.id.v) } }
                        else -> { { store.endSeason(p.id.v) } }
                    }
                    val enabled = o.refusal == null && !store.busy && !staffs
                    val run = { scope.launch { action(); onDone() }; Unit }
                    val m = Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s)
                    if (o.suggested) PrimaryButton(label, run, m, enabled = enabled) else SecondaryButton(label, run, m, enabled = enabled)
                    o.refusal?.let { Text(it, style = NdTheme.type.caption, color = c.chalkDim) }
                }
            if (!dynasty.frontOfficeRoster) SecondaryButton(
                if (staffs) "Take the call back from the staff" else "Let the staff decide him",
                { scope.launch { store.setStaffInjuryCall(p.id.v, !staffs); onDone() } },
                Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s), enabled = !store.busy)
        }

        val m = Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s)
        when (kind) {
            AttentionKind.DEMAND -> PrimaryButton("Answer his demand", { go(Tab.DEMANDS) }, m)
            AttentionKind.EXPIRING -> SecondaryButton("See the salary cap", { go(Tab.OFFSEASON) }, m)
            AttentionKind.HURT, AttentionKind.RESERVE_CALL -> {
                SecondaryButton("Set the depth chart without him", { go(Tab.DEPTH) }, m)
                SecondaryButton("Find a replacement in Free agents", { go(Tab.MARKET) }, m)
            }
        }
        SecondaryButton("Open his player card", card, m)
        Text("His card has the rest: release him, put him on the trade block, restructure his deal.",
            style = NdTheme.type.caption, color = c.chalkDim, modifier = Modifier.padding(top = NdTheme.spacing.xs))
        SecondaryButton("Close", onDone, m)
    }
}

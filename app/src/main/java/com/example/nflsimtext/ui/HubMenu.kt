package com.example.nflsimtext.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.nflsimtext.ui.components.STACK_FONT_SCALE
import com.example.nflsimtext.ui.components.StatusTag
import com.example.nflsimtext.ui.components.TagTone
import com.example.nflsimtext.ui.theme.NdTheme
import com.nflsim.engine.season.Dynasty

/** One place the hub can take him: what it is called, what it is for, and a count when something waits there. */
internal data class HubDestination(val title: String, val detail: String, val tab: Tab, val badge: String? = null)

/** A labelled group of destinations, named for the job they do. */
internal data class HubSection(val title: String, val items: List<HubDestination>)

/**
 * Every screen the hub leads to, grouped by the job a new GM came to do:
 * get ready for the game, run the team, bring players in, see the league,
 * get help. Each says in a line what it is for, so nobody has to open a
 * screen to learn what it holds.
 */
internal fun hubSections(
    dynasty: Dynasty,
    tradesOpen: Boolean,
    tradeCalls: Int,
    demands: Int,
    /** The spring market is open (the offseason stopped at free agency): Free agents goes there. */
    freeAgencyOpen: Boolean = false,
    /** The draft room is open: it gets a tile of its own, first among the ways to add players. */
    draftOpen: Boolean = false,
): List<HubSection> = listOf(
    HubSection("Game day", listOfNotNull(
        HubDestination("Game plan", "How your coordinators call your games", Tab.PLAN),
        HubDestination("Depth chart", "Who starts at every position", Tab.DEPTH),
        HubDestination("Schedule", "Every week's matchup and result", Tab.SCHEDULE),
        dynasty.lastGame?.let { HubDestination("Last game", "Your last game, play by play", Tab.GAME) },
    )),
    HubSection("Your team", listOf(
        HubDestination("Roster", "Your 53 players, practice squad and injuries", Tab.ROSTER),
        HubDestination("Salary cap", "Contracts, cap space and the offseason report", Tab.OFFSEASON),
        HubDestination("Staff", "Your coaches: hire, fire and promote", Tab.STAFF),
        HubDestination("Player demands", "Players asking for a new contract", Tab.DEMANDS,
            badge = demands.takeIf { it > 0 }?.toString()),
    )),
    HubSection("Add players", listOfNotNull(
        HubDestination("Draft room", "Draft night: the board, the combine and interviews", Tab.DRAFT,
            badge = "Open").takeIf { draftOpen },
        HubDestination("Trades", "Swap players and picks with other teams", Tab.TRADES,
            badge = tradeCalls.takeIf { it > 0 }?.let { "$it calling" }).takeIf { tradesOpen },
        if (freeAgencyOpen) HubDestination("Free agency", "Talk to free agents and make offers before the market opens",
            Tab.FREE_AGENCY, badge = "Open")
        else HubDestination("Free agents", "Sign unsigned players and fill the practice squad", Tab.MARKET),
        HubDestination("Scouting", "Point your scouts at the positions you need", Tab.SCOUTING),
    )),
    HubSection("Around the league", listOf(
        HubDestination("Standings", "Every division and the playoff race", Tab.STANDINGS),
        HubDestination("League leaders", "The season's top players by stat", Tab.LEADERS),
        HubDestination("Honours", "Awards, All-Pro and Pro Bowl teams", Tab.HONOURS),
        HubDestination("News", "Every story from around the league", Tab.NEWS),
        HubDestination("Transactions", "Every signing, release and trade", Tab.WIRE),
        HubDestination("History", "Past champions and records", Tab.HISTORY),
    )),
    HubSection("Help", listOf(
        HubDestination("Help", "How every part of the game works, the tutorial and screen tips", Tab.HELP),
        HubDestination("Glossary", "Positions, ratings and the salary cap explained", Tab.GLOSSARY),
        HubDestination("Settings", "Theme, saves, sound and the title screen", Tab.SETTINGS),
    )),
)

/** The hub's map of the game: each section a heading over tiles, two to a row (one at large type). */
@Composable
internal fun HubMenu(sections: List<HubSection>, onNavigate: (Tab) -> Unit) {
    val c = NdTheme.colors
    val perRow = if (LocalConfiguration.current.fontScale > STACK_FONT_SCALE) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
        Text("WHERE TO GO", style = NdTheme.type.blockTitle, color = c.chalk)
        sections.forEach { section ->
            Text(section.title.uppercase(), style = NdTheme.type.label, color = c.chalkDim,
                modifier = Modifier.padding(top = NdTheme.spacing.s))
            section.items.chunked(perRow).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s)) {
                    row.forEach { d -> HubTile(d, Modifier.weight(1f).fillMaxHeight()) { onNavigate(d.tab) } }
                    // A lone tile keeps its half, so every tile in a section is the same width.
                    repeat(perRow - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun HubTile(d: HubDestination, modifier: Modifier, onClick: () -> Unit) {
    val c = NdTheme.colors
    Column(
        modifier
            .clip(NdTheme.shapes.block)
            .background(c.turfRaised)
            .border(1.dp, c.turfLine, NdTheme.shapes.block)
            .clickable(role = Role.Button, onClickLabel = "Open ${d.title}", onClick = onClick)
            .padding(NdTheme.spacing.m),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(d.title, style = NdTheme.type.label, color = c.pylonText, modifier = Modifier.weight(1f))
            d.badge?.let { StatusTag(it, TagTone.URGENT, Modifier.padding(start = NdTheme.spacing.xs)) }
        }
        Text(d.detail, style = NdTheme.type.caption, color = c.chalkDim,
            modifier = Modifier.padding(top = NdTheme.spacing.xs))
    }
}

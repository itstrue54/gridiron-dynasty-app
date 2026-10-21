package com.example.nflsimtext.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.nflsimtext.ui.components.ColumnSpec
import com.example.nflsimtext.ui.components.DataTable
import com.example.nflsimtext.ui.components.FilterChipRow
import com.example.nflsimtext.ui.components.RowData
import com.example.nflsimtext.ui.components.SecondaryButton
import com.example.nflsimtext.ui.components.SituationBlock
import com.example.nflsimtext.ui.theme.NdTheme
import com.nflsim.engine.model.League
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.LeagueLeaders
import com.nflsim.engine.stats.StatLine

/** Stat categories the leaders screen offers, in the order of its chips. */
internal val LEADER_CATEGORIES: List<Pair<String, (League, Map<Int, StatLine>, Int) -> List<LeagueLeaders.Entry>>> = listOf(
    "Pass yds" to { l, s, n -> LeagueLeaders.passingYards(l, s, n) },
    "Pass TD" to { l, s, n -> LeagueLeaders.passingTouchdowns(l, s, n) },
    "Rush yds" to { l, s, n -> LeagueLeaders.rushingYards(l, s, n) },
    "Rec yds" to { l, s, n -> LeagueLeaders.receivingYards(l, s, n) },
    "Catches" to { l, s, n -> LeagueLeaders.receptions(l, s, n) },
    "Scrimmage TD" to { l, s, n -> LeagueLeaders.touchdowns(l, s, n) },
    "Tackles" to { l, s, n -> LeagueLeaders.tackles(l, s, n) },
    "Sacks" to { l, s, n -> LeagueLeaders.sacks(l, s, n) },
    "Interceptions" to { l, s, n -> LeagueLeaders.interceptions(l, s, n) },
)

/**
 * The season's league leaders (SPEC 10): one category at a time from the
 * counting stats the sim keeps. Tapping a man opens his card.
 */
@Composable
fun LeadersScreen(
    dynasty: Dynasty,
    store: DynastyStore,
    scope: kotlinx.coroutines.CoroutineScope,
    onBack: () -> Unit = {},
) {
    val c = NdTheme.colors
    // A man's card, over the screen; the lists wait underneath.
    var card by remember { mutableStateOf<Int?>(null) }
    androidx.activity.compose.BackHandler(enabled = card != null) { card = null }
    card?.let { id ->
        val man = dynasty.league.player(com.nflsim.engine.model.PlayerId(id))
        PlayerCardScreen(dynasty, id, store, scope, backLabel = "Back", readAs = lensOf(dynasty, man)) { card = null }
        return
    }
    // A man who has retired since has no card to open.
    val onPlayer = { id: Int -> if (dynasty.league.playersById.containsKey(com.nflsim.engine.model.PlayerId(id))) card = id }
    var category by remember { mutableStateOf(LEADER_CATEGORIES.first().first) }
    var chosen by remember { mutableStateOf(com.example.nflsimtext.ui.components.PositionFilter.ALL) }
    // The whole category, so a position's leaders are its best fifteen rather than the few in the league's.
    val everyone = LEADER_CATEGORIES.first { it.first == category }.second(dynasty.league, dynasty.playerStats, Int.MAX_VALUE)
    val men = everyone.mapNotNull { dynasty.league.playersById[it.player] }
    // A category with nobody at the chosen position (passing, say, at TE) reads as All, and the
    // choice comes back with a category that has him.
    val position = if (chosen in com.example.nflsimtext.ui.components.PositionFilter.choicesFor(men)) chosen
        else com.example.nflsimtext.ui.components.PositionFilter.ALL
    val entries = everyone.filter { e ->
        position == com.example.nflsimtext.ui.components.PositionFilter.ALL ||
            dynasty.league.playersById[e.player]?.let { com.example.nflsimtext.ui.components.PositionFilter.shows(position, it) } == true
    }.take(SHOWN)
    ScreenList {
        item {
            Column {
                Text("League leaders", style = NdTheme.type.display, color = c.chalk)
                Text(
                    "${dynasty.year}" + if (dynasty.phase == com.nflsim.engine.season.DynastyPhase.OFFSEASON) " final" else " so far",
                    style = NdTheme.type.body, color = c.chalkDim,
                )
            }
        }
        item { FilterChipRow(LEADER_CATEGORIES.map { it.first }, category, { category = it }) }
        item { com.example.nflsimtext.ui.components.PositionFilterRow(men, position, { chosen = it }) }
        item {
            SituationBlock(category, meta = if (position == com.example.nflsimtext.ui.components.PositionFilter.ALL) "Top $SHOWN" else "Top $SHOWN at $position") {
                if (entries.isEmpty()) {
                    Text("Nobody has a number here yet. Play a week.", style = NdTheme.type.body, color = c.chalkDim)
                } else {
                    DataTable(
                        columns = listOf(
                            ColumnSpec("#", 0.5f),
                            ColumnSpec("Player", 2.2f, wrap = true),
                            ColumnSpec("Club", 0.8f),
                            ColumnSpec(leaderUnit(category), 0.9f, numeric = true),
                        ),
                        rows = entries.mapIndexed { i, e ->
                            val club = dynasty.league.teams.firstOrNull { it.id == e.team }
                            RowData(
                                listOf("${i + 1}", e.name, club?.abbrev ?: "--", "${e.value}"),
                                highlight = e.team == dynasty.userTeamId,
                                onClick = { onPlayer(e.player.v) },
                            )
                        },
                    )
                    entries.take(3).forEach {
                        Text("${it.name}: ${it.detail}", style = NdTheme.type.caption, color = c.chalkDim,
                            modifier = Modifier.padding(top = NdTheme.spacing.xs))
                    }
                }
            }
        }
        item { SecondaryButton("Back to the hub", onBack, Modifier.fillMaxWidth()) }
    }
}

private const val SHOWN = 15

/** What the value column of a category counts, as its header. */
internal fun leaderUnit(category: String): String = when (category) {
    "Pass yds", "Rush yds", "Rec yds" -> "Yds"
    "Pass TD", "Scrimmage TD" -> "TD"
    "Catches" -> "Rec"
    "Tackles" -> "Tkl"
    "Sacks" -> "Sacks"
    "Interceptions" -> "Int"
    else -> "No."
}

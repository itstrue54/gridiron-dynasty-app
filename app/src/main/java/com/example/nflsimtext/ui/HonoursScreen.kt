package com.example.nflsimtext.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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
import com.nflsim.engine.model.Conference
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.Honour

/** The tiers a season's honours come in (season.Honour). */
internal const val ALL_PRO_FIRST = 1
internal const val ALL_PRO_SECOND = 2
internal const val PRO_BOWL = 3
internal const val ALL_ROOKIE = 4

/**
 * A season's hardware in full (SPEC 6): the awards, the All-Pro first and
 * second teams, each conference's Pro Bowl squad and the All-Rookie team.
 * Seasons join the record when the year turns over, so the newest here is
 * the last one finished.
 */
@Composable
fun HonoursScreen(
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
    val seasons = dynasty.league.history.seasons.filter { it.awards != null }.sortedByDescending { it.year }
    if (seasons.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(NdTheme.spacing.xl)) {
            Text("No honours yet.", style = NdTheme.type.title, color = c.chalk)
            Text(
                "The awards, All-Pro teams, Pro Bowl and All-Rookie team are voted when a season ends " +
                    "and land here when the year turns over.",
                style = NdTheme.type.body, color = c.chalkDim,
            )
            SecondaryButton("Back to the hub", onBack, Modifier.padding(top = NdTheme.spacing.m))
        }
        return
    }
    var year by remember { mutableStateOf(seasons.first().year) }
    val record = seasons.firstOrNull { it.year == year } ?: seasons.first()
    val awards = record.awards!!
    fun club(id: Int) = dynasty.league.teams.firstOrNull { it.id.v == id }

    @Composable
    fun team(title: String, tier: Int, conference: Conference? = null) {
        val picks = awards.honours.filter { it.tier == tier && (conference == null || club(it.club)?.conference == conference) }
        if (picks.isEmpty()) return
        SituationBlock(title, meta = "${picks.size} players") {
            DataTable(
                columns = listOf(ColumnSpec("Pos", 0.8f), ColumnSpec("Player", 2.4f, wrap = true), ColumnSpec("Club", 0.8f)),
                rows = picks.sortedBy { ORDER.indexOf(it.position).let { i -> if (i < 0) 99 else i } }.map { h: Honour ->
                    RowData(listOf(h.position, h.name, club(h.club)?.abbrev ?: "--"),
                        highlight = h.club == dynasty.userTeam, onClick = { onPlayer(h.player) })
                },
            )
        }
    }

    ScreenList {
        item { Text("Honours", style = NdTheme.type.display, color = c.chalk) }
        item { FilterChipRow(seasons.map { "${it.year}" }, "$year", { year = it.toInt() }) }
        val winners = listOfNotNull(
            awards.mostValuablePlayer?.let { "MVP" to it }, awards.offensivePlayerOfTheYear?.let { "Offensive POY" to it },
            awards.defensivePlayerOfTheYear?.let { "Defensive POY" to it },
            awards.offensiveRookieOfTheYear?.let { "Offensive rookie" to it },
            awards.defensiveRookieOfTheYear?.let { "Defensive rookie" to it },
            awards.comebackPlayerOfTheYear?.let { "Comeback" to it }, awards.coachOfTheYear?.let { "Coach" to it },
        )
        item {
            SituationBlock("Awards", meta = "$year") {
                DataTable(
                    columns = listOf(ColumnSpec("Award", 1.4f), ColumnSpec("Winner", 2.2f, wrap = true), ColumnSpec("Club", 0.8f)),
                    rows = winners.map { (label, w) ->
                        RowData(listOf(label, "${w.position} ${w.name}".trim(), club(w.team)?.abbrev ?: "--"),
                            highlight = w.team == dynasty.userTeam,
                            onClick = if (label == "Coach") null else ({ onPlayer(w.player) }))
                    },
                )
                winners.forEach { (label, w) ->
                    Text("$label: ${w.summary}", style = NdTheme.type.caption, color = c.chalkDim,
                        modifier = Modifier.padding(top = NdTheme.spacing.xs))
                }
            }
        }
        item { Column { team("All-Pro first team", ALL_PRO_FIRST) } }
        item { Column { team("All-Pro second team", ALL_PRO_SECOND) } }
        item { Column { team("All-Rookie team", ALL_ROOKIE) } }
        Conference.entries.forEach { conf -> item { Column { team("Pro Bowl: ${conf.label}", PRO_BOWL, conf) } } }
        item { SecondaryButton("Back to the hub", onBack, Modifier.fillMaxWidth()) }
    }
}

/** Offence left to right, then defence and the kickers, the way a team sheet reads. */
private val ORDER = listOf("QB", "RB", "FB", "WR", "TE", "LT", "LG", "C", "RG", "RT",
    "EDGE", "DT", "LB", "CB", "S", "K", "P", "LS")

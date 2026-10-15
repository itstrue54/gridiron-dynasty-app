package com.example.nflsimtext.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.PositionGroup

/**
 * The one position filter every list of players carries: All, or a position
 * group (QB RB WR TE OL EDGE DT LB CB S ST), the groups the engine has.
 */
object PositionFilter {
    const val ALL = "All"

    /** Every choice, whether or not a list has anyone there. */
    val CHOICES: List<String> = listOf(ALL) + PositionGroup.entries.map { it.name }

    /** Whether [p] shows under [selected]. */
    fun shows(selected: String, p: Player): Boolean = selected == ALL || p.position.group.name == selected

    /** A position as a record writes it ("WR"), its group; null for a label the game no longer has. */
    fun groupOf(label: String): PositionGroup? =
        com.nflsim.engine.model.Position.entries.firstOrNull { it.label == label }?.group

    /** Whether a record of a man at [label] shows under [selected]: a retired man's, or a transaction's. */
    fun showsLabel(selected: String, label: String): Boolean = selected == ALL || groupOf(label)?.name == selected

    /** The choices a list of position labels has someone for, in the usual order, All first. */
    fun choicesForLabels(labels: Collection<String>): List<String> {
        val groups = labels.mapNotNull(::groupOf).toSet()
        return listOf(ALL) + PositionGroup.entries.filter { it in groups }.map { it.name }
    }

    /** The choices a list of [players] has someone for, in the usual order, All first. */
    fun choicesFor(players: Collection<Player>): List<String> {
        val groups = players.map { it.position.group }.toSet()
        return listOf(ALL) + PositionGroup.entries.filter { it in groups }.map { it.name }
    }
}

/**
 * The chips for [PositionFilter] over [players]: only the groups the list has
 * men at, and the choice kept even if its last man has left the list, so a
 * filter never jumps on its own.
 */
@Composable
fun PositionFilterRow(
    players: Collection<Player>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) = PositionFilterChips(PositionFilter.choicesFor(players), selected, onSelect, modifier)

/** The same chips over records that carry a position label rather than a man: retired careers, transactions. */
@Composable
fun PositionLabelFilterRow(
    labels: Collection<String>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) = PositionFilterChips(PositionFilter.choicesForLabels(labels), selected, onSelect, modifier)

@Composable
private fun PositionFilterChips(available: List<String>, selected: String, onSelect: (String) -> Unit, modifier: Modifier) {
    val present = available.toSet()
    val choices = PositionFilter.CHOICES.filter { it in present || it == selected }
    FilterChipRow(choices, selected, onSelect, modifier)
}

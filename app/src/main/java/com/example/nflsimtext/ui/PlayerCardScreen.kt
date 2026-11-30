package com.example.nflsimtext.ui

import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.example.nflsimtext.ui.components.AttributeBar
import com.example.nflsimtext.ui.components.ColumnSpec
import com.example.nflsimtext.ui.components.DataTable
import com.example.nflsimtext.ui.components.RowData
import com.example.nflsimtext.ui.components.PrimaryButton
import com.example.nflsimtext.ui.components.SecondaryButton
import com.example.nflsimtext.ui.components.SituationBlock
import com.example.nflsimtext.ui.components.StatusTag
import com.example.nflsimtext.ui.components.TagTone
import com.example.nflsimtext.ui.theme.NdTheme
import com.example.nflsimtext.ui.theme.ratingColor
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.Position
import com.nflsim.engine.model.RatingId
import com.nflsim.engine.ratings.OverallWeights
import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.ratings.SchemeFitGrade
import com.nflsim.engine.ratings.TraitScouting
import com.nflsim.engine.ratings.overall
import com.nflsim.engine.ratings.schemeFit
import com.nflsim.engine.model.PlayerId
import com.nflsim.engine.season.Dynasty

/**
 * One player, as the user's club sees him (docs/DESIGN.md 5): the ratings his
 * position is judged on, what the staff has learned of his traits, and how he
 * fits the user's schemes. Nothing the club has not seen is given a number:
 * another club's man reads as a newcomer would (SPEC 4.6), and only the
 * user's own can be restructured or shopped.
 */
@Composable
fun PlayerCardScreen(
    dynasty: Dynasty,
    playerId: Int?,
    store: DynastyStore? = null,
    scope: kotlinx.coroutines.CoroutineScope? = null,
    /** With player editing on (SPEC 10.5), opens the editor for this man. */
    onEdit: ((Int) -> Unit)? = null,
    /** Where to find him when it isn't the league as it stands - a trade being worked at the draft room. */
    players: Map<Int, Player>? = null,
    backLabel: String = "Back to the roster",
    /** How the list he was opened from reads him, so he reads the same on both. */
    readAs: com.nflsim.engine.ratings.ScoutingLens? = null,
    /** The year his age is told in: the offseason's lists are the new season's. */
    year: Int = dynasty.year,
    /** Opened from the roster: what the club can do with him - release, the squad, the 53. */
    rosterMoves: Boolean = false,
    onBack: () -> Unit = {},
) {
    val c = NdTheme.colors
    val player = playerId?.let { id -> players?.get(id) ?: dynasty.league.playersById[PlayerId(id)] }
    if (player == null) {
        Column(Modifier.fillMaxSize().padding(NdTheme.spacing.xl)) {
            Text("No player chosen.", style = NdTheme.type.title, color = c.chalk)
            SecondaryButton(backLabel, onBack, Modifier.padding(top = NdTheme.spacing.m))
        }
        return
    }

    val team = dynasty.team
    val own = player.teamId == dynasty.userTeamId
    val scheme = SchemeCatalog.tuned(
        if (player.position.isOffense) team.offenseScheme else team.defenseScheme,
        dynasty.league.tuning,
    )
    val fit = schemeFit(player, scheme)
    // His years elsewhere teach the user's staff nothing about his traits.
    val seen = TraitScouting.confidence(if (knownBy(dynasty, player)) player.clubYears else 0, com.nflsim.engine.ratings.Scouting.department(team, dynasty.league), dynasty.league.tuning.scouting)
    val lens = readAs ?: lensOf(dynasty, player)
    // Another club's man: how he suits the schemes he plays in now.
    val club = player.teamId?.takeIf { !own }?.let { id -> dynasty.league.teams.firstOrNull { it.id == id } }
    val ovr = lens.view(overall(player))

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = NdTheme.spacing.screen, end = NdTheme.spacing.screen,
            top = NdTheme.spacing.l, bottom = NdTheme.spacing.xxl,
        ),
        verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.blockGap),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(player.name, style = NdTheme.type.display, color = c.chalk)
                    Text(bio(player, dynasty, year), style = NdTheme.type.label, color = c.chalkDim)
                }
                Text(
                    "${ovr.point}",
                    style = NdTheme.type.scoreboard,
                    color = ratingColor(ovr.point, c),
                )
            }
            Text(
                if (ovr.exact) "Overall ${ovr.point}. The club knows him."
                else "Overall: an estimate. The club has him somewhere from ${ovr.low} to ${ovr.high}.",
                style = NdTheme.type.caption, color = c.chalkDim,
            )
            com.example.nflsimtext.ui.components.RatingLegend(Modifier.padding(top = NdTheme.spacing.xs))
            // Hurt, and how he is playing this month (SPEC 10.1). Form is not
            // talent: it is worth a few points on Sunday and nothing else.
            val form = player.form
            if (player.injuryWeeks > 0 || form <= -FORM_SHOWN || form >= FORM_SHOWN) {
                Row(
                    Modifier.padding(top = NdTheme.spacing.s),
                    horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                ) {
                    if (player.injuryWeeks > 0) {
                        StatusTag(
                            injuryLabel(player.injuryWeeks, dynasty),
                            if (player.injuryWeeks > 4) TagTone.URGENT else TagTone.NEUTRAL,
                        )
                    }
                    if (form >= FORM_SHOWN) {
                        StatusTag(
                            if (form >= FORM_STRONG) "Playing out of his mind" else "In form",
                            TagTone.INFO,
                        )
                    } else if (form <= -FORM_SHOWN) {
                        StatusTag(
                            if (form <= -FORM_STRONG) "Lost his form" else "Out of form",
                            TagTone.NEUTRAL,
                        )
                    }
                }
            }
        }

        item {
            SituationBlock(
                "What the position asks for",
                meta = "${player.position.label}, most important first",
            ) {
                OverallWeights.forPosition(player.position).entries
                    .sortedByDescending { it.value }
                    .take(10)
                    .forEach { (rating, _) ->
                        val view = lens.view(player.ratings[rating])
                        AttributeBar(
                            ratingLabel(rating),
                            view.point,
                            band = if (view.exact) null else view.low..view.high,
                            text = view.text,
                        )
                    }
            }
        }

        // A receiver or a corner inside, in three-receiver sets and the nickel: a rating of its own.
        com.nflsim.engine.ratings.slotOverall(player, scheme)?.let { slot ->
            item {
                val inSlot = lens.view(slot)
                val outside = lens.view(overall(player, scheme))
                SituationBlock("In the slot", meta = if (player.position == Position.WR) "Slot receiver" else "Slot corner") {
                    AttributeBar(
                        "Slot rating", inSlot.point,
                        band = if (inSlot.exact) null else inSlot.low..inSlot.high, text = inSlot.text,
                    )
                    Text(
                        (if (player.position == Position.WR) "Inside he lives on short routes, quickness and hands in traffic. "
                            else "Inside he covers in space, changes direction and tackles in the run game. ") +
                            when {
                                inSlot.point >= outside.point + 3 -> "He is better there than outside."
                                inSlot.point <= outside.point - 3 -> "He is better outside."
                                else -> "He plays about the same inside or out."
                            },
                        style = NdTheme.type.body, color = c.chalkDim,
                        modifier = Modifier.padding(top = NdTheme.spacing.xs),
                    )
                }
            }
        }

        item {
            SituationBlock("Scheme fit", meta = if (own) scheme.name else "Your ${scheme.name}") {
                val inScheme = lens.view(overall(player, scheme))
                AttributeBar(
                    if (own) "In this scheme" else "In your scheme",
                    inScheme.point,
                    band = if (inScheme.exact) null else inScheme.low..inScheme.high,
                    text = inScheme.text,
                )
                Text(
                    "Fit ${SchemeFitGrade.letter(fit)}, against ${ovr.text} on open ground.",
                    style = NdTheme.type.body, color = c.chalkDim,
                    modifier = Modifier.padding(top = NdTheme.spacing.xs),
                )
                club?.let { theirs ->
                    val now = SchemeCatalog.tuned(
                        if (player.position.isOffense) theirs.offenseScheme else theirs.defenseScheme,
                        dynasty.league.tuning,
                    )
                    Text(
                        "Fit ${SchemeFitGrade.letter(schemeFit(player, now))} in ${theirs.abbrev}'s ${now.name}.",
                        style = NdTheme.type.body, color = c.chalkDim,
                    )
                }
            }
        }

        item {
            SituationBlock(
                "Traits",
                meta = if (seen >= 0.9f) "Known" else if (seen >= 0.4f) "Scouted" else "Unscouted",
            ) {
                if (seen < 0.4f) {
                    Text(
                        "Hidden. Scout to reveal.",
                        style = NdTheme.type.body, color = c.chalkDim,
                    )
                } else {
                    TRAITS.forEach { (label, value) ->
                        val grade = TraitScouting.grade(value(player), seen, player.id.v, label, dynasty.league.tuning.scouting)
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = NdTheme.spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                label.replaceFirstChar { it.uppercase() },
                                style = NdTheme.type.data, color = c.chalk,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (grade == "?") "Hidden" else grade,
                                style = NdTheme.type.data,
                                color = if (grade == "?") c.chalkDim else c.chalk,
                            )
                        }
                    }
                }
            }
        }

        val thisSeason = seasonsFor(player, dynasty).any { it.year == dynasty.year && player.careerStats.seasons.none { c -> c.year == it.year } }
        if (player.careerStats.years > 0 || thisSeason) {
            item {
                SituationBlock(
                    "Career",
                    meta = when {
                        player.careerStats.years == 0 -> "${dynasty.year} so far"
                        else -> (if (player.careerStats.years == 1) "1 season" else "${player.careerStats.years} seasons") +
                            if (thisSeason) " + ${dynasty.year} so far" else ""
                    },
                ) {
                    val sheet = careerSheet(player, dynasty)
                    val kicks = specialTeamsSheet(player, dynasty)
                    if (sheet == null && kicks == null) {
                        Text(
                            "No stat line for his position. What he does does not " +
                                "show up in a box score.",
                            style = NdTheme.type.body, color = c.chalkDim,
                        )
                    }
                    sheet?.let { DataTable(columns = it.columns, rows = it.rows) }
                    kicks?.let {
                        Text(
                            "Special teams",
                            style = NdTheme.type.caption, color = c.chalkDim,
                            modifier = Modifier.padding(top = NdTheme.spacing.s),
                        )
                        DataTable(columns = it.columns, rows = it.rows)
                    }
                    if (thisSeason) Text(
                        "* ${dynasty.year} so far. It joins the career when the year turns over.",
                        style = NdTheme.type.caption, color = c.chalkDim,
                        modifier = Modifier.padding(top = NdTheme.spacing.xs),
                    )
                }
            }
        }

        player.contract?.let { contract ->
            item {
                SituationBlock("Contract", meta = "Signed ${contract.signedYear}") {
                    Text(
                        "${money(contract.capHit(dynasty.year))} against the cap this year.",
                        style = NdTheme.type.data, color = c.chalk,
                    )
                    val left = contract.signedYear + contract.years - 1 - dynasty.year
                    Text(
                        when {
                            left < 0 -> "Expired."
                            left == 0 -> "Final year."
                            left == 1 -> "1 year left after this one."
                            else -> "$left years left after this one."
                        },
                        style = NdTheme.type.data, color = c.chalk,
                    )
                    Text(
                        "${contract.years} years, ${money(contract.baseSalary.sum() + contract.signingBonus)} total.",
                        style = NdTheme.type.body, color = c.chalkDim,
                    )
                }
            }
        }

        // Every move he has been part of, from the wire (SPEC 4.7).
        val moves = dynasty.league.transactions.filter { it.player == player.id.v }.asReversed()
        if (moves.isNotEmpty()) {
            val abbrev = dynasty.league.teams.associate { it.id.v to it.abbrev }
            item {
                SituationBlock("Moves", meta = "${moves.size}") {
                    DataTable(
                        columns = listOf(
                            // Left-aligned: a right-aligned year ran into the week beside it.
                            ColumnSpec("Year", 0.8f),
                            ColumnSpec("When", 0.9f),
                            ColumnSpec("Club", 0.7f),
                            ColumnSpec("Move", 2.4f, wrap = true),
                            ColumnSpec("Terms", 1.3f, numeric = true, wrap = true),
                        ),
                        rows = moves.map { line ->
                            val (move, terms) = moveAndTerms(line, abbrev, own = null)
                            RowData(listOf(
                                "${line.year}",
                                weekShort(line.week),
                                abbrev[line.team] ?: "-",
                                move,
                                terms,
                            ))
                        },
                    )
                }
            }
        }

        // SPEC 8.3: the club's cheapest lever, and its most expensive habit.
        val options = com.nflsim.engine.offseason.ContractOptions.restructures(player, dynasty.year)
        if (own && options.isNotEmpty() && store != null && scope != null) {
            val room = com.nflsim.engine.season.Transactions.spaceFor(dynasty.league, dynasty.userTeamId)
            val advice = com.nflsim.engine.offseason.ContractOptions.bestRestructure(
                options, room, com.nflsim.engine.offseason.CapManagement.capFor(dynasty.year), dynasty.league.tuning)
            item {
                var picked by remember(player.id) { mutableStateOf(advice.pick ?: options[1.coerceAtMost(options.lastIndex)]) }
                SituationBlock("Restructure", meta = "Cap now, cap later") {
                    Text(
                        restructureAdvice(advice.pick?.label),
                        style = NdTheme.type.data, color = c.chalk,
                    )
                    Text(advice.why, style = NdTheme.type.caption, color = c.chalkDim)
                    DataTable(
                        columns = listOf(
                            ColumnSpec("Move", 1.3f),
                            ColumnSpec("Frees now", 1.2f, numeric = true),
                            ColumnSpec("Each year", 1.2f, numeric = true),
                            ColumnSpec("Dead next*", 1.2f, numeric = true),
                        ),
                        rows = options.map { o ->
                            RowData(
                                listOf(
                                    o.label + if (o == advice.pick) " ★" else "",
                                    money(o.preview.frees),
                                    "+" + money(o.preview.addsPerYear),
                                    money(o.preview.deadAfter),
                                ),
                                highlight = o == picked,
                                onClick = { picked = o },
                            )
                        },
                    )
                    Text(
                        "Moving base salary into bonus frees cap now and puts it on every year of the deal. " +
                            "*Dead money if you cut him next year: " +
                            "${money(options.first().preview.deadBefore)} as the deal stands.",
                        style = NdTheme.type.caption, color = c.chalkDim,
                        modifier = Modifier.padding(top = NdTheme.spacing.xs),
                    )
                    PrimaryButton(
                        "Restructure: ${picked.label.lowercase()}, frees ${money(picked.preview.frees)}",
                        { scope.launch { store.restructure(player.id.v, picked.share) } },
                        Modifier.padding(top = NdTheme.spacing.s),
                        enabled = !store.busy,
                    )
                }
            }
        }

        // SPEC 8.4: say he is available, and clubs he would help call about him.
        if (own && store != null && scope != null && player.status != com.nflsim.engine.model.PlayerStatus.PRACTICE_SQUAD) {
            val onBlock = player.id.v in com.nflsim.engine.season.TradeOffers.block(dynasty)
            item {
                SituationBlock("Trade block", meta = if (onBlock) "Available" else "Not shopped") {
                    Text(
                        if (onBlock) "Clubs he would help call about him before the deadline, and ahead of other calls."
                        else "Put him on the block and clubs he would help call about him before the deadline.",
                        style = NdTheme.type.caption, color = c.chalkDim,
                    )
                    SecondaryButton(
                        if (onBlock) "Take him off the block" else "Put him on the block",
                        { scope.launch { store.setOnBlock(player.id.v, !onBlock) } },
                        Modifier.padding(top = NdTheme.spacing.s),
                    )
                }
            }
        }

        // SPEC 6.1: what the club can do with its own man, from his card.
        if (rosterMoves && store != null && scope != null) {
            val onSquad = player.id in team.practiceSquad
            val on53 = player.teamId == dynasty.userTeamId
            val injury = if (on53) com.nflsim.engine.season.InjuredReserve.options(
                dynasty.league, dynasty.userTeamId, player, dynasty.weeksLeft, dynasty.returnWindowGames()) else emptyList()
            if (injury.isNotEmpty()) item { InjuryMoves(dynasty, player, injury, store, scope) }
            if (onSquad || on53) item {
                RosterMoves(dynasty, player, onSquad, store, scope, onGone = onBack)
            }
        }

        if (dynasty.editPlayers && onEdit != null) item {
            SecondaryButton("Edit player", { onEdit(player.id.v) })
        }
        item { SecondaryButton(backLabel, onBack) }
    }
}

/**
 * What the club can do with a hurt man, or one on a reserve list
 * (season.InjuredReserve): each move the rules know, open or with why not,
 * the staff's pick marked - and leaving him to the staff, who decide him as
 * the league's clubs decide theirs, by what his ratings make him worth.
 */
@Composable
private fun InjuryMoves(
    dynasty: Dynasty,
    player: Player,
    options: List<com.nflsim.engine.season.InjuredReserve.Option>,
    store: DynastyStore,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    val c = NdTheme.colors
    val ir = com.nflsim.engine.season.InjuredReserve
    val staffs = player.id.v in dynasty.staffInjuryCalls || dynasty.frontOfficeRoster
    val left = ir.designationsLeft(dynasty.league, dynasty.userTeamId)
    SituationBlock("Injury", meta = if (ir.onReserve(player)) ir.listName(player).replaceFirstChar { it.uppercase() } else "On the 53") {
        Text(ir.standing(player) + ".", style = NdTheme.type.body, color = c.chalk)
        Text("Return designations: $left of ${ir.DESIGNATIONS} left this season.",
            style = NdTheme.type.caption, color = c.chalkDim, modifier = Modifier.padding(top = NdTheme.spacing.xs))
        if (staffs) {
            Text(if (dynasty.frontOfficeRoster) "Your front office has your roster: the staff decide him."
                else "The staff decide him: designated, activated or kept on reserve by what he is worth.",
                style = NdTheme.type.caption, color = c.chalkDim, modifier = Modifier.padding(top = NdTheme.spacing.s))
        }
        options.forEach { o ->
            val pick = if (o.suggested) " (staff's pick)" else ""
            when (o.move) {
                com.nflsim.engine.season.InjuredReserve.Move.STAFF -> if (!dynasty.frontOfficeRoster) SecondaryButton(
                    if (staffs) "Take the call back" else "Let the staff decide",
                    { scope.launch { store.setStaffInjuryCall(player.id.v, !staffs) } },
                    Modifier.padding(top = NdTheme.spacing.s), enabled = !store.busy)
                else -> {
                    val label = when (o.move) {
                        com.nflsim.engine.season.InjuredReserve.Move.PLACE_ON_IR -> "Place on injured reserve"
                        com.nflsim.engine.season.InjuredReserve.Move.DESIGNATE -> "Designate to return"
                        com.nflsim.engine.season.InjuredReserve.Move.ACTIVATE -> "Activate to the 53"
                        else -> "Rule him out for the season"
                    } + pick
                    val action: suspend () -> Unit = when (o.move) {
                        com.nflsim.engine.season.InjuredReserve.Move.PLACE_ON_IR -> { { store.placeOnReserve(player.id.v) } }
                        com.nflsim.engine.season.InjuredReserve.Move.DESIGNATE -> { { store.designateToReturn(player.id.v) } }
                        com.nflsim.engine.season.InjuredReserve.Move.ACTIVATE -> { { store.activateFromReserve(player.id.v) } }
                        else -> { { store.endSeason(player.id.v) } }
                    }
                    if (o.suggested) PrimaryButton(label, { scope.launch { action() } },
                        Modifier.padding(top = NdTheme.spacing.s), enabled = o.refusal == null && !store.busy && !staffs)
                    else SecondaryButton(label, { scope.launch { action() } },
                        Modifier.padding(top = NdTheme.spacing.s), enabled = o.refusal == null && !store.busy && !staffs)
                    o.refusal?.let {
                        Text(it, style = NdTheme.type.caption, color = c.chalkDim)
                    }
                }
            }
        }
        Text(when {
            !ir.onReserve(player) -> "Kept on the 53 he sits until healthy. Injured reserve frees his place; he misses at least ${ir.MIN_GAMES} games and needs one of the ${ir.DESIGNATIONS} designations to come back."
            player.status == com.nflsim.engine.model.PlayerStatus.IR -> "A designated man has ${ir.WINDOW_WEEKS} weeks after the designation week to be activated, or his season is over."
            else -> "Off the PUP and NFI lists he needs no designation, but he must be activated before game ${ir.LIST_DEADLINE_GAMES}."
        }, style = NdTheme.type.caption, color = c.chalkDim, modifier = Modifier.padding(top = NdTheme.spacing.s))
    }
}

/** A move asked for, waiting on the user's yes: its title, what it does, the button, and the move. */
private class Pending(val title: String, val says: String, val button: String, val move: suspend () -> Unit, val leaves: Boolean)

/**
 * What the club can do with its own man (SPEC 6.1). On the 53: release him,
 * or send him to the practice squad if it has a place for him. On the squad:
 * promote him to the 53, or release him. A release asks first - it can't be
 * undone, and it says what it costs.
 */
@Composable
private fun RosterMoves(
    dynasty: Dynasty,
    player: Player,
    onSquad: Boolean,
    store: DynastyStore,
    scope: kotlinx.coroutines.CoroutineScope,
    onGone: () -> Unit,
) {
    val c = NdTheme.colors
    val league = dynasty.league
    val team = dynasty.team
    var asking by remember(player.id) { mutableStateOf<Pending?>(null) }
    val reserve = com.nflsim.engine.season.InjuredReserve.onReserve(player)
    SituationBlock("Roster moves", meta = if (onSquad) {
        if (com.nflsim.engine.season.PracticeSquads.isVeteran(player)) "Practice squad, veteran place" else "Practice squad"
    } else if (reserve) "On ${com.nflsim.engine.season.InjuredReserve.listName(player)}" else "On the 53") {
        if (onSquad) {
            val price = com.nflsim.engine.season.Transactions.price(dynasty.weeksLeft)
            val full = team.roster.size >= com.nflsim.engine.season.Transactions.ROSTER_LIMIT
            Text(
                if (full) "The 53 is full: release somebody to make room before promoting him."
                else "Promoted, he signs to the 53 for ${money(price)} - a year at the minimum, prorated for the weeks left.",
                style = NdTheme.type.caption, color = c.chalkDim,
            )
            PrimaryButton("Promote him to the 53", {
                scope.launch { store.signFreeAgent(player.id.v) }
            }, Modifier.padding(top = NdTheme.spacing.s), enabled = !full && !store.busy)
            SecondaryButton("Release him from the squad", {
                asking = Pending("Release ${player.name}?", "He leaves the practice squad and goes to the street; nothing is owed.",
                    "Release him", { store.releaseFromPracticeSquad(player.id.v) }, leaves = true)
            }, Modifier.padding(top = NdTheme.spacing.s), enabled = !store.busy)
        } else {
            val owed = player.contract?.deadCap(dynasty.year)
            // A hurt man is owed his pay for the games he will still miss (InjuredReserve.settlement).
            val settled = com.nflsim.engine.season.InjuredReserve.settlement(player, dynasty.year,
                com.nflsim.engine.season.InjuredReserve.gamesLeft(dynasty.wireWeek))
            val dead = owed?.let { it.copy(thisYear = it.thisYear + settled) }
            val cost = when {
                dead == null || (dead.thisYear == 0 && dead.nextYear == 0) -> "Nothing is owed."
                dead.nextYear > 0 -> "${money(dead.thisYear)} stays on this year's cap and ${money(dead.nextYear)} on next year's."
                else -> "${money(dead.thisYear)} stays on this year's cap."
            } + if (settled > 0) " That includes an injury settlement of ${money(settled)}: he is hurt." else ""
            val refusal = com.nflsim.engine.season.Transactions.squadRefusal(league, team.id, player.id)
            Text("Releasing him: $cost", style = NdTheme.type.caption, color = c.chalkDim)
            SecondaryButton("Release him", {
                asking = Pending("Release ${player.name}?", "$cost He goes to the street, and any club can sign him.",
                    "Release him", { store.releasePlayer(player.id.v) }, leaves = true)
            }, Modifier.padding(top = NdTheme.spacing.s), enabled = !store.busy)
            if (refusal == null && !reserve) {
                SecondaryButton("Move him to the practice squad", {
                    asking = Pending("Move ${player.name} to the practice squad?",
                        "He comes off the 53 and its cap. $cost He trains with the squad, and you can promote him again.",
                        "Move him", { store.releaseToPracticeSquad(player.id.v) }, leaves = false)
                }, Modifier.padding(top = NdTheme.spacing.s), enabled = !store.busy)
            } else if (refusal != null) {
                Text("Practice squad: $refusal", style = NdTheme.type.caption, color = c.chalkDim,
                    modifier = Modifier.padding(top = NdTheme.spacing.s))
            }
        }
    }
    asking?.let { a ->
        com.example.nflsimtext.ui.components.ActionDialog(a.title, onDismiss = { asking = null },
            situation = com.example.nflsimtext.ui.components.Situation.RED_ZONE) {
            Text(a.says, style = NdTheme.type.body, color = c.chalk)
            PrimaryButton(a.button, {
                asking = null
                scope.launch {
                    a.move()
                    if (a.leaves) onGone()
                }
            }, Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s), enabled = !store.busy)
            SecondaryButton("Never mind", { asking = null }, Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s))
        }
    }
}

/** Form shown from here, and called extreme from here (-100..100). */
private const val FORM_SHOWN = 25
private const val FORM_STRONG = 60

private val TRAITS: List<Pair<String, (Player) -> Int>> = listOf(
    "coachability" to { p: Player -> p.traits.coachability },
    "work ethic" to { p: Player -> p.traits.workEthic },
    "football iq" to { p: Player -> p.traits.footballIq },
    "consistency" to { p: Player -> p.traits.consistency },
    "clutch" to { p: Player -> p.traits.clutch },
    "injury proneness" to { p: Player -> p.traits.injuryProneness },
)

private fun bio(player: Player, dynasty: Dynasty, year: Int): String = buildString {
    append(player.position.label)
    player.jersey?.let { append(", #$it") }
    append(", age ${player.age(year)}")
    append(", " + (dynasty.league.teams.firstOrNull { it.id == player.teamId }?.name ?: "free agent"))
}

/**
 * Every cap figure in the engine is thousands - 840 is the league minimum,
 * $840k. Read as dollars, a $15M quarterback's deal showed on his card as
 * "$15k against the cap", which is what it said until this was fixed.
 */
/** The restructure the front office would make, by its label ("Half"), or none. */
internal fun restructureAdvice(label: String?): String =
    "Best: " + if (label == null) "leave it" else "restructure ${label.lowercase()}"

private fun money(thousands: Int): String = when {
    thousands >= 1_000 -> "$%.1fM".format(thousands / 1_000.0)
    else -> "$%dk".format(thousands)
}

/** THROW_ACC_SHORT reads as "Throw accuracy short" on a card. */
internal fun ratingLabel(rating: RatingId): String = rating.name
    .split('_')
    .joinToString(" ") { word ->
        when (word) {
            "ACC" -> "accuracy"
            "IQ" -> "IQ"
            "RESIST" -> "resistance"
            "RECOGNITION" -> "recognition"
            else -> word.lowercase()
        }
    }
    .replaceFirstChar { it.uppercase() }

/** His seasons on special teams - returns and coverage tackles - if he has any. */
private fun specialTeamsSheet(player: Player, dynasty: Dynasty): CareerSheet? {
    fun club(id: Int?) = dynasty.league.teams.firstOrNull { it.id.v == id }?.abbrev ?: "--"
    val seasons = seasonsFor(player, dynasty)
        .filter { with(it.stats) { kickReturns + puntReturns + specialTeamsTackles > 0 } }
    if (seasons.isEmpty()) return null
    return CareerSheet(
        listOf(ColumnSpec("Year", 1.0f), ColumnSpec("Club", 0.9f), ColumnSpec("KR", 0.6f, numeric = true),
            ColumnSpec("Yds", 0.8f, numeric = true), ColumnSpec("PR", 0.6f, numeric = true),
            ColumnSpec("Yds", 0.8f, numeric = true), ColumnSpec("Tkl", 0.6f, numeric = true)),
        seasons.map { s ->
            RowData(listOf(yearText(s, player, dynasty), club(s.team), "${s.stats.kickReturns}", "${s.stats.kickReturnYards}",
                "${s.stats.puntReturns}", "${s.stats.puntReturnYards}", "${s.stats.specialTeamsTackles}"))
        },
    )
}

/**
 * His seasons, newest first, with the one being played on top while it has
 * a line and is not yet in the career (it joins when the year turns over).
 */
private fun seasonsFor(player: Player, dynasty: Dynasty): List<com.nflsim.engine.model.CareerSeason> {
    val done = player.careerStats.seasons.sortedByDescending { it.year }
    val line = dynasty.playerStats[player.id.v]
    if (line == null || done.any { it.year == dynasty.year }) return done
    return listOf(com.nflsim.engine.model.CareerSeason(dynasty.year, player.teamId?.v, line)) + done
}

/** The year as a table prints it: a star on the season still being played. */
internal fun yearText(s: com.nflsim.engine.model.CareerSeason, player: Player, dynasty: Dynasty): String =
    if (s.year == dynasty.year && player.careerStats.seasons.none { it.year == s.year }) "${s.year}*" else "${s.year}"

/** A career table, shaped to the position: a guard has no stat line. */
private class CareerSheet(val columns: List<ColumnSpec>, val rows: List<RowData>)

private fun careerSheet(player: Player, dynasty: Dynasty): CareerSheet? {
    fun club(id: Int?) = dynasty.league.teams.firstOrNull { it.id.v == id }?.abbrev ?: "--"
    val seasons = seasonsFor(player, dynasty)
    val year = ColumnSpec("Year", 1.0f)
    val team = ColumnSpec("Club", 0.9f)
    return when (player.position) {
        Position.QB -> CareerSheet(
            listOf(year, team, ColumnSpec("Comp", 1.2f, numeric = true),
                ColumnSpec("Yards", 1.1f, numeric = true),
                ColumnSpec("TD", 0.6f, numeric = true), ColumnSpec("Int", 0.6f, numeric = true)),
            seasons.map { s ->
                RowData(listOf(
                    yearText(s, player, dynasty), club(s.team),
                    "${s.stats.completions}/${s.stats.passAttempts}",
                    "${s.stats.passYards}", "${s.stats.passTouchdowns}",
                    "${s.stats.interceptionsThrown}",
                ))
            },
        )
        Position.RB, Position.FB -> CareerSheet(
            listOf(year, team, ColumnSpec("Carries", 1.1f, numeric = true),
                ColumnSpec("Yards", 1.1f, numeric = true), ColumnSpec("TD", 0.6f, numeric = true)),
            seasons.map { s ->
                RowData(listOf(yearText(s, player, dynasty), club(s.team), "${s.stats.carries}",
                    "${s.stats.rushYards}", "${s.stats.rushTouchdowns}"))
            },
        )
        Position.WR, Position.TE -> CareerSheet(
            listOf(year, team, ColumnSpec("Catches", 1.1f, numeric = true),
                ColumnSpec("Yards", 1.1f, numeric = true), ColumnSpec("TD", 0.6f, numeric = true)),
            seasons.map { s ->
                RowData(listOf(yearText(s, player, dynasty), club(s.team), "${s.stats.receptions}",
                    "${s.stats.receivingYards}", "${s.stats.receivingTouchdowns}"))
            },
        )
        Position.EDGE, Position.DT, Position.LB, Position.CB, Position.S -> CareerSheet(
            listOf(year, team, ColumnSpec("Tackles", 1.1f, numeric = true),
                ColumnSpec("Sacks", 0.9f, numeric = true), ColumnSpec("Int", 0.6f, numeric = true)),
            seasons.map { s ->
                // Tackles read combined, the way a leaderboard does.
                RowData(listOf(yearText(s, player, dynasty), club(s.team), "${s.stats.combinedTackles}",
                    "${s.stats.sacks}", "${s.stats.interceptions}"))
            },
        )
        else -> null
    }
}

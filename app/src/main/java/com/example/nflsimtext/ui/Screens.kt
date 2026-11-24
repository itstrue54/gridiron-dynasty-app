package com.example.nflsimtext.ui

import com.example.nflsimtext.ui.components.FilterChipRow
import com.nflsim.engine.model.PlayerId
import com.nflsim.engine.stats.StatLine
import com.nflsim.engine.model.LeagueHistory
import com.nflsim.engine.model.ArchivedGame
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.example.nflsimtext.ui.components.ColumnSpec
import com.example.nflsimtext.ui.components.DataTable
import com.example.nflsimtext.ui.components.PlayEvent
import com.example.nflsimtext.ui.components.PlayLogEntry
import com.example.nflsimtext.ui.components.PrimaryButton
import com.example.nflsimtext.ui.components.RowData
import com.example.nflsimtext.ui.components.Scoreboard
import com.example.nflsimtext.ui.components.SecondaryButton
import com.example.nflsimtext.ui.components.Situation
import com.example.nflsimtext.ui.components.SituationBlock
import com.example.nflsimtext.ui.components.SortState
import com.example.nflsimtext.ui.components.StatusTag
import com.example.nflsimtext.ui.components.TagTone
import com.example.nflsimtext.ui.components.TeamMark
import com.example.nflsimtext.ui.components.TeamScore
import com.example.nflsimtext.ui.theme.NdTheme
import com.example.nflsimtext.ui.theme.ThemeSetting
import com.example.nflsimtext.ui.theme.next
import com.nflsim.engine.model.Conference
import com.nflsim.engine.model.Division
import com.nflsim.engine.model.NewsKind
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.Position
import com.nflsim.engine.model.TeamId
import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.ratings.ScoutingLens
import com.nflsim.engine.ratings.SchemeFitGrade
import com.nflsim.engine.ratings.TraitScouting
import com.nflsim.engine.ratings.overall
import com.nflsim.engine.ratings.schemeFit
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyPhase
import com.nflsim.engine.season.Schedule
import com.nflsim.engine.sim.DefenderPlay
import com.nflsim.engine.sim.PlayLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// Shared formatting. Records take an en dash, yardage a true minus
// (docs/DESIGN.md 3).
// ---------------------------------------------------------------------------

internal fun String.enDashed() = replace('-', '–')

internal fun signed(value: Int) = if (value >= 0) "+$value" else "−${-value}"

/**
 * How the user's club reads one of its own players (SPEC 4.6). Nothing in the
 * app shows a true rating: it shows what the club believes.
 */
internal fun lensFor(dynasty: Dynasty, player: Player): ScoutingLens = ScoutingLens.of(
    playerId = player.id.v,
    viewerId = dynasty.userTeamId.v,
    confidence = ScoutingLens.ownPlayer(player.clubYears, com.nflsim.engine.ratings.Scouting.department(dynasty.team, dynasty.league), dynasty.league.tuning.scouting),
    t = dynasty.league.tuning.scouting,
)

/**
 * Whether the user's staff has coached [player]: he is on the club's roster
 * or its practice squad (a squad man has no club of his own), or he is a free
 * agent whose last club was the user's. [lastClub] is that club when the
 * caller knows it - the market says where each man played last season -
 * otherwise it is read from the wire: the club that made his last move.
 */
internal fun knownBy(dynasty: Dynasty, player: Player, lastClub: TeamId? = null): Boolean {
    val user = dynasty.userTeamId
    if (player.teamId == user || player.id in dynasty.team.practiceSquad) return true
    if (player.teamId != null || player.status == com.nflsim.engine.model.PlayerStatus.PRACTICE_SQUAD) return false
    val last = lastClub?.v ?: dynasty.league.transactions.lastOrNull { it.player == player.id.v }?.team
    return last == user.v
}

/**
 * How the user's club reads any man: one its staff has coached as it knows
 * him, anyone else as a newcomer would (SPEC 4.6) - years with another club
 * teach the user's staff nothing.
 */
internal fun lensOf(dynasty: Dynasty, player: Player, lastClub: TeamId? = null): ScoutingLens =
    if (knownBy(dynasty, player, lastClub)) lensFor(dynasty, player)
    else ScoutingLens.of(
        playerId = player.id.v,
        viewerId = dynasty.userTeamId.v,
        confidence = ScoutingLens.ownPlayer(0, com.nflsim.engine.ratings.Scouting.department(dynasty.team, dynasty.league), dynasty.league.tuning.scouting),
        t = dynasty.league.tuning.scouting,
    )

/** Whether the club played in the week that just finished, rather than sat a bye. */
internal fun Dynasty.playedLastWeek(): Boolean = userResults().lastOrNull()?.week == week - 1

/** A club's mark, drawn from tokens: the league has no brand colours. */
@Composable
private fun Mark(abbrev: String) =
    TeamMark(abbrev, NdTheme.colors.sitNormal, NdTheme.colors.chalk)

@Composable
internal fun ScreenList(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) =
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = NdTheme.spacing.screen, end = NdTheme.spacing.screen,
            top = NdTheme.spacing.l, bottom = NdTheme.spacing.xxl,
        ),
        verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.blockGap),
        content = content,
    )

// ---------------------------------------------------------------------------
// Hub - the screen you live on
// ---------------------------------------------------------------------------

@Composable
fun HubScreen(
    dynasty: Dynasty,
    store: DynastyStore,
    scope: CoroutineScope,
    onNavigate: (Tab) -> Unit = {},
    /** The postseason is over without him calling it: the screen to go to is the app's to pick. */
    onPostseason: (Dynasty) -> Unit = {},
) {
    val c = NdTheme.colors
    val team = dynasty.team
    val record = dynasty.record()
    val next = dynasty.nextGame()
    val roster = dynasty.league.roster(team.id)
    // Who is calling about trades this week, for the hub's Trades link.
    androidx.compose.runtime.LaunchedEffect(dynasty) { store.refreshTradeOffers() }

    ScreenList {
        item {
            // Big type: the record drops under the club rather than fighting
            // its name for the line.
            val stacked = LocalConfiguration.current.fontScale > com.example.nflsimtext.ui.components.STACK_FONT_SCALE
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mark(team.abbrev)
                Column(Modifier.padding(start = NdTheme.spacing.m).weight(1f)) {
                    Text(team.name, style = NdTheme.type.display, color = c.chalk)
                    Text(
                        // The league's own name first, when the roster file gave it one.
                        listOf(dynasty.league.names.leagueShort, "${dynasty.league.divisionName(team)}, ${dynasty.year}")
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        style = NdTheme.type.body, color = c.chalkDim,
                    )
                    // Who is in charge, which the hub never used to say.
                    dynasty.league.coaches[team.staff.headCoach]?.let { coach ->
                        Text(
                            "${coach.name}, head coach",
                            style = NdTheme.type.caption, color = c.chalkDim,
                        )
                    }
                    if (stacked) {
                        Text(
                            record.recordText.enDashed(),
                            style = NdTheme.type.display, color = c.chalk,
                        )
                    }
                }
                if (!stacked) {
                    Text(record.recordText.enDashed(), style = NdTheme.type.display, color = c.chalk)
                }
            }
            Text(
                "${record.pointsFor} for, ${record.pointsAgainst} against " +
                    "(${signed(record.pointDifferential)})",
                style = NdTheme.type.body, color = c.chalkDim,
            )
        }

        // Men waiting on an answer about their contracts (SPEC 10.1).
        val demands = com.nflsim.engine.season.ContractDisputes
            .pending(dynasty.league, team.id, dynasty.playerStats)
        if (demands.isNotEmpty()) {
            item {
                SituationBlock(
                    if (demands.size == 1) "A contract to answer" else "${demands.size} contracts to answer",
                    situation = Situation.THIRD_DOWN,
                    onClick = { onNavigate(Tab.DEMANDS) },
                ) {
                    Text(
                        demands.take(2).joinToString("; ") {
                            "${it.player.position.label} ${it.player.name} wants ${it.market / 1000}M a year"
                        } + ". Every week you leave it costs him morale.",
                        style = NdTheme.type.body, color = c.chalkDim,
                    )
                }
            }
        }

        // Over the cap, from a release's dead money: the CBA gives a club a
        // week to get under it, and no signings until it does (Transactions.comply).
        val capSpace = com.nflsim.engine.season.Transactions.spaceFor(dynasty.league, team.id)
        if (capSpace < 0 && dynasty.phase == DynastyPhase.REGULAR_SEASON) {
            item {
                SituationBlock(
                    "Over the cap by ${capMoney(-capSpace)}",
                    situation = Situation.RED_ZONE,
                    onClick = { onNavigate(Tab.MARKET) },
                ) {
                    Text(overCapNote(), style = NdTheme.type.body, color = c.chalkDim)
                }
            }
        }

        // Injured reserve opens places the league's clubs fill on their own;
        // the user's are left open until the user fills them.
        val open = com.nflsim.engine.season.Transactions.ROSTER_LIMIT -
            com.nflsim.engine.season.RosterMoves.active(dynasty.league, team.id).size
        // What the front office just did, when the user asked it to fix the roster: said here, where he asked.
        store.frontOfficeReport?.takeIf { it.first == dynasty.week && dynasty.phase == DynastyPhase.REGULAR_SEASON }?.let { (_, report) ->
            item {
                SituationBlock("Front office", situation = Situation.THIRD_DOWN) {
                    Text(report, style = NdTheme.type.body, color = c.chalk)
                    SecondaryButton("Clear", { store.dismissFrontOfficeReport() }, Modifier.padding(top = NdTheme.spacing.s))
                }
            }
        }
        // A designated man whose window shuts this week, or a healed man the user has to designate:
        // the rules end his season if nobody acts, so the hub says so.
        val ir = com.nflsim.engine.season.InjuredReserve
        val calls = dynasty.league.roster(team.id).filter { ir.onReserve(it) && it.id.v !in dynasty.staffInjuryCalls && !dynasty.frontOfficeRoster }
        val closing = calls.filter { ir.designated(it) && it.returnWindow == 0 }
        val waiting = calls.filter { it.status == com.nflsim.engine.model.PlayerStatus.IR && !it.seasonEnding &&
            it.returnWindow == null && it.injuryWeeks == 0 && it.reserveGames >= ir.MIN_GAMES &&
            ir.designateRefusal(dynasty.league, team.id, it) == null }
        if ((closing.isNotEmpty() || waiting.isNotEmpty()) && dynasty.phase == DynastyPhase.REGULAR_SEASON) {
            item {
                SituationBlock("Injured reserve calls", situation = Situation.THIRD_DOWN, onClick = { onNavigate(Tab.MARKET) }) {
                    if (closing.isNotEmpty()) Text(
                        "Last week to activate: " + closing.joinToString(", ") { "${it.position.label} ${it.name}" } +
                            ". Not activated, his season is over.",
                        style = NdTheme.type.body, color = c.chalk)
                    if (waiting.isNotEmpty()) Text(
                        "Healthy and waiting for a designation: " + waiting.joinToString(", ") { "${it.position.label} ${it.name}" } +
                            ". ${ir.designationsLeft(dynasty.league, team.id)} of ${ir.DESIGNATIONS} left.",
                        style = NdTheme.type.body, color = c.chalkDim)
                    // An open place is the block below's to offer; this one offers only when the 53 is full.
                    if (open <= 0) FrontOfficeChoice(dynasty, store, scope)
                }
            }
        }
        if (open > 0 && dynasty.phase == DynastyPhase.REGULAR_SEASON) {
            item {
                // Name who went on reserve: an alert that does not say who got
                // hurt sends a new player hunting for it.
                val onReserve = dynasty.league.roster(team.id)
                    .filter(com.nflsim.engine.season.InjuredReserve::onReserve)
                    .joinToString(", ") { "${it.position.label} ${it.name}" }
                SituationBlock(
                    "${open} open ${if (open == 1) "spot" else "spots"} on the 53-man roster",
                    situation = Situation.RED_ZONE,
                    onClick = { onNavigate(Tab.MARKET) },
                ) {
                    Text(
                        (if (onReserve.isNotEmpty()) "On reserve: $onReserve. " else "") +
                            openSpotsAdvice(open, overCap = capSpace < 0),
                        style = NdTheme.type.body, color = c.chalkDim,
                    )
                    FrontOfficeChoice(dynasty, store, scope)
                }
            }
        }

        // The season's calendar: the trade deadline above all, while it can still be used.
        val milestones = hubMilestones(dynasty)
        if (milestones.isNotEmpty()) {
            item {
                val pressing = milestones.any { it.soon }
                SituationBlock(
                    "Season calendar",
                    situation = if (pressing) Situation.THIRD_DOWN else Situation.NORMAL,
                    onClick = if (com.nflsim.engine.season.TradeDesk.open(dynasty)) ({ onNavigate(Tab.TRADES) }) else null,
                ) {
                    milestones.forEach { m ->
                        Text(m.title, style = NdTheme.type.label, color = if (m.soon) c.chalk else c.chalkDim)
                        Text(m.detail, style = NdTheme.type.body, color = c.chalkDim,
                            modifier = Modifier.padding(bottom = NdTheme.spacing.xs))
                    }
                }
            }
        }

        // A new dynasty's first hub says how a week works, once.
        if (dynasty.league.history.seasons.isEmpty() && dynasty.week == 1 &&
            dynasty.phase == DynastyPhase.REGULAR_SEASON && dynasty.results.isEmpty()
        ) {
            item { WelcomeCard(onGlossary = { onNavigate(Tab.GLOSSARY) }) }
        }

        item {
            Column {
                Text(nextUpTitle(dynasty, next), style = NdTheme.type.headline, color = c.chalk)
                Text(nextUpDetail(dynasty, next), style = NdTheme.type.body, color = c.chalkDim)
                Spacer(Modifier.height(NdTheme.spacing.m))
                PrimaryButton(
                    text = when (dynasty.phase) {
                        DynastyPhase.PLAYOFFS -> "Play the postseason"
                        // Back to whichever step is in hand: leaving one by
                        // the bottom bar must not throw its decisions away.
                        DynastyPhase.OFFSEASON -> when {
                            store.cutdown != null -> "Back to camp"
                            store.draftRoom != null -> "Back to the draft room"
                            store.freeAgency != null -> "Back to free agency"
                            store.contracts != null -> "Back to your contracts"
                            else -> "Start the offseason"
                        }
                        else -> "Play week ${dynasty.week}"
                    },
                    onClick = {
                        // The year turns over through the club's own decisions:
                        // its expiring contracts first, then the draft room.
                        if (dynasty.phase == DynastyPhase.OFFSEASON) {
                            when {
                                store.cutdown != null -> onNavigate(Tab.CUTDOWN)
                                store.draftRoom != null -> onNavigate(Tab.DRAFT)
                                store.freeAgency != null -> onNavigate(Tab.FREE_AGENCY)
                                store.contracts != null -> onNavigate(Tab.CONTRACTS)
                                else -> scope.launch {
                                    store.openContracts()
                                    if (store.contracts != null) onNavigate(Tab.CONTRACTS)
                                }
                            }
                        } else {
                            scope.launch {
                                val wasPlayoffs = dynasty.phase == DynastyPhase.PLAYOFFS
                                store.advance()
                                val now = store.dynasty
                                when {
                                    now == null -> Unit
                                    // The postseason's games are not the week's: his last one, or nothing to show.
                                    wasPlayoffs -> onPostseason(now)
                                    // Straight to the game the club just played.
                                    now.playedLastWeek() -> onNavigate(Tab.GAME)
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !store.busy,
                )
                // The spring window for the staff (offseason.Staffing): it
                // closes when the offseason starts.
                if (store.staffingOpen) {
                    // Jobs that will be empty when the offseason starts - let go,
                    // promoted away, retiring - and nobody agreed for them: the
                    // front office fills them unless the user does first.
                    val spring = remember(dynasty) { com.nflsim.engine.offseason.Staffing.spring(dynasty) }
                    val open = remember(dynasty, spring) {
                        val shown = com.nflsim.engine.offseason.Staffing.withPending(dynasty, spring.league)
                        com.nflsim.engine.offseason.Staffing.vacancies(shown.league, dynasty.userTeamId)
                    }
                    val notes = remember(dynasty, spring) { com.nflsim.engine.offseason.Staffing.leavingNotes(dynasty, spring) }
                    SecondaryButton(
                        staffButton(open.size),
                        { onNavigate(Tab.STAFF) },
                        Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s),
                        enabled = !store.busy,
                    )
                    open.mapNotNull { notes[it] }.forEach {
                        Text(it, style = NdTheme.type.caption, color = c.chalkDim, modifier = Modifier.padding(top = NdTheme.spacing.xs))
                    }
                }
                // Calling the plays himself (SPEC 5.4): the same week, with his
                // game waiting on him at each snap - or in the postseason, each
                // of his playoff games in turn. Only with a game to play.
                val inThePlayoffs = dynasty.phase == DynastyPhase.PLAYOFFS &&
                    com.nflsim.engine.model.Conference.entries.any { dynasty.userTeamId in com.nflsim.engine.season.DynastyEngine.seeds(dynasty, it) }
                if (inThePlayoffs || dynasty.phase == DynastyPhase.REGULAR_SEASON &&
                    dynasty.schedule.week(dynasty.week).any { it.involves(dynasty.userTeamId) }
                ) {
                    SecondaryButton(
                        "Call the plays yourself",
                        {
                            scope.launch { launch { store.playLive() }; onNavigate(Tab.LIVE) }
                        },
                        Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s),
                        enabled = !store.busy && store.live == null,
                    )
                    Text(
                        "Play the week and your coordinators call your game. Call it yourself and " +
                            "it stops at each of your snaps.",
                        style = NdTheme.type.caption, color = c.chalkDim,
                        modifier = Modifier.padding(top = NdTheme.spacing.xs),
                    )
                }
                // Grouped by what they are for, so a new player can tell the
                // club's work from the league's news, with settings out of the
                // way. One flat row of fifteen equal links was the first thing
                // every tester in the fresh-eyes review stumbled on.
                HubGroup("Game day") {
                    if (dynasty.lastGame != null) HubLink("Last game") { onNavigate(Tab.GAME) }
                    HubLink("Game plan") { onNavigate(Tab.PLAN) }
                }
                HubGroup("Your club") {
                    if (com.nflsim.engine.season.TradeDesk.open(dynasty)) {
                        val calling = store.tradeOffers.size
                        HubLink(if (calling > 0) "Trades ($calling calling)" else "Trades") { onNavigate(Tab.TRADES) }
                    }
                    HubLink("Free agents") { onNavigate(Tab.MARKET) }
                    HubLink("Demands") { onNavigate(Tab.DEMANDS) }
                    HubLink("Staff") { onNavigate(Tab.STAFF) }
                    HubLink("Scouting") { onNavigate(Tab.SCOUTING) }
                }
                HubGroup("League") {
                    HubLink("Transactions") { onNavigate(Tab.WIRE) }
                    HubLink("News") { onNavigate(Tab.NEWS) }
                    HubLink("Leaders") { onNavigate(Tab.LEADERS) }
                    HubLink("Honours") { onNavigate(Tab.HONOURS) }
                    HubLink("History") { onNavigate(Tab.HISTORY) }
                }
                Row {
                    HubLink("Glossary") { onNavigate(Tab.GLOSSARY) }
                    HubLink("Settings: theme, saves, tuning") { onNavigate(Tab.SETTINGS) }
                }
            }
        }

        val hurt = roster.filter { it.injuryWeeks > 0 }.sortedByDescending { it.injuryWeeks }
        val expiring = roster.count { p ->
            p.contract?.let { it.signedYear + it.years - 1 <= dynasty.year } ?: false
        }
        // A squad another club raided stays short until the user fills it.
        val squadShort = com.nflsim.engine.season.PracticeSquads.SIZE - team.practiceSquad.size
        if (hurt.isNotEmpty() || expiring > 0 || squadShort > 0) {
            item {
                SituationBlock(
                    "Needs attention",
                    situation = if (hurt.isNotEmpty()) Situation.RED_ZONE else Situation.NORMAL,
                ) {
                    hurt.take(3).forEach { p ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = NdTheme.spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${p.name}, ${p.position.label}",
                                style = NdTheme.type.data, color = c.chalk,
                                modifier = Modifier.weight(1f),
                            )
                            StatusTag(
                                // Longer than the season has left is out for the season,
                                // whether that reads as 25 weeks or 30.
                                injuryLabel(p.injuryWeeks, dynasty),
                                if (p.injuryWeeks > 4) TagTone.URGENT else TagTone.NEUTRAL,
                            )
                        }
                    }
                    if (hurt.size > 3) {
                        Text(
                            "${hurt.size - 3} more hurt.",
                            style = NdTheme.type.body, color = c.chalkDim,
                        )
                    }
                    if (expiring > 0) {
                        Text(
                            if (expiring == 1) "1 contract expires after the season."
                            else "$expiring contracts expire after the season.",
                            style = NdTheme.type.body, color = c.chalkDim,
                        )
                    }
                    if (squadShort > 0) {
                        Text(
                            "The practice squad is ${team.practiceSquad.size} of " +
                                "${com.nflsim.engine.season.PracticeSquads.SIZE}. Fill it in Free agents.",
                            style = NdTheme.type.body, color = c.chalkDim,
                        )
                    }
                }
            }
        }

        val news = hubNews(dynasty.news, dynasty.userTeam)
        if (news.isNotEmpty()) {
            item {
                SituationBlock(
                    "News",
                    meta = "Week ${news.first().week}",
                    situation = if (news.any { it.kind == NewsKind.INJURY && it.team == dynasty.userTeam })
                        Situation.RED_ZONE else Situation.NORMAL,
                ) {
                    news.forEach { story -> NewsLine(story, dynasty.userTeam) }
                    // A busy week files more than the hub carries; the rest is a tap away.
                    if (dynasty.news.size > news.size) {
                        HubLink("All the news (${dynasty.news.size})") { onNavigate(Tab.NEWS) }
                    }
                }
            }
        }

        val last = dynasty.userResults().lastOrNull()
        if (last != null) {
            item {
                val us = last.scoreFor(dynasty.userTeamId)
                val them = last.scoreAgainst(dynasty.userTeamId)
                val opponent = dynasty.league.team(last.opponentOf(dynasty.userTeamId)!!)
                val verdict = if (us > them) "Won" else if (us < them) "Lost" else "Tied"
                SituationBlock("Last result", meta = "Week ${last.week}") {
                    Text(
                        "$verdict $us–$them " +
                            "${if (last.home == dynasty.userTeamId) "vs" else "at"} ${opponent.name}",
                        style = NdTheme.type.data, color = c.chalk,
                    )
                    SecondaryButton(
                        "See the box score",
                        { onNavigate(Tab.BOX) },
                        Modifier.padding(top = NdTheme.spacing.s),
                    )
                }
            }
        }

        item {
            SituationBlock(dynasty.league.divisionName(team), meta = "Week ${dynasty.week}") {
                DataTable(
                    columns = listOf(
                        ColumnSpec("Team", 2.2f),
                        ColumnSpec("W–L", 1.1f),
                        ColumnSpec("For", 0.9f, numeric = true),
                        ColumnSpec("Against", 1.1f, numeric = true),
                    ),
                    rows = dynasty.standings().division(team.conference, team.division).map { id ->
                        val r = dynasty.standings().record(id)
                        RowData(
                            listOf(
                                dynasty.league.team(id).nickname,
                                r.recordText.enDashed(),
                                "${r.pointsFor}",
                                "${r.pointsAgainst}",
                            ),
                            highlight = id == dynasty.userTeamId,
                        )
                    },
                )
            }
        }
    }
}

/**
 * The week's news as the hub carries it: newest first, and no more than
 * [NEWS_PER_KIND] of any one kind. Benchings are filed last, so taking the
 * five newest buried the week's results under four men losing their places.
 *
 * One line a man within a kind: a holdout and his club's answer are one
 * story, and the answer is the news. Otherwise one holdout took the whole
 * quota and the week's others never showed. Stories about [userTeam]'s club
 * always make it, ahead of the cap.
 */
internal fun hubNews(all: List<com.nflsim.engine.model.NewsEvent>, userTeam: Int? = null): List<com.nflsim.engine.model.NewsEvent> {
    val stories = all.asReversed()
        .withIndex()
        .distinctBy { (i, it) -> if (it.player != null) Pair(it.kind, it.player) else i }
        .map { it.value }
    val ours = stories.filter { userTeam != null && it.team == userTeam }.take(NEWS_SHOWN)
    val rest = stories.filter { it !in ours }
        .groupBy { it.kind }
        .flatMap { (_, of) -> of.take(NEWS_PER_KIND) }
        .sortedBy { stories.indexOf(it) }
        .take(NEWS_SHOWN - ours.size)
    return (ours + rest).sortedBy { stories.indexOf(it) }
}

/** One story, tagged by kind; the user's club's in full chalk. */
@Composable
internal fun NewsLine(story: com.nflsim.engine.model.NewsEvent, userTeam: Int) {
    val c = NdTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(vertical = NdTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusTag(label(story.kind), tone(story.kind), Modifier.padding(end = NdTheme.spacing.s))
        Text(
            story.headline,
            style = NdTheme.type.body,
            color = if (story.team == userTeam) c.chalk else c.chalkDim,
        )
    }
}

/**
 * What to call an injury: weeks, until the weeks run past what the season
 * has left - counting the playoffs, which a club has to plan for.
 */
internal fun injuryLabel(weeks: Int, dynasty: Dynasty): String {
    val left = (Schedule.WEEKS - dynasty.week + 1 + PLAYOFF_WEEKS).coerceAtLeast(1)
    return when {
        weeks >= left -> "Out for the season"
        weeks == 1 -> "Out 1 week"
        else -> "Out $weeks weeks"
    }
}

/** Wild card, divisional, conference, final. */
private const val PLAYOFF_WEEKS = 4

/** How much of the week's news the hub carries, and how much of any one kind. */
private const val NEWS_SHOWN = 5
private const val NEWS_PER_KIND = 2

private fun label(kind: NewsKind) = when (kind) {
    NewsKind.INJURY -> "Hurt"
    NewsKind.PERFORMANCE -> "Game"
    NewsKind.MILESTONE -> "Mark"
    NewsKind.HOT_SEAT -> "Seat"
    NewsKind.BENCHING -> "Bench"
    NewsKind.DISPUTE -> "Deal"
    NewsKind.POACHED -> "Squad"
    NewsKind.TRADE -> "Trade"
    NewsKind.STORY -> "Story"
}

private fun tone(kind: NewsKind) = when (kind) {
    NewsKind.INJURY -> TagTone.URGENT
    // Stripe belongs to the club's own row in the division table below.
    NewsKind.HOT_SEAT -> TagTone.NEUTRAL
    NewsKind.MILESTONE -> TagTone.INFO
    NewsKind.PERFORMANCE -> TagTone.NEUTRAL
    NewsKind.BENCHING -> TagTone.INFO
    NewsKind.DISPUTE -> TagTone.INFO
    NewsKind.POACHED -> TagTone.URGENT
    NewsKind.TRADE -> TagTone.INFO
    NewsKind.STORY -> TagTone.CAUTION
}

/** A labelled group of hub links; wrapped, not scrolled, so none sits off the edge. */
@Composable
private fun HubGroup(title: String, links: @Composable () -> Unit) {
    Text(
        title.uppercase(), style = NdTheme.type.label, color = NdTheme.colors.chalkDim,
        modifier = Modifier.padding(top = NdTheme.spacing.m),
    )
    FlowRow(Modifier.fillMaxWidth()) { links() }
}

@Composable
private fun HubLink(text: String, onClick: () -> Unit) = TextButton(onClick = onClick) {
    Text(text, style = NdTheme.type.label, color = NdTheme.colors.pylonText)
}

private fun nextUpTitle(dynasty: Dynasty, next: com.nflsim.engine.season.Matchup?): String = when {
    dynasty.phase == DynastyPhase.OFFSEASON -> "Season complete"
    next == null && dynasty.phase == DynastyPhase.REGULAR_SEASON -> "Week ${dynasty.week}, bye"
    next != null -> {
        val opponent = dynasty.league.team(next.opponentOf(dynasty.userTeamId)!!)
        "${if (next.home == dynasty.userTeamId) "vs" else "at"} ${opponent.name}"
    }
    else -> "Playoffs"
}

private fun nextUpDetail(dynasty: Dynasty, next: com.nflsim.engine.season.Matchup?): String = when {
    dynasty.phase == DynastyPhase.OFFSEASON -> {
        val champ = dynasty.champion?.let { dynasty.league.team(TeamId(it)).name }
        if (champ != null) "$champ took the title. Players develop, contracts expire, the draft runs."
        else "Players develop, contracts expire, the draft runs."
    }
    next == null && dynasty.phase == DynastyPhase.REGULAR_SEASON -> "Nobody to play this week."
    next != null -> {
        val opponent = dynasty.league.team(next.opponentOf(dynasty.userTeamId)!!)
        val r = dynasty.standings().record(opponent.id).recordText.enDashed()
        "Week ${dynasty.week}, $r, ${SchemeCatalog[opponent.offenseScheme].name}"
    }
    else -> "The bracket is set."
}

// ---------------------------------------------------------------------------

@Composable
fun StandingsScreen(dynasty: Dynasty) {
    val standings = dynasty.standings()
    ScreenList {
        Conference.entries.forEach { conference ->
            Division.entries.forEach { division ->
                item {
                    SituationBlock(
                        dynasty.league.names.division(conference, division),
                        meta = "Week ${dynasty.week}",
                    ) {
                        DataTable(
                            columns = listOf(
                                ColumnSpec("Team", 2.2f),
                                ColumnSpec("W–L", 1.1f),
                                ColumnSpec("For", 0.9f, numeric = true),
                                ColumnSpec("Against", 1.1f, numeric = true),
                            ),
                            rows = standings.division(conference, division).map { id ->
                                val r = standings.record(id)
                                RowData(
                                    listOf(
                                        dynasty.league.team(id).nickname,
                                        r.recordText.enDashed(),
                                        "${r.pointsFor}",
                                        "${r.pointsAgainst}",
                                    ),
                                    highlight = id == dynasty.userTeamId,
                                )
                            },
                        )
                    }
                }
            }
        }
        item {
            val season = remember(dynasty) { com.nflsim.data.export.SeasonExporter.current(dynasty) }
            SeasonShareBlock(season, dynasty.league, dynasty.userTeamId)
        }
    }
}

// ---------------------------------------------------------------------------

private val ROSTER_ORDER = listOf(
    Position.QB, Position.RB, Position.FB, Position.WR, Position.TE,
    Position.LT, Position.LG, Position.C, Position.RG, Position.RT,
    Position.EDGE, Position.DT, Position.LB, Position.CB, Position.S,
    Position.K, Position.P, Position.LS,
)

@Composable
fun RosterScreen(
    dynasty: Dynasty,
    onDepthChart: () -> Unit = {},
    onPlayer: (Int) -> Unit = {},
    /** Opened from a game he is calling: the way back to it, and nothing to change but the depth chart. */
    onBackToGame: (() -> Unit)? = null,
    /** Men hurt in the game under way. */
    hurtNow: Set<Int> = emptySet(),
    /** In a game, each defender's reps in it so far (defenderTally). */
    today: Map<Int, StatLine> = emptyMap(),
    /** The club on show: the user's, or any other to scout. Out of a game, [onClub] switches it. */
    club: TeamId = dynasty.userTeamId,
    onClub: ((TeamId) -> Unit)? = null,
    /** What the last roster move did, and the way to clear it. */
    message: String? = null,
    onDismiss: () -> Unit = {},
) {
    val c = NdTheme.colors
    val own = club == dynasty.userTeamId
    val team = dynasty.league.team(club)
    // Scheme and Fit are always the user's: another club's man is scouted for what he would be here.
    val offense = SchemeCatalog.tuned(dynasty.team.offenseScheme, dynasty.league.tuning)
    val defense = SchemeCatalog.tuned(dynasty.team.defenseScheme, dynasty.league.tuning)
    val theirOffense = SchemeCatalog.tuned(team.offenseScheme, dynasty.league.tuning)
    val theirDefense = SchemeCatalog.tuned(team.defenseScheme, dynasty.league.tuning)
    val roster = dynasty.league.roster(team.id)
    val squad = team.practiceSquad.mapNotNull { dynasty.league.playersById[it] }
    var choosingClub by remember { mutableStateOf(false) }
    // One position filter for the screen: the roster, its squad and its defensive report all follow it.
    var filter by remember { mutableStateOf(com.example.nflsimtext.ui.components.PositionFilter.ALL) }
    var sort by remember { mutableStateOf(SortState(3)) }

    val shown = roster.filter { com.example.nflsimtext.ui.components.PositionFilter.shows(filter, it) }
        .sortedWith(rosterOrder(dynasty, sort))
    val squadShown = squad.filter { com.example.nflsimtext.ui.components.PositionFilter.shows(filter, it) }

    ScreenList {
        item {
            Column {
                Text(team.name, style = NdTheme.type.display, color = c.chalk)
                Text(
                    "Offense ${theirOffense.name}, fit ${SchemeFitGrade.letter(SchemeFitGrade.side(roster, theirOffense, true))}",
                    style = NdTheme.type.body, color = c.chalkDim,
                )
                Text(
                    "Defense ${theirDefense.name}, fit ${SchemeFitGrade.letter(SchemeFitGrade.side(roster, theirDefense, false))}",
                    style = NdTheme.type.body, color = c.chalkDim,
                )
                onBackToGame?.let { SecondaryButton("Back to the game", it, Modifier.padding(top = NdTheme.spacing.s)) }
                // Any club's roster, to scout it; the user's own is the one he can change.
                onClub?.let { pick ->
                    SecondaryButton(if (choosingClub) "Keep ${team.abbrev}" else "See another club's roster",
                        { choosingClub = !choosingClub }, Modifier.padding(top = NdTheme.spacing.s))
                    if (choosingClub) {
                        androidx.compose.foundation.layout.FlowRow(
                            Modifier.padding(top = NdTheme.spacing.s),
                            horizontalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                            verticalArrangement = Arrangement.spacedBy(NdTheme.spacing.s),
                        ) {
                            dynasty.league.teams.sortedBy { it.abbrev }.forEach { t ->
                                com.example.nflsimtext.ui.components.Chip(
                                    if (t.id == dynasty.userTeamId) "${t.abbrev} (yours)" else t.abbrev, t.id == club,
                                ) { pick(t.id); choosingClub = false }
                            }
                        }
                    }
                    if (!own) SecondaryButton("Back to ${dynasty.team.abbrev}", { pick(dynasty.userTeamId) },
                        Modifier.padding(top = NdTheme.spacing.s))
                }
                if (own) SecondaryButton(
                    "Set the depth chart", onDepthChart,
                    Modifier.padding(top = NdTheme.spacing.s),
                )
                // SPEC 9.4: the roster leaves in the shape the game reads back.
                var exported by remember { mutableStateOf<String?>(null) }
                val context = LocalContext.current
                if (onBackToGame == null && own) SecondaryButton(
                    "Export this roster",
                    {
                        exported = try {
                            "Saved to " + RosterExport.write(dynasty.league, context, team.abbrev)
                        } catch (e: Exception) {
                            e.message ?: "The file would not write."
                        }
                    },
                )
                exported?.let {
                    Text(it, style = NdTheme.type.caption, color = c.chalkDim)
                }
            }
        }
        message?.let { note ->
            item {
                SituationBlock("Last move", situation = com.example.nflsimtext.ui.components.Situation.THIRD_DOWN) {
                    Text(note, style = NdTheme.type.body, color = c.chalk)
                    SecondaryButton("Clear", onDismiss, Modifier.padding(top = NdTheme.spacing.s))
                }
            }
        }
        // In a game, who the defence is losing with today, before the roster.
        if (onBackToGame != null) {
            val name = { id: Int -> dynasty.league.playersById[PlayerId(id)]?.let { "${it.position.label} ${it.name}" } ?: "" }
            val reps = defenderRows(today, name)
            item {
                SituationBlock("Defense today", meta = "this game") {
                    if (reps.isEmpty()) {
                        Text("No reps counted yet today.", style = NdTheme.type.body, color = c.chalkDim)
                    } else {
                        DataTable(columns = DEFENDER_COLUMNS, rows = reps)
                    }
                    Text(DEFENDER_NOTE, style = NdTheme.type.caption, color = c.chalkDim,
                        modifier = Modifier.padding(top = NdTheme.spacing.xs))
                }
            }
        }
        item {
            com.example.nflsimtext.ui.components.PositionFilterRow(roster + squad, filter, { filter = it })
        }
        // What the columns are, before the first time anyone has to guess.
        item {
            Column {
                Text(
                    (if (own) "" else "Another club's men, as your scouts see them from outside. ") +
                        "Ovr is how good he is. Scheme is how good he is in your schemes. " +
                        "Fit grades how well he suits them, A to F.",
                    style = NdTheme.type.caption, color = c.chalkDim,
                )
                com.example.nflsimtext.ui.components.RatingLegend(Modifier.padding(top = NdTheme.spacing.xs))
            }
        }
        item {
            DataTable(
                columns = listOf(
                    // EDGE is the widest label the position column carries, and
                    // a rating the club is still guessing at prints as a band.
                    ColumnSpec("Pos", 1.0f),
                    ColumnSpec("Player", 2.2f),
                    ColumnSpec("Age", 0.6f, numeric = true),
                    ColumnSpec("Ovr", 1.1f, numeric = true, tier = true),
                    ColumnSpec("Scheme", 1.1f, numeric = true, tier = true),
                    ColumnSpec("Fit", 0.6f, numeric = true),
                ),
                rows = shown.map { p ->
                    val scheme = if (p.position.isOffense) offense else defense
                    val lens = lensOf(dynasty, p)
                    RowData(
                        listOf(
                            p.position.label,
                            if (p.id.v in hurtNow) "${p.name} (hurt today)" else p.name,
                            "${p.age(dynasty.year)}",
                            lens.view(overall(p)).text,
                            lens.view(overall(p, scheme)).text,
                            SchemeFitGrade.letter(schemeFit(p, scheme)),
                        ),
                        // In a game, the roster is to read: his card's moves wait for the final whistle.
                        onClick = if (onBackToGame != null) null else ({ onPlayer(p.id.v) }),
                    )
                },
                sort = sort,
                onSort = { column ->
                    sort = if (sort.column == column) sort.copy(descending = !sort.descending)
                    else SortState(column)
                },
            )
        }
        item {
            Text(
                when {
                    onBackToGame != null -> "Set the depth chart to move a man up or down; the rest waits for the final whistle."
                    own -> "Tap a player for his card, and for what to do with him: release him, or send him to the practice squad."
                    else -> "Tap a player for his card."
                },
                style = NdTheme.type.caption, color = c.chalkDim,
            )
        }
        // The club's practice squad, out of a game: promoted or released from his card.
        if (onBackToGame == null) item {
            SituationBlock("Practice squad", meta = "${squad.size} of ${com.nflsim.engine.season.PracticeSquads.SIZE}") {
                val vets = squad.count(com.nflsim.engine.season.PracticeSquads::isVeteran)
                Text(
                    "Veterans (more than ${com.nflsim.engine.season.PracticeSquads.DEVELOPMENTAL_SEASONS} accrued seasons): " +
                        "$vets of ${com.nflsim.engine.season.PracticeSquads.VETERANS} places" +
                        if (vets < com.nflsim.engine.season.PracticeSquads.VETERANS) " - ${com.nflsim.engine.season.PracticeSquads.VETERANS - vets} open." else " - all taken.",
                    style = NdTheme.type.data, color = c.chalk,
                    modifier = Modifier.padding(bottom = NdTheme.spacing.xs),
                )
                if (squadShown.isEmpty()) {
                    Text(if (squad.isEmpty()) "Nobody on the squad." else "Nobody on the squad at $filter.",
                        style = NdTheme.type.body, color = c.chalkDim)
                } else {
                    DataTable(
                        columns = listOf(
                            ColumnSpec("Pos", 1.0f), ColumnSpec("Player", 2.2f),
                            ColumnSpec("Age", 0.6f, numeric = true), ColumnSpec("Ovr", 1.1f, numeric = true, tier = true),
                            ColumnSpec("Fit", 0.6f, numeric = true),
                        ),
                        rows = squadShown.sortedWith(compareBy({ ROSTER_ORDER.indexOf(it.position) }, { it.lastName })).map { p ->
                            val scheme = if (p.position.isOffense) offense else defense
                            RowData(
                                listOf(p.position.label, squadName(p), "${p.age(dynasty.year)}",
                                    lensOf(dynasty, p).view(overall(p, scheme)).text, SchemeFitGrade.letter(schemeFit(p, scheme))),
                                onClick = { onPlayer(p.id.v) },
                            )
                        },
                    )
                    Text(
                        if (own) "Tap a man to promote him to the 53 or release him." else "Squad men can be signed away to your 53 in Free agents.",
                        style = NdTheme.type.caption, color = c.chalkDim,
                        modifier = Modifier.padding(top = NdTheme.spacing.xs),
                    )
                }
            }
        }
        // The season's defensive reps, worst first: where to look for a replacement.
        if (shown.any { !it.position.isOffense }) {
            val season = dynasty.playerStats.filterKeys { id -> shown.any { it.id.v == id && !it.position.isOffense } }
            val reps = defenderRows(season, { id -> dynasty.league.playersById[PlayerId(id)]?.let { "${it.position.label} ${it.name}" } ?: "" },
                if (onBackToGame != null) null else onPlayer)
            item {
                SituationBlock("Defensive report", meta = "${dynasty.year} season") {
                    if (reps.isEmpty()) {
                        Text("No reps counted yet this season.", style = NdTheme.type.body, color = c.chalkDim)
                    } else {
                        DataTable(columns = DEFENDER_COLUMNS, rows = reps)
                    }
                    Text(DEFENDER_NOTE, style = NdTheme.type.caption, color = c.chalkDim,
                        modifier = Modifier.padding(top = NdTheme.spacing.xs))
                }
            }
        }
    }
}

private fun rosterOrder(dynasty: Dynasty, sort: SortState): Comparator<Player> {
    val scheme = { p: Player ->
        val team = dynasty.team
        SchemeCatalog.tuned(
            if (p.position.isOffense) team.offenseScheme else team.defenseScheme,
            dynasty.league.tuning,
        )
    }
    // A club orders its roster by what it believes, not by the truth.
    val by: Comparator<Player> = when (sort.column) {
        0, 1 -> compareBy({ ROSTER_ORDER.indexOf(it.position) }, { it.lastName })
        2 -> compareBy { it.age(dynasty.year) }
        4 -> compareBy { lensOf(dynasty, it).view(overall(it, scheme(it))).point }
        5 -> compareBy { schemeFit(it, scheme(it)) }
        else -> compareBy { lensOf(dynasty, it).view(overall(it)).point }
    }
    return if (sort.descending && sort.column !in setOf(0, 1)) by.reversed() else by
}

// ---------------------------------------------------------------------------

@Composable
fun ScheduleScreen(dynasty: Dynasty, onGame: (ArchivedGame) -> Unit = {}) {
    val us = dynasty.userTeam
    val archive = dynasty.league.history.games.filter { it.involves(us) }
    val years = (archive.map { it.year } + dynasty.year).distinct().sortedDescending()
    var year by remember(dynasty.year) { mutableStateOf(dynasty.year) }

    ScreenList {
        if (years.size > 1) {
            item { FilterChipRow(years.map { "$it" }, "$year", { year = it.toInt() }) }
        }
        item {
            val played = archive.filter { it.year == year }.associateBy { it.week }
            val current = year == dynasty.year
            SituationBlock(
                "$year schedule",
                meta = if (current) "Week ${dynasty.week}" else "Tap a game for its box score",
            ) {
                val games = if (current) dynasty.schedule.forTeam(dynasty.userTeamId) else emptyList()
                val bye = if (current) dynasty.schedule.byeWeek(dynasty.userTeamId) else null
                val weeks = ((if (current) (1..Schedule.WEEKS).toList() else emptyList()) + played.keys)
                    .distinct().sorted()
                DataTable(
                    columns = listOf(
                        ColumnSpec("Wk", 0.7f),
                        ColumnSpec("", 0.5f),
                        ColumnSpec("Opponent", 2.5f),
                        ColumnSpec("Result", 1.2f),
                    ),
                    rows = weeks.map { week ->
                        val archived = played[week]
                        val game = games.firstOrNull { it.week == week }
                        when {
                            archived != null -> {
                                val home = archived.home == us
                                val opponent = dynasty.league.team(TeamId(if (home) archived.away else archived.home))
                                val mine = if (home) archived.homeScore else archived.awayScore
                                val theirs = if (home) archived.awayScore else archived.homeScore
                                RowData(
                                    listOf(
                                        weekLabel(week), if (home) "vs" else "at", opponent.name,
                                        "${if (mine > theirs) "W" else if (mine < theirs) "L" else "T"} $mine–$theirs",
                                    ),
                                    onClick = { onGame(archived) },
                                )
                            }
                            game != null -> RowData(
                                listOf(
                                    weekLabel(week),
                                    if (game.home == dynasty.userTeamId) "vs" else "at",
                                    dynasty.league.team(game.opponentOf(dynasty.userTeamId)!!).name,
                                    // Played before box scores were kept: the score, if the season has it.
                                    dynasty.results.firstOrNull { it.week == week && it.involves(dynasty.userTeamId) }
                                        ?.let { r ->
                                            val m = r.scoreFor(dynasty.userTeamId)
                                            val t = r.scoreAgainst(dynasty.userTeamId)
                                            "${if (m > t) "W" else if (m < t) "L" else "T"} $m–$t"
                                        } ?: "",
                                ),
                                highlight = current && week == dynasty.week,
                            )
                            else -> RowData(listOf(weekLabel(week), "", if (week == bye) "Bye" else "", ""))
                        }
                    },
                )
            }
        }
    }
}

/** Regular-season weeks by number; the playoff rounds after them by name. */
private fun weekLabel(week: Int): String = when (week - Schedule.WEEKS) {
    in Int.MIN_VALUE..0 -> "$week"
    1 -> "WC"
    2 -> "Div"
    3 -> "Conf"
    else -> "Final"
}

// ---------------------------------------------------------------------------

/**
 * A game's box score: the one just played, with its play log, or any game
 * from the archive (SPEC 9.2) - full for five seasons, team totals after.
 */
@Composable
fun BoxScoreScreen(dynasty: Dynasty, archived: ArchivedGame? = null) {
    val c = NdTheme.colors
    val last = dynasty.lastGame
    val game = archived ?: dynasty.league.history.games.lastOrNull { g ->
        last != null && g.year == dynasty.year && g.home == last.home.v && g.away == last.away.v &&
            g.homeScore == last.homeScore && g.awayScore == last.awayScore
    }
    if (game == null && last == null) {
        Column(Modifier.fillMaxSize().padding(NdTheme.spacing.xl)) {
            Text("No games played yet.", style = NdTheme.type.title, color = c.chalk)
            Text(
                "Play a week from the hub and the box score lands here.",
                style = NdTheme.type.body, color = c.chalkDim,
            )
        }
        return
    }

    val homeId = game?.home ?: last!!.home.v
    val awayId = game?.away ?: last!!.away.v
    val home = dynasty.league.team(TeamId(homeId))
    val away = dynasty.league.team(TeamId(awayId))
    val box = game?.box ?: last!!.boxScore
    val h = box.home
    val a = box.away
    // The play log: the game just played, or the archive's for the user's own
    // games this season (SPEC 9.2 keeps play-by-play for the current season).
    val plays = when {
        archived != null -> archived.plays
        else -> game?.plays?.takeIf { it.isNotEmpty() } ?: last?.playByPlay.orEmpty()
    }
    val retired = dynasty.league.history.retired.associate { it.player to it.name }
    fun name(id: Int) = dynasty.league.playersById[PlayerId(id)]?.name ?: retired[id] ?: "#$id"

    ScreenList {
        item {
            Scoreboard(
                away = TeamScore(away.abbrev, away.name, game?.awayScore ?: last!!.awayScore),
                home = TeamScore(home.abbrev, home.name, game?.homeScore ?: last!!.homeScore),
                quarter = 4,
                clock = "00:00",
                // Short enough for the scoreboard's middle column.
                status = game?.let { "${it.year} ${weekLabel(it.week).let { w -> if (it.week > Schedule.WEEKS) w else "wk $w" }}" }
                    ?: "Final",
                venue = home.stadium.name,
            )
        }
        if (plays.isNotEmpty()) {
            item {
                RecapBlock(dynasty.seed, plays, home, away,
                    game?.homeScore ?: last!!.homeScore, game?.awayScore ?: last!!.awayScore)
            }
        }
        item {
            SituationBlock("Team stats", meta = "Final") {
                DataTable(
                    columns = listOf(
                        ColumnSpec("", 2.0f),
                        ColumnSpec(away.abbrev, 1.0f, numeric = true),
                        ColumnSpec(home.abbrev, 1.0f, numeric = true),
                    ),
                    rows = listOf(
                        "First downs" to (a.firstDowns.toString() to h.firstDowns.toString()),
                        "Total yards" to (a.totalYards.toString() to h.totalYards.toString()),
                        "Rushing" to ("${a.rushAttempts}–${a.rushYards}" to "${h.rushAttempts}–${h.rushYards}"),
                        // Net passing, as box scores print it: total yards add up.
                        "Passing" to ((a.passYards + a.sackYards).toString() to (h.passYards + h.sackYards).toString()),
                        "Completions" to ("${a.completions}–${a.passAttempts}" to "${h.completions}–${h.passAttempts}"),
                        "Sacked" to ("${a.sacksAllowed}–${-a.sackYards}" to "${h.sacksAllowed}–${-h.sackYards}"),
                        "Third down" to ("${a.thirdDownConversions}–${a.thirdDownAttempts}"
                            to "${h.thirdDownConversions}–${h.thirdDownAttempts}"),
                        "Turnovers" to (a.turnovers.toString() to h.turnovers.toString()),
                        "Penalties" to ("${a.penalties}–${a.penaltyYards}" to "${h.penalties}–${h.penaltyYards}"),
                        "Possession" to (a.possessionText to h.possessionText),
                    ).map { (label, values) ->
                        RowData(listOf(label, values.first, values.second))
                    },
                )
            }
        }

        // Both sides' leaders. The archive knows who played for whom; the
        // last game, before it was archived, reads today's rosters.
        val sides = listOf(away, home)
        if (box.players.isEmpty()) {
            item {
                Text(
                    "Player lines are kept for ${LeagueHistory.BOX_SCORE_SEASONS} seasons; " +
                        "this game keeps its team totals.",
                    style = NdTheme.type.body, color = c.chalkDim,
                )
            }
        } else sides.forEach { side ->
            val lines = game?.linesFor(side.id.v)
                ?: box.players.filterKeys { dynasty.league.playersById[PlayerId(it)]?.teamId == side.id }
            item {
                SituationBlock("${side.nickname} leaders") {
                    DataTable(
                        columns = listOf(
                            ColumnSpec("", 0.8f),
                            ColumnSpec("Player", 2.2f),
                            ColumnSpec("", 1.0f, numeric = true),
                            ColumnSpec("Yds", 0.9f, numeric = true),
                            ColumnSpec("TD", 0.6f, numeric = true),
                        ),
                        rows = leaderRows(lines, ::name),
                    )
                }
            }
            // Who won and lost his reps, worst first: where a defence is losing.
            val reps = defenderRows(lines, ::name)
            if (reps.isNotEmpty()) item {
                SituationBlock("${side.nickname} defense", meta = "Reps won and lost") {
                    DataTable(columns = DEFENDER_COLUMNS, rows = reps)
                    Text(DEFENDER_NOTE, style = NdTheme.type.caption, color = c.chalkDim,
                        modifier = Modifier.padding(top = NdTheme.spacing.xs))
                }
            }
        }

        if (plays.isNotEmpty()) {
            item {
                SituationBlock("Play log", meta = "Newest first") {
                    plays.indices.reversed().take(25).forEach { i ->
                        val play = plays[i]
                        PlayLogEntry(
                            downDistance = downAndDistance(play),
                            text = play.text,
                            event = eventOf(plays, i),
                        )
                    }
                    if (plays.size > 25) {
                        Text(
                            "${plays.size - 25} earlier plays.",
                            style = NdTheme.type.caption, color = c.chalkDim,
                            modifier = Modifier.padding(top = NdTheme.spacing.s),
                        )
                    }
                }
            }
        }
    }
}

/** The tally's columns: what a defender made, how often he was beaten, how often flagged. */
internal val DEFENDER_COLUMNS = listOf(
    ColumnSpec("Player", 2.6f),
    ColumnSpec("Made", 0.8f, numeric = true),
    ColumnSpec("Beaten", 0.9f, numeric = true),
    ColumnSpec("Flags", 0.8f, numeric = true),
)

/** What the tally counts, in words. */
internal const val DEFENDER_NOTE =
    "Made: sacks, interceptions, throws he had covered and runs he stopped at the line. " +
        "Beaten: catches of 20 yards or more on his man. Flags: penalties on him."

/**
 * Each defender with a rep counted in [lines], worst first - most reps lost,
 * then fewest made - so the man a defence is losing with is at the top.
 */
internal fun defenderRows(lines: Map<Int, StatLine>, name: (Int) -> String, onClick: ((Int) -> Unit)? = null): List<RowData> =
    lines.entries.filter { it.value.playsMade + it.value.repsLost > 0 }
        .sortedWith(compareByDescending<Map.Entry<Int, StatLine>> { it.value.repsLost }.thenBy { it.value.playsMade }.thenBy { name(it.key) })
        .map { (id, s) ->
            RowData(
                listOf(name(id), "${s.playsMade}", "${s.timesBeaten}", "${s.defensiveFlags}"),
                onClick = onClick?.let { { it(id) } },
            )
        }

/**
 * The tally so far of the game in [plays], for the defenders of [side]: the
 * reps each snap turned on, counted the way the box score counts them.
 */
internal fun defenderTally(plays: List<PlayLog>, side: com.nflsim.engine.sim.Side): Map<Int, StatLine> =
    plays.filter { it.offense != side && it.defender != null && it.defenderPlay != null }
        .groupBy { it.defender!! }
        .mapValues { (_, reps) ->
            reps.fold(StatLine()) { s, play ->
                when (play.defenderPlay!!) {
                    DefenderPlay.SACK -> s.copy(sacks = s.sacks + 1)
                    DefenderPlay.INTERCEPTION -> s.copy(interceptions = s.interceptions + 1)
                    DefenderPlay.COVERED -> s.copy(coverageWins = s.coverageWins + 1)
                    DefenderPlay.STUFF -> s.copy(stuffs = s.stuffs + 1)
                    DefenderPlay.BEATEN -> s.copy(timesBeaten = s.timesBeaten + 1)
                    DefenderPlay.FLAG -> s.copy(defensiveFlags = s.defensiveFlags + 1)
                }
            }
        }

private fun leaderRows(lines: Map<Int, StatLine>, name: (Int) -> String): List<RowData> = buildList {
    lines.entries.filter { it.value.passAttempts > 0 }.maxByOrNull { it.value.passYards }?.let { (id, s) ->
        add(RowData(listOf("Pass", name(id), "${s.completions}/${s.passAttempts}", "${s.passYards}", "${s.passTouchdowns}")))
    }
    lines.entries.filter { it.value.carries > 0 }.sortedByDescending { it.value.rushYards }.take(2).forEach { (id, s) ->
        add(RowData(listOf("Run", name(id), "${s.carries} car", "${s.rushYards}", "${s.rushTouchdowns}")))
    }
    lines.entries.filter { it.value.receptions > 0 }.sortedByDescending { it.value.receivingYards }.take(3).forEach { (id, s) ->
        add(RowData(listOf("Catch", name(id), "${s.receptions} rec", "${s.receivingYards}", "${s.receivingTouchdowns}")))
    }
    // The man who brought back the most yards on kicks and punts.
    lines.entries.filter { it.value.kickReturns + it.value.puntReturns > 0 }
        .maxByOrNull { it.value.kickReturnYards + it.value.puntReturnYards }?.let { (id, s) ->
            add(RowData(listOf(
                "Ret", name(id), "${s.kickReturns + s.puntReturns} ret", "${s.kickReturnYards + s.puntReturnYards}", "",
            )))
        }
    // Combined tackles, as a leaderboard counts them: his own stops and his assists.
    lines.entries.filter { it.value.combinedTackles > 0 }
        .sortedByDescending { it.value.combinedTackles }.take(2).forEach { (id, s) ->
        add(RowData(listOf(
            "Tkl", name(id), "${s.combinedTackles} tkl",
            if (s.assists > 0) "${s.assists} ast" else "",
            if (s.sacks > 0) "${s.sacks} sk" else "",
        )))
    }
}

internal fun downAndDistance(play: PlayLog): String {
    if (play.kind == com.nflsim.engine.sim.PlayKind.KICKOFF) return "Kickoff"
    val down = when (play.down) {
        1 -> "1st"
        2 -> "2nd"
        3 -> "3rd"
        else -> "4th"
    }
    return if (play.yardLine >= 90 && play.distance >= 100 - play.yardLine) "$down & goal"
    else "$down & ${play.distance}"
}

/**
 * The log carries no event flag, so the score line tells us about points and
 * the text about the ball changing hands. Nothing is guessed from a colour
 * alone - every entry still reads for itself.
 */
internal fun eventOf(plays: List<PlayLog>, i: Int): PlayEvent? {
    val play = plays[i]
    val nextPlay = plays.getOrNull(i + 1)
    if (nextPlay != null &&
        (nextPlay.homeScore > play.homeScore || nextPlay.awayScore > play.awayScore)
    ) return PlayEvent.SCORE
    val text = play.text.lowercase()
    // The game calls every turnover by name, on downs too ("Turnover on downs!").
    if ("intercept" in text || "fumble" in text || "turnover" in text) return PlayEvent.TURNOVER
    // A flag outranks the first down a penalty can give.
    if (com.nflsim.engine.narrative.CrowdReactions.isFlag(play.text)) return PlayEvent.PENALTY
    if ("first down" in text) return PlayEvent.FIRST_DOWN
    return null
}

// ---------------------------------------------------------------------------

/** Coachability as far as the staff has seen it (SPEC 4.6). */
internal fun coachabilityGrade(player: Player, scoutingDept: Int, t: com.nflsim.engine.tuning.TuningTable.Scouting): Pair<String, Boolean> {
    val seen = TraitScouting.confidence(player.clubYears, scoutingDept, t)
    return TraitScouting.grade(player.traits.coachability, seen, player.id.v, "coachability", t) to (seen >= t.gradeAt)
}

/** The hub's way into the spring window, with the jobs that will be empty when the offseason starts. */
internal fun staffButton(open: Int): String = "Hire and fire your staff first" + when (open) {
    0 -> ""
    1 -> " (1 job open)"
    else -> " ($open jobs open)"
}

/** What being over the cap in season means, and what happens if nothing is done (CBA Art. 13). */
/** What to do about open places on the 53; over the cap, nobody can be signed until the club is under. */
internal fun openSpotsAdvice(open: Int, overCap: Boolean): String =
    (if (overCap) "Get under the cap first, then sign or promote " else "Sign or promote ") +
        "somebody in Free agents to fill " + (if (open == 1) "the spot." else "the spots.")

internal fun overCapNote(): String =
    "A release's dead money put you over. You can't sign anyone until you're under, and you have " +
        "until your next game to get there: restructure a contract from a player's card, or release " +
        "someone in Free agents. If you're still over " +
        "when you play the week, your front office restructures to get you under."

/** Cap figures are in thousands. */
internal fun capMoney(thousands: Int): String =
    if (thousands >= 1_000) "$%.1fM".format(thousands / 1_000.0) else "$%dk".format(thousands)

/** A practice squad man's name, marked when he holds one of the squad's veteran places. */
internal fun squadName(p: com.nflsim.engine.model.Player): String =
    if (com.nflsim.engine.season.PracticeSquads.isVeteran(p)) "${p.name} (vet)" else p.name

/**
 * When injuries leave the user's roster short, or men on reserve need a call:
 * let the front office fix it now, as the league's clubs do on the wire
 * (RosterMoves.frontOfficeFix), or hand it every such week (the front office
 * roster toggle, Dynasty.frontOfficeRoster). The fix asks first, since it may
 * release a man to make room or clear the cap.
 */
@Composable
private fun FrontOfficeChoice(dynasty: Dynasty, store: DynastyStore, scope: CoroutineScope) {
    val c = NdTheme.colors
    var asking by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (dynasty.frontOfficeRoster) {
        Text("Your front office handles injuries every week; it moves again after your next game.",
            style = NdTheme.type.caption, color = c.chalkDim, modifier = Modifier.padding(top = NdTheme.spacing.s))
        PrimaryButton("Let the front office fix it now", { asking = true },
            Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s), enabled = !store.busy)
    } else {
        PrimaryButton("Let the front office fix it", { asking = true },
            Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s), enabled = !store.busy)
        SecondaryButton("Always let the front office handle injuries",
            { scope.launch { store.setFrontOfficeRoster(true) } },
            Modifier.fillMaxWidth().padding(top = NdTheme.spacing.xs), enabled = !store.busy)
    }
    if (asking) {
        com.example.nflsimtext.ui.components.ActionDialog("Let the front office fix the roster?", onDismiss = { asking = false }) {
            Text(
                "It does what the league's clubs do when injuries hit: fills the open places where you are thinnest - " +
                    "your practice squad first, then the street, another club's squad only for a clearly better man - " +
                    "designates and activates the men on reserve worth it, and tops your squad back up. To make room for a " +
                    "man coming back, or to clear the cap if you can't field a team, it may release someone.",
                style = NdTheme.type.body, color = c.chalk,
            )
            PrimaryButton("Fix it", { asking = false; scope.launch { store.frontOfficeFix() } },
                Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s), enabled = !store.busy)
            SecondaryButton("Never mind", { asking = false }, Modifier.fillMaxWidth().padding(top = NdTheme.spacing.s))
        }
    }
}


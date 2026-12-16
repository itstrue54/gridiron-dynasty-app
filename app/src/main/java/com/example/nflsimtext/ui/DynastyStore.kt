package com.example.nflsimtext.ui

import com.nflsim.engine.model.GamePlan
import com.nflsim.engine.model.DepthPins
import com.nflsim.engine.tuning.TuningTable
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nflsim.data.SaveFile
import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.TeamId
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Holds the dynasty and the one operation that changes it.
 *
 * Simulation runs off the main thread - a week is thirteen full games and
 * would drop frames otherwise. The save is written after every advance,
 * because a phone kills apps without asking.
 */
class DynastyStore(private val saveDir: File) {

    var dynasty by mutableStateOf<Dynasty?>(null)
        private set

    var busy by mutableStateOf(false)
        private set

    /** How far a week's sim has got, as (games done, games in the week); null when it cannot say (SPEC 11). */
    var progress by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    var message by mutableStateOf<String?>(null)
        private set

    /** SPEC 9.1: five slots and three rotating autosaves. */
    val saves = Saves(saveDir)

    /** The slot the dynasty in hand is written to. */
    var slot by mutableStateOf(1)
        private set

    // Existence only: reading five saves to answer it would block a frame.
    val hasSave: Boolean get() = saves.any()

    /** Every slot and autosave, for the start screen and the saves screen. */
    suspend fun cards(): List<Saves.Card> = withContext(Dispatchers.IO) {
        saves.adoptLegacySave()
        saves.cards()
    }

    suspend fun load(from: Int = slot): Boolean = withContext(Dispatchers.IO) {
        saves.adoptLegacySave()
        runCatching { saves.load(saves.slotFile(from)) }
            .onSuccess { dropPauses(); dynasty = it; slot = from }
            .onFailure { message = "Could not read slot $from: ${it.message}" }
            .isSuccess
    }

    /** An autosave, read back into the slot it is loaded into. */
    suspend fun restore(card: Saves.Card, into: Int = slot): Boolean = withContext(Dispatchers.IO) {
        runCatching { saves.load(card.file) }
            .onSuccess {
                dropPauses()
                dynasty = it
                slot = into
                saves.write(into, it)
                message = "${card.label} restored into slot $into."
            }
            .onFailure { message = "Could not read ${card.label}: ${it.message}" }
            .isSuccess
    }

    /**
     * An offseason pause is a run of the dynasty in hand: another loaded,
     * restored or started over it must not inherit it, or the hub sends it to
     * the other's contracts and deciding them carries the other league on.
     */
    private fun dropPauses() {
        contracts = null
        freeAgency = null
        draftRoom = null
        cutdown = null
        contractCalls.clear()
        contractCallsYear = null
    }

    /** Copies the dynasty in hand into another slot and keeps playing there. */
    suspend fun copyTo(other: Int) {
        val current = dynasty ?: return
        withContext(Dispatchers.IO) {
            runCatching { saves.write(other, current) }
                .onSuccess { slot = other; message = "Saved to slot $other." }
                .onFailure { message = "Save failed: ${it.message}" }
        }
    }

    suspend fun deleteSave(card: Saves.Card) = withContext(Dispatchers.IO) {
        saves.delete(card.file)
        if (!card.auto && card.slot == slot) dynasty = null
    }

    /**
     * A league generated and waiting for the user to choose his club. Held
     * in memory: nothing is saved until he has chosen.
     */
    var pendingLeague by mutableStateOf<com.nflsim.engine.model.League?>(null)
        private set
    private var pendingSeed = 0L
    private var pendingSlot = 1

    /** Generates the league a new dynasty will be played in, for the user to pick his club from. */
    suspend fun previewLeague(seed: Long = System.nanoTime(), into: Int = slot) {
        importSummary = null
        busy = true
        try {
            pendingLeague = withContext(Dispatchers.Default) { LeagueGenerator.generate(YEAR, seed) }
            pendingSeed = seed
            pendingSlot = into
        } finally {
            busy = false
        }
    }

    /** What the user's roster file did, shown while he chooses a club from it (SPEC 9.4). */
    var importSummary by mutableStateOf<List<String>?>(null)
        private set

    /**
     * A league built from the user's own roster file - JSON or CSV - for him
     * to choose his club from. Nothing is saved until he has chosen.
     */
    suspend fun previewImport(text: String, seed: Long = System.nanoTime(), into: Int = slot) {
        busy = true
        try {
            // A file is the user's, and anything can be in it: a reader that
            // throws says so rather than taking the app down with it. 1,240
            // mangled files found none that do, which is no promise about the next.
            val result = try {
                withContext(Dispatchers.Default) { com.nflsim.data.roster.LeagueImport.build(text, YEAR, seed) }
            } catch (e: Exception) {
                message = "That roster file would not load: ${e.message ?: e::class.simpleName}"
                return
            }
            val league = result.league
            if (league == null) {
                message = "That roster file would not load: " + result.errors.joinToString("; ")
                return
            }
            importSummary = importSummaryLines(result)
            pendingLeague = league
            pendingSeed = seed
            pendingSlot = into
        } finally {
            busy = false
        }
    }

    /** Back out of choosing a club; the generated league is thrown away. */
    fun cancelPreview() { pendingLeague = null; importSummary = null }

    /** Starts the dynasty with the club the user chose, or a random one with null. */
    suspend fun startWith(teamAbbrev: String?, editPlayers: Boolean = false) {
        val league = pendingLeague ?: return
        start(league, pendingSeed, teamAbbrev, pendingSlot, editPlayers)
        pendingLeague = null
        importSummary = null
    }

    suspend fun newDynasty(teamAbbrev: String? = null, seed: Long = System.nanoTime(), into: Int = slot, editPlayers: Boolean = false) {
        val league = withContext(Dispatchers.Default) { LeagueGenerator.generate(YEAR, seed) }
        start(league, seed, teamAbbrev, into, editPlayers)
    }

    private suspend fun start(
        league: com.nflsim.engine.model.League,
        seed: Long,
        teamAbbrev: String?,
        into: Int,
        editPlayers: Boolean = false,
    ) {
        busy = true
        slot = into
        try {
            val fresh = withContext(Dispatchers.Default) {
                val team = teamAbbrev
                    ?.let { a -> league.teams.firstOrNull { it.abbrev == a } }
                    // "Surprise me": a club drawn from the seed, so a seed always replays the same dynasty.
                    ?: league.teams.random(kotlin.random.Random(seed))
                DynastyEngine.start(league, YEAR, seed, TeamId(team.id.v)).copy(editPlayers = editPlayers)
            }
            dropPauses()
            dynasty = fresh
            persist(fresh)
            message = "New dynasty with the ${fresh.team.nickname}."
        } finally {
            busy = false
        }
    }

    suspend fun advance() {
        // What the last move said belongs to the week it was made in.
        message = null
        val current = dynasty ?: return
        busy = true
        try {
            val next = withContext(Dispatchers.Default) {
                DynastyEngine.advance(current, onGame = { done, total -> progress = done to total })
            }
            dynasty = next
            persist(next)
            // SPEC 9.1: an autosave every time the phase turns over, so the
            // worst a bad write can cost is the week it happened in.
            if (next.phase != current.phase) {
                withContext(Dispatchers.IO) { runCatching { saves.autosave(next) } }
            }
        } finally {
            busy = false
            progress = null
        }
    }

    /** The user's game in progress, when he is calling it (SPEC 5.4). */
    var live by mutableStateOf<LiveGame?>(null)
        private set

    /**
     * The week with the user calling his own game, or the postseason with
     * him calling each of his playoff games. It runs on a worker that waits
     * at each of his snaps, so the screen stays his; the rest of the league
     * plays as ever. Saved like any week once his games are over.
     */
    suspend fun playLive() {
        message = null
        val current = dynasty ?: return
        if (live != null) return
        val game = LiveGame(
            com.nflsim.engine.playbook.Playbooks.forScheme(current.team.offenseScheme),
            com.nflsim.engine.playbook.Playbooks.forScheme(current.team.defenseScheme),
            // The depth chart as he leaves it between snaps: what the game plays from next.
            pins = { dynasty?.team?.depthPins },
            calling = current.league.tuning.calling,
        )
        live = game
        try {
            val played = withContext(Dispatchers.IO) {
                DynastyEngine.advance(current, onGame = { done, total -> progress = done to total }, caller = game)
            }
            // The week ran from the league as it kicked off; a depth chart he
            // changed during the game stays changed, less anyone no longer his.
            val pins = dynasty?.team?.depthPins
            val next = if (pins == null || pins == current.team.depthPins || played.phase != current.phase) played
            else played.copy(league = played.league.copy(teams = played.league.teams.map { t ->
                if (t.id != played.userTeamId) t
                else t.copy(depthPins = pins.keepOnly((t.roster + t.practiceSquad).map { it.v }.toSet()))
            }))
            dynasty = next
            persist(next)
            if (next.phase != current.phase) {
                withContext(Dispatchers.IO) { runCatching { saves.autosave(next) } }
            }
        } finally {
            live = null
            progress = null
        }
    }

    /** SPEC 12: the league's tuning table, changed on the tuning screen and saved with it. */
    suspend fun setTuning(tuning: TuningTable) {
        val current = dynasty ?: return
        val next = current.copy(league = current.league.copy(tuning = tuning))
        dynasty = next
        persist(next)
    }

    /** SPEC 5.5: the user's depth-chart pins, saved with the league. */
    suspend fun setDepthPins(pins: DepthPins) {
        val current = dynasty ?: return
        val teams = current.league.teams.map { if (it.id == current.userTeamId) it.copy(depthPins = pins) else it }
        val next = current.copy(league = current.league.copy(teams = teams))
        dynasty = next
        persist(next)
    }

    /** SPEC 5.4: the user's game plan, saved with the league. */
    suspend fun setGamePlan(plan: GamePlan) {
        val current = dynasty ?: return
        val teams = current.league.teams.map { if (it.id == current.userTeamId) it.copy(gamePlan = plan) else it }
        val next = current.copy(league = current.league.copy(teams = teams))
        dynasty = next
        persist(next)
    }

    /**
     * The draft, with the club in the room (SPEC 8.5). The pause lives here
     * and is never saved: the phases before the draft are deterministic, so a
     * club that closes the app simply runs them again.
     */
    var draftRoom by mutableStateOf<DraftRoom?>(null)
        private set

    class DraftRoom(
        val pause: com.nflsim.engine.offseason.OffseasonEngine.DraftPause,
        val picks: Map<Int, Int>,
        val board: com.nflsim.engine.offseason.DraftRunner.Result,
        /** The prospects the club has interviewed, and what it took away (DraftInterview). */
        val interviews: Map<Int, com.nflsim.engine.offseason.DraftInterview.Result> = emptyMap(),
    ) {
        /** The overall number the club is on the clock for, if it still is. */
        val onTheClock: Int? get() = board.stoppedAt

        /** Interviews the club has left this draft. */
        val interviewsLeft: Int get() = com.nflsim.engine.offseason.DraftInterview.SLOTS - interviews.size
    }

    /**
     * How many of the draft's picks draft night has shown, live, with the
     * analyst and the crowd. Kept here so leaving the room for the trade
     * screen does not replay the picks already shown.
     */
    var draftShown by mutableStateOf(0)

    /** Sits [playerId] down for an interview, if the club has one left. */
    fun interview(playerId: Int) {
        val room = draftRoom ?: return
        if (playerId in room.interviews || room.interviewsLeft <= 0) return
        val result = room.pause.interview(playerId) ?: return
        draftRoom = DraftRoom(room.pause, room.picks, room.board, room.interviews + (playerId to result))
    }

    /** Runs the offseason up to the club's first pick and stops there. */
    /**
     * The offseason stopped before re-signing, so the user decides his own
     * expiring players (SPEC 7 phases 5-6). In memory, like the draft room:
     * everything before it is deterministic and simply runs again.
     */
    var contracts by mutableStateOf<com.nflsim.engine.offseason.ContractsPause?>(null)
        private set

    /**
     * The user's calls on his expiring men, kept here rather than on the
     * screen: he leaves it to act on the review's advice from his roster, and
     * what he had decided waits for him. Kept for one offseason's pause,
     * cleared when it is decided or a new year's opens.
     */
    val contractCalls = androidx.compose.runtime.mutableStateMapOf<Int, com.nflsim.engine.offseason.ContractDecision>()
    private var contractCallsYear: Int? = null

    suspend fun openContracts() {
        message = null
        val current = dynasty ?: return
        busy = true
        try {
            val pause = withContext(Dispatchers.Default) {
                com.nflsim.engine.offseason.OffseasonEngine.runToContracts(current)
            }
            if (contractCallsYear != pause.year) { contractCalls.clear(); contractCallsYear = pause.year }
            contracts = pause
        } catch (e: Exception) {
            message = e.message ?: "The offseason would not open."
        } finally {
            busy = false
        }
    }

    /**
     * The user's decisions made - or, with null, his front office's, exactly
     * as the league's logic would have run his club - and on to free agency.
     */
    suspend fun decideContracts(choices: Map<Int, com.nflsim.engine.offseason.ContractDecision>?) {
        message = null
        val pause = contracts ?: return
        busy = true
        try {
            freeAgency = withContext(Dispatchers.Default) { pause.toFreeAgency(choices) }
            contracts = null
            contractCalls.clear()
            contractCallsYear = null
        } catch (e: Exception) {
            message = e.message ?: "Free agency would not open."
        } finally {
            busy = false
        }
    }

    /** Free agency, stopped for the user's own offers (SPEC 7 phase 7). In memory, like the others. */
    var freeAgency by mutableStateOf<com.nflsim.engine.offseason.FreeAgencyPause?>(null)
        private set

    /**
     * The ten days, with the user's standing offers - or, with null, his
     * front office bidding for him - and on to the draft room, with word of
     * how each offer went.
     */
    suspend fun runFreeAgency(
        offers: List<com.nflsim.engine.offseason.FreeAgency.Offer>?,
        /** How far to match for each transition-tagged man; left out, the suggestion. */
        matches: Map<Int, Int> = emptyMap(),
    ) {
        val current = dynasty ?: return
        val pause = freeAgency ?: return
        busy = true
        try {
            val room = withContext(Dispatchers.Default) {
                val draft = pause.decide(offers, matches)
                DraftRoom(draft, emptyMap(), draft.boardFor(current.userTeamId))
            }
            draftRoom = room
            draftShown = 0
            freeAgency = null
            message = offers?.let { freeAgencyReport(current, pause, room.pause, it) }
        } catch (e: Exception) {
            message = e.message ?: "The draft would not open."
        } finally {
            busy = false
        }
    }

    /** An offer to a free agent's agent before the market opens: he signs now, or names his floor. */
    fun negotiate(playerId: Int, annual: Int, years: Int) {
        val pause = freeAgency ?: return
        val talk = pause.negotiate(playerId, annual, years)
        freeAgency = talk.pause
        // A signing is news for the top of the screen, since he leaves the
        // list; a refusal belongs beside the offer that drew it.
        if (talk.signed) { message = talk.note; agentReply = null }
        else agentReply = playerId to talk.note
    }

    /** The last thing an agent said, and whose: shown in that man's own block. */
    var agentReply by mutableStateOf<Pair<Int, String>?>(null)
        private set

    /** Who the user's offers landed, and where the rest went. */
    private fun freeAgencyReport(
        current: Dynasty,
        before: com.nflsim.engine.offseason.FreeAgencyPause,
        after: com.nflsim.engine.offseason.OffseasonEngine.DraftPause,
        offers: List<com.nflsim.engine.offseason.FreeAgency.Offer>,
    ): String {
        val now = after.signedPlayers
        val abbrev = current.league.teams.associate { it.id to it.abbrev }
        // The transition-tagged men: matched or on the tender, or gone to an offer sheet.
        val tags = before.tagged.mapNotNull { t ->
            val man = now[t.candidate.player.id.v] ?: return@mapNotNull null
            if (man.teamId == before.userTeam) "Kept ${man.position.label} ${man.name}."
            else man.teamId?.let { "Lost ${man.name} to ${abbrev[it] ?: "?"}, past what you would match." }
        }.joinToString(" ")
        if (offers.isEmpty()) return listOf("You made no offers in free agency.", tags).filter { it.isNotEmpty() }.joinToString(" ")
        val won = offers.mapNotNull { o -> now[o.player]?.takeIf { it.teamId == before.userTeam } }
        val lost = offers.mapNotNull { o -> now[o.player]?.takeIf { it.teamId != null && it.teamId != before.userTeam } }
        val parts = mutableListOf<String>()
        if (won.isNotEmpty()) parts += "Signed " + won.joinToString { "${it.position.label} ${it.name}" } + "."
        if (lost.isNotEmpty()) parts += "Lost " + lost.joinToString {
            "${it.name} to ${abbrev[it.teamId] ?: "?"} (${com.example.nflsimtext.ui.dealMoney(it.contract?.averagePerYear ?: 0)} a year)"
        } + "."
        val unsigned = offers.size - won.size - lost.size
        if (unsigned > 0) parts += "$unsigned still unsigned: nobody met what they asked."
        if (tags.isNotEmpty()) parts += tags
        return parts.joinToString(" ")
    }

    suspend fun openDraftRoom() {
        val current = dynasty ?: return
        busy = true
        try {
            val room = withContext(Dispatchers.Default) {
                val pause = com.nflsim.engine.offseason.OffseasonEngine.runToDraft(current)
                DraftRoom(pause, emptyMap(), pause.boardFor(current.userTeamId))
            }
            draftRoom = room
            draftShown = 0
        } catch (e: Exception) {
            message = e.message ?: "The draft would not open."
        } finally {
            busy = false
        }
    }

    /**
     * The GM makes the club's pick on the clock the way the league's GMs draft,
     * or with [all] every pick it has left; the draft room stays open on the
     * picks and their grades.
     */
    suspend fun gmPick(all: Boolean = false) {
        val current = dynasty ?: return
        val room = draftRoom ?: return
        if (room.onTheClock == null) return
        busy = true
        try {
            val next = withContext(Dispatchers.Default) {
                val picks = room.pause.gmPicks(current.userTeamId, room.picks, all)
                DraftRoom(room.pause, picks, room.pause.boardFor(current.userTeamId, picks), room.interviews)
            }
            draftRoom = next
        } finally {
            busy = false
        }
    }

    /** Takes a player with the club's current pick and runs on to its next. */
    suspend fun draftPlayer(playerId: Int) {
        val current = dynasty ?: return
        val room = draftRoom ?: return
        val slot = room.onTheClock ?: return
        busy = true
        try {
            val next = withContext(Dispatchers.Default) {
                val picks = room.picks + (slot to playerId)
                DraftRoom(room.pause, picks, room.pause.boardFor(current.userTeamId, picks), room.interviews)
            }
            draftRoom = next
        } finally {
            busy = false
        }
    }

    /**
     * Where the user can trade now (SPEC 8.4): the regular season, up to the
     * deadline, or the draft room before he has made a pick. Null anywhere else.
     */
    fun tradeBook(): com.nflsim.engine.season.TradeDesk.Book? {
        val current = dynasty ?: return null
        if (com.nflsim.engine.season.TradeDesk.open(current)) return com.nflsim.engine.season.TradeDesk.inSeason(current)
        return draftRoom?.takeIf { it.picks.isEmpty() }?.pause?.tradeBook
    }

    /** Makes [proposal] where the user can trade; false if the other club says no or trading is closed. */
    suspend fun trade(proposal: com.nflsim.engine.season.TradeDesk.Proposal): Boolean {
        val current = dynasty ?: return false
        busy = true
        try {
            if (com.nflsim.engine.season.TradeDesk.open(current)) {
                val (next, made) = withContext(Dispatchers.Default) {
                    com.nflsim.engine.season.TradeDesk.makeInSeason(current, proposal)
                } ?: return false
                dynasty = next
                persist(next)
                val farewell = com.nflsim.engine.season.TradeDesk.farewell(
                    com.nflsim.engine.season.TradeDesk.inSeason(current), current.userTeamId, proposal)
                message = tradeNote(made) + "\n" + farewell.text
                return true
            }
            val room = draftRoom?.takeIf { it.picks.isEmpty() } ?: return false
            val next = withContext(Dispatchers.Default) {
                room.pause.trade(proposal)?.let { pause -> DraftRoom(pause, room.picks, pause.boardFor(current.userTeamId, room.picks), room.interviews) }
            } ?: return false
            draftRoom = next
            val farewell = com.nflsim.engine.season.TradeDesk.farewell(room.pause.tradeBook, current.userTeamId, proposal)
            message = "Trade made. The draft board has the picks where they now belong.\n" + farewell.text
            return true
        } finally {
            busy = false
        }
    }

    /**
     * The week's calls from other clubs (SPEC 8.4), less the ones the user
     * has turned down. Worked out off the main thread, once a dynasty.
     */
    var tradeOffers by mutableStateOf<List<com.nflsim.engine.season.TradeOffers.Offer>>(emptyList())
        private set
    /** What the calls were worked out for: the dynasty in the season, the draft room's book at the draft. */
    private var offersFor: Any? = null
    private var declinedOffers = setOf<com.nflsim.engine.season.TradeDesk.Proposal>()

    suspend fun refreshTradeOffers() {
        val current = dynasty ?: return
        val draftBook = if (com.nflsim.engine.season.TradeDesk.open(current)) null else tradeBook()
        val key: Any = draftBook ?: current
        if (offersFor === key) return
        val calls = withContext(Dispatchers.Default) {
            if (draftBook != null) com.nflsim.engine.season.TradeOffers.atDraft(current, draftBook)
            else com.nflsim.engine.season.TradeOffers.thisWeek(current)
        }
        if (dynasty === current) {
            offersFor = key
            tradeOffers = calls.filter { it.proposal !in declinedOffers }
        }
    }

    /** Put one of the user's men on the trade block, or take him off it (SPEC 8.4). */
    suspend fun setOnBlock(playerId: Int, on: Boolean) {
        val current = dynasty ?: return
        val next = com.nflsim.engine.season.TradeOffers.setOnBlock(current, playerId, on)
        dynasty = next
        persist(next)
    }

    /** Not interested: that call is gone for good. */
    fun declineOffer(offer: com.nflsim.engine.season.TradeOffers.Offer) {
        declinedOffers = declinedOffers + offer.proposal
        tradeOffers = tradeOffers - offer
    }

    private fun tradeNote(made: com.nflsim.engine.season.TradeDesk.Made): String {
        val user = dynasty?.userTeam ?: 0
        val inn = made.moves.filter { it.to == user }.joinToString(", ") { "${it.position} ${it.name}" }
        val out = made.moves.filter { it.from == user }.joinToString(", ") { "${it.position} ${it.name}" }
        val picksIn = made.pickTrades.count { it.to == user }
        val picksOut = made.pickTrades.count { it.from == user }
        fun part(names: String, picks: Int) = listOfNotNull(names.ifBlank { null },
            if (picks > 0) "$picks ${if (picks == 1) "pick" else "picks"}" else null).joinToString(" and ").ifBlank { "nothing" }
        return "Trade made: ${part(inn, picksIn)} in, ${part(out, picksOut)} out."
    }

    /** Camp, stopped for the user's own fill and cut to 53 (SPEC 7 phases 10-11). In memory. */
    var cutdown by mutableStateOf<com.nflsim.engine.offseason.CutdownPause?>(null)
        private set

    /** The draft done: on to camp, where the user makes his own cut. */
    suspend fun goToCamp() {
        val room = draftRoom ?: return
        busy = true
        try {
            cutdown = withContext(Dispatchers.Default) { room.pause.toCutdown(room.picks) }
            draftRoom = null
        } catch (e: Exception) {
            message = e.message ?: "Camp would not open."
        } finally {
            busy = false
        }
    }

    /** A club's camp offer for one of the user's men, taken: he goes, its pick comes. Nothing else changes. */
    fun takeCampTrade(offer: com.nflsim.engine.offseason.CampDecisions.Move) {
        val camp = cutdown ?: return
        cutdown = camp.takeCampTrade(offer)
        val club = dynasty?.league?.teams?.firstOrNull { it.id == offer.to }?.name ?: "his new club"
        message = "Trade made: ${offer.player.position.label} ${offer.player.name} to $club for a ${offer.pick!!.year} round ${offer.pick!!.round} pick."
    }

    /**
     * The cut made - or, with null, the front office's fill and cut - and
     * the rest of the offseason, into the new year.
     */
    suspend fun finishCamp(cut: com.nflsim.engine.offseason.CutdownPause.Cut?) {
        val camp = cutdown ?: return
        busy = true
        try {
            val next = withContext(Dispatchers.Default) {
                val (rolled, report) = camp.decide(cut)
                rolled.copy(lastOffseason = report)
            }
            cutdown = null
            dynasty = next
            persist(next)
            // The year turning over is a phase advance like any other (SPEC
            // 9.1), and it happens here rather than in advance(): without
            // this, the one autosave most worth having was never written.
            withContext(Dispatchers.IO) { runCatching { saves.autosave(next) } }
        } catch (e: Exception) {
            message = e.message ?: "The offseason would not finish."
        } finally {
            busy = false
        }
    }

    /** SPEC 4.6: where the club points its scouts before the draft. */
    suspend fun setScoutingFocus(focus: Set<com.nflsim.engine.model.Position>) {
        val current = dynasty ?: return
        val teams = current.league.teams.map {
            if (it.id == current.userTeamId) it.copy(scoutingFocus = focus) else it
        }
        val next = current.copy(league = current.league.copy(teams = teams))
        dynasty = next
        persist(next)
    }

    /** Signs a free agent, or says why the club cannot (SPEC 7, out of season). */
    suspend fun signFreeAgent(playerId: Int) {
        val weeks = dynasty?.weeksLeft ?: return
        val wire = dynasty?.wireWeek ?: 0
        transact { league, team ->
            com.nflsim.engine.season.Transactions.sign(
                league, team, com.nflsim.engine.model.PlayerId(playerId), weeksLeft = weeks, week = wire)
        }
    }

    /** Off injured reserve, once he is healthy and there is a place. */
    suspend fun activateFromReserve(playerId: Int) = transact { league, team ->
        com.nflsim.engine.season.Transactions.activate(
            league, team, com.nflsim.engine.model.PlayerId(playerId), week = wireWeek())
    }

    /** Designates a man on injured reserve to return: his window opens, one of the club's eight is spent. */
    suspend fun designateToReturn(playerId: Int) = transact { league, team ->
        com.nflsim.engine.season.InjuredReserve.designate(
            league, team, com.nflsim.engine.model.PlayerId(playerId), week = wireWeek(),
            windowGames = dynasty?.returnWindowGames(team) ?: com.nflsim.engine.season.InjuredReserve.WINDOW_WEEKS)
    }

    /** Rules a man on a reserve list out for the season. */
    suspend fun endSeason(playerId: Int) = transact { league, team ->
        com.nflsim.engine.season.InjuredReserve.endSeason(
            league, team, com.nflsim.engine.model.PlayerId(playerId), week = wireWeek())
    }

    /** Puts a hurt man on injured reserve, off the 53. */
    suspend fun placeOnReserve(playerId: Int) = transact { league, team ->
        com.nflsim.engine.season.InjuredReserve.place(
            league, team, com.nflsim.engine.model.PlayerId(playerId), week = wireWeek())
    }

    /** Leaves a hurt man to the staff, who decide him as the league's clubs decide theirs, or takes him back. */
    suspend fun setStaffInjuryCall(playerId: Int, on: Boolean) {
        val current = dynasty ?: return
        val calls = if (on) current.staffInjuryCalls + playerId else current.staffInjuryCalls - playerId
        val next = current.copy(staffInjuryCalls = calls)
        dynasty = next
        persist(next)
        val name = current.league.playersById[com.nflsim.engine.model.PlayerId(playerId)]?.name ?: "He"
        message = if (on) "$name is the staff's call: they designate and activate him by what he is worth."
            else "$name is your call again."
    }

    /** Releases a player, charging the dead money his contract says. */
    suspend fun releasePlayer(playerId: Int) = transact { league, team ->
        com.nflsim.engine.season.Transactions.release(
            league, team, com.nflsim.engine.model.PlayerId(playerId), week = wireWeek())
    }

    /** Onto the club's practice squad, off the 53. */
    suspend fun signToPracticeSquad(playerId: Int) = transact { league, team ->
        com.nflsim.engine.season.Transactions.signToPracticeSquad(
            league, team, com.nflsim.engine.model.PlayerId(playerId), week = wireWeek())
    }

    /** Off the 53 and onto the club's own squad, at his dead money (Transactions.releaseToPracticeSquad). */
    suspend fun releaseToPracticeSquad(playerId: Int) = transact { league, team ->
        com.nflsim.engine.season.Transactions.releaseToPracticeSquad(
            league, team, com.nflsim.engine.model.PlayerId(playerId), week = wireWeek())
    }

    suspend fun releaseFromPracticeSquad(playerId: Int) = transact { league, team ->
        com.nflsim.engine.season.Transactions.releaseFromPracticeSquad(
            league, team, com.nflsim.engine.model.PlayerId(playerId), week = wireWeek())
    }

    /** Pay a man who has asked his club to fix his deal (SPEC 10.1). */
    suspend fun extendContract(
        playerId: Int,
        years: Int? = null,
        structure: com.nflsim.engine.offseason.ContractOptions.Structure? = null,
    ) {
        val stats = dynasty?.playerStats ?: return
        transact { league, team ->
            com.nflsim.engine.season.ContractDisputes.extend(
                league, team, com.nflsim.engine.model.PlayerId(playerId), wireWeek(), stats, years, structure)
        }
    }

    /** An offer at a share of what the market says he is worth (SPEC 8.3). */
    suspend fun offerContract(playerId: Int, share: Float) {
        val stats = dynasty?.playerStats ?: return
        transact { league, team ->
            com.nflsim.engine.season.ContractDisputes.offer(
                league, team, com.nflsim.engine.model.PlayerId(playerId), share, wireWeek(), stats)
        }
    }

    /** Lets the user edit any player in the league (SPEC 10.5), or stops him. */
    suspend fun setEditPlayers(on: Boolean) {
        val current = dynasty ?: return
        val next = current.copy(editPlayers = on)
        dynasty = next
        persist(next)
        message = if (on) "Player editing is on: Settings, Edit players, or Edit on a player's card."
            else "Player editing is off."
    }

    /** One player rewritten, as the editor hands it back. */
    suspend fun editPlayer(playerId: Int, edit: com.nflsim.engine.season.PlayerEdits.Edit) {
        val current = dynasty ?: return
        if (!current.editPlayers) return
        val next = com.nflsim.engine.season.PlayerEdits.apply(current, playerId, edit)
        dynasty = next
        persist(next)
        message = "${next.league.playersById[com.nflsim.engine.model.PlayerId(playerId)]?.name ?: "He"} is saved as you edited him."
    }

    /**
     * Whether the user can change his staff now: the season is over and the
     * offseason has not started (offseason.Staffing). Once it has, the pauses
     * hold a league built from the staff as it was.
     */
    val staffingOpen: Boolean get() = dynasty?.let { com.nflsim.engine.offseason.Staffing.isOpen(it) } == true &&
        contracts == null && freeAgency == null && draftRoom == null && cutdown == null

    /** A staff move, saved, with what to say about it. */
    private suspend fun staffMove(
        say: (Dynasty) -> String,
        /** The job the move is about: an agreement for it ending is the move, not news. */
        job: com.nflsim.engine.offseason.StaffJob? = null,
        move: (Dynasty) -> Dynasty,
    ) {
        val current = dynasty ?: return
        if (!staffingOpen) return
        // A move reads this spring's carousel (Staffing.market): off the main thread.
        val next = try { withContext(Dispatchers.Default) { move(current) } } catch (e: IllegalArgumentException) {
            message = e.message ?: "That move is not open."
            return
        }
        dynasty = next
        persist(next)
        // A move can change whom the other clubs hire, and so undo an
        // agreement the user made: say which, rather than let it vanish.
        val undone = current.pendingHires.filter { p -> p.job != job && next.pendingHires.none { it == p } }
        val lost = undone.mapNotNull { p ->
            val name = p.candidate?.name ?: current.league.coaches[com.nflsim.engine.model.CoachId(p.coach)]?.name
            name?.let { "$it won't be joining as ${p.job.label.lowercase()}: with this move, that job no longer opens or he is no longer there to hire." }
        }
        message = (listOf(say(next)) + lost).joinToString(" ")
    }

    suspend fun fireCoach(job: com.nflsim.engine.offseason.StaffJob) {
        val d = dynasty ?: return
        val agreed = com.nflsim.engine.offseason.Staffing.pending(d, job)
        val name = agreed?.name ?: d.league.coaches[com.nflsim.engine.offseason.Staffing.holder(d.team.staff, job)]?.name
        staffMove({
            if (agreed != null) "${name ?: "He"} won't be joining. The ${job.label.lowercase()} job is open."
            else "${name ?: "He"} is gone. The ${job.label.lowercase()} job is open."
        }, job) { com.nflsim.engine.offseason.Staffing.fire(it, job) }
    }

    suspend fun hireCoach(job: com.nflsim.engine.offseason.StaffJob, coach: com.nflsim.engine.model.Coach) {
        val agreedBefore = dynasty?.pendingHires?.size ?: 0
        staffMove({ next ->
            // A man who joins later is an agreement, not a hire, until the offseason starts.
            if (next.pendingHires.size > agreedBefore) "${coach.name} will be your ${job.label.lowercase()} when the offseason starts."
            else "${coach.name} is your ${job.label.lowercase()}."
        }, job) { com.nflsim.engine.offseason.Staffing.hire(it, job, coach) }
    }

    suspend fun fireGm() {
        val d = dynasty ?: return
        val agreed = d.pendingGm
        val name = agreed ?: d.team.gm.name
        staffMove({
            if (agreed != null) "$name won't be taking the chair. It is open." else "$name is gone. The general manager's chair is open."
        }) {
            com.nflsim.engine.offseason.Staffing.fireGm(it)
        }
    }

    suspend fun hireGm(gm: com.nflsim.engine.model.GmProfile) =
        staffMove({ next ->
            if (next.pendingGm == gm.name) "${gm.name} will be your general manager when the offseason starts."
            else "${gm.name} is your general manager."
        }) { com.nflsim.engine.offseason.Staffing.hireGm(it, gm) }

    /**
     * The front office fixes the roster now, as the league's clubs do on the
     * wire (RosterMoves.frontOfficeFix): fills the places injuries opened, makes
     * its calls on the men on reserve, tops up the squad. Says what it did.
     */
    /**
     * What the front office did when last asked to fix the roster, and the week
     * it was asked in, for the hub to say: the hub shows it that week only.
     */
    var frontOfficeReport by mutableStateOf<Pair<Int, String>?>(null)
        private set

    fun dismissFrontOfficeReport() { frontOfficeReport = null }

    suspend fun frontOfficeFix() {
        val current = dynasty ?: return
        busy = true
        try {
            val (league, moves) = com.nflsim.engine.season.RosterMoves.frontOfficeFix(
                current.league, current.userTeamId, current.league.tuning, current.weeksLeft, current.wireWeek)
            val mine = moves.filter { it.team == current.userTeamId.v }
            if (mine.isEmpty()) {
                message = "Your front office sees nothing to fix: the 53 is full and nobody on reserve is ready."
                frontOfficeReport = current.week to message!!
                return
            }
            val next = current.copy(league = league)
            dynasty = next
            persist(next)
            // The squad top-up is routine; the moves to and from the 53 are what the user wants to read.
            val told = mine.filter { it.kind != com.nflsim.engine.model.TransactionKind.TO_SQUAD }
            val squad = mine.size - told.size
            message = "Your front office: " + told.joinToString("; ") { "${it.position} ${it.name} ${it.kind.verb}" } +
                (if (squad > 0) (if (told.isEmpty()) "" else ". ") + "$squad signed to the practice squad" else "") + "."
            frontOfficeReport = next.week to message!!
        } finally {
            busy = false
        }
    }

    /** Hands the in-season roster moves to the front office, or takes them back. */
    suspend fun setFrontOfficeRoster(on: Boolean) {
        val current = dynasty ?: return
        val next = current.copy(frontOfficeRoster = on)
        dynasty = next
        persist(next)
        message = if (on) "Your front office will fill injured places and the practice squad."
            else "Injured places and the practice squad are yours to fill again."
    }

    /** The front office answers a demand the way the league's clubs do. */
    suspend fun frontOfficeAnswer(playerId: Int) {
        val stats = dynasty?.playerStats ?: return
        transact { league, team ->
            com.nflsim.engine.season.ContractDisputes.frontOfficeAnswer(
                league, team, com.nflsim.engine.model.PlayerId(playerId), wireWeek(), stats)
        }
    }

    /** Tell him to play out his deal. */
    suspend fun refuseDemand(playerId: Int) = transact { league, team ->
        com.nflsim.engine.season.ContractDisputes.refuse(
            league, team, com.nflsim.engine.model.PlayerId(playerId), wireWeek())
    }

    /** SPEC 8.3: base salary into bonus - cheap now, dearer every year after. */
    suspend fun restructure(playerId: Int, share: Float? = null) =
        transact { league, team ->
            com.nflsim.engine.season.Transactions.restructure(
                league, team, com.nflsim.engine.model.PlayerId(playerId), wireWeek(),
                share ?: league.tuning.ai.restructureShare)
        }

    private fun wireWeek(): Int = dynasty?.wireWeek ?: 0

    private suspend fun transact(
        move: (com.nflsim.engine.model.League, com.nflsim.engine.model.TeamId) ->
            com.nflsim.engine.season.Transactions.Outcome,
    ) {
        val current = dynasty ?: return
        busy = true
        try {
            when (val outcome = move(current.league, current.userTeamId)) {
                is com.nflsim.engine.season.Transactions.Outcome.Done -> {
                    val next = current.copy(league = outcome.league)
                    dynasty = next
                    message = outcome.note
                    persist(next)
                    // The contracts screen holds an offseason run from the roster as it was: a
                    // move made while it waits (the review's advice, say) has to reach it, or
                    // free agency opens with the man still on the club.
                    if (contracts != null) {
                        try {
                            val rebuilt = withContext(Dispatchers.Default) {
                                com.nflsim.engine.offseason.OffseasonEngine.runToContracts(next)
                            }
                            contracts = rebuilt
                            // His calls stand; one on a man no longer his to decide goes.
                            val still = rebuilt.expiring.map { it.player.id.v }.toSet()
                            contractCalls.keys.retainAll(still)
                        } catch (e: Exception) {
                            // The move is saved; the old pause would undo it, so it goes, and
                            // the screen opens afresh (his calls, keyed by year, wait for it).
                            contracts = null
                            message = "${outcome.note} The offseason would not reopen: ${e.message ?: "try the contracts screen again"}."
                        }
                    }
                }
                is com.nflsim.engine.season.Transactions.Outcome.Refused -> {
                    message = outcome.reason
                }
            }
        } finally {
            busy = false
        }
    }

    fun dismissMessage() { message = null }

    private suspend fun persist(state: Dynasty) = withContext(Dispatchers.IO) {
        runCatching { saves.write(slot, state) }
            .onFailure { message = "Save failed: ${it.message}" }
    }

    companion object {
        const val YEAR = 2026

        /**
         * What a roster file did, line by line: players read, where each club went, what
         * was skipped or not understood. The club picker shows it after an import, and the
         * roster editor's Check before one.
         */
        fun importSummaryLines(result: com.nflsim.data.roster.LeagueImport.Result): List<String> = buildList {
            val report = result.report
            if (report != null) {
                add("${report.imported} player${if (report.imported == 1) "" else "s"} read" +
                    if (report.skipped > 0) ", ${report.skipped} skipped." else ".")
            }
            addAll(result.notes)
            addAll(result.errors.take(12))
            if (result.errors.size > 12) add("... and ${result.errors.size - 12} more.")
            if (report != null && report.warnings.isNotEmpty()) add("${report.warnings.size} warnings, e.g. " +
                report.warnings.take(3).joinToString("; ") { "${it.player}: ${it.message}" })
            if (report != null && report.unknownColumns.isNotEmpty()) add("Not understood: " + report.unknownColumns.joinToString())
        }

        @Volatile private var instance: DynastyStore? = null

        /**
         * One store for the process, not one per Activity. The offseason's
         * pauses live in memory, and Android rebuilds the Activity on a
         * rotation, a dark-mode switch or a font change: a store made per
         * Activity was thrown away with it, taking the user's contract
         * calls, free-agency offers, draft picks and cut with it.
         */
        fun forContext(context: Context): DynastyStore = instance ?: synchronized(this) {
            instance ?: DynastyStore(File(context.applicationContext.filesDir, "saves")).also { instance = it }
        }
    }
}

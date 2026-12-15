package com.example.nflsimtext.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nflsim.engine.model.TeamId
import com.nflsim.engine.playbook.Playbook
import com.nflsim.engine.sim.DefensivePlayCall
import com.nflsim.engine.sim.FourthDownChoice
import com.nflsim.engine.sim.OffensivePlayCall
import com.nflsim.engine.sim.Snap
import com.nflsim.engine.sim.SnapCaller
import java.util.concurrent.LinkedBlockingQueue

/**
 * The user's game, called by the user (SPEC 5.4). The game runs on a worker
 * thread and waits here at each of his snaps; the screen shows [ask] and
 * answers it. Either side can be handed back to the coordinator at any time,
 * and the rest of the game with it.
 *
 * In the postseason one of these calls every game his club plays, one after
 * another: each opens with a kickoff he starts, or hands to the coordinators.
 */
class LiveGame(
    val offense: Playbook,
    val defense: Playbook,
    /** His club's depth chart as he has it now, changed mid-game on the depth chart (SnapCaller.depthPins). */
    private val pins: () -> com.nflsim.engine.model.DepthPins? = { null },
    /** The league's play calling, whose thresholds pick the audibles the window shows (as the engine's do). */
    val calling: com.nflsim.engine.tuning.TuningTable.Calling = com.nflsim.engine.tuning.TuningTable.REALISTIC.calling,
) : SnapCaller {

    override fun depthPins(): com.nflsim.engine.model.DepthPins? = pins()

    /** What the game is waiting on: the snap and the coordinator's call. */
    sealed interface Ask {
        /** The snap in hand; none before a playoff game kicks off. */
        val snap: Snap?

        /** A playoff game about to start: his to call, or the coordinators'. */
        data class Kickoff(val title: String, val home: TeamId, val away: TeamId) : Ask {
            override val snap: Snap? get() = null
        }

        data class Offense(override val snap: Snap, val suggested: OffensivePlayCall) : Ask
        data class Defense(override val snap: Snap, val suggested: DefensivePlayCall) : Ask
        data class FourthDown(override val snap: Snap, val suggested: FourthDownChoice) : Ask
    }

    var ask by mutableStateOf<Ask?>(null)
        private set

    /**
     * A timeout called ahead: taken after the next snap that leaves the
     * clock running, then cleared. Left alone, his timeouts are the
     * coordinators' to spend, as they would.
     */
    var timeoutArmed by mutableStateOf(false)

    /** Whether the user calls this side; off, the coordinator does and nothing waits. */
    var callOffense by mutableStateOf(true)
    var callDefense by mutableStateOf(true)

    /**
     * How many plays the log held at the call before the one in hand. The
     * game only stops for his own snaps, so what the other club did in
     * between - a third down, a punt, a field goal - is the plays from here.
     */
    var playsSeen by mutableStateOf(0)
        private set

    /**
     * Where in the log the last snap he called stands: its index is the
     * play count when he was asked for it. Only that snap is told in beats
     * (StageReveal.isHisSnap); the other club's snaps in between show whole.
     * Null until his first call of the game.
     */
    var calledAt by mutableStateOf<Int?>(null)
        private set
    private var atCall = 0

    private fun mark(snap: Snap) {
        val n = snap.plays.size
        if (n != atCall) { playsSeen = atCall; atCall = n }
    }

    /** The game as it last stood, for the screen between snaps. */
    var last by mutableStateOf<Snap?>(null)
        private set

    /** The playoff game being played, and what it is called; null in the regular season. */
    var matchup by mutableStateOf<Pair<TeamId, TeamId>?>(null)
        private set
    var title by mutableStateOf<String?>(null)
        private set

    /**
     * The score of the game under way once it is over, home first; null until
     * then. The week is not: the rest of the league still plays after his game.
     */
    var finalScore by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    /** The playoff game he last finished: its teams and score, home first. */
    var previous by mutableStateOf<Final?>(null)
        private set

    data class Final(val title: String, val home: TeamId, val away: TeamId, val homeScore: Int, val awayScore: Int)

    /** Set when he hands the rest of the postseason over: no kickoff waits on him again. */
    private var restToCoordinators = false

    /**
     * Answers, each with the question it answers. Buffered, so one sent
     * before the game starts waiting is not lost; tagged, so a second tap on
     * an old question is not taken as the answer to the next.
     */
    private val answers = LinkedBlockingQueue<Pair<Ask, Answer>>()

    /** An answer and, with his own call, the audibles he sent with it (null: his coordinator's; empty: none). */
    private data class Answer(val value: Any, val audibles: List<Any>?)

    /** The audibles sent with the call just answered, for the engine to ask for next; null, the coordinator's. */
    private var sentAudibles: List<Any>? = null

    override fun offense(snap: Snap, suggested: OffensivePlayCall): OffensivePlayCall {
        mark(snap)
        last = snap
        sentAudibles = null
        if (!callOffense) return suggested
        return (wait(Ask.Offense(snap, suggested)) as OffensivePlayCall).also { calledAt = snap.plays.size }
    }

    override fun defense(snap: Snap, suggested: DefensivePlayCall): DefensivePlayCall {
        mark(snap)
        last = snap
        sentAudibles = null
        if (!callDefense) return suggested
        return (wait(Ask.Defense(snap, suggested)) as DefensivePlayCall).also { calledAt = snap.plays.size }
    }

    /**
     * The audibles he sent with his own call - none, if his formation had
     * none to give - or his coordinator's when he took the coordinator's call.
     */
    override fun offenseAudibles(snap: Snap, call: OffensivePlayCall, suggested: List<OffensivePlayCall>): List<OffensivePlayCall> =
        sent<OffensivePlayCall>() ?: suggested

    override fun defenseAudibles(snap: Snap, call: DefensivePlayCall, suggested: List<DefensivePlayCall>): List<DefensivePlayCall> =
        sent<DefensivePlayCall>() ?: suggested

    /** What he sent, once, as calls of this side; null for the coordinator's. */
    private inline fun <reified T> sent(): List<T>? {
        val s = sentAudibles ?: return null
        sentAudibles = null
        return s.filterIsInstance<T>().takeIf { it.size == s.size }
    }

    override fun timeout(snap: Snap, suggested: Boolean): Boolean {
        if (!timeoutArmed) return suggested
        timeoutArmed = false
        return true
    }

    override fun fourthDown(snap: Snap, suggested: FourthDownChoice): FourthDownChoice {
        mark(snap)
        last = snap
        return if (!callOffense) suggested else wait(Ask.FourthDown(snap, suggested)) as FourthDownChoice
    }

    override fun kickoff(title: String, home: TeamId, away: TeamId) {
        // A new game: whatever he handed over in the last one, this one starts his.
        matchup = home to away
        this.title = title
        last = null
        playsSeen = 0
        atCall = 0
        calledAt = null
        finalScore = null
        timeoutArmed = false
        callOffense = !restToCoordinators
        callDefense = !restToCoordinators
        if (restToCoordinators) return
        val play = wait(Ask.Kickoff(title, home, away)) as Boolean
        if (!play) { callOffense = false; callDefense = false }
    }

    override fun final(homeScore: Int, awayScore: Int) {
        finalScore = homeScore to awayScore
        val (home, away) = matchup ?: return
        previous = Final(title.orEmpty(), home, away, homeScore, awayScore)
    }

    /** Start the playoff game waiting to kick off, calling it himself - or not. */
    fun kickOff(callIt: Boolean) {
        if (ask is Ask.Kickoff) answer(callIt)
    }

    /** Hand the rest of the postseason to the coordinators, this game included. */
    fun finishPostseason() {
        restToCoordinators = true
        if (ask is Ask.Kickoff) answer(false) else finish()
    }

    private fun wait(a: Ask): Any {
        ask = a
        while (true) {
            val (to, answer) = answers.take()
            if (to === a) {
                ask = null
                sentAudibles = answer.audibles
                return answer.value
            }
        }
    }

    /**
     * The user's call for what [ask] is waiting on, with the two audibles he
     * gives his quarterback or defensive leader for it (the reads design).
     * Null, his coordinator's; empty, none - his formation had none to give.
     */
    fun answer(call: Any, audibles: List<Any>? = null) {
        val a = ask ?: return
        answers.offer(a to Answer(call, audibles))
    }

    /** Take the coordinator's call for the snap in hand. */
    fun takeSuggestion() {
        when (val a = ask) {
            is Ask.Offense -> answer(a.suggested)
            is Ask.Defense -> answer(a.suggested)
            is Ask.FourthDown -> answer(a.suggested)
            // Before a playoff game, the coordinators' call is to play it for him.
            is Ask.Kickoff -> answer(false)
            null -> Unit
        }
    }

    /** Hand one side back to the coordinator, now and for the rest of the game. */
    fun handOff(offence: Boolean) {
        if (offence) callOffense = false else callDefense = false
        val a = ask
        if (a is Ask.Offense && offence || a is Ask.FourthDown && offence || a is Ask.Defense && !offence) takeSuggestion()
    }

    /** Let the coordinators finish the game. */
    fun finish() {
        callOffense = false
        callDefense = false
        takeSuggestion()
    }
}

package com.nflsim.engine.offseason

import com.nflsim.engine.model.Player
import com.nflsim.engine.narrative.TemplateBook
import com.nflsim.engine.ratings.SchemeFitGrade
import com.nflsim.engine.rng.SplitMixRng
import com.nflsim.engine.tuning.TuningTable

/**
 * A free agent on the phone with the user's club (SPEC 8.3): what he says
 * about its scheme, the role he would have, what he wants, and the club
 * itself. Lines from `narrative/talk.json`.
 *
 * What he says is what the auction will do. His interest is the part of an
 * offer that is not money - his fit to the club's scheme, how much it wins,
 * his old club's pull on a loyal man - weighed exactly as the auction weighs
 * it (`ai.faFitAppeal`, `ai.faWinningAppeal`, `ai.faHomeLoyalty`), against
 * an ordinary club: one with his average fit across the league's schemes
 * that wins half its games. So "keen" means another club must outbid this
 * one to win him, and "cold" means this one must overpay.
 *
 * Words and a reading only. Talking moves nothing in the auction and draws
 * nothing from the league's streams: a line is chosen from a stream of its
 * own, split from the league seed by the man and the question, so asking
 * twice gets the same answer.
 */
object FreeAgentTalk {

    /** What the user can ask him. */
    enum class Topic(val key: String) { SCHEME("scheme"), ROLE("role"), PRIORITY("priority"), CLUB("club") }

    /** How he feels about the club, as a share of a salary another club would have to find. */
    enum class Interest(val key: String, val label: String) {
        KEEN("keen", "Keen"), OPEN("open", "Open"), LUKEWARM("lukewarm", "Lukewarm"), COLD("cold", "Cold"),
    }

    /** What he wants most from his next club. */
    enum class Priority(val key: String, val label: String) {
        MONEY("money", "The money"), WINNING("winning", "Winning"), ROLE("role", "A starting role"),
        HOME("home", "Staying home"), SCHEME("scheme", "The right system"),
    }

    /** Everything he weighs about one club. */
    data class Situation(
        val player: Player,
        val year: Int,
        val club: String,
        val schemeName: String,
        /** His fit to the club's scheme at his position, 0..1. */
        val fit: Float,
        /** His average fit across the league's schemes at his position: an ordinary club's. */
        val leagueFit: Float,
        /** The club's win percentage, as the auction reads it. */
        val winPct: Float,
        /** Whether he would start for the club. */
        val starts: Boolean,
        /** Whether this was his club last year. */
        val wasHere: Boolean,
    )

    /** What he thinks of a club, worked out once for every question. */
    data class Read(val interest: Interest, val edge: Float, val priority: Priority)

    /** One answer: the question as the user asked it and what he said. */
    data class Exchange(val question: String, val answer: String)

    /** Interest at or above this edge is keen. */
    const val KEEN_FROM = 0.05f
    /** At or above this, open; below it, lukewarm. */
    const val OPEN_FROM = 0f
    /** Below this, cold. */
    const val COLD_UNDER = -0.05f

    /** Loyalty from here makes his old club his priority. */
    const val HOME_LOYALTY = 65
    /** Ego from here makes it the money. */
    const val MONEY_EGO = 65
    /** Versatility at or under this makes it the system. */
    const val SCHEME_VERSATILITY = 35
    /** Young enough that playing time comes first. */
    const val ROLE_AGE = 26

    private val book = TemplateBook("/narrative/talk.json")

    val templates: Map<String, List<String>> get() = book.templates

    /**
     * The non-money part of an offer from this club over an ordinary club's,
     * as a share of salary: what another club would have to add to win him.
     */
    fun read(s: Situation, ai: TuningTable.Ai): Read {
        val home = if (s.wasHere) s.player.traits.loyalty / ai.faHomeLoyalty else 0f
        val edge = (s.fit - s.leagueFit) * ai.faFitAppeal + (s.winPct - 0.5f) * ai.faWinningAppeal + home
        val interest = when {
            edge >= KEEN_FROM -> Interest.KEEN
            edge >= OPEN_FROM -> Interest.OPEN
            edge >= COLD_UNDER -> Interest.LUKEWARM
            else -> Interest.COLD
        }
        return Read(interest, edge, priority(s, ai))
    }

    /** What he wants most: his loyalty to a club he is leaving, then his age, his ego, his range, his youth. */
    fun priority(s: Situation, ai: TuningTable.Ai): Priority {
        val t = s.player.traits
        val age = s.player.age(s.year)
        return when {
            s.wasHere && t.loyalty >= HOME_LOYALTY -> Priority.HOME
            age > ai.valueAgeCliff -> Priority.WINNING
            t.ego >= MONEY_EGO -> Priority.MONEY
            t.schemeVersatility <= SCHEME_VERSATILITY -> Priority.SCHEME
            age <= ROLE_AGE -> Priority.ROLE
            else -> Priority.MONEY
        }
    }

    /** His answer to [topic], in his own words. */
    fun ask(seed: Long, s: Situation, topic: Topic, ai: TuningTable.Ai): Exchange {
        val read = read(s, ai)
        val key = when (topic) {
            Topic.SCHEME -> "talk.scheme.${SchemeFitGrade.letter(s.fit)}"
            Topic.ROLE -> when {
                s.starts -> "talk.role.start"
                read.priority == Priority.ROLE || s.player.traits.ego >= MONEY_EGO -> "talk.role.sit.wants"
                else -> "talk.role.sit.ok"
            }
            Topic.PRIORITY -> "talk.priority.${read.priority.key}"
            Topic.CLUB -> "talk.club.${read.interest.key}"
        }
        val slots = arrayOf("club" to s.club, "scheme" to s.schemeName, "position" to s.player.position.label)
        val words = SplitMixRng(seed).split("talk|${s.player.id.v}|${s.year}|$key")
        return Exchange(
            question = book.write("talk.q.${topic.key}", SplitMixRng(seed), *slots),
            answer = book.write(key, words, *slots),
        )
    }
}

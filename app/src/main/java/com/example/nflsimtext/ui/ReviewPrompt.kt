package com.example.nflsimtext.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import com.google.android.play.core.review.ReviewManagerFactory
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyPhase

/**
 * Google Play's in-app review (the native rating sheet), asked for only at a
 * good moment: on the hub, after a win the player has just watched, once he
 * has played enough of the game to judge it - never mid-game, over a loss, or
 * in his first sessions. Play itself decides whether the sheet shows (it has
 * its own quota), and the app never learns whether he rated, so the app keeps
 * its own, stricter limits on top.
 */
object ReviewPrompt {

    /** What just happened, best first: the moments worth asking after. */
    enum class Moment { CHAMPIONSHIP, PLAYOFF_WIN, WINNING_SEASON, WIN }

    /** Weeks played on this install before the first ask. */
    const val MIN_WEEKS = 6
    /** Days between asks. */
    const val GAP_DAYS = 45L
    /** Asks in the install's lifetime. */
    const val MAX_ASKS = 3

    private const val PREFS = "call_sheet"
    private const val WEEKS = "review_weeks"
    private const val LAST = "review_last"
    private const val COUNT = "review_count"
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /**
     * Whether to ask now. A plain win counts only after a few more weeks than
     * the bigger moments do: a title or a playoff win is the best time to ask.
     */
    fun shouldAsk(moment: Moment?, weeksPlayed: Int, lastAskMs: Long, asks: Int, nowMs: Long): Boolean {
        if (moment == null || asks >= MAX_ASKS) return false
        if (lastAskMs > 0 && nowMs - lastAskMs < GAP_DAYS * DAY_MS) return false
        val needed = if (moment == Moment.WIN) MIN_WEEKS + 4 else MIN_WEEKS
        return weeksPlayed >= needed
    }

    /**
     * The moment the move from [before] to [after] made, if any: the user's
     * club winning the title, winning a playoff game, finishing a season with
     * more wins than losses, or winning the game just played.
     */
    fun momentOf(before: Dynasty, after: Dynasty): Moment? {
        val us = after.userTeamId
        // The postseason plays at once and turns the year to the offseason.
        if (before.phase == DynastyPhase.PLAYOFFS && after.phase == DynastyPhase.OFFSEASON) return when {
            after.champion == us.v -> Moment.CHAMPIONSHIP
            after.playoffs.any { g ->
                (g.home == us && g.homeScore > g.awayScore) || (g.away == us && g.awayScore > g.homeScore)
            } -> Moment.PLAYOFF_WIN
            else -> null
        }
        if (before.phase != DynastyPhase.REGULAR_SEASON) return null
        val ours = after.results.drop(before.results.size).lastOrNull { it.involves(us) }
        val won = ours != null && ours.scoreFor(us) > ours.scoreAgainst(us)
        return when {
            after.phase != DynastyPhase.REGULAR_SEASON && after.record().let { it.wins > it.losses } -> Moment.WINNING_SEASON
            won -> Moment.WIN
            else -> null
        }
    }

    /** A week played on this install, toward [MIN_WEEKS]. */
    fun countWeek(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit().putInt(WEEKS, p.getInt(WEEKS, 0) + 1).apply()
    }

    /** Asks Play for the review sheet, if this is a moment to; Play may still show nothing. */
    fun maybeAsk(context: Context, moment: Moment?, nowMs: Long = System.currentTimeMillis()) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!shouldAsk(moment, p.getInt(WEEKS, 0), p.getLong(LAST, 0L), p.getInt(COUNT, 0), nowMs)) return
        val activity = context.findActivity() ?: return
        // Counted when asked, not when shown: the app is never told whether Play showed it.
        p.edit().putLong(LAST, nowMs).putInt(COUNT, p.getInt(COUNT, 0) + 1).apply()
        val manager = ReviewManagerFactory.create(activity)
        manager.requestReviewFlow().addOnCompleteListener { request ->
            if (request.isSuccessful && !activity.isFinishing) manager.launchReviewFlow(activity, request.result)
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}

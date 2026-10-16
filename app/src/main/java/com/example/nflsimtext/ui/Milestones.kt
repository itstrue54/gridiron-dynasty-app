package com.example.nflsimtext.ui

import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyPhase
import com.nflsim.engine.season.Schedule
import com.nflsim.engine.season.TradeDesk

/** A date on the season's calendar the hub puts in front of the user, and whether it is close enough to press. */
data class Milestone(val title: String, val detail: String, val soon: Boolean)

/** Weeks ahead at which a milestone starts to press. */
private const val SOON = 2

/**
 * What is coming on the calendar (SPEC 6.1): the trade deadline, the club's
 * bye, the end of the regular season, and in the offseason the awards. Empty
 * where there is nothing to say.
 */
internal fun hubMilestones(dynasty: Dynasty): List<Milestone> {
    if (dynasty.phase != DynastyPhase.REGULAR_SEASON) return emptyList()
    val week = dynasty.week
    val out = mutableListOf<Milestone>()

    // The window closes when week DEADLINE_WEEK kicks off (TradeDesk.open).
    val deadline = TradeDesk.DEADLINE_WEEK
    when {
        week < deadline -> {
            val away = deadline - week
            out += Milestone(
                "Trade deadline",
                (if (away == 1) "Next week is the last to trade: " else "$away weeks away: ") +
                    "the window closes when week $deadline kicks off.",
                away <= SOON,
            )
        }
        week == deadline -> out += Milestone(
            "Trade deadline",
            "Last chance. The window closes when you play week $deadline.", true,
        )
    }

    // Weeks the club sits, still to come.
    val bye = (week..Schedule.WEEKS).firstOrNull { w -> dynasty.schedule.week(w).none { it.involves(dynasty.userTeamId) } }
    if (bye != null) {
        val away = bye - week
        out += Milestone(
            "Bye week",
            when (away) { 0 -> "This week: nobody to play."; 1 -> "Next week: nobody to play."; else -> "Week $bye, $away weeks away." },
            away <= 1,
        )
    }

    // Weeks still to play, this one included: week 18 is the last.
    val left = Schedule.WEEKS - week + 1
    out += Milestone(
        "Postseason",
        when (left) {
            1 -> "This is the last week of the regular season."
            2 -> "Two weeks left in the regular season, this one included."
            else -> "$left weeks left in the regular season, this one included."
        },
        left <= SOON + 1,
    )
    return out
}

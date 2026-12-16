package com.example.nflsimtext.ui

import com.nflsim.engine.model.GmProfile
import com.nflsim.engine.offseason.Review
import com.nflsim.engine.offseason.ReviewCall

/**
 * The season-end review on the contracts screen: one line a man his front
 * office would move on from - who, the call, and why, in words and money.
 * Advice only; nothing here is done to his roster (SPEC 7 phase 4).
 */
object ContractsAdvice {


    /**
     * What the card is, whose read it is, and what it is not: the screen's
     * buttons decide only the expiring deals. A poor general manager gives poor
     * advice, so the card names him; an empty chair leaves the front office.
     */
    fun caption(gm: GmProfile): String {
        val who = if (gm.name.isBlank()) "Your front office looked at everyone under contract for next year; this is its read, and for any other club it would"
            else "${gm.name}, your general manager, looked at everyone under contract for next year; this is his read, and for any other club he would"
        return "$who move on from these men. They are not among the expiring deals here. Neither button " +
            "above touches them, and nothing happens unless you do it: release a man from his card on " +
            "your roster, or shop him at the draft."
    }

    fun lines(advice: List<Review>): List<String> = advice.mapNotNull { r ->
        val call = when (r.call) {
            ReviewCall.RELEASE -> "Release"
            ReviewCall.SHOP -> "Shop him"
            ReviewCall.KEEP -> return@mapNotNull null
        }
        val why = r.reasons.joinToString("; ")
        "${r.name}, ${r.position.label}: $call" + if (why.isEmpty()) "" else " - $why"
    }
}

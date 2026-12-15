package com.example.nflsimtext.ui

import com.nflsim.engine.offseason.Review
import com.nflsim.engine.offseason.ReviewCall

/**
 * The season-end review on the contracts screen: one line a man his front
 * office would move on from - who, the call, and why, in words and money.
 * Advice only; nothing here is done to his roster (SPEC 7 phase 4).
 */
object ContractsAdvice {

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

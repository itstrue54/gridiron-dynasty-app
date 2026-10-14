package com.nflsim.engine.model

import kotlinx.serialization.Serializable

/**
 * One line on the league's transactions wire (SPEC 4.7), kept forever
 * (SPEC 9.2).
 *
 * The name and position are copied rather than looked up: a man who
 * retires leaves the league's player list, and the wire still has to say
 * who he was.
 */
@Serializable
data class Transaction(
    val year: Int,
    /** The game week the move came before; 0 for the offseason, 19 once the regular season is over. */
    val week: Int,
    val kind: TransactionKind,
    /** The club that made the move; 0 for a retirement. */
    val team: Int,
    val player: Int,
    val name: String,
    val position: String,
    /** Thousands: a year's value for a signing, dead money for a release. */
    val amount: Int = 0,
    /** Contract length for a signing. */
    val years: Int = 0,
    /** The club he came from, for a trade or a man signed off another's squad. */
    val other: Int = 0,
) {
    companion object {
        fun of(
            year: Int, week: Int, kind: TransactionKind, team: TeamId?, player: Player,
            amount: Int = 0, years: Int = 0, other: TeamId? = null,
        ) = Transaction(
            year, week, kind, team?.v ?: 0, player.id.v, player.name, player.position.label,
            amount, years, other?.v ?: 0,
        )
    }
}

@Serializable
enum class TransactionKind(val verb: String, val short: String) {
    SIGNED("signed", "signed"),
    RELEASED("released", "released"),
    DRAFTED("drafted", "drafted"),
    TRADED("acquired by trade", "traded in"),
    PROMOTED("promoted from the practice squad", "promoted"),
    SIGNED_OFF_SQUAD("signed off a practice squad", "signed away"),
    TO_SQUAD("signed to the practice squad", "to the squad"),
    OFF_SQUAD("released from the practice squad", "off the squad"),
    INJURED_RESERVE("placed on injured reserve", "on reserve"),
    ACTIVATED("activated from injured reserve", "activated"),
    DESIGNATED_TO_RETURN("designated to return from injured reserve", "designated to return"),
    SEASON_ENDED("ruled out for the season", "out for the season"),
    RETIRED("retired", "retired"),
    RESTRUCTURED("had his contract restructured", "restructured"),
}

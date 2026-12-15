package com.example.nflsimtext.ui

import com.nflsim.engine.playbook.Audibles
import com.nflsim.engine.playbook.Formation
import com.nflsim.engine.playbook.Play
import com.nflsim.engine.sim.PlayState
import com.nflsim.engine.tuning.TuningTable

/** The play-call card's choices as the user picks: what it keeps and what the window says. */
object PlayCallChoice {

    /** A tap on another formation clears the picked play; the formation already chosen keeps it. */
    fun afterFormationTap(current: Formation, tapped: Formation, picked: Play?): Play? =
        if (tapped == current) picked else null

    /** Whose call the window shows: his own pick, the coordinator's, or only a formation. */
    fun windowTitle(picked: Play?, coordinators: Play?): String = when {
        picked != null -> "Your call"
        coordinators != null -> "Coordinator's call"
        else -> "Formation"
    }

    /**
     * The two audibles his coordinator hands over with [play] (the reads
     * design), from its own formation or front: the same two the engine
     * would give the call, so the window shows what the quarterback carries.
     */
    fun audibles(formation: Formation, play: Play, state: PlayState,
                 calling: TuningTable.Calling = TuningTable.REALISTIC.calling): List<Play> =
        if (formation.front != null) Audibles.defensePlays(formation, play, state, calling)
        else Audibles.offensePlays(formation, play, state, calling)

    /** [current] with its [at]th audible swapped for [with]; unchanged if [with] is the call or already an audible. */
    fun swap(current: List<Play>, at: Int, with: Play, called: Play): List<Play> =
        if (with == called || with in current || at !in current.indices) current
        else current.mapIndexed { i, p -> if (i == at) with else p }

    /** What he can swap an audible for: the formation's other plays, not the call nor an audible already. */
    fun swapOptions(formation: Formation, called: Play, current: List<Play>): List<Play> =
        formation.plays.filter { it != called && it !in current &&
            (if (formation.front != null) it.coverage != null else it.run != null || it.pass != null) }
}

package com.example.nflsimtext.ui

import com.nflsim.engine.playbook.Formation
import com.nflsim.engine.playbook.Play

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
}

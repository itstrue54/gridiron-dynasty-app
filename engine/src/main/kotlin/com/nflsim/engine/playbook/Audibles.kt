package com.nflsim.engine.playbook

import com.nflsim.engine.sim.DefensivePlayCall
import com.nflsim.engine.sim.OffensivePlayCall
import com.nflsim.engine.sim.PassConcept
import com.nflsim.engine.sim.PlayState
import com.nflsim.engine.sim.RunConcept
import com.nflsim.engine.tuning.TuningTable

/**
 * The two audibles a coordinator hands over with every call (the reads
 * design): plays from the call's own formation - or, on defence, its own
 * front - each meant to beat a look the called play fears.
 *
 * No dice: the same call in the same situation always gets the same two, so
 * the play window the user calls from and the engine agree on them. Its
 * thresholds are the league's (TuningTable.Calling), like the rest of the
 * coordinator's choices.
 */
object Audibles {

    /** The offensive call's audibles, as engine calls. Empty for a clock call, a kick, or a call off the sheet. */
    fun offense(book: Playbook, call: OffensivePlayCall, state: PlayState,
                t: TuningTable.Calling = TuningTable.REALISTIC.calling): List<OffensivePlayCall> {
        if (call !is OffensivePlayCall.Run && call !is OffensivePlayCall.Pass) return emptyList()
        val (formation, play) = Playbooks.nameOf(book, call) ?: return emptyList()
        return offensePlays(formation, play, state, t).map { Playbooks.offense(formation, it) }
    }

    /** The defensive call's alternates, as engine calls. Empty for a call off the sheet. */
    fun defense(book: Playbook, call: DefensivePlayCall, state: PlayState,
                t: TuningTable.Calling = TuningTable.REALISTIC.calling): List<DefensivePlayCall> {
        val (formation, play) = Playbooks.nameOf(book, call) ?: return emptyList()
        return defensePlays(formation, play, state, t).map { Playbooks.defense(formation, it) }
    }

    /**
     * [called]'s audibles on the sheet, from [formation]: first the answer to
     * a light box (a run off a pass; a play-action or intermediate pass off a
     * run), then the answer to pressure (a quick pass, else any other pass).
     */
    fun offensePlays(formation: Formation, called: Play, state: PlayState,
                     t: TuningTable.Calling = TuningTable.REALISTIC.calling): List<Play> {
        if (formation.personnel == null || (called.run == null && called.pass == null)) return emptyList()
        val calledCall = Playbooks.offense(formation, called)
        val others = formation.plays.filter { it != called && (it.run != null || it.pass != null) &&
            Playbooks.offense(formation, it) != calledCall }

        val lightBox = if (called.isRun) {
            others.firstOrNull { it.pass != null && it.playAction }
                ?: others.firstOrNull { it.pass != null && it.pass.airYards in t.audibleIntermediateMin..t.audibleIntermediateMax }
        } else {
            others.firstOrNull { it.run != null && (it.run != RunConcept.QB_SNEAK || state.distance <= t.audibleSneakDistance) }
        }
        val pressure = others.firstOrNull {
            it != lightBox && it.pass != null && it.pass.quick &&
                !(it.pass == PassConcept.SCREEN && state.yardsToGoal <= t.screenMinYardsToGoal)
        } ?: others.firstOrNull { it != lightBox && it.pass != null }

        return listOfNotNull(lightBox, pressure).distinct()
    }

    /**
     * [called]'s alternates on the sheet, from its front: first the answer to
     * the call's risk (a safe coverage off a blitz, a pressure off a
     * coverage), then a call of the other man/zone family - one adding to the
     * box on short yardage when the front has it.
     */
    fun defensePlays(formation: Formation, called: Play, state: PlayState,
                     t: TuningTable.Calling = TuningTable.REALISTIC.calling): List<Play> {
        val coverage = called.coverage ?: return emptyList()
        if (formation.front == null) return emptyList()
        val calledCall = Playbooks.defense(formation, called)
        val others = formation.plays.filter { it != called && it.coverage != null && Playbooks.defense(formation, it) != calledCall }

        val answer = if (called.rushers >= 1) {
            others.firstOrNull { it.rushers == 0 && it.coverage!!.deepDefenders >= 2 }
        } else {
            others.firstOrNull { it.rushers >= 1 }
        }
        val family = others.filter { it != answer && it.coverage!!.man != coverage.man }
        val switch = (if (state.distance <= t.audibleShortYardage) family.firstOrNull { it.box >= 1 } else null)
            ?: family.firstOrNull()

        return listOfNotNull(answer, switch).distinct()
    }
}

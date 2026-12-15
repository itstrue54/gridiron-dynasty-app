package com.nflsim.engine.playbook

import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.ratings.SchemeSide
import com.nflsim.engine.sim.Coverage
import com.nflsim.engine.sim.DefensiveFront
import com.nflsim.engine.sim.DefensivePlayCall
import com.nflsim.engine.sim.OffensivePlayCall
import com.nflsim.engine.sim.PassConcept
import com.nflsim.engine.sim.Personnel
import com.nflsim.engine.sim.PlayState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Two audibles with every call, from the call's own formation (the reads design). */
class AudiblesTest {

    private val state = PlayState(down = 2, distance = 7, yardLine = 40)
    private val offenseBooks = SchemeCatalog.all.filter { it.side == SchemeSide.OFFENSE }.map { Playbooks.forScheme(it.id) }
    private val defenseBooks = SchemeCatalog.all.filter { it.side == SchemeSide.DEFENSE }.map { Playbooks.forScheme(it.id) }

    @Test
    fun `every offensive call gets up to two audibles from its own formation`() {
        offenseBooks.forEach { book ->
            book.formations.forEach { f ->
                f.plays.forEach { p ->
                    val call = Playbooks.offense(f, p)
                    val audibles = Audibles.offensePlays(f, p, state)
                    val where = "${book.scheme} ${f.name} · ${p.name}"
                    assertTrue(audibles.size <= 2, where)
                    assertEquals(audibles.size, audibles.distinct().size, "$where repeats an audible")
                    assertTrue(audibles.none { it == p || Playbooks.offense(f, it) == call }, "$where audibles to itself")
                    assertTrue(audibles.all { it in f.plays }, "$where audibles out of its formation")
                    // Through the call: every audible is a play of the formation the call reads as.
                    val named = Playbooks.nameOf(book, call)!!.first
                    Audibles.offense(book, call, state).forEach { a ->
                        assertTrue(named.plays.any { Playbooks.offense(named, it) == a }, "$where: $a")
                    }
                }
            }
        }
    }

    @Test
    fun `a pass gets a run and a quick pass when its formation has them`() {
        val f = Playbooks.forScheme("OFF_WEST_COAST").formations.first { it.name == "Singleback Doubles" }
        val levels = f.plays.first { it.name == "Levels" }
        val audibles = Audibles.offensePlays(f, levels, state)
        assertEquals(2, audibles.size)
        assertTrue(audibles[0].isRun, "light-box answer is a run: ${audibles[0].name}")
        assertTrue(audibles[1].pass!!.quick, "pressure answer is a quick pass: ${audibles[1].name}")
    }

    @Test
    fun `a run gets a pass`() {
        offenseBooks.forEach { book ->
            book.formations.forEach { f ->
                if (f.plays.none { it.pass != null }) return@forEach
                f.plays.filter { it.isRun }.forEach { p ->
                    assertTrue(Audibles.offensePlays(f, p, state).any { it.pass != null }, "${book.scheme} ${f.name} · ${p.name}")
                }
            }
        }
    }

    @Test
    fun `audibles are the same every time`() {
        offenseBooks.forEach { book ->
            book.plays.forEach { (f, p) ->
                val call = Playbooks.offense(f, p)
                assertEquals(Audibles.offense(book, call, state), Audibles.offense(book, call, state))
            }
        }
        defenseBooks.forEach { book ->
            book.plays.forEach { (f, p) ->
                val call = Playbooks.defense(f, p)
                assertEquals(Audibles.defense(book, call, state), Audibles.defense(book, call, state))
            }
        }
    }

    @Test
    fun `every defensive call gets up to two alternates from its own front`() {
        defenseBooks.forEach { book ->
            book.formations.forEach { f ->
                f.plays.forEach { p ->
                    val call = Playbooks.defense(f, p)
                    val alternates = Audibles.defensePlays(f, p, state)
                    val where = "${book.scheme} ${f.name} · ${p.name}"
                    assertTrue(alternates.size <= 2, where)
                    assertEquals(alternates.size, alternates.distinct().size, "$where repeats an alternate")
                    assertTrue(alternates.none { it == p || Playbooks.defense(f, it) == call }, "$where to itself")
                    assertTrue(alternates.all { it in f.plays }, "$where out of its front")
                    Audibles.defense(book, call, state).forEach { assertEquals(call.front, it.front, where) }
                }
            }
        }
    }

    @Test
    fun `a blitz gets a safe coverage to fall back to`() {
        defenseBooks.forEach { book ->
            book.formations.forEach { f ->
                val safe = f.plays.any { it.rushers == 0 && it.coverage!!.deepDefenders >= 2 }
                f.plays.filter { it.rushers >= 1 }.forEach { p ->
                    val alternates = Audibles.defensePlays(f, p, state)
                    if (safe) assertTrue(alternates.any { it.rushers == 0 && it.coverage!!.deepDefenders >= 2 },
                        "${book.scheme} ${f.name} · ${p.name}: $alternates")
                }
            }
        }
    }

    @Test
    fun `no audibles for a kneel, a spike or a call off the sheet`() {
        val book = Playbooks.forScheme("OFF_WEST_COAST")
        assertTrue(Audibles.offense(book, OffensivePlayCall.Kneel(), state).isEmpty())
        assertTrue(Audibles.offense(book, OffensivePlayCall.Spike(), state).isEmpty())
        assertTrue(Audibles.offense(book, OffensivePlayCall.Punt(), state).isEmpty())
        val offSheet = OffensivePlayCall.Pass(PassConcept.DIG, Personnel.GOAL_LINE)
        assertNull(Playbooks.nameOf(book, offSheet))
        assertTrue(Audibles.offense(book, offSheet, state).isEmpty())

        val defBook = defenseBooks.first()
        val offSheetDef = DefensivePlayCall(DefensiveFront.GOAL_LINE, Coverage.COVER_6)
        if (Playbooks.nameOf(defBook, offSheetDef) == null) assertTrue(Audibles.defense(defBook, offSheetDef, state).isEmpty())
    }

    @Test
    fun `the coordinator's thresholds are the league's tuning`() {
        val calling = com.nflsim.engine.tuning.TuningTable.REALISTIC.calling
        // No throw counts as intermediate: some run loses the pass it would check to.
        val noIntermediate = calling.copy(audibleIntermediateMin = 99, audibleIntermediateMax = 99)
        val offenceMoved = offenseBooks.flatMap { it.plays }.any { (f, p) ->
            p.isRun && Audibles.offensePlays(f, p, state, calling) != Audibles.offensePlays(f, p, state, noIntermediate)
        }
        assertTrue(offenceMoved, "no offensive audible read the intermediate range")
        // Fourth and two is short yardage only by the league's word.
        val shortState = PlayState(down = 4, distance = 2, yardLine = 40)
        val noShort = calling.copy(audibleShortYardage = 0)
        val defenceMoved = defenseBooks.flatMap { it.plays }.any { (f, p) ->
            Audibles.defensePlays(f, p, shortState, calling) != Audibles.defensePlays(f, p, shortState, noShort)
        }
        assertTrue(defenceMoved, "no defensive alternate read short yardage")
    }
}

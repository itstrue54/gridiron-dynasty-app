package com.example.nflsimtext.ui

import com.example.nflsimtext.ui.PlayDiagram.Kind
import com.example.nflsimtext.ui.PlayDiagram.LineKind
import com.nflsim.engine.playbook.Formation
import com.nflsim.engine.playbook.Play
import com.nflsim.engine.playbook.Playbooks
import com.nflsim.engine.sim.Coverage
import com.nflsim.engine.sim.DefensiveFront
import com.nflsim.engine.sim.DefensivePlayCall
import com.nflsim.engine.sim.OffensivePlayCall
import com.nflsim.engine.sim.PassConcept
import com.nflsim.engine.sim.Personnel
import com.nflsim.engine.sim.ReadOrder
import com.nflsim.engine.sim.RunConcept
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The drawn play above the play call: it must draw the call the engine plays. */
class PlayDiagramTest {

    private val offenseBooks = listOf("OFF_AIR_RAID", "OFF_GAP_POWER", "OFF_RUN_HEAVY_PRO", "OFF_SPREAD_OPTION",
        "OFF_VERTICAL", "OFF_WEST_COAST", "OFF_WIDE_ZONE").map(Playbooks::forScheme)
    private val defenseBooks = listOf("DEF_335_MULTIPLE", "DEF_34_ONE_GAP", "DEF_34_TWO_GAP", "DEF_425_NICKEL",
        "DEF_43_OVER", "DEF_43_UNDER", "DEF_COVER3_MATCH", "DEF_MAN_BLITZ", "DEF_TAMPA_2").map(Playbooks::forScheme)

    private val offensePlays: List<Pair<Formation, Play>> = offenseBooks.flatMap { it.plays }
    private val defensePlays: List<Pair<Formation, Play>> = defenseBooks.flatMap { it.plays }

    private fun List<PlayDiagram.Man>.count(kind: Kind) = count { it.kind == kind }

    @Test
    fun `every offensive formation lines up eleven by its personnel`() {
        offenseBooks.flatMap { it.formations }.forEach { f ->
            val d = PlayDiagram.offense(f, null)
            val p = f.personnel!!
            assertEquals(f.name, 11, d.offense.size)
            assertEquals(f.name, 5, d.offense.count(Kind.LINEMAN))
            assertEquals(f.name, 1, d.offense.count(Kind.QB))
            assertEquals(f.name, p.backs, d.offense.count(Kind.BACK))
            assertEquals(f.name, p.tightEnds, d.offense.count(Kind.TIGHT_END))
            assertEquals(f.name, p.receivers, d.offense.count(Kind.RECEIVER))
            assertTrue(f.name, d.offense.all { it.at.x in 0f..1f })
            assertTrue(f.name, d.lines.isEmpty())
            assertEquals(f.name, d.caption)
        }
    }

    @Test
    fun `the first read is the man the engine throws to`() {
        offensePlays.filter { !it.second.isRun }.forEach { (f, play) ->
            val p = f.personnel!!
            // skillPlayers: receivers, then tight ends, then backs (Lineup.kt).
            val order = List(p.receivers) { Kind.RECEIVER } + List(p.tightEnds) { Kind.TIGHT_END } +
                List(p.backs) { Kind.BACK }
            val d = PlayDiagram.offense(f, play)
            val key = d.offense.filter { it.key }
            assertEquals("${f.name} ${play.name}", 1, key.size)
            assertEquals("${f.name} ${play.name}", order[play.target.coerceIn(0, order.size - 1)], key.single().kind)
            assertTrue("${f.name} ${play.name}", d.lines.all { l -> l.points.all { it.x in 0f..1f } })
        }
        val wc = Playbooks.forScheme("OFF_WEST_COAST").plays
            .first { (f, p) -> f.name == "Singleback Doubles" && p.name == "Spacing" }
        assertEquals(Kind.BACK, PlayDiagram.offense(wc.first, wc.second).offense.single { it.key }.kind)
    }

    @Test
    fun `kept-in blockers match the call, and play action fakes once`() {
        offensePlays.filter { !it.second.isRun }.forEach { (f, play) ->
            val d = PlayDiagram.offense(f, play)
            assertEquals("${f.name} ${play.name}", play.protect, d.lines.count { it.kind == LineKind.BLOCK })
            assertEquals("${f.name} ${play.name}", if (play.playAction) 1 else 0,
                d.lines.count { it.kind == LineKind.FAKE })
        }
    }

    @Test
    fun `a run draws one carrier line, from the quarterback on a sneak or keeper`() {
        offensePlays.filter { it.second.isRun }.forEach { (f, play) ->
            val d = PlayDiagram.offense(f, play)
            val runs = d.lines.filter { it.kind == LineKind.RUN && it.key }
            assertEquals("${f.name} ${play.name}", 1, runs.size)
            if (play.run == RunConcept.QB_SNEAK || play.run == RunConcept.QB_KEEP) {
                assertEquals("${f.name} ${play.name}", d.offense.single { it.kind == Kind.QB }.at, runs.single().points.first())
            }
            assertTrue("${f.name} ${play.name}", d.caption.contains(f.name) && d.caption.contains(play.name))
        }
    }

    @Test
    fun `every defensive call fields eleven, with its rushers, shell and coverage`() {
        defensePlays.forEach { (f, play) ->
            val d = PlayDiagram.defense(f, play)
            val c = play.coverage!!
            val what = "${f.name} ${play.name}"
            assertEquals(what, 11, d.defense.size)
            assertEquals(what, play.rushers, d.lines.count { it.kind == LineKind.BLITZ })
            assertEquals(what, !c.man, d.zones.isNotEmpty())
            assertEquals(what, c.man, d.lines.any { it.kind == LineKind.MAN && !it.key })
            assertEquals(what, c.deepDefenders, d.defense.count { it.at.y >= 10f })
            assertTrue(what, d.defense.all { it.at.x in 0f..1f })
            assertTrue(what, d.caption.contains(f.name) && d.caption.contains(play.name))
            if (play.bracket != null) assertEquals(what, 2, d.lines.count { it.kind == LineKind.MAN && it.key })
        }
        defenseBooks.flatMap { it.formations }.forEach { f ->
            val d = PlayDiagram.defense(f, null)
            assertEquals(f.name, 11, d.defense.size)
            assertEquals(f.name, d.caption)
        }
    }

    @Test
    fun `the coordinator's call is drawn as he called it, not as the nearest play on the sheet`() {
        val (f, sheet) = Playbooks.forScheme("OFF_WEST_COAST").plays
            .first { (f, p) -> f.personnel == Personnel.P_11 && p.pass == PassConcept.DIG && p.target == 0 }
        // He throws the dig to the tight end (index 3), keeps one in and fakes the handoff.
        val call = OffensivePlayCall.Pass(PassConcept.DIG, Personnel.P_11, playAction = true, extraProtectors = 1, primaryTarget = 3)
        val d = PlayDiagram.offense(f, PlayDiagram.asCalled(sheet, call))
        assertEquals(Kind.TIGHT_END, d.offense.single { it.key }.kind)
        assertEquals(1, d.lines.count { it.kind == LineKind.BLOCK })
        assertEquals(1, d.lines.count { it.kind == LineKind.FAKE })

        val (front, cover) = Playbooks.forScheme("DEF_43_OVER").plays
            .first { (f, p) -> f.front == DefensiveFront.FOUR_THREE_OVER && p.coverage == Coverage.COVER_1 }
        val blitz = DefensivePlayCall(DefensiveFront.FOUR_THREE_OVER, Coverage.COVER_1, extraRushers = 2, boxAdd = 0, doubledTarget = 0)
        val dd = PlayDiagram.defense(front, PlayDiagram.asCalled(cover, blitz))
        assertEquals(2, dd.lines.count { it.kind == LineKind.BLITZ })
        assertEquals(2, dd.lines.count { it.kind == LineKind.MAN && it.key })
    }

    @Test
    fun `two backs line up as the engine orders them - the tailback first`() {
        offenseBooks.flatMap { it.formations }
            .filter { f -> f.personnel!!.backs == 2 && !f.name.contains("Empty") }
            .forEach { f ->
                val backs = PlayDiagram.offense(f, null).offense.filter { it.kind == Kind.BACK }
                // skillPlayers puts RB1 before the fullback: back #0 is the deeper man.
                assertTrue(f.name, backs[0].at.y <= backs[1].at.y)
            }
        val (f, p) = Playbooks.forScheme("OFF_GAP_POWER").plays.first { (f, p) -> f.name == "Strong I" && p.name == "Flat-Curl" }
        val d = PlayDiagram.offense(f, p)
        assertTrue(d.caption, d.caption.endsWith("first read RB"))
        val backs = d.offense.filter { it.kind == Kind.BACK }
        assertTrue(backs[0].key)
    }

    @Test
    fun `a box add or a lighter box always moves a man`() {
        defensePlays.filter { it.second.box != 0 }.forEach { (f, p) ->
            assertNotEquals("${f.name} ${p.name}", PlayDiagram.defense(f, p.copy(box = 0)).defense,
                PlayDiagram.defense(f, p).defense)
        }
    }

    @Test
    fun `a bracket is named as their top target, never a position`() {
        // doubledTarget indexes the offence's own order: against goal-line personnel that is a tight end.
        defensePlays.filter { it.second.bracket != null }.forEach { (f, p) ->
            val caption = PlayDiagram.defense(f, p).caption
            assertTrue(caption, caption.contains("bracket on their top target"))
            assertFalse(caption, caption.contains("WR"))
        }
    }

    @Test
    fun `the field keeps its shape from a phone to a wide window`() {
        val (phoneW, phoneH) = PlayDiagram.fieldSize(330f)
        val (wideW, wideH) = PlayDiagram.fieldSize(800f)
        assertEquals(330f, phoneW, 0.01f)
        assertTrue(wideW <= PlayDiagram.FIELD_MAX_WIDTH)
        assertEquals(phoneW / phoneH, wideW / wideH, 0.01f)
    }

    @Test
    fun `a pass numbers its reads 1 to n from the engine's read order`() {
        offensePlays.filter { it.second.pass != null }.forEach { (f, p) ->
            val reads = ReadOrder.forCall(Playbooks.offense(f, p) as OffensivePlayCall.Pass)
            val skill = PlayDiagram.offense(f, p).offense.filter { it.kind != Kind.LINEMAN && it.kind != Kind.QB }
            reads.forEachIndexed { i, r -> assertEquals("${f.name} ${p.name} read ${i + 1}", i + 1, skill[r.slot].read) }
            assertEquals("${f.name} ${p.name}", reads.size, skill.count { it.read != null })
        }
    }

    @Test
    fun `a run numbers nobody`() {
        offensePlays.filter { it.second.run != null }.forEach { (f, p) ->
            assertTrue(PlayDiagram.offense(f, p).offense.all { it.read == null })
        }
    }
}

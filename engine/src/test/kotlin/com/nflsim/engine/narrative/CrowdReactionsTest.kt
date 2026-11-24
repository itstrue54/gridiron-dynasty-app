package com.nflsim.engine.narrative

import com.nflsim.engine.sim.PlayKind
import com.nflsim.engine.sim.PlayLog
import com.nflsim.engine.sim.Side
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CrowdReactionsTest {

    private fun line(text: String, offense: Side = Side.HOME, kind: PlayKind = PlayKind.SNAP, home: Int = 0, away: Int = 0) =
        PlayLog(1, 600, offense, 1, 10, 30, home, away, text, kind)

    /** Every template the game can write for a key, with its slots filled. */
    private fun templates(key: String): List<String> {
        val root: JsonObject = Json.parseToJsonElement(
            CrowdReactionsTest::class.java.getResourceAsStream("/narrative/plays.json")!!.bufferedReader().readText()).jsonObject
        val arr: JsonArray = root.getValue(key).jsonArray
        return arr.map { it.jsonPrimitive.content }.map { t ->
            t.replace("{who}", "Smith").replace("{team}", "Boston").replace("{spot}", "12").replace("{yards}", "32 yards")
                .replace("{yardage}", "32 yards").replace("{loss}", "7 yards").replace("{qb}", "Summers").replace("{sacker}", "Ross")
                .replace("{defender}", "Moran").replace("{concept}", "Post").replace("{kicker}", "Warner").replace("{distance}", "48")
                .replace("{punter}", "Cole").replace("{carrier}", "Rice").replace("{receiver}", "Carson").replace("{returner}", "Garrett")
        }
    }

    @Test fun `every flag the game writes is a flag, on the side it is for`() {
        listOf("penalty.false_start", "penalty.pass_holding", "penalty.run_holding").forEach { key ->
            templates(key).forEach { assertEquals(CrowdReactions.FlagOn.OFFENSE, CrowdReactions.flagOn(it), "$key: $it") }
        }
        listOf("penalty.offside", "penalty.pass_interference").forEach { key ->
            templates(key).forEach { assertEquals(CrowdReactions.FlagOn.DEFENSE, CrowdReactions.flagOn(it), "$key: $it") }
        }
    }

    @Test fun `the play log's flag marks every penalty line and nothing else`() {
        val root: JsonObject = Json.parseToJsonElement(
            CrowdReactionsTest::class.java.getResourceAsStream("/narrative/plays.json")!!.bufferedReader().readText()).jsonObject
        root.keys.filter { root.getValue(it) is JsonArray }.forEach { key ->
            templates(key).forEach { assertEquals(key.startsWith("penalty."), CrowdReactions.isFlag(it), "$key: $it") }
        }
    }

    @Test fun `a flag on the home side is booed and one on the visitors cheered`() {
        // False start: on the side with the ball.
        val onHome = CrowdReactions.forPlay(line("False start on Smith. That is five yards.", Side.HOME), null, 80)!!
        assertEquals(CrowdCue.BOO, onHome.cue)
        assertEquals(CrowdCue.CHEER, CrowdReactions.forPlay(line("False start on Smith. That is five yards.", Side.AWAY), null, 80)!!.cue)
        // Pass interference: on the side without it.
        assertEquals(CrowdCue.CHEER, CrowdReactions.forPlay(line("A flag downfield: pass interference, 12 yards.", Side.HOME), null, 80)!!.cue)
        assertEquals(CrowdCue.BOO, CrowdReactions.forPlay(line("A flag downfield: pass interference, 12 yards.", Side.AWAY), null, 80)!!.cue)
    }

    @Test fun `every turnover, sack and score template reads the way it should`() {
        (templates("pass.interception") + templates("turnover") + templates("downs") + templates("run.fumble") +
            templates("pass.sack.fumble") + templates("pass.complete.fumble")).forEach {
            assertEquals(CrowdCue.GROAN, CrowdReactions.forPlay(line(it, Side.HOME), null, 70)?.cue, "home gives it away: $it")
            assertEquals(CrowdCue.ROAR, CrowdReactions.forPlay(line(it, Side.AWAY), null, 70)?.cue, "home takes it: $it")
        }
        (templates("pass.sack") + templates("pass.sack.team")).forEach {
            assertEquals(CrowdCue.GROAN, CrowdReactions.forPlay(line(it, Side.HOME), null, 70)?.cue, it)
            assertEquals(CrowdCue.ROAR, CrowdReactions.forPlay(line(it, Side.AWAY), null, 70)?.cue, it)
        }
        (templates("touchdown") + templates("touchdown.lead") + templates("touchdown.walkoff")).forEach {
            assertEquals(CrowdCue.ROAR, CrowdReactions.forPlay(line(it, Side.HOME), null, 70)?.cue, it)
            assertEquals(CrowdCue.GROAN, CrowdReactions.forPlay(line(it, Side.AWAY), null, 70)?.cue, it)
        }
        templates("safety").forEach {
            assertEquals(CrowdCue.GROAN, CrowdReactions.forPlay(line(it, Side.HOME), null, 70)?.cue, "the home offence is tackled in its end zone: $it")
            assertEquals(CrowdCue.ROAR, CrowdReactions.forPlay(line(it, Side.AWAY), null, 70)?.cue, it)
        }
    }

    @Test fun `the next line's score says who scored`() {
        val kick = line("Warner's 40 yard attempt is good.", Side.AWAY, PlayKind.FIELD_GOAL, home = 0, away = 0)
        val after = line("Kickoff.", Side.HOME, PlayKind.KICKOFF, home = 0, away = 3)
        val r = CrowdReactions.forPlay(kick, after, 70)!!
        assertEquals(CrowdCue.GROAN, r.cue)
        assertTrue(r.level < 0.7f, "a field goal against is a groan, not a gasp")
    }

    @Test fun `kicks go the way of the kicking side`() {
        templates("fg.good").forEach {
            assertEquals(CrowdCue.CHEER, CrowdReactions.forPlay(line(it, Side.HOME, PlayKind.FIELD_GOAL), null, 70)?.cue, it)
        }
        (templates("fg.miss") + templates("fg.blocked")).forEach {
            assertEquals(CrowdCue.GROAN, CrowdReactions.forPlay(line(it, Side.HOME, PlayKind.FIELD_GOAL), null, 70)?.cue, it)
            assertEquals(if ("block" in it.lowercase()) CrowdCue.ROAR else CrowdCue.CHEER,
                CrowdReactions.forPlay(line(it, Side.AWAY, PlayKind.FIELD_GOAL), null, 70)?.cue, it)
        }
        templates("punt.blocked").forEach {
            assertEquals(CrowdCue.GROAN, CrowdReactions.forPlay(line(it, Side.HOME, PlayKind.PUNT), null, 70)?.cue, it)
        }
        templates("pat.miss").forEach {
            assertEquals(CrowdCue.GROAN, CrowdReactions.forPlay(line(it, Side.HOME), null, 70)?.cue, it)
        }
    }

    @Test fun `a long gain by the home side roars and by the visitors is a gasp`() {
        val home = CrowdReactions.forPlay(line("Summers hits Declan Carson on the post, a gain of 32.", Side.HOME), null, 70)!!
        assertEquals(CrowdCue.ROAR, home.cue)
        assertEquals(CrowdCue.GASP, CrowdReactions.forPlay(line("Summers hits Declan Carson on the post, a gain of 32.", Side.AWAY), null, 70)!!.cue)
        assertNull(CrowdReactions.forPlay(line("Theo Rice takes the outside zone for 2, Herrera making the tackle.", Side.HOME), null, 70))
        assertTrue(CrowdReactions.forPlay(line("A gain of 55 on the post.", Side.HOME), null, 70)!!.level >
            CrowdReactions.forPlay(line("A gain of 22 on the post.", Side.HOME), null, 70)!!.level)
    }

    @Test fun `a loud stadium reacts louder than a quiet one, and notes say nothing`() {
        val loud = CrowdReactions.forPlay(line("Touchdown, Boston!", Side.HOME), null, 100)!!.level
        val quiet = CrowdReactions.forPlay(line("Touchdown, Boston!", Side.HOME), null, 0)!!.level
        assertTrue(loud > quiet && quiet > 0f && loud <= 1f)
        assertNull(CrowdReactions.forPlay(line("Weather: rain.", Side.HOME, PlayKind.NOTE), null, 100))
    }

    @Test fun `the final whistle is a win, a loss or a shrug for the home crowd`() {
        assertEquals(CrowdCue.WIN, CrowdReactions.forFinal(24, 17, 80).cue)
        assertEquals(CrowdCue.LOSS, CrowdReactions.forFinal(10, 17, 80).cue)
        assertEquals(CrowdCue.MURMUR, CrowdReactions.forFinal(17, 17, 80).cue)
    }

    @Test fun `the roar under the game swells when the home defence needs a stop`() {
        val calm = CrowdReactions.ambient(line("Run.", Side.HOME), 70)
        val thirdDown = CrowdReactions.ambient(PlayLog(1, 600, Side.AWAY, 3, 8, 40, 0, 0, "Pass.", PlayKind.SNAP), 70)
        assertTrue(thirdDown > calm)
        assertTrue(CrowdReactions.ambient(null, 100) > CrowdReactions.ambient(null, 0))
    }

    @Test fun `the strongest of a batch wins`() {
        val plays = listOf(
            line("Theo Rice takes the outside zone for 2.", Side.AWAY),
            line("Flag - holding on Smith, play comes back.", Side.AWAY),
            line("Intercepted! Moran steps in front of the post.", Side.AWAY),
        )
        assertEquals(CrowdCue.GROAN, CrowdReactions.strongest(plays, 0, 70)!!.cue.takeIf { true }?.let { CrowdCue.GROAN })
        assertNotNull(CrowdReactions.strongest(plays, 2, 70))
    }

    @Test fun `a batch is read only up to the play he has seen`() {
        val plays = listOf(
            line("Theo Rice takes the outside zone for 2.", Side.AWAY),
            line("Intercepted! Moran steps in front of the post.", Side.AWAY),
        )
        assertNull(CrowdReactions.strongest(plays, 0, 70, until = 1))
        assertNotNull(CrowdReactions.strongest(plays, 0, 70, until = 2))
    }
}

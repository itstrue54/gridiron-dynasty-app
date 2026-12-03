package com.nflsim.engine.offseason

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.HiddenTraits
import com.nflsim.engine.narrative.TemplateBook
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyEngine
import com.nflsim.engine.season.DynastyPhase
import com.nflsim.engine.tuning.TuningTable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A free agent on the phone: what he says follows what the auction will do. */
class FreeAgentTalkTest {

    private val ai = TuningTable.REALISTIC.ai

    private val season: Dynasty by lazy {
        val league = LeagueGenerator.generate(2026, 33L)
        var d = DynastyEngine.start(league, 2026, 33L, league.teams.first().id)
        while (d.phase != DynastyPhase.OFFSEASON) d = DynastyEngine.advance(d)
        d
    }

    private val fa by lazy { OffseasonEngine.runToContracts(season).toFreeAgency(null) }

    private fun base() = fa.situation(fa.candidates.first())

    @Test
    fun `interest is the auction's own weighing of fit, winning and home against an ordinary club`() {
        val s = base().copy(fit = 0.8f, leagueFit = 0.8f, winPct = 0.5f, wasHere = false)
        assertEquals(0f, FreeAgentTalk.read(s, ai).edge, 1e-6f)
        assertEquals(FreeAgentTalk.Interest.OPEN, FreeAgentTalk.read(s, ai).interest)
        val contender = s.copy(winPct = 0.85f, fit = 0.95f)
        assertEquals(FreeAgentTalk.Interest.KEEN, FreeAgentTalk.read(contender, ai).interest)
        assertEquals((0.15f * ai.faFitAppeal + 0.35f * ai.faWinningAppeal), FreeAgentTalk.read(contender, ai).edge, 1e-5f)
        val poor = s.copy(winPct = 0.15f, fit = 0.6f)
        assertEquals(FreeAgentTalk.Interest.COLD, FreeAgentTalk.read(poor, ai).interest)
        // His old club pulls on a loyal man as the auction's home bonus does.
        val loyal = poor.copy(wasHere = true, player = poor.player.copy(traits = HiddenTraits(loyalty = 99)))
        assertTrue(FreeAgentTalk.read(loyal, ai).edge > FreeAgentTalk.read(poor, ai).edge)
    }

    @Test
    fun `what he wants follows his traits and age`() {
        val s = base()
        val young = s.year - 24
        val old = s.year - 33
        fun with(traits: HiddenTraits, born: Int, wasHere: Boolean = false) =
            FreeAgentTalk.priority(s.copy(wasHere = wasHere, player = s.player.copy(traits = traits, birthYear = born)), ai)
        assertEquals(FreeAgentTalk.Priority.HOME, with(HiddenTraits(loyalty = 80), young, wasHere = true))
        assertEquals(FreeAgentTalk.Priority.WINNING, with(HiddenTraits(), old))
        assertEquals(FreeAgentTalk.Priority.MONEY, with(HiddenTraits(ego = 90), young))
        assertEquals(FreeAgentTalk.Priority.SCHEME, with(HiddenTraits(schemeVersatility = 20), young))
        assertEquals(FreeAgentTalk.Priority.ROLE, with(HiddenTraits(), young))
    }

    @Test
    fun `his answers follow his fit and his role, and are the same every time`() {
        val c = fa.candidates.first()
        FreeAgentTalk.Topic.entries.forEach { topic ->
            val a = fa.ask(c, topic)
            assertTrue(a.question.isNotBlank() && a.answer.isNotBlank())
            assertEquals(a, fa.ask(c, topic))
        }
        val s = base()
        val good = FreeAgentTalk.ask(1L, s.copy(fit = 0.95f), FreeAgentTalk.Topic.SCHEME, ai).answer
        val bad = FreeAgentTalk.ask(1L, s.copy(fit = 0.4f), FreeAgentTalk.Topic.SCHEME, ai).answer
        assertTrue(good in FreeAgentTalk.templates.getValue("talk.scheme.A").map { it.replace("{scheme}", s.schemeName) })
        assertTrue(bad in FreeAgentTalk.templates.getValue("talk.scheme.F").map { it.replace("{scheme}", s.schemeName) })
        val starts = FreeAgentTalk.ask(1L, s.copy(starts = true), FreeAgentTalk.Topic.ROLE, ai).answer
        assertTrue(FreeAgentTalk.templates.getValue("talk.role.start").any { starts == it.replace("{position}", s.player.position.label) })
    }

    @Test
    fun `every line fills its slots`() {
        FreeAgentTalk.templates.forEach { (key, lines) ->
            assertTrue(lines.isNotEmpty(), key)
            lines.forEach { assertTrue(TemplateBook.slots(it).all { slot -> slot in setOf("club", "scheme", "position") }, "$key: $it") }
        }
        // Every key a conversation can reach exists.
        listOf("A", "B", "C", "D", "F").forEach { assertTrue("talk.scheme.$it" in FreeAgentTalk.templates) }
        FreeAgentTalk.Priority.entries.forEach { assertTrue("talk.priority.${it.key}" in FreeAgentTalk.templates) }
        FreeAgentTalk.Interest.entries.forEach { assertTrue("talk.club.${it.key}" in FreeAgentTalk.templates) }
    }
}

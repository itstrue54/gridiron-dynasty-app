package com.nflsim.engine.model

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.offseason.Staffing
import com.nflsim.engine.rng.SplitMixRng
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GmProfileTest {

    @Test
    fun `judgement is drawn after the other traits, so theirs do not move`() {
        // Recorded on the code before judgement existed (2026-12-15).
        val g = GmProfile.generate(SplitMixRng(2026L).split("gm"))
        assertEquals(0.27506125f, g.aggression)
        assertEquals(0.4916429f, g.winNowVsFuture)
        assertEquals(0.025933802f, g.loyaltyToOwnPlayers)
        assertEquals(0.2090975f, g.riskTolerance)
        assertTrue(g.judgement in 0f..1f)
    }

    @Test
    fun `generated general managers carry varied judgement, not the default`() {
        val league = LeagueGenerator.generate(2026, 41L)
        val judgements = league.teams.map { it.gm.judgement }
        assertTrue(judgements.all { it in 0f..1f })
        assertTrue(judgements.distinct().size > 20, "$judgements")
        val pool = Staffing.freshGms(league, 2026, 6, "test-pool")
        assertTrue(pool.map { it.judgement }.distinct().size == 6, "${pool.map { it.judgement }}")
    }
}

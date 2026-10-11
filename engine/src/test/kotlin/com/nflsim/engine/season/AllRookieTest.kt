package com.nflsim.engine.season

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.Position
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The All-Rookie team (honour tier 4): first-year men, one team, All-Pro's shape. */
class AllRookieTest {

    private val league = LeagueGenerator.generate(2026, 9L)

    private val awards = AwardVoting.honours(Awards(), league, emptyMap(), emptyMap(), emptyMap(), emptyMap(), 2026)

    @Test fun `only first-year men make it, and no man twice`() {
        val picks = awards.honours.filter { it.tier == 4 }
        assertTrue(picks.isNotEmpty(), "a league has rookies")
        val byId = league.players.associateBy { it.id.v }
        assertTrue(picks.all { byId.getValue(it.player).accruedSeasons == 0 })
        assertEquals(picks.size, picks.map { it.player }.distinct().size)
    }

    @Test fun `one quarterback at most, and the other tiers are as they were`() {
        assertTrue(awards.honours.filter { it.tier == 4 }.count { it.position == Position.QB.label } <= 1)
        assertTrue(awards.honours.any { it.tier == 1 } && awards.honours.any { it.tier == 3 })
    }
}

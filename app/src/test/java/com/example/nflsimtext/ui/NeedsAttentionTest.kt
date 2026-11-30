package com.example.nflsimtext.ui

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.season.DynastyEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hub's Needs attention, opened up: each man once, in the group for what he needs. */
class NeedsAttentionTest {

    private val start by lazy {
        val league = LeagueGenerator.generate(2026, 11L)
        DynastyEngine.start(league, 2026, 11L, league.teams.first().id)
    }

    @Test
    fun `a hurt man is listed under Hurt, worst first, and nobody is listed twice`() {
        val roster = start.league.roster(start.userTeamId)
        val (a, b) = roster.take(2)
        val hurt = start.copy(league = start.league.copy(players = start.league.players.map {
            when (it.id) { a.id -> it.copy(injuryWeeks = 2); b.id -> it.copy(injuryWeeks = 9); else -> it }
        }))
        val groups = needsAttention(hurt)
        val hurtGroup = groups.first { it.kind == AttentionKind.HURT }
        assertEquals(listOf(b.id, a.id), hurtGroup.items.map { it.player.id }.take(2))
        assertTrue(hurtGroup.items.first().urgent)
        val everyone = groups.flatMap { g -> g.items.map { it.player.id to g.kind } }
        assertEquals(everyone.map { it.first }.distinct().size, everyone.size)
    }

    @Test
    fun `contracts ending this season are listed, and no group is empty`() {
        val groups = needsAttention(start)
        assertFalse(groups.any { it.items.isEmpty() })
        val ending = start.league.roster(start.userTeamId).count { p ->
            p.contract?.let { it.signedYear + it.years - 1 <= start.year } ?: false
        }
        assertEquals(ending, groups.firstOrNull { it.kind == AttentionKind.EXPIRING }?.items?.size ?: 0)
    }
}

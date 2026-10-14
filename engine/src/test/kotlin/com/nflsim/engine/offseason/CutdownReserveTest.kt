package com.nflsim.engine.offseason

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.PlayerStatus
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyEngine
import com.nflsim.engine.season.DynastyPhase
import com.nflsim.engine.season.InjuredReserve
import com.nflsim.engine.season.RosterMoves
import com.nflsim.engine.season.Transactions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The cut to 53's reserve lists (InjuredReserve): PUP, NFI, and injured reserve's two ways back. */
class CutdownReserveTest {

    private val season: Dynasty by lazy {
        val league = LeagueGenerator.generate(2026, 33L)
        var d = DynastyEngine.start(league, 2026, 33L, league.teams.first().id)
        while (d.phase != DynastyPhase.OFFSEASON) d = DynastyEngine.advance(d)
        d
    }

    /** Camp with every club's camp injuries a little worse, so every list is used. */
    private val pause: CutdownPause by lazy { OffseasonEngine.runToDraft(season).toCutdown() }

    @Test
    fun `camp's long injuries go on the list their injury allows, and off the 53`() {
        val next = pause.decide(null).first
        val kinds = pause.campInjuries.associate { it.player to it.kind }
        val long = pause.campInjuries.filter { it.gamesOut >= InjuredReserve.MIN_GAMES }
        assertTrue(long.isNotEmpty(), "camp hurt someone for a month")
        long.forEach { hurt ->
            val p = next.league.players.first { it.id.v == hurt.player }
            if (p.teamId == null) return@forEach  // cut or traded before the lists
            assertTrue(p.status in InjuredReserve.listsAtCut(kinds[hurt.player]), "${p.name}: ${hurt.kind} -> ${p.status}")
        }
        next.league.teams.forEach { t ->
            assertTrue(RosterMoves.active(next.league, t.id).size <= Transactions.ROSTER_LIMIT, "${t.abbrev} 53")
        }
    }

    @Test
    fun `at most two of a club's men on injured reserve from the cut may come back`() {
        val next = pause.decide(null).first
        next.league.teams.forEach { t ->
            val ir = next.league.roster(t.id).filter { it.status == PlayerStatus.IR }
            assertTrue(ir.count { !it.seasonEnding } <= InjuredReserve.CUTDOWN_RETURNS, "${t.abbrev}: ${ir.map { it.seasonEnding }}")
        }
    }

    @Test
    fun `the staff's places never break the rules`() {
        pause.staffReserve.forEach { (id, at) ->
            val p = pause.roster.first { it.id.v == id }
            assertEquals(null, InjuredReserve.atCutRefusal(p, pause.campKinds[id], at))
        }
    }

    @Test
    fun `his own places stand, and one the rules do not allow is not made`() {
        val man = pause.roster.filter { it.position.isOffense }.maxBy { pause.value(it) }
        // Hurt in camp itself, for six games: PUP is not open to him, injured reserve is.
        val hurtPause = withHurt(man.id.v, 6, TrainingCamp.CampInjury.Kind.CAMP)
        val bad = hurtPause.decide(hurtPause.suggested.copy(reserve = mapOf(man.id.v to InjuredReserve.AtCut(PlayerStatus.PUP)))).first
        assertEquals(PlayerStatus.ACTIVE, bad.league.player(man.id).status, "PUP refused: he stays on the 53")
        val good = hurtPause.decide(hurtPause.suggested.copy(reserve = mapOf(man.id.v to InjuredReserve.AtCut(PlayerStatus.IR)))).first
        val after = good.league.player(man.id)
        assertEquals(PlayerStatus.IR, after.status)
        assertTrue(!after.seasonEnding, "one of his two ways back")
    }

    /** The pause with [id] hurt for [games] in camp, the way [kind] says. */
    private fun withHurt(id: Int, games: Int, kind: TrainingCamp.CampInjury.Kind): CutdownPause {
        val p = pause
        val players = p.state.players.map { if (it.id.v == id) it.copy(injuryWeeks = games) else it }
        return CutdownPause(p.draft, p.state.copy(players = players), p.campBefore,
            p.campInjuries.filterNot { it.player == id } + TrainingCamp.CampInjury(id, p.userTeam.v, games, kind),
            p.reported, p.campReleases, p.campTrades)
    }
}

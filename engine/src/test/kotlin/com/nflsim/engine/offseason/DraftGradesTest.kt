package com.nflsim.engine.offseason

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyEngine
import com.nflsim.engine.season.DynastyPhase
import com.nflsim.engine.tuning.TuningTable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Draft grades, and the GM making the user's picks. */
class DraftGradesTest {

    private val ai = TuningTable.REALISTIC.ai

    private val season: Dynasty by lazy {
        val league = LeagueGenerator.generate(2026, 33L)
        var d = DynastyEngine.start(league, 2026, 33L, league.teams.first().id)
        while (d.phase != DynastyPhase.OFFSEASON) d = DynastyEngine.advance(d)
        d
    }

    @Test
    fun `value grades above a reach, and need and fit move a grade`() {
        val steal = DraftGrades.grade(overallPick = 20, rank = 6, need = 0.5f, fit = 0.5f, position = "CB", ai = ai)
        val even = DraftGrades.grade(20, 20, 0.5f, 0.5f, "CB", ai)
        val reach = DraftGrades.grade(6, 30, 0.5f, 0.5f, "CB", ai)
        assertTrue(steal.score > even.score && even.score > reach.score)
        assertTrue(steal.letter < reach.letter, "${steal.letter} vs ${reach.letter}")
        assertTrue("value" in steal.why && "reach" in reach.why)
        val needed = DraftGrades.grade(20, 20, 0.9f, 0.9f, "CB", ai)
        assertTrue(needed.score > even.score)
        assertTrue("fills a need at CB" in needed.why)
    }

    @Test
    fun `the line calls a pick a reach or value as the grade weighs it`() {
        // Seven spots early is a reach at the top of the draft, and nothing at its end.
        assertTrue("a reach" in DraftGrades.grade(10, 17, 0.5f, 0.5f, "RT", ai).why)
        val late = DraftGrades.grade(203, 210, 0.5f, 0.5f, "EDGE", ai)
        assertTrue("about where" in late.why, late.why)
        assertTrue("value" in DraftGrades.grade(40, 20, 0.5f, 0.5f, "CB", ai).why)
    }

    @Test
    fun `a club does not stack a position, each man it takes there spends the need`() {
        val pause = OffseasonEngine.runToDraft(season)
        val user = pause.ctx.dynasty.userTeamId
        val all = pause.boardFor(user, pause.gmPicks(user, emptyMap(), all = true))
        // Across the league, no club drafts four or more at one position.
        val byClub = all.picks.groupBy { it.team }.mapValues { (_, picks) ->
            picks.groupingBy { all.drafted.getValue(it.player).position }.eachCount().values.maxOrNull() ?: 0
        }
        assertTrue(byClub.values.all { it <= 3 }, "most at one position by a club: ${byClub.values.maxOrNull()}")
    }

    @Test
    fun `every pick of a draft is graded, against a board that never reads true ratings`() {
        val pause = OffseasonEngine.runToDraft(season)
        val board = pause.boardFor(pause.ctx.dynasty.userTeamId, emptyMap())
        assertEquals(board.picks.map { it.overallPick }.toSet(), board.grades.keys)
        assertTrue(board.grades.values.all { it.consensusRank >= 1 && it.letter.isNotEmpty() })
        // A class grade weights the early picks.
        val mine = board.grades.values.take(3)
        assertTrue(DraftGrades.classGrade(mine, ai) != null)
    }

    @Test
    fun `the GM makes the pick on the clock, or every pick left`() {
        val pause = OffseasonEngine.runToDraft(season)
        val user = pause.ctx.dynasty.userTeamId
        val first = pause.boardFor(user, emptyMap()).stoppedAt!!
        val one = pause.gmPicks(user, emptyMap())
        assertEquals(setOf(first), one.keys, "this pick only")
        val next = pause.boardFor(user, one)
        assertTrue(next.stoppedAt == null || next.stoppedAt!! > first, "on to the next")
        // He takes who the league's own logic would have: a draft left wholly to the AI.
        val auto = pause.boardFor(user, emptyMap()).let { _ ->
            pause.gmPicks(user, emptyMap(), all = true)
        }
        assertEquals(one.getValue(first), auto.getValue(first))
        assertTrue(auto.size >= 7, "all seven rounds")
        assertEquals(null, pause.boardFor(user, auto).stoppedAt, "nothing left to decide")
    }

    @Test
    fun `a club whose room is already full takes at most one more there`() {
        // The six best running backs, and the thirty best of everyone else no better
        // than the weakest of them: on talent alone, backs go first.
        val cls = SyntheticDraftClass.generate(2027, 100_000, com.nflsim.engine.rng.SplitMixRng(5L), TuningTable.REALISTIC)
        val rb = com.nflsim.engine.model.Position.RB
        val backs = cls.filter { it.position == rb }.sortedByDescending { com.nflsim.engine.ratings.overall(it) }.take(6)
        val floor = backs.minOf { com.nflsim.engine.ratings.overall(it) }
        val rest = cls.filter { it.position != rb && com.nflsim.engine.ratings.overall(it) <= floor }
            .sortedByDescending { com.nflsim.engine.ratings.overall(it) }.take(30)
        val club = com.nflsim.engine.model.TeamId(9)
        val scheme = com.nflsim.engine.ratings.SchemeCatalog.offensive.first()
        fun backsTaken(ai: TuningTable.Ai): Int {
            val result = DraftRunner.run(
                slots = (1..4).map { it to club }, prospects = backs + rest,
                schemeFor = { scheme }, needsFor = { emptyMap() }, year = 2027,
                rng = com.nflsim.engine.rng.SplitMixRng(1L),
                ai = ai.copy(draftScoutingConfidence = 20f),
                depthFor = { mapOf(rb to 6) },
            )
            return result.picks.count { result.drafted.getValue(it.player).position == rb }
        }
        // Without the full-room markdown the club stacks backs; with it, one at most.
        assertTrue(backsTaken(ai.copy(draftFullRoom = 0f)) >= 2, "the setup should tempt a club to stack backs")
        val taken = backsTaken(ai)
        assertTrue(taken <= 1, "a club with six backs drafted $taken more")
    }

    @Test
    fun `a club's room is looked up once a pick, not once a prospect`() {
        val cls = SyntheticDraftClass.generate(2027, 100_000, com.nflsim.engine.rng.SplitMixRng(5L), TuningTable.REALISTIC)
        var lookups = 0
        DraftRunner.run(
            slots = (1..4).map { it to com.nflsim.engine.model.TeamId(9) }, prospects = cls,
            schemeFor = { com.nflsim.engine.ratings.SchemeCatalog.offensive.first() }, needsFor = { emptyMap() },
            year = 2027, rng = com.nflsim.engine.rng.SplitMixRng(1L),
            depthFor = { lookups++; emptyMap() },
        )
        assertTrue(lookups <= 4, "looked up the room $lookups times for 4 picks")
    }
}

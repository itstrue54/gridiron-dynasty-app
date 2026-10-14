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
}

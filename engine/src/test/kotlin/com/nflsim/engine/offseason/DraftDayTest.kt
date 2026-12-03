package com.nflsim.engine.offseason

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.Position
import com.nflsim.engine.narrative.CrowdCue
import com.nflsim.engine.narrative.DraftCommentary
import com.nflsim.engine.narrative.TemplateBook
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyEngine
import com.nflsim.engine.season.DynastyPhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The combine, interviews and draft night's commentary. */
class DraftDayTest {

    private val season: Dynasty by lazy {
        val league = LeagueGenerator.generate(2026, 33L)
        var d = DynastyEngine.start(league, 2026, 33L, league.teams.first().id)
        while (d.phase != DynastyPhase.OFFSEASON) d = DynastyEngine.advance(d)
        d
    }

    private val pause by lazy { OffseasonEngine.runToDraft(season) }

    @Test
    fun `the combine invites the top of the boards and measures them where real combines do`() {
        val combine = pause.combine
        assertEquals(pause.prospectsById.keys, combine.keys)
        val invited = combine.values.filter { it.invited }
        assertEquals(Combine.INVITES, invited.size)
        assertTrue(pause.consensus.filterValues { it <= Combine.INVITES }.keys.all { combine.getValue(it).invited })

        fun median(drill: Combine.Drill, positions: Set<Position>) = invited
            .filter { pause.prospectsById.getValue(it.playerId).position in positions }
            .mapNotNull { it[drill] }.sorted().let { it[it.size / 2] }
        val wr = median(Combine.Drill.FORTY, setOf(Position.WR, Position.CB))
        val ol = median(Combine.Drill.FORTY, setOf(Position.LT, Position.LG, Position.C, Position.RG, Position.RT))
        println("median 40: WR/CB $wr, OL $ol; bench OL ${median(Combine.Drill.BENCH, setOf(Position.LT, Position.LG, Position.C, Position.RG, Position.RT))}, " +
            "WR ${median(Combine.Drill.BENCH, setOf(Position.WR))}; vertical WR ${median(Combine.Drill.VERTICAL, setOf(Position.WR))}; " +
            "cone CB ${median(Combine.Drill.THREE_CONE, setOf(Position.CB))}, shuttle CB ${median(Combine.Drill.SHUTTLE, setOf(Position.CB))}")
        assertTrue(wr in 4.30f..4.65f, "wideouts and corners run in the 4.4s: $wr")
        assertTrue(ol in 5.00f..5.45f, "linemen run in the 5.1s-5.3s: $ol")
        assertTrue(ol > wr)
    }

    @Test
    fun `some top prospects sit out drills, and quarterbacks do not bench`() {
        val stars = pause.consensus.filterValues { it <= Combine.STARS }.keys.map { pause.combine.getValue(it) }
        assertTrue(stars.any { it.absence == Combine.Absence.TAPE || it.absence == Combine.Absence.PRO_DAY },
            "somebody at the top lets his tape speak")
        assertTrue(stars.any { it.absence == null }, "most still run")
        stars.filter { it.absence == Combine.Absence.PRO_DAY }.forEach { assertEquals(null, it[Combine.Drill.FORTY]) }
        stars.filter { it.absence == Combine.Absence.TAPE }.forEach {
            assertEquals(null, it[Combine.Drill.FORTY]); assertTrue(it[Combine.Drill.VERTICAL] != null || it.absence != null)
        }
        pause.combine.values.filter { it.invited && pause.prospectsById.getValue(it.playerId).position == Position.QB }
            .forEach { assertEquals(null, it[Combine.Drill.BENCH]) }
        Combine.Absence.entries.forEach { assertTrue(Combine.note(it).isNotBlank()) }
    }

    @Test
    fun `the combine reads the same every time`() {
        val p = pause.prospectsById.values.first()
        assertEquals(Combine.workout(p, 5, 9L, 2027), Combine.workout(p, 5, 9L, 2027))
        assertEquals("4.42", Combine.format(Combine.Drill.FORTY, 4.42f))
        assertEquals("10'2\"", Combine.format(Combine.Drill.BROAD, 122f))
        assertEquals("35.5\"", Combine.format(Combine.Drill.VERTICAL, 35.5f))
    }

    @Test
    fun `an interview reads character with an error, and compatibility follows the reads`() {
        val ids = pause.consensus.filterValues { it <= 60 }.keys
        val results = ids.map { pause.interview(it)!! }
        assertTrue(results.all { it.compatibility in 0..99 && it.answers.size == 4 })
        assertEquals(results.first(), pause.interview(results.first().playerId), "the same notes every time")
        val letters = results.map { it.letter }.toSet()
        println("interview compatibility: ${results.map { it.compatibility }.sorted()}")
        assertTrue(letters.size >= 3, "compatibility spreads across grades: $letters")
        // The read errs, but follows the truth.
        val errs = results.flatMap { r ->
            val t = pause.prospectsById.getValue(r.playerId).traits
            r.answers.map { a ->
                a.read - when (a.trait) { "work" -> t.workEthic; "coach" -> t.coachability; "iq" -> t.footballIq; else -> t.ego }
            }
        }
        assertTrue(errs.any { it != 0 }, "an interview is not the truth")
        assertTrue(errs.map { kotlin.math.abs(it) }.average() < 10.0, "but it is close: ${errs.map { kotlin.math.abs(it) }.average()}")
    }

    @Test
    fun `the analyst and the crowd go by the grade, the fit and the round`() {
        assertEquals(DraftCommentary.Mood.LOVE, DraftCommentary.mood("A"))
        assertEquals(DraftCommentary.Mood.HATE, DraftCommentary.mood("F"))
        assertEquals(CrowdCue.ROAR, DraftCommentary.crowd(DraftCommentary.Mood.LOVE, 1)?.cue)
        assertEquals(CrowdCue.BOO, DraftCommentary.crowd(DraftCommentary.Mood.HATE, 1)?.cue)
        assertEquals(null, DraftCommentary.crowd(DraftCommentary.Mood.FINE, 6), "the late rounds shrug")
        assertTrue(DraftCommentary.crowd(DraftCommentary.Mood.LOVE, 1)!!.level > DraftCommentary.crowd(DraftCommentary.Mood.LOVE, 3)!!.level)
        // A scheme fit lifts the crowd, a poor one drops it.
        assertEquals(DraftCommentary.Mood.LOVE, DraftCommentary.crowdMood(DraftCommentary.Mood.LIKE, 0.95f))
        assertEquals(DraftCommentary.Mood.DOUBT, DraftCommentary.crowdMood(DraftCommentary.Mood.FINE, 0.5f))

        val board = pause.boardFor(pause.ctx.dynasty.userTeamId, pause.gmPicks(pause.ctx.dynasty.userTeamId, emptyMap(), all = true))
        val calls = board.picks.map { pause.call(it, board.grades[it.overallPick])!! }
        assertTrue(calls.all { it.announcement.isNotBlank() && it.verdict.isNotBlank() })
        assertTrue(calls.first().announcement.contains(pause.prospectsById.getValue(board.picks.first().player).name))
        assertTrue(calls.map { it.mood }.toSet().size >= 3, "the analyst does not like everything")
        assertTrue(calls.filter { it.round == 1 }.any { it.crowd?.cue == CrowdCue.BOO || it.crowd?.cue == CrowdCue.MURMUR })
        assertEquals(calls.first(), pause.call(board.picks.first(), board.grades[board.picks.first().overallPick]))

        // Every clip a call names is one tools/draft-voice records, and the analyst's clips say his line word for word.
        val clips = DraftCommentary.voiceClips(LeagueGenerator.teamSeeds.map { Triple(it.abbrev, it.city, it.nickname) })
        calls.forEach { call ->
            (call.podiumClips + call.analystClips).forEach { assertTrue(it in clips, "no recording for $it") }
            assertEquals(call.verdict, call.analystClips.joinToString(" ") { clips.getValue(it) })
            assertEquals(3, call.podiumClips.size)
        }
        assertTrue(DraftCommentary.CLOCK_CLIP in clips && DraftCommentary.ANY_CLUB_CLIP in clips)
    }

    @Test
    fun `every draft night line fills its slots`() {
        val slots = setOf("ordinal", "pick", "year", "club", "name", "position", "college", "from", "rank")
        DraftCommentary.templates.forEach { (key, lines) ->
            assertTrue(lines.isNotEmpty(), key)
            lines.forEach { line -> assertTrue(TemplateBook.slots(line).all { it in slots }, "$key: $line") }
        }
        assertNotEquals("", DraftCommentary.analyst)
    }
}

package com.nflsim.data

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.Staff
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyEngine
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.cbor.Cbor
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Coaching staffs arrived after M6 shipped. A save written by M6 has no staff
 * field at all, and SPEC 9.1 is explicit that a dynasty game which eats saves
 * on update is a dead dynasty game - so the old shape has to keep loading.
 */
@OptIn(ExperimentalSerializationApi::class)
class SaveMigrationTest {

    /** The on-disk shape SaveFile writes, mirrored so a test can forge an old one. */
    @Serializable
    private data class Envelope(val version: Int, val dynasty: Dynasty)

    private val cbor = Cbor { ignoreUnknownKeys = true }

    private fun v1Bytes(dynasty: Dynasty): ByteArray {
        val stripped = dynasty.copy(
            league = dynasty.league.copy(
                teams = dynasty.league.teams.map { it.copy(staff = Staff.UNASSIGNED) },
                coaches = emptyMap(),
                picks = emptyList(),
            )
        )
        val raw = cbor.encodeToByteArray(Envelope.serializer(), Envelope(1, stripped))
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(raw) }
        return out.toByteArray()
    }

    private fun dynasty(seed: Long = 2026L): Dynasty {
        val league = LeagueGenerator.generate(2026, seed)
        return DynastyEngine.start(league, 2026, seed, league.teams.first().id)
    }

    @Test
    fun `a save from before staffs existed still loads`() {
        val loaded = SaveFile.decode(v1Bytes(dynasty()))

        assertEquals(32, loaded.league.teams.size)
        assertTrue(loaded.league.teams.none { it.staff == Staff.UNASSIGNED },
            "every team should have been hired a staff on the way in")
    }

    @Test
    fun `migrated staffs point at coaches that actually exist`() {
        val loaded = SaveFile.decode(v1Bytes(dynasty()))

        loaded.league.teams.forEach { team ->
            assertNotNull(loaded.league.coaches[team.staff.headCoach],
                "${team.abbrev} head coach does not resolve")
            team.staff.positionCoaches.forEach { (group, id) ->
                assertNotNull(loaded.league.coaches[id],
                    "${team.abbrev} $group coach does not resolve")
            }
        }
        val ids = loaded.league.coaches.keys
        assertEquals(ids.size, ids.toSet().size, "coach ids must not collide")
    }

    @Test
    fun `the same old save always migrates to the same coaches`() {
        val bytes = v1Bytes(dynasty())
        val a = SaveFile.decode(bytes)
        val b = SaveFile.decode(bytes)

        assertEquals(a.league.coaches, b.league.coaches)
        assertEquals(a.league.teams.map { it.staff }, b.league.teams.map { it.staff })
    }

    @Test
    fun `a save from before coach tendencies gives every coordinator his own`() {
        val d = dynasty()
        val bare = d.copy(league = d.league.copy(coaches = d.league.coaches.mapValues {
            it.value.copy(tendencies = com.nflsim.engine.model.GamePlan())
        }))
        val raw = cbor.encodeToByteArray(Envelope.serializer(), Envelope(3, bare))
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(raw) }
        val loaded = SaveFile.decode(out.toByteArray())
        val staff = loaded.league.teams.first().staff
        assertNotNull(loaded.league.coaches.getValue(staff.offCoordinator).tendencies.passRate,
            "an offensive coordinator should have a pass rate")
        assertEquals(loaded, SaveFile.decode(out.toByteArray()), "the same save should migrate the same way")
    }

    @Test
    fun `a save from before careers and history still loads`() {
        val d = dynasty()
        // Version 4 knew nothing of either, so strip both and write it as 4.
        val bare = d.copy(
            league = d.league.copy(
                history = com.nflsim.engine.model.LeagueHistory(),
                players = d.league.players.map {
                    it.copy(careerStats = com.nflsim.engine.model.CareerStats())
                },
            ),
        )
        val raw = cbor.encodeToByteArray(Envelope.serializer(), Envelope(4, bare))
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(raw) }
        val loaded = SaveFile.decode(out.toByteArray())
        assertEquals(0, loaded.league.history.seasons.size, "an old save remembers no seasons")
        assertTrue(loaded.league.players.all { it.careerStats.years == 0 },
            "an old save carries no careers, and starts keeping them from here")
        assertEquals(d.league.teams.size, loaded.league.teams.size, "the league itself should survive")
    }

    @Test
    fun `a save from before cap carryover loads carrying nothing`() {
        val d = dynasty()
        val raw = cbor.encodeToByteArray(Envelope.serializer(), Envelope(14, d))
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(raw) }
        val loaded = SaveFile.decode(out.toByteArray())
        assertTrue(loaded.league.teams.all { it.finances.carryover == 0 },
            "a club starts carrying room at its next offseason")
        assertEquals(1.0f, loaded.league.tuning.ai.capCarryoverShare)
    }

    @Test
    fun `carried-over room survives a save`() {
        val d = dynasty()
        val carried = d.copy(league = d.league.copy(teams = d.league.teams.mapIndexed { i, t ->
            t.copy(finances = t.finances.copy(carryover = 1_000 * (i + 1)))
        }))
        val loaded = SaveFile.decode(SaveFile.encode(carried))
        assertEquals(carried.league.teams.map { it.finances }, loaded.league.teams.map { it.finances })
    }

    @Test
    fun `a save from before named figures loads with nothing named`() {
        val d = dynasty()
        val raw = cbor.encodeToByteArray(Envelope.serializer(), Envelope(16, d))
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(raw) }
        val loaded = SaveFile.decode(out.toByteArray())
        assertTrue(loaded.league.players.all { it.demandFloor == 0 })
    }

    @Test
    fun `a save from before stages loads with no stages`() {
        // A user's game from version 69: its plays knew no stages or summary.
        val d = com.nflsim.engine.season.DynastyEngine.advance(dynasty())
        val game = d.lastGame!!
        val old = d.copy(lastGame = game.copy(playByPlay = game.playByPlay.map { it.copy(stages = emptyList(), summary = null) }))
        val raw = cbor.encodeToByteArray(Envelope.serializer(), Envelope(69, old))
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(raw) }
        val loaded = SaveFile.decode(out.toByteArray()).lastGame!!.playByPlay
        assertTrue(loaded.isNotEmpty() && loaded.all { it.stages.isEmpty() && it.summary == null })
    }

    @Test
    fun `a Grinder save from before reads takes Grinder's new passing, an Arcade save keeps its own`() {
        // A save stores only tuning off the defaults, so a preset save from version 69
        // holds the preset's passing figures as they were, built on the old defaults.
        val t = com.nflsim.engine.tuning.TuningTable
        val oldArcade = t.ARCADE.passing.copy(
            baseCompletion = 0.888f + 0.03f, yacScale = 0.35f * 1.3f, depthPenaltyPerYard = 0.0203f * 0.8f)
        val oldGrinder = t.GRINDER.passing.copy(baseCompletion = 0.888f - 0.04f, yacScale = 0.35f * 0.85f)
        val moved = t.REALISTIC.passing.copy(baseCompletion = 0.86f)
        fun load(preset: com.nflsim.engine.tuning.TuningTable): com.nflsim.engine.tuning.TuningTable {
            val d = dynasty()
            val old = d.copy(league = d.league.copy(tuning = preset))
            val raw = cbor.encodeToByteArray(Envelope.serializer(), Envelope(69, old))
            val out = ByteArrayOutputStream()
            GZIPOutputStream(out).use { it.write(raw) }
            return SaveFile.decode(out.toByteArray()).league.tuning
        }
        // Arcade's livelier passing is left as it was, by the user's call (2026-12-14).
        assertEquals(oldArcade, load(t.ARCADE.copy(passing = oldArcade)).passing)
        assertEquals(t.GRINDER.passing, load(t.GRINDER.copy(passing = oldGrinder)).passing)
        // A figure the user moved himself is his, and stays.
        assertEquals(moved, load(t.REALISTIC.copy(passing = moved)).passing)
    }

    @Test
    fun `a version 70 save loads at 71 with its releases unreasoned and the review group at defaults`() {
        // Before the season-end review a release carried no reason and the tuning table no review group.
        val d = dynasty()
        val cut = com.nflsim.engine.offseason.Release(1, "A Man", "WR", d.league.teams.first().id.v, 70, 1_000, 200)
        val old = d.copy(lastOffseason = com.nflsim.engine.offseason.OffseasonReport(year = 2027, releases = listOf(cut)))
        val raw = cbor.encodeToByteArray(Envelope.serializer(), Envelope(70, old))
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(raw) }
        val loaded = SaveFile.decode(out.toByteArray())
        assertEquals("", loaded.lastOffseason!!.releases.single().reason)
        assertEquals(com.nflsim.engine.tuning.TuningTable.Review(), loaded.league.tuning.review)
    }

    @Test
    fun `a version 71 save loads at 72 with every general manager given a judgement`() {
        // Before judgement existed every GM decoded at the default; the migration draws one per chair and pool man.
        val d = dynasty()
        val pool = listOf(com.nflsim.engine.model.GmProfile(name = "Pool One"), com.nflsim.engine.model.GmProfile(name = "Pool Two"))
        val old = d.copy(league = d.league.copy(
            teams = d.league.teams.map { it.copy(gm = it.gm.copy(judgement = 0.5f)) },
            gmPool = pool,
        ))
        fun load(): Dynasty {
            val raw = cbor.encodeToByteArray(Envelope.serializer(), Envelope(71, old))
            val out = ByteArrayOutputStream()
            GZIPOutputStream(out).use { it.write(raw) }
            return SaveFile.decode(out.toByteArray())
        }
        val loaded = load()
        val judgements = loaded.league.teams.map { it.gm.judgement } + loaded.league.gmPool.map { it.judgement }
        assertTrue(judgements.all { it in 0f..1f }, "$judgements")
        assertTrue(judgements.distinct().size > 20, "the chairs were not given their own judgement: $judgements")
        assertEquals(judgements, load().let { l -> l.league.teams.map { it.gm.judgement } + l.league.gmPool.map { it.judgement } },
            "the same save gets the same judgements")
        // Nothing else about a GM moves.
        assertEquals(old.league.teams.map { it.gm.copy(judgement = 0f) }, loaded.league.teams.map { it.gm.copy(judgement = 0f) })
    }

    @Test
    fun `a played game keeps its stages through a save`() {
        val d = com.nflsim.engine.season.DynastyEngine.advance(dynasty())
        val plays = d.lastGame!!.playByPlay
        assertTrue(plays.any { it.stages.isNotEmpty() }, "the week told no stages to save")
        assertEquals(plays, SaveFile.decode(SaveFile.encode(d)).lastGame!!.playByPlay)
    }

    @Test
    fun `a figure his agent named survives a save`() {
        val d = dynasty()
        val man = d.league.players.first { it.teamId != null }
        val named = d.copy(league = d.league.copy(players = d.league.players.map {
            if (it.id == man.id) it.copy(demand = com.nflsim.engine.model.DemandState.PENDING, demandFloor = 24_096) else it
        }))
        val loaded = SaveFile.decode(SaveFile.encode(named)).league.playersById.getValue(man.id)
        assertEquals(24_096, loaded.demandFloor)
        assertEquals(com.nflsim.engine.model.DemandState.PENDING, loaded.demand)
    }

    @Test
    fun `a current save round trips untouched`() {
        val original = dynasty()
        val loaded = SaveFile.decode(SaveFile.encode(original))

        assertEquals(original.league.teams.map { it.staff }, loaded.league.teams.map { it.staff })
        assertEquals(original.league.coaches, loaded.league.coaches)
    }

    @Test
    fun `a man on reserve in a save from before the reserve rules can be designated`() {
        val d = dynasty()
        val team = d.userTeamId
        val man = d.league.roster(team).first { it.position == com.nflsim.engine.model.Position.WR }
        // Version 64 knew no game count: he went on reserve and that was all it kept.
        val old = d.copy(league = d.league.copy(players = d.league.players.map {
            if (it.id == man.id) it.copy(status = com.nflsim.engine.model.PlayerStatus.IR, injuryWeeks = 0) else it
        }))
        val raw = cbor.encodeToByteArray(Envelope.serializer(), Envelope(64, old))
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(raw) }
        val loaded = SaveFile.decode(out.toByteArray())
        val after = loaded.league.player(man.id)
        assertEquals(com.nflsim.engine.season.InjuredReserve.MIN_GAMES, after.reserveGames)
        assertEquals(com.nflsim.engine.season.InjuredReserve.DESIGNATIONS,
            com.nflsim.engine.season.InjuredReserve.designationsLeft(loaded.league, team))
        assertTrue(com.nflsim.engine.season.InjuredReserve.designate(loaded.league, team, man.id)
            is com.nflsim.engine.season.Transactions.Outcome.Done)
    }
}

package com.nflsim.engine.season

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.Position
import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.sim.DepthChart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The emergency third quarterback (2023): not dressed, in only when both who are have been hurt. */
class EmergencyQuarterbackTest {

    private val league = LeagueGenerator.generate(2026, 9L)
    private val team = league.teams.first { t -> league.roster(t.id).count { it.position == Position.QB } >= 3 }
    private val offence = SchemeCatalog.tuned(team.offenseScheme, league.tuning)
    private val dressed = WeekRunner.dressed(league, team, league.tuning)

    @Test
    fun `a club dressing two quarterbacks names its best other as the emergency`() {
        assertEquals(2, dressed.count { it.position == Position.QB }, "the generated club dresses two")
        val third = assertNotNull(GameDay.emergencyQuarterback(WeekRunner.eligible(league.roster(team.id)), dressed, offence))
        assertEquals(Position.QB, third.position)
        assertTrue(third.id !in dressed.map { it.id }, "he does not dress")
        assertNotNull(WeekRunner.teams(league, league.tuning).getValue(team.id).emergencyQb)
    }

    @Test
    fun `a club dressing one quarterback has no emergency`() {
        val oneQb = dressed.filter { it.position != Position.QB } + dressed.filter { it.position == Position.QB }.take(1)
        assertNull(GameDay.emergencyQuarterback(league.roster(team.id), oneQb, offence))
    }

    @Test
    fun `he comes in only when both dressed quarterbacks are out`() {
        val third = GameDay.emergencyQuarterback(WeekRunner.eligible(league.roster(team.id)), dressed, offence)!!
        val chart = DepthChart.auto(dressed, offence, team.depthPins)
        val qbs = chart.at(Position.QB).map { it.id.v }
        val oneOut = chart.rested(emptySet(), emptyMap(), out = setOf(qbs[0]), emergencyQb = third)
        assertEquals(qbs[1], oneOut.starter(Position.QB)?.id?.v, "the backup, not the emergency")
        val bothOut = chart.rested(emptySet(), emptyMap(), out = qbs.toSet(), emergencyQb = third)
        assertEquals(third.id, bothOut.starter(Position.QB)?.id)
        val noEmergency = chart.rested(emptySet(), emptyMap(), out = qbs.toSet())
        assertTrue(noEmergency.starter(Position.QB)?.id?.v in qbs, "without one, a hurt man plays through it as before")
    }
}

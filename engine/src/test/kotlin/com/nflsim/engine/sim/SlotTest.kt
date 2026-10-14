package com.nflsim.engine.sim

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.DepthPins
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.Position
import com.nflsim.engine.model.RatingId
import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.ratings.overall
import com.nflsim.engine.ratings.slotOverall
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The slot receiver and the slot corner: a rating of their own, and the spot inside. */
class SlotTest {

    private val league = LeagueGenerator.generate(2026, 9L)
    private val team = league.teams[0]
    private val offence = SchemeCatalog.tuned(team.offenseScheme, league.tuning)
    private val defence = SchemeCatalog.tuned(team.defenseScheme, league.tuning)
    private val roster = league.roster(team.id)

    /** [p] remade as a slot specialist: quick, sure-handed, short routes, no long speed. */
    private fun slotty(p: Player): Player {
        val r = p.ratings
        var out = r
        val up = if (p.position == Position.WR)
            listOf(RatingId.ROUTE_SHORT, RatingId.AGILITY, RatingId.ACCELERATION, RatingId.CATCH_IN_TRAFFIC, RatingId.CATCHING)
        else listOf(RatingId.MAN_COVERAGE, RatingId.AGILITY, RatingId.ACCELERATION, RatingId.PLAY_RECOGNITION, RatingId.TACKLE)
        val down = if (p.position == Position.WR) listOf(RatingId.SPEED, RatingId.ROUTE_DEEP, RatingId.JUMPING, RatingId.SPECTACULAR_CATCH)
            else listOf(RatingId.PRESS, RatingId.JUMPING, RatingId.SPEED)
        up.forEach { out = out.with(it to 97) }
        down.forEach { out = out.with(it to 40) }
        return p.copy(ratings = out)
    }

    @Test
    fun `receivers and corners have a slot rating, nobody else does`() {
        assertNotNull(slotOverall(roster.first { it.position == Position.WR }, offence))
        assertNotNull(slotOverall(roster.first { it.position == Position.CB }, defence))
        assertNull(slotOverall(roster.first { it.position == Position.QB }, offence))
        val special = slotty(roster.first { it.position == Position.WR })
        assertTrue(slotOverall(special)!! > overall(special), "a slot specialist rates higher inside than on the whole")
    }

    @Test
    fun `the slot specialist plays inside in three-receiver sets, behind the two best outside`() {
        val wrs = roster.filter { it.position == Position.WR }.sortedByDescending { overall(it, offence) }
        assertTrue(wrs.size >= 4)
        // The fourth receiver, remade for the slot: better inside than the third, though worse overall.
        val specialist = slotty(wrs[3])
        val men = roster.map { if (it.id == specialist.id) specialist else it }
        val depth = DepthChart.auto(men, offence)
        val three = depth.withSlot(packageKey(Personnel.P_11), Position.WR, 3, offence)
        val outside = depth.at(Position.WR).take(2).map { it.id }
        assertEquals(outside, three.take(2).map { it.id }, "the two best by overall outside")
        assertEquals(specialist.id, three[2].id, "the slot is his")
        assertEquals(specialist.id, OffenseUnit.from(depth, Personnel.P_11, offence).receivers[2].id)
    }

    @Test
    fun `the nickel corner is the best in the slot of the corners left`() {
        val cbs = roster.filter { it.position == Position.CB }.sortedByDescending { overall(it, defence) }
        val specialist = slotty(cbs.last())
        val men = roster.map { if (it.id == specialist.id) specialist else it }
        val depth = DepthChart.auto(men, defence)
        val nickel = DefenseUnit.from(depth, DefensiveFront.NICKEL_FOUR_TWO, defence)
        assertEquals(specialist.id, nickel.corners[2].id)
    }

    @Test
    fun `a club's own order for the package stands`() {
        val wrs = roster.filter { it.position == Position.WR }.sortedByDescending { overall(it, offence) }
        val key = packageKey(Personnel.P_11)
        val pinned = listOf(wrs[1].id.v, wrs[2].id.v, wrs[0].id.v)
        val depth = DepthChart.auto(roster, offence, DepthPins(packages = mapOf(key to mapOf(Position.WR to pinned))))
        assertEquals(pinned, depth.withSlot(key, Position.WR, 3, offence).map { it.id.v })
    }
}

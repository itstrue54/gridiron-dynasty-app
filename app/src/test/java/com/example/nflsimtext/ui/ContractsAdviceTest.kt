package com.example.nflsimtext.ui

import com.nflsim.engine.model.GmProfile
import com.nflsim.engine.model.Position
import com.nflsim.engine.offseason.Review
import com.nflsim.engine.offseason.ReviewCall
import com.nflsim.engine.offseason.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The season-end review on the contracts screen: advice only, in words and money. */
class ContractsAdviceTest {

    private fun review(name: String, pos: Position, call: ReviewCall, vararg reasons: String) =
        Review(player = name.hashCode(), name = name, position = pos, role = Role.SURPLUS, call = call,
            reasons = reasons.toList(), capHit = 4_100, worth = 900, saving = 3_100, deadMoney = 400)

    @Test
    fun `advice lines name the man, the call and the reasons, never a rating`() {
        val lines = ContractsAdvice.lines(listOf(
            review("Darius Hale", Position.WR, ReviewCall.RELEASE, "surplus at WR", "saves \$3.1M"),
            review("Owen Pratt", Position.LB, ReviewCall.SHOP, "a younger man as good behind him"),
        ))
        assertEquals(2, lines.size)
        assertEquals("Darius Hale, WR: Release - surplus at WR; saves \$3.1M", lines[0])
        assertEquals("Owen Pratt, LB: Shop him - a younger man as good behind him", lines[1])
        // Money is the only number: no rating, no overall, no grade.
        lines.forEach { l -> assertFalse(l, Regex("""\d""").containsMatchIn(l.replace(Regex("""\$[\d.,]+[MK]?"""), ""))) }
    }

    @Test
    fun `no advice, no card`() {
        assertTrue(ContractsAdvice.lines(emptyList()).isEmpty())
        // A keep is never advice.
        assertTrue(ContractsAdvice.lines(listOf(review("Kept Man", Position.QB, ReviewCall.KEEP, "a starter at QB"))).isEmpty())
    }

    @Test
    fun `the card says the hand-over buttons don't touch these men, and where to act`() {
        val c = ContractsAdvice.caption(GmProfile(name = "Theo Rankin"))
        // These are men under contract, not the expiring deals the screen's buttons decide.
        assertTrue(c, c.contains("under contract"))
        assertTrue(c, c.contains("not among the expiring"))
        assertTrue(c, c.contains("Neither button"))
        // Where he acts on it: a release from the man's card, a shop at the draft.
        assertTrue(c, c.contains("roster"))
        assertTrue(c, c.contains("draft"))
    }

    @Test
    fun `a cut at a loss shows what it leaves on the cap beside what it saves`() {
        // The review names the dead money on a cut at a loss (RosterReview); the card must carry it.
        val line = ContractsAdvice.lines(listOf(review("Liam Knox", Position.TE, ReviewCall.RELEASE,
            "a starter at TE", "paid well over his worth", "saves \$4.2M", "\$7.3M of dead money to cut him"))).single()
        assertTrue(line, line.contains("saves \$4.2M"))
        assertTrue(line, line.contains("\$7.3M of dead money to cut him"))
    }

    @Test
    fun `the card says whose read it is`() {
        // A poor general manager gives poor advice, so the card names him.
        val named = ContractsAdvice.caption(GmProfile(name = "Theo Rankin"))
        assertTrue(named, named.startsWith("Theo Rankin, your general manager,"))
        assertTrue(named, named.contains("his read"))
        // An empty chair: the front office still reviews, and nobody is named.
        val vacant = ContractsAdvice.caption(GmProfile())
        assertTrue(vacant, vacant.startsWith("Your front office"))
        assertFalse(vacant, vacant.contains("general manager,"))
    }
}

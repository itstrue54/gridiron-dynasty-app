package com.nflsim.engine.sim

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Reads per concept (SPEC 5): the progression a quarterback works after the snap. */
class ReadOrderTest {

    private fun skill(p: Personnel) = p.receivers + p.tightEnds + p.backs

    @Test
    fun `every concept in every personnel group gives 1 to 4 reads on distinct eligible slots`() {
        PassConcept.entries.forEach { concept ->
            Personnel.entries.forEach { personnel ->
                (0..2).forEach { protect ->
                    (0..4).forEach { target ->
                        val call = OffensivePlayCall.Pass(concept, personnel, extraProtectors = protect, primaryTarget = target)
                        val reads = ReadOrder.forCall(call)
                        val what = "$concept $personnel protect=$protect target=$target -> $reads"
                        assertTrue(reads.size in 1..4, what)
                        assertEquals(reads.size, reads.map { it.slot }.distinct().size, what)
                        assertTrue(reads.all { it.slot in 0 until skill(personnel) }, what)
                        assertEquals(target.coerceIn(0, skill(personnel) - 1), reads.first().slot, what)
                        val blockers = ReadOrder.blockers(call, personnel)
                        assertTrue(reads.none { it.slot in blockers }, what)
                    }
                }
            }
        }
    }

    @Test
    fun `the first read is the called target at the concept's depth`() {
        val reads = ReadOrder.forCall(OffensivePlayCall.Pass(PassConcept.DIG, Personnel.P_11, primaryTarget = 1))
        assertEquals(Read(1, 15), reads.first())
    }

    @Test
    fun `a quick concept is one read and a checkdown at most`() {
        PassConcept.entries.filter { it.quick }.forEach { concept ->
            val reads = ReadOrder.forCall(OffensivePlayCall.Pass(concept, Personnel.P_11))
            assertTrue(reads.size <= 2, "$concept -> $reads")
        }
    }

    @Test
    fun `a dig works the crosser, then the curl, then the back`() {
        val reads = ReadOrder.forCall(OffensivePlayCall.Pass(PassConcept.DIG, Personnel.P_11, primaryTarget = 0))
        assertEquals(4, reads.size, "$reads")
        assertEquals(11, reads[1].airYards)
        assertEquals(12, reads[2].airYards)
        assertTrue(reads[3].airYards <= 2)
        // P_11: three receivers (0-2), a tight end (3), the back (4).
        assertEquals(4, reads[3].slot)
    }

    @Test
    fun `nobody kept in to block is a read`() {
        val reads = ReadOrder.forCall(OffensivePlayCall.Pass(PassConcept.DIG, Personnel.P_11, extraProtectors = 1))
        assertFalse(reads.any { it.slot == 4 }, "$reads")
    }

    @Test
    fun `later reads go to the next man of the kind past read 1, not always the first receiver`() {
        // P_11: three receivers (0-2). A dig to the second receiver reads the third next, and the first only after.
        val toSecond = ReadOrder.forCall(OffensivePlayCall.Pass(PassConcept.DIG, Personnel.P_11, primaryTarget = 1))
        assertEquals(2, toSecond[1].slot, "$toSecond")
        val toThird = ReadOrder.forCall(OffensivePlayCall.Pass(PassConcept.DIG, Personnel.P_11, primaryTarget = 2))
        assertEquals(0, toThird[1].slot, "wraps round: $toThird")
        // Past a tight end, the receivers start where the concept puts its route, so
        // the first receiver is not every concept's second read.
        val past = PassConcept.entries.filter { !it.quick }.map { c ->
            ReadOrder.forCall(OffensivePlayCall.Pass(c, Personnel.P_11, primaryTarget = 3)).getOrNull(1)?.slot
        }.filterNotNull().toSet()
        assertTrue(past.size > 1, "every concept's second read past the tight end: $past")
    }

    @Test
    fun `where the receivers start is written per concept in reads json, not taken from the enum`() {
        // The values the old ordinal spread gave, written out by name.
        val starts = mapOf("SCREEN" to 0, "FLAT" to 1, "SLANT" to 2, "STICK" to 3, "CROSSER" to 4, "CURL" to 5,
            "DIG" to 6, "OUT" to 7, "CORNER" to 8, "POST" to 9, "GO" to 10, "SEAM" to 11)
        assertEquals(starts, PassConcept.entries.associate { it.name to ReadOrder.receiverStart(it) })
    }

    @Test
    fun `every read order is the one the game shipped with`() {
        // reads-golden.txt: concept, personnel, called target, protectors, then slot:airYards per read,
        // captured before the spread moved into reads.json. Keyed by name, so reordering the enum changes nothing.
        val golden = ReadOrderTest::class.java.getResourceAsStream("/reads-golden.txt")!!.bufferedReader().readLines()
        assertEquals(1260, golden.size)
        golden.forEach { line ->
            val (c, p, t, x, reads) = line.split(" ")
            val personnel = Personnel.valueOf(p)
            val got = ReadOrder.forCall(OffensivePlayCall.Pass(PassConcept.valueOf(c), personnel,
                extraProtectors = x.toInt(), primaryTarget = t.toInt()), personnel)
            assertEquals(reads, got.joinToString(",") { "${it.slot}:${it.airYards}" }, line)
        }
    }
}

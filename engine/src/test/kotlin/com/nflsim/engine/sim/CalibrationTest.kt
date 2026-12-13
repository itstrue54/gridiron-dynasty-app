package com.nflsim.engine.sim

import com.nflsim.engine.gen.LeagueGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The regression guard on the tuning.
 *
 * A change to blocking, coverage or play calling can move a statistic three
 * layers away from where the change was made. This runs the same harness the
 * CLI uses and fails the build if the league stops looking like football.
 *
 * Measured from real simulated games, not synthetic situations - see the note
 * on GameCalibration for why that distinction cost a whole tuning pass.
 *
 * A tolerance is allowed: this runs fewer games than a real calibration pass so
 * CI stays fast, and a band edge should not fail on sampling noise. A genuine
 * regression moves a metric much further than this.
 */
class CalibrationTest {

    // Fraction of a band's width. The sample here is smaller than a real
    // calibration pass so CI stays fast, and several of these metrics are
    // proportions whose standard error at this size is a meaningful share of
    // the band. A genuine regression moves a metric far further than this.
    private val tolerance = 0.30

    @Test
    fun `the league still looks like football`() {
        val league = LeagueGenerator.generate(2026, 2026L)
        // 1,000 games, not 260: at 260 the home-win rate alone swung 0.48 to
        // 0.58 on the draw - about 0.39 of its band, past the tolerance -
        // while 2,000 games read 0.56 either way.
        val report = GameCalibration.run(league, games = 1000, seed = 2026L)

        val badlyOff = report.failures.filter { it.miss > tolerance }
        assertTrue(
            badlyOff.isEmpty(),
            buildString {
                appendLine("Calibration regressed. Run:")
                appendLine("  ./gradlew :engine-cli:run --args=\"gamecal\"")
                appendLine()
                append(report.table())
            }
        )
    }

    @Test
    fun `the sample is big enough to mean something`() {
        val league = LeagueGenerator.generate(2026, 2026L)
        val report = GameCalibration.run(league, games = 260, seed = 2026L)
        assertTrue(report.carries > 6_000, "only ${report.carries} carries in the sample")
        assertTrue(report.attempts > 9_000, "only ${report.attempts} pass attempts in the sample")
    }

    @Test
    fun `calibration is reproducible from a seed`() {
        val league = LeagueGenerator.generate(2026, 2026L)
        val a = GameCalibration.run(league, games = 12, seed = 11L)
        val b = GameCalibration.run(league, games = 12, seed = 11L)
        assertTrue(a.metrics.map { it.value } == b.metrics.map { it.value },
            "two runs of the same seed disagreed")
    }

    @Test
    fun `calibration reports how targets spread by position`() {
        val league = LeagueGenerator.generate(2026, 2026L)
        val m = GameCalibration.run(league, games = 40, seed = 7L).metrics.filter { it.group == "TARGETS" }
        assertEquals(setOf("share to WR", "share to TE", "share to RB", "top target's share"), m.map { it.name }.toSet())
        assertTrue(m.all { it.diagnostic && it.value in 0.0..1.0 })
        val shares = m.filter { it.name.startsWith("share to") }.sumOf { it.value }
        assertTrue(shares in 0.95..1.0001, "WR+TE+RB shares $shares")   // QB/others may catch a few
    }

    @Test
    fun `calibration reports the snap at the line and the progression`() {
        val league = LeagueGenerator.generate(2026, 2026L)
        val m = GameCalibration.run(league, games = 40, seed = 7L).metrics.filter { it.group == "PRESNAP" }
            .associate { it.name to it }
        assertEquals(setOf("audible rate", "leader answer rate", "disguise rate", "misread share of disguises",
            "mean reads seen", "share thrown past read 1"), m.keys)
        assertTrue(m.values.all { it.diagnostic })
        m.filterKeys { it != "mean reads seen" }.values.forEach { assertTrue(it.value in 0.0..1.0, "${it.name} ${it.value}") }
        assertTrue(m.getValue("mean reads seen").value in 1.0..4.0)
    }

    // Pass 30 (docs/CALIBRATION.md, December 2026): who the ball went to before
    // the quarterback read anything - 1,000 games, league and run seed 2026.
    private val pass30Targets = mapOf(
        "share to WR" to 0.594,
        "share to TE" to 0.223,
        "share to RB" to 0.184,
        "top target's share" to 0.307,
    )

    @Test
    fun `targets still spread as they did before reads`() {
        val league = LeagueGenerator.generate(2026, 2026L)
        val m = GameCalibration.run(league, games = 1000, seed = 2026L).metrics
            .filter { it.group == "TARGETS" }.associate { it.name to it.value }
        pass30Targets.forEach { (name, before) ->
            val now = m.getValue(name)
            assertTrue(kotlin.math.abs(now - before) <= 0.03, "$name: %.3f now, %.3f at Pass 30".format(now, before))
        }
    }
}

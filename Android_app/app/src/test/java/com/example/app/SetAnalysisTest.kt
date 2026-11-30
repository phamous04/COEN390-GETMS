package com.example.app

import com.example.app.data.analysis.Activation
import com.example.app.data.analysis.AnalysisJson
import com.example.app.data.analysis.ArmCalibration
import com.example.app.data.analysis.CURVE_POINTS
import com.example.app.data.analysis.Curves
import com.example.app.data.analysis.Fatigue
import com.example.app.data.analysis.RepMeasure
import com.example.app.data.analysis.SampleBuffer
import com.example.app.data.analysis.SetAnalyzer
import com.example.app.data.analysis.StabilityScore
import com.example.app.data.analysis.VelocityMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Per-rep and per-set analysis on synthetic signals. The EMG values are made up so that the
 * expected numbers can be worked out by hand; nothing here is shown in the app.
 */
class SetAnalysisTest {
    /** Baseline 100 mV, MVC 1100 mV: 10 mV of envelope above the baseline is 1 % MVC. */
    private val calibration = ArmCalibration(baselineMv = 100, mvcMv = 1100)

    /** One sample per ms from 0 to [durationMs], as the firmware streams the envelope. */
    private fun emg(durationMs: Int, skip: (Int) -> Boolean = { false }, envMv: (Int) -> Number) = SampleBuffer().apply {
        for (ms in 0..durationMs) if (!skip(ms)) add(ms * 1_000L, envMv(ms).toFloat())
    }

    private fun rep(
        index: Int,
        startMs: Long = (index - 1) * 2_000L,
        durationMs: Int = 2_000,
        romDeg: Double = 100.0,
        activation: Double = 40.0,
        twist: Int = 0,
        swing: Int = 0,
        plane: Int = 0,
        clean: Boolean = true,
    ) = RepMeasure(index, startMs, durationMs, romDeg, activation, twist, swing, plane, clean)

    @Test
    fun syntheticEnvelopeGivesTheExpectedPercentMvc() {
        assertEquals(50.0, Activation.percentMvc(600.0, calibration), 1e-9)
        assertEquals(0.0, Activation.percentMvc(40.0, calibration), 1e-9) // below the resting baseline
        assertEquals(150.0, Activation.percentMvc(3_000.0, calibration), 1e-9) // 290 % clamps at 150

        // A steady 600 mV stays 50 % MVC after smoothing.
        val steady = Activation.series(emg(1_000) { 600 }, calibration)!!
        assertEquals(50.0, steady.at(0), 1e-9)
        assertEquals(50.0, steady.at(500_000), 1e-9)

        // A step from rest to MVC at 1 s is spread over the 100 ms window, centred on the step.
        val step = Activation.series(emg(2_000) { ms -> if (ms < 1_000) 100 else 1_100 }, calibration)!!
        assertEquals(0.0, step.at(940_000), 1e-9)
        assertEquals(50.0, step.at(1_000_000), 1.0)
        assertEquals(100.0, step.at(1_060_000), 1e-9)

        assertNull(Activation.series(emg(1_000) { 600 }, ArmCalibration(baselineMv = 500, mvcMv = 500)))
    }

    @Test
    fun repIsResampledTo101PointsOverItsDuration() {
        // The envelope rises 0.5 mV per ms, i.e. 0.05 % MVC per ms.
        val series = Activation.series(emg(2_000) { ms -> 100 + ms * 0.5 }, calibration)!!
        val curve = series.repCurve(startMs = 500, durationMs = 1_000)!!
        assertEquals(101, curve.size)
        assertEquals(CURVE_POINTS, curve.size)
        assertEquals(25.0, curve.first(), 1e-6) // 0 % of the movement = start_ms
        assertEquals(50.0, curve[50], 1e-6)
        assertEquals(75.0, curve.last(), 1e-6) // 100 % = start_ms + duration_ms
        assertNull(series.repCurve(startMs = 500, durationMs = 0))
    }

    @Test
    fun repWithTooMuchEmgMissingHasNoCurve() {
        // 300 ms of the second rep's 1000 ms never arrived (lost packets).
        val buffer = emg(2_000, skip = { it in 1_300 until 1_600 }) { 600 }
        val analysis = SetAnalyzer.analyze(
            listOf(rep(1, startMs = 0, durationMs = 1_000), rep(2, startMs = 1_000, durationMs = 1_000)),
            buffer,
            calibration,
        )
        assertEquals(2, analysis.repCount)
        assertEquals(1, analysis.activation!!.count)
        assertEquals(50.0, analysis.reps[0].meanActivationPct!!, 1e-9)
        assertNull(analysis.reps[1].meanActivationPct)
        // The rep still has what the Rep Event alone gives.
        assertEquals(100.0, analysis.reps[1].stability, 1e-9)
    }

    @Test
    fun identicalRepsHaveZeroSd() {
        // The same triangle (rest to 80 % MVC and back) every 2 s.
        val buffer = emg(8_000) { ms -> 100 + 800 * (1_000 - kotlin.math.abs(ms % 2_000 - 1_000)) / 1_000 }
        val analysis = SetAnalyzer.analyze(listOf(rep(1, startMs = 2_000), rep(2, startMs = 4_000)), buffer, calibration)
        val curve = analysis.activation!!
        assertEquals(2, curve.count)
        assertEquals(CURVE_POINTS, curve.mean.size)
        assertEquals(CURVE_POINTS, curve.sd.size)
        assertTrue(curve.sd.all { it < 1e-9 })
        assertEquals(40.0, curve.mean[25], 0.5)
        assertEquals(78.0, curve.mean[50], 0.5) // the 80 % peak, rounded off by the 100 ms average
        assertEquals(curve.mean[50], analysis.reps[0].peakActivationPct!!, 1e-9)

        // Reps that differ do have a spread: sample SD of 10 and 30 is 14.14.
        val two = Curves.ensemble(listOf(DoubleArray(CURVE_POINTS) { 10.0 }, DoubleArray(CURVE_POINTS) { 30.0 }))!!
        assertEquals(20.0, two.mean[0], 1e-9)
        assertEquals(14.142, two.sd[0], 1e-3)

        // The reference is a single curl: its own curve, no spread.
        val reference = SetAnalyzer.analyze(listOf(rep(1, startMs = 2_000)), buffer, calibration).activation!!
        assertEquals(1, reference.count)
        assertTrue(reference.sd.all { it == 0.0 })
        assertNull(Curves.ensemble(emptyList()))
    }

    @Test
    fun stabilityIs100ForPerfectRepsAndDropsWithTwistAndVariation() {
        val perfect = List(5) { rep(it + 1) }
        val best = StabilityScore.ofSet(perfect)!!
        assertEquals(100.0, best.score, 1e-9)
        assertEquals(1.0, best.cleanRatio!!, 1e-9)
        assertEquals(100.0, StabilityScore.ofRep(perfect.first()).score, 1e-9)

        // Half the twist limit costs half of twist's 0.3 share of the form: 85 per rep.
        val twisted = perfect.map { it.copy(twistDeg = 15) }
        assertEquals(85.0, StabilityScore.ofRep(twisted.first()).score, 1e-9)
        val withTwist = StabilityScore.ofSet(twisted)!!
        assertEquals(0.5, withTwist.twistPenalty, 1e-9)
        assertEquals(92.5, withTwist.score, 1e-9) // form weighs 0.5 in the set score
        // More twist costs more, and a penalty stops at the firmware limit.
        assertTrue(StabilityScore.ofRep(rep(1, twist = 25)).score < StabilityScore.ofRep(rep(1, twist = 15)).score)
        assertEquals(StabilityScore.ofRep(rep(1, twist = 30)).score, StabilityScore.ofRep(rep(1, twist = 200)).score, 1e-9)
        assertEquals(0.0, StabilityScore.ofRep(rep(1, twist = 30, swing = 15, plane = 25)).score, 1e-9)

        // Uneven range of motion lowers the score through its CV; a wider spread lowers it further.
        val uneven = StabilityScore.ofSet(perfect.mapIndexed { i, r -> r.copy(romDeg = 90.0 + 5.0 * i) })!!
        val veryUneven = StabilityScore.ofSet(perfect.mapIndexed { i, r -> r.copy(romDeg = 60.0 + 20.0 * i) })!!
        assertEquals(7.906 / 100.0, uneven.romCv!!, 1e-4)
        assertEquals(0.0, uneven.durationCv!!, 1e-9)
        assertTrue(uneven.score < 100.0)
        assertTrue(veryUneven.score < uneven.score)
        assertTrue(StabilityScore.ofSet(perfect.mapIndexed { i, r -> r.copy(durationMs = 1_500 + 300 * i) })!!.score < 100.0)

        // Reps the firmware flagged cost the clean-ratio share: 2 of 5 flagged is 0.2 * 0.4 = 8 points.
        val flagged = StabilityScore.ofSet(perfect.mapIndexed { i, r -> r.copy(clean = i >= 2) })!!
        assertEquals(92.0, flagged.score, 1e-9)
        assertNull(StabilityScore.ofSet(emptyList()))
    }

    /** The limits are the firmware's clean-rep limits: a change there must be made here too. */
    @Test
    fun formLimitsMatchTheFirmwareConfig() {
        val config = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "firmware/Reband/reband_config/reband_config.h") }
            .firstOrNull { it.isFile }
        assertNotNull("firmware config not found", config)
        val text = config!!.readText()
        fun limit(name: String) = Regex("#define\\s+$name\\s+([0-9.]+)f").find(text)!!.groupValues[1].toDouble()
        assertEquals(limit("FORM_MAX_TWIST_DEG"), StabilityScore.TWIST_LIMIT_DEG, 0.0)
        assertEquals(limit("FORM_MAX_SWING_DEG"), StabilityScore.SWING_LIMIT_DEG, 0.0)
        assertEquals(limit("FORM_MAX_PLANE_DEG"), StabilityScore.PLANE_LIMIT_DEG, 0.0)
    }

    @Test
    fun meanVelocityIsTwiceTheRangeOverTheDuration() {
        // 120° up and 120° down in 2 s.
        val velocity = VelocityMetrics.ofRep(rep(1, romDeg = 120.0, durationMs = 2_000))!!
        assertEquals(120.0, velocity.meanDegPerS, 1e-9)
        assertEquals(2.0, velocity.tempoS, 1e-9)
        assertNull(VelocityMetrics.ofRep(rep(1, durationMs = 0)))

        val set = VelocityMetrics.ofSet(listOf(rep(1, romDeg = 120.0, durationMs = 2_000), rep(2, romDeg = 90.0, durationMs = 3_000)))!!
        assertEquals((120.0 + 60.0) / 2, set.meanDegPerS, 1e-9)
        assertEquals(2.5, set.tempoS, 1e-9)
    }

    @Test
    fun fatigueHintComparesSetTwoWithSetOne() {
        val first = listOf(rep(1, romDeg = 100.0, durationMs = 2_000, activation = 40.0), rep(2, romDeg = 100.0, durationMs = 2_000, activation = 40.0))
        val second = listOf(rep(1, romDeg = 85.0, durationMs = 2_500, activation = 42.0), rep(2, romDeg = 75.0, durationMs = 2_500, activation = 42.0))
        val hint = Fatigue.between(first, second)!!
        assertEquals(-20.0, hint.rom.percent!!, 1e-9)
        assertEquals(25.0, hint.durationS.percent!!, 1e-9)
        assertEquals(5.0, hint.activation.percent!!, 1e-9)
        assertEquals(2.5, hint.durationS.later, 1e-9)
        // Activation rose by less than the threshold, so it is not listed.
        assertEquals(listOf("smaller range of motion", "slower reps"), hint.signs)
        assertTrue(Fatigue.between(first, first)!!.signs.isEmpty())
        assertNull(Fatigue.between(first, emptyList()))
    }

    /** What is stored in Room and on the server is what the charts are drawn from later. */
    @Test
    fun storedAnalysisReadsBackTheSame() {
        val buffer = emg(6_000) { ms -> 100 + 500 * (1_000 - kotlin.math.abs(ms % 2_000 - 1_000)) / 1_000 }
        val analysis = SetAnalyzer.analyze(
            listOf(rep(1, startMs = 2_000, twist = 10, romDeg = 95.0), rep(2, startMs = 4_000, durationMs = 1_800, clean = false)),
            buffer,
            calibration,
        )
        val stored = AnalysisJson.encode(analysis)
        val back = AnalysisJson.decode(stored)!!
        assertEquals(2, back.repCount)
        assertEquals(CURVE_POINTS, back.activation!!.mean.size)
        assertEquals(analysis.activation!!.mean[50], back.activation!!.mean[50], 0.05)
        assertEquals(analysis.activation!!.sd[50], back.activation!!.sd[50], 0.05)
        assertEquals(analysis.stability!!.score, back.stability!!.score, 0.05)
        assertEquals(analysis.stability!!.romCv!!, back.stability!!.romCv!!, 5e-4)
        assertEquals(0.5, back.stability!!.cleanRatio!!, 1e-9)
        assertEquals(analysis.velocity!!.meanDegPerS, back.velocity!!.meanDegPerS, 0.05)
        assertEquals(listOf(1, 2), back.reps.map { it.repIndex })
        assertEquals(1.8, back.reps[1].tempoS, 1e-9)
        // Already rounded, so storing it again changes nothing.
        assertEquals(back, AnalysisJson.decode(AnalysisJson.encode(back)))

        // No EMG: the curve is absent, not zeros.
        val noCurve = AnalysisJson.decode(AnalysisJson.encode(SetAnalyzer.analyze(listOf(rep(1)), null, calibration)))!!
        assertNull(noCurve.activation)
        assertEquals(100.0, noCurve.stability!!.score, 1e-9)
        assertNull(AnalysisJson.decode("not json"))
        assertNull(AnalysisJson.decode("""{"rep_count":2}"""))
    }

    @Test
    fun chartDescriptionAndAxis() {
        val curve = List(CURVE_POINTS) { k -> 62.0 - kotlin.math.abs(k - 48) }
        assertEquals("Left arm (today): peak 62 % MVC at 48% of the movement", Curves.describe("Left arm (today)", curve, "% MVC"))
        assertNull(Curves.describe("Left arm (today)", emptyList(), "% MVC"))
        assertEquals(75.0, Curves.axisMax(62.0), 1e-9)
        assertEquals(150.0, Curves.axisMax(150.0), 1e-9)
        assertEquals(1.0, Curves.axisMax(0.0), 1e-9)
    }
}

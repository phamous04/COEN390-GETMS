package com.example.app

import com.example.app.ble.RepFlags
import com.example.app.data.ClinicianMetrics
import com.example.app.data.local.ExerciseRepEntity
import com.example.app.data.local.ExerciseSessionEntity
import com.example.app.data.local.SessionStatus
import com.example.app.data.local.SessionWithReps
import com.example.app.data.local.SetType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/**
 * The numbers behind the clinician's set table and trend charts. The rep values are test inputs
 * chosen so the expected results can be worked out by hand; nothing here is shown in the app.
 */
class ClinicianMetricsTest {
    private val zone = ZoneId.of("America/Toronto")
    private lateinit var locale: Locale

    @Before
    fun useDotAsDecimalSeparator() {
        locale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun restoreLocale() = Locale.setDefault(locale)

    private fun session(id: String, startedAt: Long, status: String = SessionStatus.COMPLETED) = ExerciseSessionEntity(
        id = id,
        patientId = "p1",
        exercisingArm = "right",
        referenceArm = "left",
        status = status,
        createdAtMillis = startedAt,
        startedAtMillis = startedAt,
        setsPlanned = 2,
        updatedAtMillis = 0,
    )

    private fun at(day: LocalDate) = LocalDateTime.of(day.year, day.month, day.dayOfMonth, 10, 0).atZone(zone).toInstant().toEpochMilli()

    private fun rep(
        set: Int,
        index: Int,
        romDeg: Int,
        durationMs: Int = 2_000,
        peak: Int = 500,
        mean: Int = 300,
        twist: Int = 0,
        flags: Int = RepFlags.CLEAN,
        type: String = SetType.EXERCISE,
    ) = ExerciseRepEntity("s1", type, set, index, (index - 1) * 3_000L, durationMs, romDeg * 10, peak, mean, twist, 0, 0, flags)

    /** 100°, 110° and 120° in 2 s each; the third did not pass the form check. */
    private val firstSet = listOf(rep(1, 1, 100), rep(1, 2, 110), rep(1, 3, 120, flags = 0))

    /** Two identical 90° reps in 2.5 s, with 6° of forearm twist (a fifth of its limit). */
    private val secondSet = listOf(rep(2, 1, 90, 2_500, peak = 550, mean = 330, twist = 6), rep(2, 2, 90, 2_500, peak = 550, mean = 330, twist = 6))

    @Test
    fun setIsSummedUpWithItsSpread() {
        val stats = ClinicianMetrics.setStats(firstSet)!!
        assertEquals(3, stats.reps)
        assertEquals(2, stats.cleanReps)
        assertEquals(110.0, stats.meanRomDeg, 1e-9)
        assertEquals(10.0, stats.sdRomDeg, 1e-9) // sample SD of 100, 110, 120
        assertEquals(2.0, stats.meanDurationS, 1e-9)
        assertEquals(0.0, stats.sdDurationS, 1e-9)
        assertEquals(110.0, stats.meanVelocityDegPerS!!, 1e-9) // 2 · ROM / 2 s per rep
        assertEquals(50.0, stats.meanPeakActivationPct, 1e-9)
        assertEquals(30.0, stats.meanActivationPct, 1e-9)
        // Form 1, consistency 1 − (0.0909 / 0.25) / 2, two of three reps clean.
        assertEquals(87.879, stats.stability.score, 1e-3)
        assertEquals(10.0 / 110.0, stats.stability.romCv!!, 1e-9)
        assertNull(ClinicianMetrics.setStats(emptyList()))
    }

    @Test
    fun setTableShowsEverySetAndTheChange() {
        val stats = mapOf(1 to ClinicianMetrics.setStats(firstSet)!!, 2 to ClinicianMetrics.setStats(secondSet)!!)
        val rows = ClinicianMetrics.setTable(stats, columns = listOf(1, 2)).associateBy { it.label }

        fun values(label: String) = rows.getValue(label).cells.map { it.value }
        assertEquals(listOf("3", "2"), values("Reps"))
        assertEquals("-1", rows.getValue("Reps").change)
        assertEquals(listOf("2", "2"), values("Clean reps"))

        val rom = rows.getValue("Range of motion (°)")
        assertEquals(listOf("110.0", "90.0"), rom.cells.map { it.value })
        assertEquals(listOf("± 10.0", "± 0.0"), rom.cells.map { it.spread })
        assertEquals("-20.0", rom.change)

        assertEquals(listOf("2.00", "2.50"), values("Rep duration (s)"))
        assertEquals("+0.50", rows.getValue("Rep duration (s)").change)
        assertEquals(listOf("110.0", "72.0"), values("Mean velocity (°/s)")) // 2 · 90° / 2.5 s
        assertEquals(listOf("50.0", "55.0"), values("Peak activation (% MVC)"))
        assertEquals(listOf("88", "97"), values("Stability (0–100)"))
        assertEquals("+9", rows.getValue("Stability (0–100)").change)
        assertEquals(listOf("0", "20"), values("Forearm twist (% of limit)"))
        assertEquals(listOf("9.1", "0.0"), values("Range variation (CV, %)"))
        // Only the measures with a spread have one.
        assertNull(rows.getValue("Mean velocity (°/s)").cells.first().spread)

        // A planned set without stored reps is a dash, and there is nothing to compare with.
        val oneSet = ClinicianMetrics.setTable(mapOf(1 to stats.getValue(1)), columns = listOf(1, 2)).associateBy { it.label }
        assertEquals(listOf("3", "—"), oneSet.getValue("Reps").cells.map { it.value })
        assertNull(oneSet.getValue("Reps").change)
    }

    @Test
    fun trendHasOnePointPerSessionWithRepsOldestFirst() {
        val reference = rep(1, 1, 125, type = SetType.REFERENCE)
        val sessions = listOf(
            SessionWithReps(session("later", 2_000), secondSet),
            SessionWithReps(session("no-reps", 1_500), listOf(reference)),
            SessionWithReps(session("earlier", 1_000, SessionStatus.INTERRUPTED), firstSet + reference),
        )
        val (earlier, later) = ClinicianMetrics.trend(sessions)
        assertEquals("earlier", earlier.sessionId)
        assertEquals(88.0, earlier.romPercentOfHealthy!!, 1e-9) // 110° of the healthy arm's 125°
        assertEquals(30.0, earlier.meanActivationPct!!, 1e-9)
        assertEquals(110.0, earlier.meanVelocityDegPerS!!, 1e-9)
        assertEquals(87.879, earlier.stability!!, 1e-3)
        assertEquals(200.0 / 3, earlier.cleanPercent!!, 1e-9)

        assertEquals("later", later.sessionId)
        // No reference curl stored: nothing to take a share of.
        assertNull(later.romPercentOfHealthy)
        assertEquals(97.0, later.stability!!, 1e-9)
        assertEquals(100.0, later.cleanPercent!!, 1e-9)
    }

    @Test
    fun completedSessionsAreCountedPerCalendarWeek() {
        fun on(year: Int, month: Int, day: Int, status: String = SessionStatus.COMPLETED) =
            SessionWithReps(session("$year-$month-$day-$status", at(LocalDate.of(year, month, day)), status), emptyList())
        val sessions = listOf(
            on(2026, 11, 16), // Monday of the current week
            on(2026, 11, 17),
            on(2026, 11, 18, SessionStatus.INTERRUPTED), // not counted
            on(2026, 11, 9),
            on(2026, 10, 1), // before the weeks shown
        )
        val weeks = ClinicianMetrics.sessionsPerWeek(sessions, LocalDate.of(2026, 11, 18), zone, DayOfWeek.MONDAY, weeks = 3)
        assertEquals(
            listOf(LocalDate.of(2026, 11, 2) to 0, LocalDate.of(2026, 11, 9) to 1, LocalDate.of(2026, 11, 16) to 2),
            weeks.map { it.weekStart to it.sessions },
        )
    }
}

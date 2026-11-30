package com.example.app

import com.example.app.ble.RepFlags
import com.example.app.data.SessionCsv
import com.example.app.data.local.ExerciseRepEntity
import com.example.app.data.local.ExerciseSessionEntity
import com.example.app.data.local.SessionStatus
import com.example.app.data.local.SessionWithReps
import com.example.app.data.local.SetType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.Locale

/** The clinician's CSV export. The rep values are test inputs; nothing here is shown in the app. */
class SessionCsvTest {
    private lateinit var locale: Locale

    /** A locale that writes decimals with a comma: the file must not follow it. */
    @Before
    fun useCommaAsDecimalSeparator() {
        locale = Locale.getDefault()
        Locale.setDefault(Locale.FRANCE)
    }

    @After
    fun restoreLocale() = Locale.setDefault(locale)

    private fun session(id: String, startedAt: String, status: String = SessionStatus.COMPLETED) = ExerciseSessionEntity(
        id = id,
        patientId = "p1",
        exercisingArm = "right",
        referenceArm = "left",
        status = status,
        createdAtMillis = 0,
        startedAtMillis = Instant.parse(startedAt).toEpochMilli(),
        updatedAtMillis = 0,
    )

    private val reference = ExerciseRepEntity(
        sessionId = "s1", setType = SetType.REFERENCE, setIndex = 1, repIndex = 1, startMs = 500, durationMs = 2_000,
        romX10 = 1_200, peakActivationX10 = 500, meanActivationX10 = 250, twistDeg = 5, swingDeg = 3, planeDeg = 2,
        flags = RepFlags.CLEAN,
    )

    /** Set 2 starts again at rep 1. Swing at its limit, flagged by the firmware. */
    private val swung = ExerciseRepEntity(
        sessionId = "s1", setType = SetType.EXERCISE, setIndex = 2, repIndex = 1, startMs = 1_000, durationMs = 1_500,
        romX10 = 905, peakActivationX10 = 623, meanActivationX10 = 311, twistDeg = 0, swingDeg = 15, planeDeg = 0,
        flags = RepFlags.NOT_CLEAN_SWING or RepFlags.LOW_CONFIDENCE,
    )

    @Test
    fun oneRowPerRepWithDecimalPointsAndUtcTimes() {
        val csv = SessionCsv.of(listOf(SessionWithReps(session("s1", "2026-11-16T15:00:00Z"), listOf(swung, reference))))
        val lines = csv.split("\r\n")
        assertEquals(
            "session_id,session_started_at_utc,session_status,exercising_arm,set_type,set_index,rep_index,arm," +
                "start_ms,duration_ms,rom_deg,peak_activation_pct_mvc,mean_activation_pct_mvc,twist_deg,swing_deg,plane_deg," +
                "mean_velocity_deg_per_s,stability_0_100,clean,low_confidence,missing_samples,saturated," +
                "not_clean_twist,not_clean_swing,not_clean_plane,flags",
            lines[0],
        )
        // The healthy arm's curl first: 120° up and down in 2 s is 120 °/s; its form costs 15.4 points.
        assertEquals("s1,2026-11-16T15:00:00Z,completed,right,reference,1,1,left,500,2000,120.0,50.0,25.0,5,3,2,120.0,84.6,1,0,0,0,0,0,0,1", lines[1])
        assertEquals("s1,2026-11-16T15:00:00Z,completed,right,exercise,2,1,right,1000,1500,90.5,62.3,31.1,0,15,0,120.7,60.0,0,1,0,0,0,1,0,34", lines[2])
        // Every line ends with CRLF, the last one too.
        assertEquals(listOf(""), lines.drop(3))
        assertEquals(SessionCsv.COLUMNS.size, lines[1].split(",").size)
    }

    @Test
    fun sessionsAreWrittenOldestFirstAndARepWithoutDurationHasNoVelocity() {
        val later = SessionWithReps(session("s2", "2026-11-20T09:00:00Z"), listOf(swung.copy(sessionId = "s2", durationMs = 0)))
        val earlier = SessionWithReps(session("s1", "2026-11-16T15:00:00Z"), listOf(reference))
        val lines = SessionCsv.of(listOf(later, earlier)).split("\r\n")
        assertEquals(listOf("s1", "s2"), lines.subList(1, 3).map { it.substringBefore(",") })
        assertEquals("", lines[2].split(",")[SessionCsv.COLUMNS.indexOf("mean_velocity_deg_per_s")])
        // A session without stored reps adds no row.
        assertEquals(2, SessionCsv.of(listOf(SessionWithReps(session("s3", "2026-11-21T09:00:00Z"), emptyList()))).split("\r\n").size)
    }

    @Test
    fun fieldsAreQuotedOnlyWhenTheyNeedIt() {
        assertEquals("completed", SessionCsv.escape("completed"))
        assertEquals("\"a,b\"", SessionCsv.escape("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", SessionCsv.escape("say \"hi\""))
        assertEquals("\"two\nlines\"", SessionCsv.escape("two\nlines"))
    }

    /** The status is text the server stores as sent: it must not run as a formula in a spreadsheet. */
    @Test
    fun textThatLooksLikeAFormulaIsDefused() {
        val data = SessionWithReps(session("s1", "2026-11-16T15:00:00Z", status = "=HYPERLINK(\"x\",\"y\")"), listOf(reference))
        val row = SessionCsv.of(listOf(data)).split("\r\n")[1]
        assertEquals("s1,2026-11-16T15:00:00Z,\"'=HYPERLINK(\"\"x\"\",\"\"y\"\")\",right,reference", row.substringBefore(",1,1,left"))
        // Numbers keep their sign.
        val negative = SessionWithReps(session("s1", "2026-11-16T15:00:00Z"), listOf(reference.copy(twistDeg = -4)))
        assertEquals("-4", SessionCsv.of(listOf(negative)).split("\r\n")[1].split(",")[SessionCsv.COLUMNS.indexOf("twist_deg")])
    }

    @Test
    fun fileIsNamedAfterTheSessionDates() {
        val first = SessionWithReps(session("s1", "2026-11-16T15:00:00Z"), emptyList())
        val second = SessionWithReps(session("s2", "2026-11-20T09:00:00Z"), emptyList())
        assertEquals("reband-session-2026-11-16.csv", SessionCsv.fileName(listOf(first)))
        assertEquals("reband-sessions-2026-11-16-to-2026-11-20.csv", SessionCsv.fileName(listOf(second, first)))
        assertEquals("reband-sessions.csv", SessionCsv.fileName(emptyList()))
    }
}

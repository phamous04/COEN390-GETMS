package com.example.app.data

import com.example.app.ble.RepFlags
import com.example.app.data.analysis.StabilityScore
import com.example.app.data.analysis.VelocityMetrics
import com.example.app.data.local.ExerciseRepEntity
import com.example.app.data.local.SessionWithReps
import com.example.app.data.local.SetType
import com.example.app.data.local.toMeasure
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Per-rep metrics as CSV (RFC 4180: comma-separated, CRLF line ends, quotes doubled inside quoted
 * fields). One row per stored Rep Event: the healthy arm's reference curl and every exercising-arm
 * rep. Numbers always use a decimal point and times are UTC, whatever the phone's locale, so the
 * file reads the same everywhere. The patient is identified only by the session ids.
 */
object SessionCsv {
    val COLUMNS = listOf(
        "session_id", "session_started_at_utc", "session_status", "exercising_arm",
        "set_type", "set_index", "rep_index", "arm",
        "start_ms", "duration_ms", "rom_deg", "peak_activation_pct_mvc", "mean_activation_pct_mvc",
        "twist_deg", "swing_deg", "plane_deg", "mean_velocity_deg_per_s", "stability_0_100",
        "clean", "low_confidence", "missing_samples", "saturated",
        "not_clean_twist", "not_clean_swing", "not_clean_plane", "flags",
    )

    /** The sessions oldest first; in each, the reference curl, then the sets and their reps in order. */
    fun of(sessions: List<SessionWithReps>): String = buildString {
        row(COLUMNS)
        sessions.sortedBy { started(it) }.forEach { data ->
            (listOfNotNull(data.referenceRep) + data.exerciseReps).forEach { rep -> row(fields(data, rep)) }
        }
    }

    /** "reband-session-2026-11-29.csv" for one session, "reband-sessions-2026-11-01-to-2026-11-29.csv" for several. */
    fun fileName(sessions: List<SessionWithReps>): String {
        val days = sessions.map { DAY.format(Instant.ofEpochMilli(started(it))) }.sorted()
        return when {
            days.isEmpty() -> "reband-sessions.csv"
            sessions.size == 1 -> "reband-session-${days.first()}.csv"
            else -> "reband-sessions-${days.first()}-to-${days.last()}.csv"
        }
    }

    /** One field as RFC 4180 writes it: quoted only when it holds a comma, a quote or a line break. */
    fun escape(field: String): String =
        if (field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + field.replace("\"", "\"\"") + "\"" else field

    private fun fields(data: SessionWithReps, rep: ExerciseRepEntity): List<String> {
        val s = data.session
        val measure = rep.toMeasure()
        fun flag(bit: Int) = if (rep.flags and bit != 0) "1" else "0"
        return listOf(
            text(s.id),
            TIME.format(Instant.ofEpochMilli(started(data))),
            text(s.status),
            text(s.exercisingArm),
            text(rep.setType),
            rep.setIndex.toString(),
            rep.repIndex.toString(),
            text(if (rep.setType == SetType.REFERENCE) s.referenceArm else s.exercisingArm),
            rep.startMs.toString(),
            rep.durationMs.toString(),
            number(rep.romX10 / 10.0),
            number(rep.peakActivationX10 / 10.0),
            number(rep.meanActivationX10 / 10.0),
            rep.twistDeg.toString(),
            rep.swingDeg.toString(),
            rep.planeDeg.toString(),
            VelocityMetrics.ofRep(measure)?.let { number(it.meanDegPerS) }.orEmpty(),
            number(StabilityScore.ofRep(measure).score),
            flag(RepFlags.CLEAN),
            flag(RepFlags.LOW_CONFIDENCE),
            flag(RepFlags.MISSING_SAMPLES),
            flag(RepFlags.SATURATED),
            flag(RepFlags.NOT_CLEAN_TWIST),
            flag(RepFlags.NOT_CLEAN_SWING),
            flag(RepFlags.NOT_CLEAN_PLANE),
            rep.flags.toString(),
        )
    }

    private fun StringBuilder.row(fields: List<String>) {
        append(fields.joinToString(",") { escape(it) }).append("\r\n")
    }

    private fun number(value: Double): String = String.format(Locale.US, "%.1f", value)

    /**
     * A text value that came from the server. A spreadsheet runs a cell starting with =, +, - or @
     * as a formula, so such a value gets a leading apostrophe.
     */
    private fun text(value: String): String = if (value.firstOrNull() in FORMULA_START) "'$value" else value

    private val FORMULA_START = setOf('=', '+', '-', '@', '\t', '\r')

    private fun started(data: SessionWithReps): Long = data.session.startedAtMillis ?: data.session.createdAtMillis

    private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).withZone(ZoneOffset.UTC)
    private val DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US).withZone(ZoneOffset.UTC)
}

package com.example.app.data

import com.example.app.ble.RepFlags
import com.example.app.data.analysis.Stability
import com.example.app.data.analysis.StabilityScore
import com.example.app.data.analysis.VelocityMetrics
import com.example.app.data.analysis.sampleSd
import com.example.app.data.local.ExerciseRepEntity
import com.example.app.data.local.SessionStatus
import com.example.app.data.local.SessionWithReps
import com.example.app.data.local.toMeasure
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * What the clinician's screens add to [SessionMetrics]: one set in numbers, and one value per
 * session for the trends. Everything comes from the stored Rep Events, so it is the same for a
 * session saved before the set analysis existed. Measurements only, no interpretation.
 */
object ClinicianMetrics {

    /** One set from its Rep Events (the reference curl is a set of one rep). */
    data class SetStats(
        val reps: Int,
        /** Reps that passed the firmware's form check. */
        val cleanReps: Int,
        val meanRomDeg: Double,
        /** Sample SD (n − 1) across the reps; 0 for a single rep. */
        val sdRomDeg: Double,
        val meanDurationS: Double,
        val sdDurationS: Double,
        /** Mean of the reps' 2 · ROM / duration; null when no rep has a duration. */
        val meanVelocityDegPerS: Double?,
        val meanPeakActivationPct: Double,
        val meanActivationPct: Double,
        /** Score with the form penalties, CVs and clean ratio it is made of. */
        val stability: Stability,
    )

    /** Null for a set without stored reps. */
    fun setStats(reps: List<ExerciseRepEntity>): SetStats? {
        val measures = reps.map { it.toMeasure() }
        val stability = StabilityScore.ofSet(measures) ?: return null
        val rom = measures.map { it.romDeg }
        val duration = measures.map { it.durationMs / 1000.0 }
        return SetStats(
            reps = reps.size,
            cleanReps = reps.count { it.flags and RepFlags.CLEAN != 0 },
            meanRomDeg = rom.average(),
            sdRomDeg = sampleSd(rom),
            meanDurationS = duration.average(),
            sdDurationS = sampleSd(duration),
            meanVelocityDegPerS = VelocityMetrics.ofSet(measures)?.meanDegPerS,
            meanPeakActivationPct = reps.map { it.peakActivationX10 / 10.0 }.average(),
            meanActivationPct = reps.map { it.meanActivationX10 / 10.0 }.average(),
            stability = stability,
        )
    }

    /** A value in the per-set table; [spread] is its "± SD" when the row has one. */
    data class SetTableCell(val value: String, val spread: String? = null)

    /** One measure for every set, and set 2 − set 1 in the row's own unit (null unless both sets have reps). */
    data class SetTableRow(val label: String, val cells: List<SetTableCell>, val change: String?)

    private class Measure(
        val label: String,
        val decimals: Int,
        val value: (SetStats) -> Double?,
        val spread: ((SetStats) -> Double)? = null,
    )

    private val MEASURES = listOf(
        Measure("Reps", 0, { it.reps.toDouble() }),
        Measure("Clean reps", 0, { it.cleanReps.toDouble() }),
        Measure("Range of motion (°)", 1, { it.meanRomDeg }, { it.sdRomDeg }),
        Measure("Rep duration (s)", 2, { it.meanDurationS }, { it.sdDurationS }),
        Measure("Mean velocity (°/s)", 1, { it.meanVelocityDegPerS }),
        Measure("Peak activation (% MVC)", 1, { it.meanPeakActivationPct }),
        Measure("Mean activation (% MVC)", 1, { it.meanActivationPct }),
        Measure("Stability (0–100)", 0, { it.stability.score }),
        Measure("Forearm twist (% of limit)", 0, { it.stability.twistPenalty * 100.0 }),
        Measure("Upper-arm swing (% of limit)", 0, { it.stability.swingPenalty * 100.0 }),
        Measure("Out of plane (% of limit)", 0, { it.stability.planePenalty * 100.0 }),
        Measure("Range variation (CV, %)", 1, { it.stability.romCv?.times(100.0) }),
        Measure("Duration variation (CV, %)", 1, { it.stability.durationCv?.times(100.0) }),
    )

    /**
     * The per-set table: [sets] by set index, one cell per entry of [columns] ("—" for a set
     * without stored reps). Activation and range are means over the set's reps; "% of limit" is
     * the mean compensation as a share of the firmware's form limit (the stability score's parts).
     */
    fun setTable(sets: Map<Int, SetStats>, columns: List<Int>): List<SetTableRow> {
        val locale = Locale.getDefault()
        fun number(value: Double, decimals: Int) = String.format(locale, "%.${decimals}f", value)
        val first = sets[1]
        val second = sets[2]
        return MEASURES.map { measure ->
            SetTableRow(
                label = measure.label,
                cells = columns.map { index ->
                    val stats = sets[index]
                    val value = stats?.let(measure.value)
                    if (stats == null || value == null) SetTableCell("—")
                    else SetTableCell(number(value, measure.decimals), measure.spread?.let { "± " + number(it(stats), measure.decimals) })
                },
                change = first?.let(measure.value)?.let { a ->
                    second?.let(measure.value)?.let { b -> String.format(locale, "%+.${measure.decimals}f", b - a) }
                },
            )
        }
    }

    /** One session on the trend charts. A value is null when the session has nothing to compute it from. */
    data class TrendPoint(
        val sessionId: String,
        val startedAtMillis: Long,
        /** Mean range of motion of the exercising arm as a share of the healthy arm's reference curl, in percent. */
        val romPercentOfHealthy: Double?,
        /** Mean of the reps' mean activation, % MVC. */
        val meanActivationPct: Double?,
        val meanVelocityDegPerS: Double?,
        /** [StabilityScore.ofSession], 0–100. */
        val stability: Double?,
        /** Clean reps as a share of the stored reps, in percent. */
        val cleanPercent: Double?,
        /** Squeeze force of the exercising arm as a share of the healthy arm's ([ForceProgress]), in percent. */
        val forcePercentOfHealthy: Double? = null,
    )

    /**
     * The sessions that have stored exercising-arm reps, oldest first. Interrupted sessions are
     * included: their reps were measured like any others.
     */
    fun trend(sessions: List<SessionWithReps>): List<TrendPoint> = sessions
        .filter { it.exerciseReps.isNotEmpty() }
        .sortedBy { started(it) }
        .map { data ->
            val reps = data.exerciseReps
            val summary = SessionMetrics.summarize(reps)
            val healthyRom = data.referenceRep?.romX10?.div(10.0)?.takeIf { it > 0.0 }
            val sets = data.exerciseSets.values.map { set -> set.map { it.toMeasure() } }
            TrendPoint(
                sessionId = data.session.id,
                startedAtMillis = started(data),
                romPercentOfHealthy = summary.meanRomDeg?.let { mean -> healthyRom?.let { mean / it * 100.0 } },
                meanActivationPct = summary.meanActivationPct,
                meanVelocityDegPerS = VelocityMetrics.ofSet(reps.map { it.toMeasure() })?.meanDegPerS,
                stability = StabilityScore.ofSession(sets),
                cleanPercent = summary.cleanCount * 100.0 / reps.size,
                forcePercentOfHealthy = ForceProgress.percentOfHealthy(data.session),
            )
        }

    data class WeekCount(val weekStart: LocalDate, val sessions: Int)

    /**
     * Completed sessions per calendar week for the last [weeks] weeks up to [today]'s, oldest
     * first; a week without any is listed with 0. Same rule as [WeeklyActivity]: only
     * [SessionStatus.COMPLETED] sessions count, by the day they started in [zone].
     */
    fun sessionsPerWeek(
        sessions: List<SessionWithReps>,
        today: LocalDate,
        zone: ZoneId,
        firstDayOfWeek: DayOfWeek,
        weeks: Int = 8,
    ): List<WeekCount> {
        val thisWeek = today.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
        val perWeek = sessions
            .filter { it.session.status == SessionStatus.COMPLETED }
            .groupingBy { WeeklyActivity.localDate(it, zone).with(TemporalAdjusters.previousOrSame(firstDayOfWeek)) }
            .eachCount()
        return (weeks - 1 downTo 0).map { back ->
            val start = thisWeek.minusWeeks(back.toLong())
            WeekCount(start, perWeek[start] ?: 0)
        }
    }

    private fun started(data: SessionWithReps): Long = data.session.startedAtMillis ?: data.session.createdAtMillis
}

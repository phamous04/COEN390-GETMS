package com.example.app.data

import com.example.app.data.analysis.ArmCalibration
import com.example.app.data.local.ExerciseSessionEntity
import com.example.app.data.local.SessionWithReps
import kotlin.math.roundToInt

/**
 * The exercising arm's force as a share of the healthy arm's reference force, one value per session.
 *
 * Force is what both calibrations already measure in the same way: the maximum squeeze above the
 * resting signal, in mV (`mvc − baseline`, the span the firmware and the analysis scale every
 * activation with). It is a muscle-signal measurement; the wearable has no force sensor.
 *
 *     percent = exercising (mvc − baseline) / healthy (mvc − baseline) × 100
 *
 * Both values are read from the session, where the healthy one is the saved reference.
 */
object ForceProgress {
    data class Point(val sessionId: String, val startedAtMillis: Long, val percent: Double)

    /** Null when either calibration is missing or not valid. Not capped: it may be above 100. */
    fun percentOfHealthy(session: ExerciseSessionEntity): Double? {
        val healthy = span(session.referenceBaselineMv, session.referenceMvcMv) ?: return null
        val exercising = span(session.exerciseBaselineMv, session.exerciseMvcMv) ?: return null
        return exercising * 100.0 / healthy
    }

    /**
     * The sessions with recorded reps and both calibrations, oldest first. Only those of the arm
     * the patient exercised last: the two arms are not one trend.
     */
    fun points(sessions: List<SessionWithReps>): List<Point> {
        val measured = sessions
            .filter { it.exerciseReps.isNotEmpty() }
            .mapNotNull { data -> percentOfHealthy(data.session)?.let { data to it } }
            .sortedBy { (data, _) -> started(data) }
        val arm = measured.lastOrNull()?.first?.session?.exercisingArm
        return measured
            .filter { (data, _) -> data.session.exercisingArm == arm }
            .map { (data, percent) -> Point(data.session.id, started(data), percent) }
    }

    /** "↑ 5 points since last session", in percentage points of the healthy arm's force as the two values are shown. */
    fun changeText(latest: Double, previous: Double): String {
        val change = latest.roundToInt() - previous.roundToInt()
        return when {
            change > 0 -> "↑ ${points(change)} since last session"
            change < 0 -> "↓ ${points(-change)} since last session"
            else -> "Same as last session"
        }
    }

    private fun points(count: Int) = if (count == 1) "1 point" else "$count points"

    private fun span(baselineMv: Int?, mvcMv: Int?): Int? {
        val calibration = ArmCalibration(baselineMv = baselineMv ?: return null, mvcMv = mvcMv ?: return null)
        return if (calibration.valid) mvcMv - baselineMv else null
    }

    private fun started(data: SessionWithReps): Long = data.session.startedAtMillis ?: data.session.createdAtMillis
}

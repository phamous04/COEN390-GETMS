package com.example.app.data

import com.example.app.ble.RepEvent
import com.example.app.ble.RepFlags
import com.example.app.data.analysis.Activation
import com.example.app.data.analysis.ArmCalibration

/** The one-glance verdict on the latest counted rep. */
enum class RepQuality(val label: String) {
    /** No rep yet, or one the wearable could not measure well enough to judge. */
    KEEP_GOING("Keep going"),
    GOOD("Good repetition"),
    SLOW_DOWN("Slow down"),
    ADJUST("Adjust your movement"),
}

/**
 * Feedback on the latest rep. It only changes when the next rep is counted, so it never flickers.
 *
 * Everything comes from rules that already exist: the wearable's form check, its "short range"
 * mark (under 70% of the calibrated range), and the pace rule of the session review
 * ([PatientReview.PACE_TOLERANCE] against the healthy-arm curl). The wearable does not stream the
 * elbow angle, so a rep can't be judged while it is being done, and a movement the wearable
 * rejects (e.g. one faster than 0.8 s) sends nothing to judge.
 */
data class RepFeedback(val quality: RepQuality, val tip: String) {
    companion object {
        private const val REMINDER = "Keep your elbow by your side. Lower slowly."

        /** [reference]: the healthy-arm curl. Without it, the pace is not judged. */
        fun of(rep: RepEvent?, reference: RepEvent?): RepFeedback {
            if (rep == null) return RepFeedback(RepQuality.KEEP_GOING, REMINDER)
            fun flagged(flag: Int) = rep.flags and flag != 0
            val issue = FormIssue.ofFlags(rep.flags)
            val pace = PaceReview(rep.durationMs / 1000.0, reference?.durationMs?.div(1000.0)).pace
            val samplesMissing = flagged(RepFlags.MISSING_SAMPLES)
            // A sensor at its limit may have missed part of the movement, so this is never called good.
            val uncertain = samplesMissing || flagged(RepFlags.SATURATED)
            return when {
                issue != null -> RepFeedback(RepQuality.ADJUST, issue.advice)
                // Low confidence means a short range or missing samples; only the first is about the movement.
                flagged(RepFlags.LOW_CONFIDENCE) && !samplesMissing ->
                    RepFeedback(RepQuality.ADJUST, "Curl all the way up and all the way down.")
                pace == Pace.FAST -> RepFeedback(RepQuality.SLOW_DOWN, "Take your time, up and down.")
                uncertain || !rep.isClean -> RepFeedback(RepQuality.KEEP_GOING, REMINDER)
                else -> RepFeedback(RepQuality.GOOD, "Do the next one just like that.")
            }
        }
    }
}

/** What the activation bar shows. */
sealed interface LiveActivation {
    /** No comparable healthy-arm value, so no percentage is shown. */
    data object NoReference : LiveActivation
    /** Nothing usable has arrived from the muscle sensor for a moment. */
    data object NoSignal : LiveActivation
    /** Percent of the healthy arm's peak. It can be above 100. */
    data class Level(val percent: Int) : LiveActivation
}

/**
 * The exercising arm's live muscle activation against the healthy arm's reference curl.
 *
 *     activation = (envelope − resting) / (maximum squeeze − resting)     each arm's own calibration
 *     percent    = live activation / peak activation of the healthy-arm curl × 100
 *
 * Millivolts of two arms can't be compared, because they depend on where the electrodes sit. Each
 * arm's activation as a share of its own maximum squeeze (% MVC) can: it is what the session
 * charts compare as well. The healthy arm's peak was measured by the firmware on a 150 ms moving
 * average, so the live signal is averaged over the same 150 ms ([WINDOW]).
 *
 * This is how hard the muscle is working compared with what it can do, not how strong it is. A
 * weaker arm often shows MORE than 100% for the same movement. The calibration's reference
 * "force" ([ForceProgress]) is a different measurement and is not used here.
 */
class ActivationMeter private constructor(
    private val calibration: ArmCalibration,
    private val referencePeakPct: Double,
) {
    private val window = IntArray(WINDOW)
    private var sum = 0L
    private var filled = 0
    private var next = 0
    private var lastTimeUs = -1L

    /** One envelope sample in mV. An impossible value is left out. */
    fun add(timeUs: Long, millivolts: Int) {
        if (millivolts < 0) return
        // Lost packets, or a new START: an average across the gap would mix two moments.
        if (lastTimeUs >= 0 && (timeUs < lastTimeUs || timeUs - lastTimeUs > MAX_GAP_US)) reset()
        lastTimeUs = timeUs
        if (filled == WINDOW) sum -= window[next] else filled++
        window[next] = millivolts
        sum += millivolts
        next = (next + 1) % WINDOW
    }

    /** Percent of the healthy arm's peak; null until a full window has been received. */
    fun percent(): Int? {
        if (filled < WINDOW) return null
        return (Activation.percentMvc(sum.toDouble() / WINDOW, calibration) / referencePeakPct * 100.0).toInt()
    }

    fun reset() {
        sum = 0
        filled = 0
        next = 0
        lastTimeUs = -1
    }

    companion object {
        /** EMG_ENV_WINDOW_MS at 1 kHz (reband_config.h). */
        const val WINDOW = 150
        private const val MAX_GAP_US = 150_000L

        /** REP_MIN_ACTIVATION_PCT (reband_config.h): the firmware counts no rep whose peak is lower. */
        private const val MIN_REFERENCE_PEAK_PCT = 10.0

        /**
         * Null when the two arms can't be compared: no calibration, no healthy-arm curl, or a curl
         * in which a sensor reached its limit (its real peak is then not known).
         */
        fun create(calibration: ArmCalibration?, reference: RepEvent?): ActivationMeter? {
            if (calibration == null || !calibration.valid || reference == null) return null
            val peak = reference.peakActivationX10 / 10.0
            if (peak < MIN_REFERENCE_PEAK_PCT || reference.flags and RepFlags.SATURATED != 0) return null
            return ActivationMeter(calibration, peak)
        }
    }
}

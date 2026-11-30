package com.example.app.data.analysis

import kotlin.math.roundToInt

/** One START of a session as read back from its raw file, with what is needed to draw it. */
class RawSetInput(
    /** "reference" or "exercise". */
    val setType: String,
    val setIndex: Int,
    /** The envelope since that START (µs, mV). */
    val emg: SampleBuffer,
    /** Calibration of the arm that did it; null when the session has none. */
    val calibration: ArmCalibration?,
    /** The Rep Events of that START. */
    val reps: List<RepMeasure>,
)

/** A counted rep on the timeline, in seconds from its start. */
data class RepSpan(val repIndex: Int, val startS: Double, val endS: Double)

/** One START on the timeline: it begins at [startS] and lasts [durationS]. */
class RawSegment internal constructor(
    val setType: String,
    val setIndex: Int,
    val startS: Double,
    val durationS: Double,
    val reps: List<RepSpan>,
    private val valueAtUs: (Long) -> Double,
) {
    val endS: Double get() = startS + durationS

    /** The envelope at [timelineS], a time on the whole timeline inside this segment. */
    fun valueAt(timelineS: Double): Double = valueAtUs(((timelineS - startS) * 1_000_000.0).toLong())
}

/**
 * The raw EMG of a session on one time axis: the STARTs one after the other (each file's own clock
 * restarts at 0), with the rep spans of each. Values are % MVC when every START has a usable
 * calibration ([Activation.series]: baseline removed, scaled to the arm's MVC, 100 ms average);
 * otherwise the envelope in mV as recorded, because two units cannot share an axis.
 */
class RawTimeline internal constructor(val segments: List<RawSegment>, val percentMvc: Boolean, val peak: Double) {
    val durationS: Double get() = segments.lastOrNull()?.endS ?: 0.0
    val unit: String get() = if (percentMvc) "% MVC" else "mV"

    /** The envelope at [timelineS]; null outside every segment. */
    fun valueAt(timelineS: Double): Double? =
        segments.firstOrNull { timelineS >= it.startS && timelineS <= it.endS }?.valueAt(timelineS)

    companion object {
        /** Segments shorter than this are drawn this long, so their separator and label stay visible. */
        const val MIN_SEGMENT_S = 0.5
        private const val PEAK_STEP_US = 10_000L

        /** Null when no input has any sample. Inputs are placed in the order given. */
        fun of(inputs: List<RawSetInput>): RawTimeline? {
            val used = inputs.filter { it.emg.size > 0 }
            if (used.isEmpty()) return null
            val series = used.map { input -> input.calibration?.let { Activation.series(input.emg, it) } }
            val percent = series.all { it != null }
            var start = 0.0
            var peak = 0.0
            val segments = used.mapIndexed { i, input ->
                val activation = series[i]
                // Parenthesised: braces straight after `else` would be a block, not a lambda.
                val valueAt: (Long) -> Double =
                    if (percent && activation != null) activation::at else ({ timeUs -> envelopeAt(input.emg, timeUs) })
                val lastUs = maxOf(
                    input.emg.timeUs(input.emg.size - 1),
                    input.reps.maxOfOrNull { (it.startMs + it.durationMs) * 1_000L } ?: 0L,
                )
                var timeUs = 0L
                while (timeUs <= lastUs) {
                    peak = maxOf(peak, valueAt(timeUs))
                    timeUs += PEAK_STEP_US
                }
                val segment = RawSegment(
                    setType = input.setType,
                    setIndex = input.setIndex,
                    startS = start,
                    durationS = maxOf(lastUs / 1_000_000.0, MIN_SEGMENT_S),
                    reps = input.reps.sortedBy { it.startMs }.map {
                        RepSpan(it.repIndex, start + it.startMs / 1000.0, start + (it.startMs + it.durationMs) / 1000.0)
                    },
                    valueAtUs = valueAt,
                )
                start = segment.endS
                segment
            }
            return RawTimeline(segments, percent, peak)
        }

        /** The envelope in mV at [timeUs], between the two samples around it; outside the samples, the nearest one. */
        internal fun envelopeAt(emg: SampleBuffer, timeUs: Long): Double {
            var low = 0
            var high = emg.size
            while (low < high) {
                val mid = (low + high) ushr 1
                if (emg.timeUs(mid) < timeUs) low = mid + 1 else high = mid
            }
            if (low == 0) return emg.value(0).toDouble()
            if (low == emg.size) return emg.value(low - 1).toDouble()
            val t0 = emg.timeUs(low - 1)
            val t1 = emg.timeUs(low)
            if (t1 == t0) return emg.value(low).toDouble()
            return emg.value(low - 1) + (timeUs - t0).toDouble() / (t1 - t0) * (emg.value(low) - emg.value(low - 1))
        }
    }

    /** One spoken sentence for the chart. */
    fun describe(): String {
        val reps = segments.sumOf { it.reps.size }
        return "Raw muscle signal over ${durationS.roundToInt()} seconds in ${segments.size} " +
            (if (segments.size == 1) "recording" else "recordings") +
            ", $reps counted " + (if (reps == 1) "rep" else "reps") + ", peak ${peak.roundToInt()} $unit."
    }
}

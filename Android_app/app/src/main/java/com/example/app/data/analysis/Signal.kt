package com.example.app.data.analysis

import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Points of a time-normalised curve: 0, 1, …, 100 % of the movement. */
const val CURVE_POINTS = 101

/**
 * Samples of one sensor stream since the firmware START of a set (or of the reference curl):
 * time in microseconds, value in the stream's own unit (EMG: MyoWare ENV, mV). Filled while the
 * wearable streams, then read by the analysis. Not thread-safe: it is handed over, never shared.
 *
 * Times must not go backwards (t0_us only restarts at START, and every START gets a new buffer);
 * a sample that does is dropped. [maxSamples] bounds the memory of a set without a rep target:
 * the default is 10 minutes at 1 kHz, and samples after that are not kept.
 */
class SampleBuffer(val samplePeriodUs: Long = EMG_SAMPLE_PERIOD_US, private val maxSamples: Int = MAX_SAMPLES) {
    private var times = LongArray(INITIAL_CAPACITY)
    private var values = FloatArray(INITIAL_CAPACITY)

    var size = 0
        private set

    fun add(timeUs: Long, value: Float) {
        if (size >= maxSamples || (size > 0 && timeUs < times[size - 1])) return
        if (size == times.size) {
            times = times.copyOf(size * 2)
            values = values.copyOf(size * 2)
        }
        times[size] = timeUs
        values[size] = value
        size++
    }

    fun timeUs(index: Int): Long = times[index]
    fun value(index: Int): Float = values[index]

    companion object {
        /** EMG Data: 1 kHz (GETMS_EMG_SAMPLE_RATE_HZ). */
        const val EMG_SAMPLE_PERIOD_US = 1_000L
        const val MAX_SAMPLES = 600_000
        private const val INITIAL_CAPACITY = 8_192
    }
}

/** Point-by-point mean and SD of time-normalised curves over [count] repetitions. */
data class EnsembleCurve(val mean: List<Double>, val sd: List<Double>, val count: Int)

object Curves {
    /**
     * Ensemble of curves of the same length; null when there is none. SD is the sample standard
     * deviation (n − 1), and 0 for a single curve such as the reference curl.
     */
    fun ensemble(curves: List<DoubleArray>): EnsembleCurve? {
        val n = curves.size
        if (n == 0) return null
        val points = curves.minOf { it.size }
        val mean = List(points) { k -> curves.sumOf { it[k] } / n }
        val sd = List(points) { k ->
            if (n < 2) 0.0 else sqrt(curves.sumOf { (it[k] - mean[k]) * (it[k] - mean[k]) } / (n - 1))
        }
        return EnsembleCurve(mean, sd, n)
    }

    /**
     * One mean curve over the repetitions of several ensembles (the sets of a session): their
     * means weighted by [EnsembleCurve.count]. Null when there is none.
     */
    fun pooledMean(curves: List<EnsembleCurve>): List<Double>? {
        val used = curves.filter { it.mean.isNotEmpty() }
        if (used.isEmpty()) return null
        val points = used.minOf { it.mean.size }
        // A stored curve always comes from at least one rep, also when its count was not kept.
        val weights = used.map { it.count.coerceAtLeast(1) }
        return List(points) { k -> used.indices.sumOf { used[it].mean[k] * weights[it] } / weights.sum() }
    }

    /** Top of a chart axis: the next round value (1, 1.5, 2, 2.5, 3, 4, 5, 7.5 × 10ⁿ) at or above [max]. */
    fun axisMax(max: Double): Double {
        if (!(max > 0.0)) return 1.0
        val magnitude = 10.0.pow(floor(log10(max)))
        return AXIS_STEPS.map { it * magnitude }.firstOrNull { it >= max - 1e-9 } ?: (10.0 * magnitude)
    }

    /** One spoken sentence for a curve, e.g. "Left arm (today): peak 62 % MVC at 48% of the movement". */
    fun describe(label: String, values: List<Double>, unit: String): String? {
        if (values.isEmpty()) return null
        val peak = values.indices.maxBy { values[it] }
        val at = if (values.size > 1) (peak * 100.0 / (values.size - 1)).roundToInt() else 0
        return "$label: peak ${values[peak].roundToInt()} $unit at $at% of the movement"
    }

    private val AXIS_STEPS = listOf(1.0, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0, 7.5, 10.0)
}

internal fun sampleSd(values: List<Double>): Double {
    if (values.size < 2) return 0.0
    val mean = values.average()
    return sqrt(values.sumOf { (it - mean) * (it - mean) } / (values.size - 1))
}

/** Coefficient of variation (SD / mean); 0 for fewer than two values or a mean that is not positive. */
internal fun coefficientOfVariation(values: List<Double>): Double {
    if (values.size < 2) return 0.0
    val mean = values.average()
    return if (mean > 0.0) sampleSd(values) / mean else 0.0
}

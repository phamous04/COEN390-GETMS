package com.example.app.data.analysis

/** One arm's calibration from the Status characteristic in READY, in mV. */
data class ArmCalibration(val baselineMv: Int, val mvcMv: Int) {
    /** The firmware only finishes a calibration whose MVC is above the resting baseline. */
    val valid: Boolean get() = mvcMv > baselineMv
}

/**
 * Muscle activation from the EMG envelope (MyoWare ENV, channel A):
 *
 *     %MVC(t) = clamp((env − baseline) / (mvc − baseline) × 100, 0, 150)
 *
 * smoothed with a [SMOOTHING_WINDOW_US] moving average. The window is centred on each sample
 * (± 50 ms), so the curve is not delayed against the Rep Event times; it is taken by time, so a
 * lost packet narrows the average instead of shifting it.
 */
object Activation {
    const val MAX_PERCENT = 150.0
    const val SMOOTHING_WINDOW_US = 100_000L

    /** A rep is only resampled when at least this share of its EMG samples was received. */
    const val MIN_COVERAGE = 0.8

    /** Unsmoothed % MVC of one envelope value. [calibration] must be [ArmCalibration.valid]. */
    fun percentMvc(envMv: Double, calibration: ArmCalibration): Double =
        ((envMv - calibration.baselineMv) / (calibration.mvcMv - calibration.baselineMv) * 100.0)
            .coerceIn(0.0, MAX_PERCENT)

    /** The smoothed activation of a whole set; null without samples or a usable calibration. */
    fun series(emg: SampleBuffer, calibration: ArmCalibration): ActivationSeries? {
        val n = emg.size
        if (n == 0 || !calibration.valid) return null
        val times = LongArray(n) { emg.timeUs(it) }
        val sums = DoubleArray(n + 1)
        for (i in 0 until n) sums[i + 1] = sums[i] + percentMvc(emg.value(i).toDouble(), calibration)
        val half = SMOOTHING_WINDOW_US / 2
        val smoothed = DoubleArray(n)
        var from = 0
        var until = 0
        for (i in 0 until n) {
            while (times[from] < times[i] - half) from++
            while (until < n && times[until] <= times[i] + half) until++
            smoothed[i] = (sums[until] - sums[from]) / (until - from)
        }
        return ActivationSeries(times, smoothed, emg.samplePeriodUs)
    }
}

/** Smoothed % MVC at the times of the received EMG samples (µs since START, ascending). */
class ActivationSeries internal constructor(
    private val timesUs: LongArray,
    private val percent: DoubleArray,
    private val samplePeriodUs: Long,
) {
    /** Linear interpolation at [timeUs]; before the first or after the last sample, that sample. */
    fun at(timeUs: Long): Double {
        val next = firstAtOrAfter(timeUs)
        if (next == 0) return percent[0]
        if (next == timesUs.size) return percent[next - 1]
        val t0 = timesUs[next - 1]
        val t1 = timesUs[next]
        if (t1 == t0) return percent[next]
        return percent[next - 1] + (timeUs - t0).toDouble() / (t1 - t0) * (percent[next] - percent[next - 1])
    }

    /** Share (0–1) of the samples expected between [startUs] and [endUs] that were received. */
    fun coverage(startUs: Long, endUs: Long): Double {
        if (endUs < startUs) return 0.0
        val received = firstAtOrAfter(endUs + 1) - firstAtOrAfter(startUs)
        val expected = (endUs - startUs) / samplePeriodUs + 1
        return (received.toDouble() / expected).coerceAtMost(1.0)
    }

    /**
     * One rep on a 0–100 % time base: the Rep Event's slice from start_ms to start_ms +
     * duration_ms (ms since START, as the EMG t0_us / 1000) at [CURVE_POINTS] evenly spaced times.
     * Null when too much of the rep's EMG is missing ([Activation.MIN_COVERAGE]), e.g. a rep
     * recovered with GET_REPS after a disconnect.
     */
    fun repCurve(startMs: Long, durationMs: Int): DoubleArray? {
        if (durationMs <= 0) return null
        val startUs = startMs * 1_000
        val lengthUs = durationMs * 1_000L
        if (coverage(startUs, startUs + lengthUs) < Activation.MIN_COVERAGE) return null
        return DoubleArray(CURVE_POINTS) { k -> at(startUs + lengthUs * k / (CURVE_POINTS - 1)) }
    }

    private fun firstAtOrAfter(timeUs: Long): Int {
        var low = 0
        var high = timesUs.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (timesUs[mid] < timeUs) low = mid + 1 else high = mid
        }
        return low
    }
}

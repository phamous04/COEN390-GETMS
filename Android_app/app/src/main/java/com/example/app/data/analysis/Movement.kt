package com.example.app.data.analysis

import kotlin.math.abs

/** One counted rep as the firmware measured it (Rep Event), in display units. */
data class RepMeasure(
    val repIndex: Int,
    /** ms since the START of its set. */
    val startMs: Long,
    val durationMs: Int,
    val romDeg: Double,
    /** Mean % MVC over the rep, as computed by the firmware. */
    val meanActivationPct: Double,
    val twistDeg: Int,
    val swingDeg: Int,
    val planeDeg: Int,
    /** GETMS_REP_F_CLEAN: the rep passed the firmware's form check. */
    val clean: Boolean,
)

/**
 * How steady the movement was, 0–100 (100 = no compensation and identical reps). A movement
 * quality index built from the firmware's measurements; not a recovery score or a diagnosis.
 * The parts it is made of are kept so a clinician can see where points were lost.
 */
data class Stability(
    val score: Double,
    /** Form penalties, 0–1: the measured angle as a share of its limit, 1 at or above it. For a set, the mean over its reps. */
    val twistPenalty: Double,
    val swingPenalty: Double,
    val planePenalty: Double,
    /** Sets only: coefficient of variation (SD / mean) of the range of motion and of the duration across the reps. */
    val romCv: Double? = null,
    val durationCv: Double? = null,
    /** Sets only: clean reps / counted reps. */
    val cleanRatio: Double? = null,
)

/**
 * Stability score.
 *
 * **Form** (per rep). Each compensation is scaled by the limit the firmware's clean-rep check uses
 * (reband_config.h, FORM_MAX_*) and capped at 1:
 *
 *     twist / 30°,  swing / 15°,  plane / 25°
 *     form = 1 − (0.3 · twist + 0.4 · swing + 0.3 · plane)
 *
 * Upper-arm swing weighs most: using the shoulder or the body is the usual way to cheat a curl.
 * A rep's score is `100 · form`.
 *
 * **Set.** Three parts, each 0–1:
 *
 *     form         mean form of the reps                                          weight 0.5
 *     consistency  1 − (min(CV_rom / 0.25, 1) + min(CV_duration / 0.25, 1)) / 2   weight 0.3
 *     clean ratio  clean reps / reps                                              weight 0.2
 *     score = 100 · (0.5 · form + 0.3 · consistency + 0.2 · clean ratio)
 *
 * A CV of 25 % or more in range of motion or in duration counts as fully inconsistent. A set of
 * one rep has nothing to vary against, so its consistency is 1.
 */
object StabilityScore {
    const val TWIST_LIMIT_DEG = 30.0
    const val SWING_LIMIT_DEG = 15.0
    const val PLANE_LIMIT_DEG = 25.0

    const val TWIST_WEIGHT = 0.3
    const val SWING_WEIGHT = 0.4
    const val PLANE_WEIGHT = 0.3

    const val FORM_WEIGHT = 0.5
    const val CONSISTENCY_WEIGHT = 0.3
    const val CLEAN_WEIGHT = 0.2

    /** CV at which a measure counts as fully inconsistent. */
    const val CV_LIMIT = 0.25

    fun ofRep(rep: RepMeasure): Stability {
        val twist = penalty(rep.twistDeg, TWIST_LIMIT_DEG)
        val swing = penalty(rep.swingDeg, SWING_LIMIT_DEG)
        val plane = penalty(rep.planeDeg, PLANE_LIMIT_DEG)
        return Stability(100.0 * form(twist, swing, plane), twist, swing, plane)
    }

    fun ofSet(reps: List<RepMeasure>): Stability? {
        if (reps.isEmpty()) return null
        val twist = reps.map { penalty(it.twistDeg, TWIST_LIMIT_DEG) }.average()
        val swing = reps.map { penalty(it.swingDeg, SWING_LIMIT_DEG) }.average()
        val plane = reps.map { penalty(it.planeDeg, PLANE_LIMIT_DEG) }.average()
        val romCv = coefficientOfVariation(reps.map { it.romDeg })
        val durationCv = coefficientOfVariation(reps.map { it.durationMs.toDouble() })
        val consistency = 1.0 - ((romCv / CV_LIMIT).coerceAtMost(1.0) + (durationCv / CV_LIMIT).coerceAtMost(1.0)) / 2.0
        val cleanRatio = reps.count { it.clean }.toDouble() / reps.size
        val score = 100.0 *
            (FORM_WEIGHT * form(twist, swing, plane) + CONSISTENCY_WEIGHT * consistency + CLEAN_WEIGHT * cleanRatio)
        return Stability(score, twist, swing, plane, romCv, durationCv, cleanRatio)
    }

    /**
     * A whole session as one score: the sets' scores ([ofSet]) averaged by their rep count, so it
     * always lies between them. Null when no set has reps.
     */
    fun ofSession(sets: Collection<List<RepMeasure>>): Double? {
        val scored = sets.mapNotNull { reps -> ofSet(reps)?.let { it.score to reps.size } }
        if (scored.isEmpty()) return null
        return scored.sumOf { (score, reps) -> score * reps } / scored.sumOf { it.second }
    }

    /**
     * Where a set's score ([ofSet]) lost its points: the parts add up to `100 − score`. Used to
     * name the one thing that cost the most.
     */
    fun pointsLost(set: Stability): StabilityLoss {
        val consistency = ((set.romCv ?: 0.0) / CV_LIMIT).coerceAtMost(1.0) + ((set.durationCv ?: 0.0) / CV_LIMIT).coerceAtMost(1.0)
        return StabilityLoss(
            twist = 100.0 * FORM_WEIGHT * TWIST_WEIGHT * set.twistPenalty,
            swing = 100.0 * FORM_WEIGHT * SWING_WEIGHT * set.swingPenalty,
            plane = 100.0 * FORM_WEIGHT * PLANE_WEIGHT * set.planePenalty,
            consistency = 100.0 * CONSISTENCY_WEIGHT * consistency / 2.0,
            clean = 100.0 * CLEAN_WEIGHT * (1.0 - (set.cleanRatio ?: 1.0)),
        )
    }

    private fun penalty(deg: Int, limitDeg: Double): Double = (deg / limitDeg).coerceIn(0.0, 1.0)

    private fun form(twist: Double, swing: Double, plane: Double): Double =
        1.0 - (TWIST_WEIGHT * twist + SWING_WEIGHT * swing + PLANE_WEIGHT * plane)
}

/** Points (of 100) each part of a set's stability score cost ([StabilityScore.pointsLost]). */
data class StabilityLoss(
    val twist: Double,
    val swing: Double,
    val plane: Double,
    /** Uneven range of motion and duration from rep to rep. */
    val consistency: Double,
    /** Reps that did not pass the firmware's form check. */
    val clean: Double,
)

/** [meanDegPerS] is the mean angular velocity of the elbow, [tempoS] the time one rep takes. */
data class Velocity(val meanDegPerS: Double, val tempoS: Double)

/**
 * Velocity from the Rep Event alone. A rep goes up and comes back down through its range of
 * motion, so the elbow travels 2 · ROM in the rep's duration:
 *
 *     mean angular velocity = 2 · ROM / duration   (°/s)
 *
 * Peak velocity, a velocity curve and smoothness need the elbow angle over time, which the
 * wearable does not stream (IMU Data, 6e400002, is reserved in BLE_PROTOCOL.md).
 */
object VelocityMetrics {
    fun ofRep(rep: RepMeasure): Velocity? {
        if (rep.durationMs <= 0) return null
        val seconds = rep.durationMs / 1000.0
        return Velocity(2.0 * rep.romDeg / seconds, seconds)
    }

    /** Mean of the reps' velocities and of their durations. */
    fun ofSet(reps: List<RepMeasure>): Velocity? {
        val each = reps.mapNotNull(::ofRep)
        if (each.isEmpty()) return null
        return Velocity(each.map { it.meanDegPerS }.average(), each.map { it.tempoS }.average())
    }
}

/** A set mean in the first set and in a later one. */
data class Change(val first: Double, val later: Double) {
    /** Change relative to the first set, in percent; null when the first value is 0. */
    val percent: Double? get() = if (abs(first) > 1e-9) (later - first) / first * 100.0 else null
}

/**
 * Set 2 against set 1, from the Rep Events: mean range of motion, mean rep duration and mean
 * muscle activation (% MVC). A hint for the clinician, not a measurement of fatigue.
 */
data class FatigueHint(val rom: Change, val durationS: Change, val activation: Change) {
    /**
     * The changes that usually come with a tiring muscle, when they reach
     * [Fatigue.THRESHOLD_PERCENT]: a smaller range, slower reps, and more activation for the
     * same movement.
     */
    val signs: List<String>
        get() = buildList {
            if (smallerRange) add("smaller range of motion")
            if (slowerReps) add("slower reps")
            if (moreActivation) add("more muscle activation")
        }

    val smallerRange: Boolean get() = (rom.percent ?: 0.0) <= -Fatigue.THRESHOLD_PERCENT
    val slowerReps: Boolean get() = (durationS.percent ?: 0.0) >= Fatigue.THRESHOLD_PERCENT
    val moreActivation: Boolean get() = (activation.percent ?: 0.0) >= Fatigue.THRESHOLD_PERCENT
}

object Fatigue {
    /** A change of at least this many percent is listed in [FatigueHint.signs]. */
    const val THRESHOLD_PERCENT = 10.0

    /** Null unless both sets have counted reps. */
    fun between(first: List<RepMeasure>, later: List<RepMeasure>): FatigueHint? {
        if (first.isEmpty() || later.isEmpty()) return null
        fun change(value: (RepMeasure) -> Double) = Change(first.map(value).average(), later.map(value).average())
        return FatigueHint(
            rom = change { it.romDeg },
            durationS = change { it.durationMs / 1000.0 },
            activation = change { it.meanActivationPct },
        )
    }
}

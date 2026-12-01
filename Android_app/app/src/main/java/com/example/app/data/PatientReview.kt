package com.example.app.data

import com.example.app.ble.RepFlags
import com.example.app.data.analysis.AnalysisJson
import com.example.app.data.analysis.Curves
import com.example.app.data.analysis.Fatigue
import com.example.app.data.analysis.RepMeasure
import com.example.app.data.analysis.StabilityLoss
import com.example.app.data.analysis.StabilityScore
import com.example.app.data.local.InterruptionReason
import com.example.app.data.local.SessionStatus
import com.example.app.data.local.SessionWithReps
import com.example.app.data.local.SetType
import com.example.app.data.local.toMeasure
import java.util.Locale
import kotlin.math.roundToInt

/**
 * One saved session in the patient's words: what the review screen shows instead of the technical
 * session details. Built only from the stored Rep Events and set analyses, with the same
 * aggregation as [SessionMetrics] (the mean over all counted reps of every set). These are
 * measurements put plainly, not a recovery score or a diagnosis.
 *
 * Pure, so the numbers and the wording are unit-tested.
 */
data class PatientReview(
    val status: String,
    /** Reps the wearable counted, over all sets. */
    val repCount: Int,
    /** The plan's reps, or sets × the wearable's set length; null when the sets had no rep target. */
    val repsPlanned: Int?,
    val setsCompleted: Int,
    val setsPlanned: Int,
    val interruptionReason: String?,
    /** The three cards. Null when no rep details are stored for the exercising arm. */
    val range: RangeReview?,
    val pace: PaceReview?,
    val stability: StabilityReview?,
    /** Null without a healthy-arm curve (sessions saved before the analysis existed) or without today's. */
    val effort: EffortReview?,
    /** Null unless set 1 and set 2 both have stored reps. */
    val sets: SetComparison?,
) {
    val headline: String get() = if (repCount > 0) "Great work!" else "No reps this time"

    /** "10 / 10 reps · 2 sets". */
    val repsLine: String get() = listOfNotNull(repsText(" / "), setsText).joinToString(" · ")

    /** [repsLine] for a screen reader. */
    val repsSpoken: String get() = listOfNotNull(repsText(" of "), setsText).joinToString(", ")

    /** What was kept of a session that ended early; null for any other session. */
    val interruptionNote: String?
        get() {
            if (status != SessionStatus.INTERRUPTED) return null
            val cause = when (interruptionReason) {
                InterruptionReason.DISCONNECTED -> "the wearable disconnected"
                InterruptionReason.APP_CLOSED -> "the app was closed"
                else -> "the session stopped early"
            }
            return if (repCount > 0) "We saved $repCount ${plural(repCount, "rep")} before $cause." else "No reps were counted before $cause."
        }

    private fun repsText(separator: String): String =
        repsPlanned?.let { "$repCount$separator$it ${plural(it, "rep")}" } ?: "$repCount ${plural(repCount, "rep")}"

    private val setsText: String?
        get() = when {
            setsCompleted <= 0 -> null
            setsCompleted >= setsPlanned -> "$setsCompleted ${plural(setsCompleted, "set")}"
            else -> "$setsCompleted of $setsPlanned sets"
        }

    companion object {
        /** The mean rep is "a bit fast" or "a bit slow" when it differs from the reference curl by more than this share. */
        const val PACE_TOLERANCE = 0.25

        /** From this stability score on, the arm "stayed steady". */
        const val STEADY_SCORE = 80

        /** The part of the stability score that cost the most is named once it cost this many points. */
        const val ISSUE_MIN_POINTS = 10.0

        /** [previous] is the session to compare the range with ([previousOf]), if there is one. */
        fun of(data: SessionWithReps, previous: SessionWithReps? = null): PatientReview {
            val s = data.session
            val reference = data.referenceRep
            val summary = SessionMetrics.summarize(data.exerciseReps)
            val sets = data.exerciseSets.mapValues { (_, reps) -> reps.map { it.toMeasure() } }
            return PatientReview(
                status = s.status,
                repCount = s.repCount,
                repsPlanned = s.plannedReps ?: (s.targetReps * s.setsPlanned).takeIf { it > 0 },
                setsCompleted = s.setsCompleted,
                setsPlanned = s.setsPlanned,
                interruptionReason = s.interruptionReason,
                range = summary.meanRomDeg?.let { mean ->
                    RangeReview(
                        meanDeg = mean,
                        healthyDeg = reference?.romX10?.div(10.0),
                        previousDeg = previous?.let { SessionMetrics.summarize(it.exerciseReps).meanRomDeg },
                    )
                },
                pace = summary.meanDurationS?.let { PaceReview(it, reference?.durationMs?.div(1000.0)) },
                stability = stability(sets.values),
                effort = effort(data),
                sets = comparison(sets),
            )
        }

        /**
         * The session to compare [sessionId] with: the latest earlier one in [history] with the
         * same exercise and exercising arm that has stored reps. Null when there is none.
         */
        fun previousOf(history: List<SessionWithReps>, sessionId: String): SessionWithReps? {
            val current = history.firstOrNull { it.session.id == sessionId } ?: return null
            return history
                .filter {
                    it.session.exerciseType == current.session.exerciseType &&
                        it.session.exercisingArm == current.session.exercisingArm &&
                        started(it) < started(current) &&
                        it.exerciseReps.isNotEmpty()
                }
                .maxByOrNull { started(it) }
        }

        private fun started(data: SessionWithReps): Long = data.session.startedAtMillis ?: data.session.createdAtMillis

        /**
         * The session's score ([StabilityScore.ofSession]) is the sets' scores averaged by their
         * rep count. The points lost are averaged the same way.
         */
        private fun stability(sets: Collection<List<RepMeasure>>): StabilityReview? {
            val score = StabilityScore.ofSession(sets) ?: return null
            val scored = sets.mapNotNull { reps -> StabilityScore.ofSet(reps)?.let { it to reps.size } }
            val reps = scored.sumOf { it.second }
            val lost = FormIssue.entries.associateWith { issue ->
                scored.sumOf { (set, n) -> issue.points(StabilityScore.pointsLost(set)) * n } / reps
            }
            val worst = lost.maxBy { it.value }
            return StabilityReview(score.roundToInt(), worst.key.takeIf { worst.value >= ISSUE_MIN_POINTS })
        }

        private fun effort(data: SessionWithReps): EffortReview? {
            val healthy = data.analysis(SetType.REFERENCE)?.activation?.mean?.takeIf { it.size >= 2 } ?: return null
            val today = Curves.pooledMean(
                data.analyses.filter { it.setType == SetType.EXERCISE }.mapNotNull { AnalysisJson.decode(it.json)?.activation },
            )?.takeIf { it.size >= 2 } ?: return null
            return EffortReview(today, healthy)
        }

        private fun comparison(sets: Map<Int, List<RepMeasure>>): SetComparison? {
            val first = sets[1].orEmpty()
            val second = sets[2].orEmpty()
            val hint = Fatigue.between(first, second) ?: return null
            return SetComparison(
                first = setReview(first) ?: return null,
                second = setReview(second) ?: return null,
                tiredSigns = buildList {
                    if (hint.smallerRange) add("a smaller range")
                    if (hint.slowerReps) add("slower reps")
                    if (hint.moreActivation) add("more muscle effort")
                },
            )
        }

        private fun setReview(reps: List<RepMeasure>): SetReview? {
            val stability = StabilityScore.ofSet(reps) ?: return null
            return SetReview(
                reps = reps.size,
                rangeDeg = reps.map { it.romDeg }.average(),
                paceS = reps.map { it.durationMs / 1000.0 }.average(),
                stability = stability.score.roundToInt(),
            )
        }
    }
}

/** How far the exercising arm curled: the mean range of motion of the counted reps, in degrees. */
data class RangeReview(
    val meanDeg: Double,
    /** Range of the healthy arm's reference curl; null when it is not stored. */
    val healthyDeg: Double?,
    /** Mean range of the previous session with this arm; null when there is none. */
    val previousDeg: Double?,
) {
    val percentOfHealthy: Int? get() = healthyDeg?.takeIf { it > 0.0 }?.let { (meanDeg / it * 100.0).roundToInt() }

    /** Whole degrees more (+) or less (−) than the previous session, as the two values are shown. */
    val changeDeg: Int? get() = previousDeg?.let { meanDeg.roundToInt() - it.roundToInt() }

    val value: String get() = "${meanDeg.roundToInt()}°"

    val sentence: String
        get() = "You curled $value on average" + (percentOfHealthy?.let { " — $it% of your healthy arm." } ?: ".")

    /** "↑ 6° since last session". */
    val trend: String?
        get() = changeDeg?.let {
            when {
                it > 0 -> "↑ $it° since last session"
                it < 0 -> "↓ ${-it}° since last session"
                else -> "Same as last session"
            }
        }

    /** The whole card for a screen reader, without the arrow. */
    val spoken: String
        get() = listOfNotNull(
            "Range. $sentence",
            changeDeg?.let {
                when {
                    it > 0 -> "$it degrees more than last session."
                    it < 0 -> "${-it} degrees less than last session."
                    else -> "Same as last session."
                }
            },
        ).joinToString(" ")
}

enum class Pace { STEADY, FAST, SLOW }

/** How long one rep took on average, against the healthy arm's reference curl. */
data class PaceReview(
    val meanS: Double,
    /** Duration of the reference curl; null when it is not stored. */
    val healthyS: Double?,
) {
    /** Null without a reference curl to compare with. */
    val pace: Pace?
        get() {
            val ratio = healthyS?.takeIf { it > 0.0 }?.let { meanS / it } ?: return null
            return when {
                ratio < 1.0 - PatientReview.PACE_TOLERANCE -> Pace.FAST
                ratio > 1.0 + PatientReview.PACE_TOLERANCE -> Pace.SLOW
                else -> Pace.STEADY
            }
        }

    val value: String get() = seconds(meanS)

    val sentence: String
        get() = when (pace) {
            Pace.STEADY -> "Steady pace — about the same as your healthy arm's curl."
            Pace.FAST -> "A bit fast — your healthy arm's curl was slower. Try slowing down."
            Pace.SLOW -> "A bit slow — your healthy arm's curl was quicker."
            null -> "Your average time for one curl."
        }

    val spoken: String get() = "Speed. $value per rep. $sentence"
}

/** The part of the stability score that cost the most points, with what to try next time. */
enum class FormIssue(val advice: String, internal val points: (StabilityLoss) -> Double) {
    SWING("Try not to swing your upper arm.", { it.swing }),
    TWIST("Try not to twist your forearm.", { it.twist }),
    SIDEWAYS("Try to curl straight up, not out to the side.", { it.plane }),
    UNEVEN("Try to make every curl the same size and speed.", { it.consistency });

    companion object {
        /** What the wearable's form check flagged in one rep; null when it flagged nothing. */
        fun ofFlags(flags: Int): FormIssue? = when {
            flags and RepFlags.NOT_CLEAN_SWING != 0 -> SWING
            flags and RepFlags.NOT_CLEAN_TWIST != 0 -> TWIST
            flags and RepFlags.NOT_CLEAN_PLANE != 0 -> SIDEWAYS
            else -> null
        }
    }
}

/** [score] is 0–100; [issue] is named only when one part cost [PatientReview.ISSUE_MIN_POINTS] or more. */
data class StabilityReview(val score: Int, val issue: FormIssue?) {
    val value: String get() = "$score/100"

    val sentence: String
        get() = issue?.advice ?: if (score >= PatientReview.STEADY_SCORE) "Your arm stayed steady." else "Mostly steady."

    val spoken: String get() = "Stability. $score out of 100. $sentence"
}

/**
 * Muscle effort over the curl, as a share of each arm's own hardest squeeze: [today] is the mean
 * curve of every exercising-arm rep with complete EMG, [healthy] the reference curl.
 */
data class EffortReview(val today: List<Double>, val healthy: List<Double>) {
    val todayMean: Int get() = today.average().roundToInt()
    val healthyMean: Int get() = healthy.average().roundToInt()

    /** [exercisingArm] is "left" / "right". */
    fun sentence(exercisingArm: String): String =
        "On average your $exercisingArm arm used $todayMean% of its hardest squeeze, and your healthy arm $healthyMean%."
}

data class SetReview(val reps: Int, val rangeDeg: Double, val paceS: Double, val stability: Int) {
    val range: String get() = "${rangeDeg.roundToInt()}°"
    val pace: String get() = seconds(paceS)
    val stabilityText: String get() = "$stability/100"
}

/** Set 2 next to set 1. [tiredSigns] are the changes of [Fatigue] that reached its threshold. */
data class SetComparison(val first: SetReview, val second: SetReview, val tiredSigns: List<String>) {
    val hint: String?
        get() = if (tiredSigns.isEmpty()) null else {
            "Set 2 had ${joinWords(tiredSigns)} than set 1. That can happen when your arm gets tired. It is a hint only, not a diagnosis."
        }
}

private fun plural(count: Int, word: String): String = if (count == 1) word else "${word}s"

private fun seconds(value: Double): String = String.format(Locale.getDefault(), "%.1f s", value)

/** "a", "a and b", "a, b and c". */
private fun joinWords(words: List<String>): String =
    if (words.size <= 1) words.joinToString() else words.dropLast(1).joinToString(", ") + " and " + words.last()

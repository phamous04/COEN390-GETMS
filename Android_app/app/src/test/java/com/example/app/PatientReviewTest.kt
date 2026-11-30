package com.example.app

import com.example.app.ble.RepFlags
import com.example.app.data.FormIssue
import com.example.app.data.Pace
import com.example.app.data.PaceReview
import com.example.app.data.PatientReview
import com.example.app.data.RangeReview
import com.example.app.data.analysis.AnalysisJson
import com.example.app.data.analysis.CURVE_POINTS
import com.example.app.data.analysis.Curves
import com.example.app.data.analysis.EnsembleCurve
import com.example.app.data.analysis.SetAnalysis
import com.example.app.data.analysis.StabilityScore
import com.example.app.data.local.ExerciseRepEntity
import com.example.app.data.local.ExerciseSessionEntity
import com.example.app.data.local.ExerciseSetAnalysisEntity
import com.example.app.data.local.InterruptionReason
import com.example.app.data.local.SessionStatus
import com.example.app.data.local.SessionWithReps
import com.example.app.data.local.SetType
import com.example.app.data.local.toMeasure
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * What the patient review says about a session. The rep values are test inputs chosen so the
 * expected numbers can be worked out by hand; nothing here is shown in the app.
 */
class PatientReviewTest {
    private lateinit var locale: Locale

    /** "2.4 s" is written with the phone's decimal separator. */
    @Before
    fun useDotAsDecimalSeparator() {
        locale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun restoreLocale() = Locale.setDefault(locale)

    private fun session(
        id: String = "s1",
        status: String = SessionStatus.COMPLETED,
        startedAt: Long = 5_000,
        arm: String = "right",
        repCount: Int = 10,
        targetReps: Int = 5,
        setsPlanned: Int = 2,
        setsCompleted: Int = 2,
        reason: String? = null,
    ) = ExerciseSessionEntity(
        id = id,
        patientId = "p1",
        exercisingArm = arm,
        referenceArm = if (arm == "right") "left" else "right",
        status = status,
        createdAtMillis = startedAt,
        startedAtMillis = startedAt,
        repCount = repCount,
        targetReps = targetReps,
        setsPlanned = setsPlanned,
        setsCompleted = setsCompleted,
        interruptionReason = reason,
        updatedAtMillis = 0,
    )

    private fun rep(
        set: Int,
        index: Int,
        romDeg: Int = 118,
        durationMs: Int = 2_400,
        twist: Int = 0,
        swing: Int = 0,
        plane: Int = 0,
        type: String = SetType.EXERCISE,
        sessionId: String = "s1",
        flags: Int = RepFlags.CLEAN,
    ) = ExerciseRepEntity(
        sessionId = sessionId,
        setType = type,
        setIndex = set,
        repIndex = index,
        startMs = (index - 1) * 3_000L,
        durationMs = durationMs,
        romX10 = romDeg * 10,
        peakActivationX10 = 500,
        meanActivationX10 = 400,
        twistDeg = twist,
        swingDeg = swing,
        planeDeg = plane,
        flags = flags,
    )

    /** The healthy arm's curl: 128° in 2.6 s. */
    private val reference = rep(1, 1, romDeg = 128, durationMs = 2_600, type = SetType.REFERENCE)

    private fun set(index: Int, count: Int = 5, make: (Int) -> ExerciseRepEntity = { rep(index, it) }) = List(count) { make(it + 1) }

    private fun analysis(type: String, setIndex: Int, level: Double, reps: Int) = ExerciseSetAnalysisEntity(
        "s1",
        type,
        setIndex,
        AnalysisJson.encode(
            SetAnalysis(
                repCount = reps,
                activation = EnsembleCurve(List(CURVE_POINTS) { level }, List(CURVE_POINTS) { 0.0 }, reps),
                stability = null,
                velocity = null,
                reps = emptyList(),
            ),
        ),
    )

    @Test
    fun fullSessionIsSummedUpInPlainWords() {
        val data = SessionWithReps(session(), listOf(reference) + set(1) + set(2))
        val earlier = SessionWithReps(session("s0", startedAt = 1_000), set(1) { rep(1, it, romDeg = 112, sessionId = "s0") })
        val review = PatientReview.of(data, earlier)

        assertEquals("Great work!", review.headline)
        assertEquals("10 / 10 reps · 2 sets", review.repsLine)
        assertEquals("10 of 10 reps, 2 sets", review.repsSpoken)
        assertNull(review.interruptionNote)

        val range = review.range!!
        assertEquals("118°", range.value)
        assertEquals(92, range.percentOfHealthy) // 118 / 128
        assertEquals("You curled 118° on average — 92% of your healthy arm.", range.sentence)
        assertEquals("↑ 6° since last session", range.trend)
        assertTrue(range.spoken.endsWith("6 degrees more than last session."))

        val pace = review.pace!!
        assertEquals("2.4 s", pace.value)
        assertEquals(Pace.STEADY, pace.pace) // 2.4 s against the reference curl's 2.6 s
        assertTrue(pace.sentence.startsWith("Steady pace"))

        val stability = review.stability!!
        assertEquals("100/100", stability.value)
        assertNull(stability.issue)
        assertEquals("Your arm stayed steady.", stability.sentence)

        // No stored curves (a session saved before the analysis existed): no chart.
        assertNull(review.effort)
    }

    @Test
    fun rangeWithoutReferenceOrGainStillReads() {
        assertEquals("You curled 118° on average.", RangeReview(118.0, healthyDeg = null, previousDeg = null).sentence)
        assertNull(RangeReview(118.0, healthyDeg = null, previousDeg = null).trend)
        // Compared as the two values are shown: 118° against 122°.
        assertEquals("↓ 4° since last session", RangeReview(118.0, 128.0, previousDeg = 121.6).trend)
        assertEquals("Same as last session", RangeReview(118.2, 128.0, previousDeg = 117.8).trend)
    }

    @Test
    fun paceIsJudgedAgainstTheReferenceCurl() {
        val fast = PaceReview(meanS = 1.5, healthyS = 2.6)
        assertEquals(Pace.FAST, fast.pace)
        assertTrue(fast.sentence.startsWith("A bit fast"))
        val slow = PaceReview(meanS = 3.5, healthyS = 2.6)
        assertEquals(Pace.SLOW, slow.pace)
        assertTrue(slow.sentence.startsWith("A bit slow"))
        // Up to a quarter faster or slower still counts as steady.
        assertEquals(Pace.STEADY, PaceReview(meanS = 3.0, healthyS = 4.0).pace)
        assertEquals(Pace.STEADY, PaceReview(meanS = 5.0, healthyS = 4.0).pace)
        // Without a reference curl there is nothing to judge against.
        assertNull(PaceReview(meanS = 2.4, healthyS = null).pace)
        assertEquals("Your average time for one curl.", PaceReview(meanS = 2.4, healthyS = null).sentence)
    }

    @Test
    fun stabilityNamesWhatCostTheMostPoints() {
        fun review(reps: List<ExerciseRepEntity>) = PatientReview.of(SessionWithReps(session(), reps)).stability!!

        // 9° of swing is 0.6 of its limit: 0.5 × 0.4 × 0.6 = 12 points.
        val swinging = review(set(1) { rep(1, it, swing = 9) })
        assertEquals(88, swinging.score)
        assertEquals(FormIssue.SWING, swinging.issue)
        assertEquals("Try not to swing your upper arm.", swinging.sentence)

        // 6° of twist costs 3 points: too little to name.
        val slightTwist = review(set(1) { rep(1, it, twist = 6) })
        assertEquals(97, slightTwist.score)
        assertNull(slightTwist.issue)
        assertEquals("Your arm stayed steady.", slightTwist.sentence)

        // Range 80–120° from rep to rep is a CV of 20 %: 12 points of consistency.
        val ranges = listOf(80, 120, 80, 120, 100)
        val uneven = review(set(1) { rep(1, it, romDeg = ranges[it - 1]) })
        assertEquals(88, uneven.score)
        assertEquals(FormIssue.UNEVEN, uneven.issue)

        // The session's score is the sets' scores averaged by their reps: 100 and 84 give 92,
        // and the 16 points set 2 lost to swing are 8 over the session.
        val twoSets = PatientReview.of(SessionWithReps(session(), set(1) + set(2) { rep(2, it, swing = 12) }))
        assertEquals(92, twoSets.stability!!.score)
        assertNull(twoSets.stability!!.issue)
        assertEquals(100, twoSets.sets!!.first.stability)
        assertEquals(84, twoSets.sets!!.second.stability)
    }

    @Test
    fun pointsLostAddUpToWhatTheScoreIsMissing() {
        val reps = listOf(
            rep(1, 1, romDeg = 110, twist = 15, swing = 6),
            rep(1, 2, romDeg = 95, durationMs = 2_900, plane = 5),
            rep(1, 3, romDeg = 120, swing = 16, flags = RepFlags.NOT_CLEAN_SWING),
        ).map { it.toMeasure() }
        val score = StabilityScore.ofSet(reps)!!
        val lost = StabilityScore.pointsLost(score)
        assertEquals(100.0 - score.score, lost.twist + lost.swing + lost.plane + lost.consistency + lost.clean, 1e-9)
        assertEquals(100.0 * 0.2 / 3, lost.clean, 1e-9) // one of three reps failed the form check
    }

    @Test
    fun interruptedSessionSaysWhatWasSaved() {
        fun review(repCount: Int, setsCompleted: Int, reason: String?) = PatientReview.of(
            SessionWithReps(
                session(status = SessionStatus.INTERRUPTED, repCount = repCount, setsCompleted = setsCompleted, reason = reason),
                emptyList(),
            ),
        )

        val disconnected = review(7, 1, InterruptionReason.DISCONNECTED)
        assertEquals("We saved 7 reps before the wearable disconnected.", disconnected.interruptionNote)
        assertEquals("7 / 10 reps · 1 of 2 sets", disconnected.repsLine)
        assertEquals("Great work!", disconnected.headline)

        assertEquals("We saved 1 rep before the app was closed.", review(1, 0, InterruptionReason.APP_CLOSED).interruptionNote)

        val nothing = review(0, 0, "Wearable error: sensor fault")
        assertEquals("No reps were counted before the session stopped early.", nothing.interruptionNote)
        assertEquals("No reps this time", nothing.headline)
        assertEquals("0 / 10 reps", nothing.repsLine)

        // A session without a rep target, from before sets existed.
        val old = PatientReview.of(SessionWithReps(session(repCount = 8, targetReps = 0, setsPlanned = 1, setsCompleted = 1), emptyList()))
        assertEquals("8 reps · 1 set", old.repsLine)
        assertNull(old.interruptionNote)
    }

    @Test
    fun effortChartNeedsTodayAndTheHealthyArm() {
        val reps = listOf(reference) + set(1) + set(2)
        // Set 1: four reps at 40 %; set 2: one rep with complete EMG at 50 %. Over all five: 42 %.
        val sets = listOf(analysis(SetType.EXERCISE, 1, 40.0, reps = 4), analysis(SetType.EXERCISE, 2, 50.0, reps = 1))
        val healthy = analysis(SetType.REFERENCE, 1, 30.0, reps = 1)

        val effort = PatientReview.of(SessionWithReps(session(), reps, sets + healthy)).effort!!
        assertEquals(CURVE_POINTS, effort.today.size)
        assertEquals(42.0, effort.today[50], 1e-9)
        assertEquals(30.0, effort.healthy[50], 1e-9)
        assertEquals("On average your right arm used 42% of its hardest squeeze, and your healthy arm 30%.", effort.sentence("right"))

        assertNull(PatientReview.of(SessionWithReps(session(), reps, sets)).effort)
        assertNull(PatientReview.of(SessionWithReps(session(), reps, listOf(healthy))).effort)
        assertNull(Curves.pooledMean(emptyList()))
    }

    @Test
    fun setTwoIsShownNextToSetOne() {
        val first = set(1) { rep(1, it, romDeg = 120, durationMs = 2_000) }
        // 17 % less range and 25 % slower than set 1.
        val second = set(2) { rep(2, it, romDeg = 100, durationMs = 2_500) }
        val sets = PatientReview.of(SessionWithReps(session(), first + second)).sets!!
        assertEquals(5, sets.first.reps)
        assertEquals("120°", sets.first.range)
        assertEquals("100°", sets.second.range)
        assertEquals("2.0 s", sets.first.pace)
        assertEquals("2.5 s", sets.second.pace)
        assertEquals(
            "Set 2 had a smaller range and slower reps than set 1. That can happen when your arm gets tired. " +
                "It is a hint only, not a diagnosis.",
            sets.hint,
        )

        // Two alike sets: the comparison, but no hint.
        val alike = PatientReview.of(SessionWithReps(session(), set(1) + set(2))).sets
        assertNotNull(alike)
        assertNull(alike!!.hint)
        // The session ended after set 1.
        assertNull(PatientReview.of(SessionWithReps(session(), set(1))).sets)
    }

    @Test
    fun previousSessionIsTheLatestEarlierOneWithTheSameArm() {
        fun saved(id: String, startedAt: Long, arm: String = "right", reps: Boolean = true) = SessionWithReps(
            session(id, startedAt = startedAt, arm = arm),
            if (reps) set(1) { rep(1, it, sessionId = id) } else emptyList(),
        )
        val history = listOf(
            saved("later", 9_000),
            saved("current", 5_000),
            saved("no-reps", 4_500, reps = false),
            saved("other-arm", 4_000, arm = "left"),
            saved("before", 3_000),
            saved("first", 1_000),
        )
        assertEquals("before", PatientReview.previousOf(history, "current")!!.session.id)
        assertNull(PatientReview.previousOf(history, "first"))
        assertNull(PatientReview.previousOf(history, "missing"))
    }
}

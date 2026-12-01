package com.example.app.data

import com.example.app.data.local.RehabPlanEntity
import com.example.app.data.local.SessionWithReps
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.min

/** What a patient aims for in one calendar week. */
data class WeeklyGoal(
    val sessions: Int,
    val reps: Int,
    /** The clinician's plan it comes from; null for the app's own activity goal. */
    val plan: RehabPlanEntity? = null,
) {
    val prescribed: Boolean get() = plan != null

    companion object {
        /** The app's own activity goal, for patients without a plan. It is not a prescription. */
        val DEFAULT = WeeklyGoal(sessions = 3, reps = 30)

        fun of(plan: RehabPlanEntity) = WeeklyGoal(plan.sessionsPerWeek, plan.repsPerWeek, plan)
    }
}

/** One week against its own goal. */
data class WeekProgress(val weekStart: LocalDate, val totals: WeekTotals, val goal: WeeklyGoal) {
    /** Both parts of the goal are reached. */
    val achieved: Boolean get() = totals.completedSessions >= goal.sessions && totals.reps >= goal.reps

    /**
     * 0 to 1: sessions and repetitions count for half each, and doing more of one never makes up
     * for the other. It is 1 only when the goal is [achieved].
     */
    val fraction: Float get() = (share(totals.completedSessions, goal.sessions) + share(totals.reps, goal.reps)) / 2f

    /** Rounded down, so it only says 100 when the goal is achieved. */
    val percent: Int get() = if (achieved) 100 else min((fraction * 100).toInt(), 99)

    private fun share(done: Int, target: Int): Float = (done.toFloat() / target).coerceIn(0f, 1f)
}

/**
 * The current week, the streak and the weeks before. Nothing is counted and saved: it all comes
 * from the saved sessions and the dated plans, so it is the same after a restart or a new sign-in,
 * and a session can never be counted twice.
 */
data class GoalProgress(
    val week: WeekProgress,
    /**
     * Weeks in a row whose goal was achieved. The current week adds to it once it is achieved, and
     * does not end the streak before it is over.
     */
    val streakWeeks: Int,
    /** The weeks before this one, newest first, back to the first week with a session or a plan. */
    val earlier: List<WeekProgress>,
) {
    /** One short line for the patient. */
    val message: String
        get() {
            val sessionsLeft = week.goal.sessions - week.totals.completedSessions
            val repsLeft = week.goal.reps - week.totals.reps
            return when {
                week.achieved -> "You reached your goal. Great work!"
                week.totals == WeekTotals.NONE && streakWeeks > 0 -> "New week. Keep your streak going!"
                week.totals == WeekTotals.NONE -> "Your first session starts the week."
                sessionsLeft == 1 -> "Just 1 more session!"
                sessionsLeft > 1 -> "Good start. $sessionsLeft sessions to go."
                repsLeft == 1 -> "Just 1 more repetition!"
                else -> "Almost there. $repsLeft repetitions to go."
            }
        }

    companion object {
        /**
         * The goal of the week starting on [weekStart]: the plan in force when that week ends.
         *
         * So a new plan applies to the current week at once, but never to a week that is over:
         * plans are dated by the server when they are written, and are never changed. A plan whose
         * clinician was disconnected before the week's end no longer counts.
         */
        fun goalOf(weekStart: LocalDate, plans: List<RehabPlanEntity>, zone: ZoneId): WeeklyGoal {
            val end = weekStart.plusWeeks(1).atStartOfDay(zone).toInstant().toEpochMilli()
            return activePlan(plans, end)?.let(WeeklyGoal::of) ?: WeeklyGoal.DEFAULT
        }

        /** The plan in force just before [atMillis]; by default the one in force now. */
        fun activePlan(plans: List<RehabPlanEntity>, atMillis: Long = Long.MAX_VALUE): RehabPlanEntity? = plans
            .filter { it.effectiveFromMillis < atMillis }
            .maxByOrNull { it.effectiveFromMillis }
            ?.takeIf { it.endedAtMillis == null || it.endedAtMillis >= atMillis }

        fun compute(
            sessions: List<SessionWithReps>,
            plans: List<RehabPlanEntity>,
            today: LocalDate,
            zone: ZoneId,
            firstDayOfWeek: DayOfWeek,
        ): GoalProgress {
            val totals = WeeklyActivity.totalsPerWeek(sessions, zone, firstDayOfWeek)
            fun week(start: LocalDate) =
                WeekProgress(start, totals[start] ?: WeekTotals.NONE, goalOf(start, plans, zone))

            val current = WeeklyActivity.weekStart(today, firstDayOfWeek)
            val firstPlan = plans.minOfOrNull { it.effectiveFromMillis }?.let {
                WeeklyActivity.weekStart(WeeklyActivity.localDate(it, zone), firstDayOfWeek)
            }
            val first = listOfNotNull(totals.keys.minOrNull(), firstPlan).minOrNull() ?: current
            val earlier = generateSequence(current.minusWeeks(1)) { it.minusWeeks(1) }
                .takeWhile { it >= first }
                .map(::week)
                .toList()
            val thisWeek = week(current)
            val streak = earlier.takeWhile { it.achieved }.size + if (thisWeek.achieved) 1 else 0
            return GoalProgress(thisWeek, streak, earlier)
        }
    }
}

/** The patient's weekly goal, as the dashboard needs it. */
sealed interface GoalState {
    data object Loading : GoalState
    /** The sessions or the plan could not be loaded, so any numbers could be wrong. */
    data object Failed : GoalState
    data class Ready(val progress: GoalProgress) : GoalState

    companion object {
        fun of(
            sessions: List<SessionWithReps>?,
            restore: RestoreState,
            plans: PatientPlans?,
            today: LocalDate,
            zone: ZoneId,
            firstDayOfWeek: DayOfWeek,
        ): GoalState = when {
            sessions == null || plans == null -> Loading
            // Nothing on this phone yet does not mean the patient has done nothing.
            sessions.isEmpty() && restore is RestoreState.Loading -> Loading
            sessions.isEmpty() && restore is RestoreState.Failed -> Failed
            !plans.known -> if (plans.failed) Failed else Loading
            else -> Ready(GoalProgress.compute(sessions, plans.plans, today, zone, firstDayOfWeek))
        }
    }
}

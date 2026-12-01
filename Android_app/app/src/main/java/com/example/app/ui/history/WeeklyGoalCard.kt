package com.example.app.ui.history

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.app.data.GoalProgress
import com.example.app.data.GoalState
import com.example.app.data.WeeklyActivity
import com.example.app.data.WeeklyGoal
import com.example.app.ui.components.ReBandCard
import com.example.app.ui.components.ReBandIcons
import com.example.app.ui.pairing.LoadingBlock
import com.example.app.ui.pairing.OutlineAction
import com.example.app.ui.theme.Orange
import com.example.app.ui.theme.Teal
import com.example.app.ui.theme.TealLight

/** The patient's week at a glance: the goal ring, the streak and the days they exercised on. */
@Composable
fun WeeklyGoalCard(goal: GoalState, week: WeeklyActivity?, onRetry: () -> Unit) {
    ReBandCard {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column {
                Text("Your weekly goal", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                (goal as? GoalState.Ready)?.let {
                    Text(
                        goalSource(it.progress.week.goal),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            when (goal) {
                GoalState.Loading -> LoadingBlock("Loading…")
                GoalState.Failed -> {
                    Text("Couldn't load your goal.", style = MaterialTheme.typography.bodyLarge)
                    OutlineAction("Try again", Teal, onRetry, Modifier.fillMaxWidth())
                }
                is GoalState.Ready -> {
                    GoalSummary(goal.progress)
                    week?.let { WeekDays(it) }
                }
            }
        }
    }
}

/** Whether a clinician set the goal. The default goal must never look like a prescription. */
private fun goalSource(goal: WeeklyGoal): String {
    val plan = goal.plan ?: return "Default activity goal, not set by a clinician"
    val reps = if (plan.repsPerSession == 1) "1 rep" else "${plan.repsPerSession} reps"
    return "Plan from ${plan.clinicianName ?: "your clinician"} · $reps per session"
}

@Composable
private fun GoalSummary(progress: GoalProgress) {
    val week = progress.week
    val sessions = "${week.totals.completedSessions}/${week.goal.sessions}"
    val reps = "${week.totals.reps}/${week.goal.reps}"
    val streak = "${progress.streakWeeks} ${if (progress.streakWeeks == 1) "week" else "weeks"}"
    Column(
        Modifier.clearAndSetSemantics {
            contentDescription = "${week.percent}% of your weekly goal. " +
                "${week.totals.completedSessions} of ${week.goal.sessions} sessions, " +
                "${week.totals.reps} of ${week.goal.reps} repetitions. Streak: $streak. ${progress.message}"
        },
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            GoalRing(week.fraction, week.percent, week.achieved, size = 124.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GoalNumber(ReBandIcons.Exercises, Teal, "Sessions", sessions)
                GoalNumber(ReBandIcons.Repeat, Teal, "Repetitions", reps)
                GoalNumber(ReBandIcons.Streak, Orange, "Streak", streak)
            }
        }
        Text(progress.message, style = MaterialTheme.typography.titleMedium, color = Teal)
    }
}

@Composable
private fun GoalNumber(icon: ImageVector, tint: Color, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Column {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** [fraction] of a ring. A reached goal also shows a check mark, so it isn't told by the ring alone. */
@Composable
private fun GoalRing(fraction: Float, percent: Int, achieved: Boolean, size: Dp) {
    val shown by animateFloatAsState(fraction, tween(600), label = "goal")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            progress = { shown },
            modifier = Modifier.fillMaxSize(),
            color = Teal,
            trackColor = TealLight,
            strokeWidth = 12.dp,
            gapSize = 0.dp,
        )
        if (achieved) {
            Icon(ReBandIcons.CheckCircle, contentDescription = null, tint = Teal, modifier = Modifier.size(56.dp))
        } else {
            Text("$percent%", style = MaterialTheme.typography.headlineMedium, color = Teal)
        }
    }
}

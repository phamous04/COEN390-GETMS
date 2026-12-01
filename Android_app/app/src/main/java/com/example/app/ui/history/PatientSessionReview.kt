package com.example.app.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.app.data.ForceProgress
import com.example.app.data.PatientReview
import com.example.app.data.RestoreState
import com.example.app.data.StabilityReview
import com.example.app.data.local.SessionWithReps
import com.example.app.ui.components.ForceProgressChart
import com.example.app.ui.components.PrimaryButton
import com.example.app.ui.components.ReBandCard
import com.example.app.ui.components.ReBandIcons
import com.example.app.ui.pairing.EmptyState
import com.example.app.ui.pairing.LoadingBlock
import com.example.app.ui.pairing.OutlineAction
import com.example.app.ui.pairing.PairingPage
import com.example.app.ui.theme.Orange
import com.example.app.ui.theme.Teal
import com.example.app.ui.theme.TealDark
import com.example.app.ui.theme.TealLight
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * One saved session of the signed-in patient (Room). [previous] is the session before it, for
 * "since last session"; it may arrive later or never.
 */
@Composable
fun PatientSessionReviewScreen(session: Flow<SessionWithReps?>, previous: Flow<SessionWithReps?>, onBack: () -> Unit) {
    val flow = remember(session) { session.map { it to true } }
    val result by flow.collectAsState(initial = Pair<SessionWithReps?, Boolean>(null, false))
    val before by previous.collectAsState(initial = null)
    val data = result.first
    PairingPage("Session Summary", onBack = onBack) {
        when {
            data != null -> PatientSessionReview(data, before, onDone = onBack)
            !result.second -> LoadingBlock("Loading session…")
            else -> EmptyState(ReBandIcons.History, "Session not found", "This session is not available.") {
                OutlineAction("Back", Teal, onBack, Modifier.fillMaxWidth())
            }
        }
    }
}

/**
 * The patient's review of a session: the reps, the force against the healthy arm, and one tip.
 * The graphs and the detailed measurements of the session are on the clinician's side
 * ([SessionDetailContent]). Shown when a session ends and from the patient's history.
 */
@Composable
fun PatientSessionReview(data: SessionWithReps, previous: SessionWithReps?, onDone: () -> Unit) {
    val review = remember(data, previous) { PatientReview.of(data, previous) }
    val s = data.session

    ReviewHeader(review, data.startMillis)
    review.interruptionNote?.let { ReviewNotice(it) }
    if (review.repCount == 0 && review.interruptionNote == null) {
        ReviewNotice("No reps were counted. Try again when you're ready.")
    }

    val force = if (data.exerciseReps.isEmpty()) null else ForceProgress.percentOfHealthy(s)
    force?.let { percent ->
        ForceCard(percent, change = previous?.let { ForceProgress.percentOfHealthy(it.session) }?.let { ForceProgress.changeText(percent, it) })
    }
    review.stability?.let { TipCard(it) }

    if (force != null) {
        Text(
            "Measured by your ReBand. Not a medical diagnosis.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (!s.synced) SavedOnPhoneChip()
    PrimaryButton("Done", onClick = onDone, height = 64.dp)
}

@Composable
private fun ReviewHeader(review: PatientReview, startMillis: Long) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(TealLight).padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (review.repCount > 0) {
            Icon(ReBandIcons.CheckCircle, contentDescription = null, tint = Teal, modifier = Modifier.size(48.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                review.headline,
                style = MaterialTheme.typography.headlineMedium,
                color = TealDark,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                formatSessionDate(startMillis),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                review.repsLine,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clearAndSetSemantics { contentDescription = review.repsSpoken },
            )
        }
    }
}

/** Something the patient should know about this session, e.g. that it ended early. */
@Composable
private fun ReviewNotice(text: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Orange.copy(alpha = 0.12f)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(ReBandIcons.Info, contentDescription = null, tint = Orange, modifier = Modifier.size(24.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}

/** The exercising arm's force as a share of the healthy arm, as on the dashboard's chart. */
@Composable
private fun ForceCard(percent: Double, change: String?) {
    ReBandCard(Modifier.semantics(mergeDescendants = true) {}) {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Force", style = MaterialTheme.typography.titleLarge)
            Text("${percent.roundToInt()}%", fontSize = 72.sp, lineHeight = 80.sp, fontWeight = FontWeight.Bold, color = Teal)
            Text("of your healthy arm", style = MaterialTheme.typography.titleMedium)
            change?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** What to do better next time, or that the arm stayed steady. */
@Composable
private fun TipCard(stability: StabilityReview) {
    val attention = stability.issue != null
    val accent = if (attention) Orange else Teal
    ReBandCard(Modifier.semantics(mergeDescendants = true) {}) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(
                if (attention) ReBandIcons.Info else ReBandIcons.CheckCircle,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(36.dp),
            )
            Column(Modifier.weight(1f)) {
                if (attention) {
                    Text("Next time", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(stability.sentence, style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

/** The session has not reached the server yet. A status, not a button. */
@Composable
private fun SavedOnPhoneChip() {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Orange.copy(alpha = 0.12f))
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .clearAndSetSemantics { contentDescription = "Saved on this phone, not synced yet" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(ReBandIcons.Phone, contentDescription = null, tint = Orange, modifier = Modifier.size(20.dp))
        Text("Saved on phone", style = MaterialTheme.typography.titleMedium)
    }
}

// --- Dashboard ----------------------------------------------------------------------------------

/** The most recent sessions the dashboard chart shows, so it stays readable at a glance. */
private const val MAX_CHART_SESSIONS = 10

/**
 * The patient's progress on the dashboard: the latest force against the healthy arm and its trend
 * over the sessions. [restore] tells whether the older sessions kept on the server are in yet.
 */
@Composable
fun ForceProgressCard(history: List<SessionWithReps>?, restore: RestoreState, onRetry: () -> Unit) {
    val points = remember(history) { history?.let { ForceProgress.points(it) } }
    ReBandCard {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Your progress", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            when {
                points == null || (points.isEmpty() && restore is RestoreState.Loading) -> LoadingBlock("Loading…")
                points.isNotEmpty() -> {
                    val shown = points.takeLast(MAX_CHART_SESSIONS)
                    val latest = points.last()
                    val arm = history.orEmpty().first { it.session.id == latest.sessionId }.session.exercisingArm
                    Column(Modifier.semantics(mergeDescendants = true) {}) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "${latest.percent.roundToInt()}%",
                                fontSize = 48.sp,
                                lineHeight = 56.sp,
                                fontWeight = FontWeight.Bold,
                                color = Teal,
                                modifier = Modifier.alignByBaseline(),
                            )
                            Text("of healthy arm force", style = MaterialTheme.typography.titleMedium, modifier = Modifier.alignByBaseline())
                        }
                        points.getOrNull(points.size - 2)?.let {
                            Text(ForceProgress.changeText(latest.percent, it.percent), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    ForceProgressChart(
                        percents = shown.map { it.percent },
                        armName = armLabel(arm),
                        firstDate = formatSessionDate(shown.first().startedAtMillis),
                        lastDate = formatSessionDate(latest.startedAtMillis),
                    )
                }
                restore is RestoreState.Failed -> {
                    Text("Couldn't load your progress.", style = MaterialTheme.typography.bodyLarge)
                    OutlineAction("Try again", Teal, onRetry, Modifier.fillMaxWidth())
                }
                else -> Text(
                    if (history.isNullOrEmpty()) "Finish your first session to see your progress here."
                    else "Your progress will show after your next session.",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

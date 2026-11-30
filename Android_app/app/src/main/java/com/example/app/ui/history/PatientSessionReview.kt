package com.example.app.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.app.data.EffortReview
import com.example.app.data.Pace
import com.example.app.data.PatientReview
import com.example.app.data.SetComparison
import com.example.app.data.local.SessionWithReps
import com.example.app.ui.components.ChartCurve
import com.example.app.ui.components.ComparisonChart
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
 * The patient's review of a session: what was done, in plain words, with the technical view
 * ([SessionDetailContent], what the clinician sees) behind "See details". Shown when a session
 * ends and from the patient's history.
 */
@Composable
fun PatientSessionReview(data: SessionWithReps, previous: SessionWithReps?, onDone: () -> Unit) {
    val review = remember(data, previous) { PatientReview.of(data, previous) }
    val s = data.session
    var showDetails by rememberSaveable(s.id) { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    ReviewHeader(review, data.startMillis)
    review.interruptionNote?.let { ReviewNotice(it) }
    if (review.repCount == 0 && review.interruptionNote == null) {
        ReviewNotice("The wearable did not count any reps. You can try again whenever you are ready.")
    }

    review.range?.let {
        ReviewCard(ReBandIcons.Range, "Range", it.value, it.sentence, it.spoken, extra = it.trend)
    }
    review.pace?.let {
        ReviewCard(ReBandIcons.Speed, "Speed", it.value, it.sentence, it.spoken, valueCaption = "per rep", attention = it.pace == Pace.FAST || it.pace == Pace.SLOW)
    }
    review.stability?.let {
        ReviewCard(ReBandIcons.Stability, "Stability", it.value, it.sentence, it.spoken, attention = it.issue != null)
    }
    if (review.repCount > 0 && review.range == null) {
        Text(
            "The details of your reps did not reach the phone, so only the count is shown.",
            style = MaterialTheme.typography.bodyLarge,
            color = muted,
        )
    }

    review.effort?.let { EffortCard(it, s.exercisingArm, s.referenceArm) }
    review.sets?.let { SetComparisonCard(it) }

    Text(
        "These are measurements from your wearable, not a recovery score or a diagnosis.",
        style = MaterialTheme.typography.bodyMedium,
        color = muted,
    )
    SyncChip(s.synced)
    PrimaryButton("Done", onClick = onDone)
    OutlineAction(if (showDetails) "Hide details" else "See details", Teal, { showDetails = !showDetails }, Modifier.fillMaxWidth())
    if (showDetails) SessionDetailContent(data)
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
                "${formatSessionDate(startMillis)} · ${formatSessionTime(startMillis)}",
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

/**
 * One measurement: a big [value] and a plain [sentence]. [attention] turns the card orange for
 * something to work on; the sentence always says so too, so the color is never the only signal.
 * A screen reader gets [spoken] for the whole card.
 */
@Composable
private fun ReviewCard(
    icon: ImageVector,
    label: String,
    value: String,
    sentence: String,
    spoken: String,
    valueCaption: String? = null,
    extra: String? = null,
    attention: Boolean = false,
) {
    val accent = if (attention) Orange else Teal
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ReBandCard(Modifier.clearAndSetSemantics { contentDescription = spoken }) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(30.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.titleMedium, color = muted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(value, style = MaterialTheme.typography.headlineMedium, color = accent, modifier = Modifier.alignByBaseline())
                    valueCaption?.let {
                        Text(it, style = MaterialTheme.typography.titleMedium, color = muted, modifier = Modifier.alignByBaseline())
                    }
                }
                Text(sentence, style = MaterialTheme.typography.bodyLarge)
                extra?.let { Text(it, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

/** Today's average effort over the curl against the healthy arm's reference curl, in grey. */
@Composable
private fun EffortCard(effort: EffortReview, exercisingArm: String, referenceArm: String) {
    ReBandCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Muscle effort", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            ComparisonChart(
                primary = ChartCurve("${armLabel(exercisingArm)} (today)", effort.today),
                reference = ChartCurve("${armLabel(referenceArm)} (healthy)", effort.healthy),
                title = "Muscle effort",
                xLabel = "% of the curl",
                yLabel = "% of hardest squeeze",
            )
            Text(effort.sentence(exercisingArm), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun SetComparisonCard(sets: SetComparison) {
    ReBandCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Set 1 and Set 2", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            // The column titles are spoken with every row instead.
            Row(Modifier.clearAndSetSemantics {}) {
                Spacer(Modifier.weight(1.4f))
                Text("Set 1", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text("Set 2", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            }
            HorizontalDivider()
            SetRow("Reps", "${sets.first.reps}", "${sets.second.reps}")
            SetRow("Range", sets.first.range, sets.second.range)
            SetRow("Time per rep", sets.first.pace, sets.second.pace)
            SetRow("Stability", sets.first.stabilityText, sets.second.stabilityText)
            sets.hint?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

@Composable
private fun SetRow(label: String, first: String, second: String) {
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "$label: set 1, $first. Set 2, $second." },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1.4f))
        Text(first, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Text(second, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
    }
}

/** Whether the session has reached the server yet. A status, not a button. */
@Composable
private fun SyncChip(synced: Boolean) {
    val color = if (synced) Teal else Orange
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .clearAndSetSemantics {
                contentDescription = if (synced) "Synced with your account" else "Saved on this phone, not synced yet"
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(if (synced) ReBandIcons.CloudDone else ReBandIcons.Phone, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Text(if (synced) "Synced" else "Saved on phone", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

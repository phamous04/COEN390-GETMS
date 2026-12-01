package com.example.app.ui.exercise

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.app.ble.DeviceState
import com.example.app.data.LiveActivation
import com.example.app.data.RepFeedback
import com.example.app.data.RepQuality
import com.example.app.ui.components.ReBandCard
import com.example.app.ui.components.ReBandIcons
import com.example.app.ui.theme.Orange
import com.example.app.ui.theme.StatusGrey
import com.example.app.ui.theme.Teal
import com.example.app.ui.theme.TealDark
import com.example.app.ui.theme.TealLight

/** Slim wearable status line ("Status: Ready"), same wording as the Home screen card. */
@Composable
fun DeviceConnectionCard(state: ExerciseUiState, modifier: Modifier = Modifier) {
    val (label, color) = when {
        !state.connected -> "Not connected" to MaterialTheme.colorScheme.error
        !state.supportsExercise -> "Firmware without rep counting" to Orange
        else -> when (state.deviceState) {
            DeviceState.CALIBRATING -> "Calibrating" to Orange
            DeviceState.READY -> "Ready" to Teal
            DeviceState.RECORDING -> "Recording" to Teal
            DeviceState.STOPPED -> "Stopped" to Teal
            DeviceState.ERROR -> "Error" to MaterialTheme.colorScheme.error
            else -> "Connected" to Teal
        }
    }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(
            "Status: $label",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 10.dp),
        )
    }
}

private val calibrationCues = listOf(
    "Relax" to "Let your arm hang straight down.",
    "Curl and hold" to "Curl all the way up and stay there.",
    "Squeeze" to "Stay curled. Squeeze your biceps as hard as you can.",
)

/** The calibration step to do now, large, with dots for the three steps. */
@Composable
fun CalibrationProgressCard(progress: CalibrationProgress) {
    val step = progress.nextStep.coerceIn(1, calibrationCues.size)
    val (title, cue) = calibrationCues[step - 1]
    ReBandCard {
        Column(
            Modifier.fillMaxWidth().padding(24.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                "Step $step of ${calibrationCues.size}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ProgressSegments(done = step - 1, total = calibrationCues.size, current = step)
            Text(title, style = MaterialTheme.typography.headlineMedium, color = Teal, textAlign = TextAlign.Center)
            Text(cue, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Normal, textAlign = TextAlign.Center)
        }
    }
}

/** "Set 1 of 2", small, above the repetition. */
@Composable
fun SetLabel(currentSet: Int, setsPlanned: Int, modifier: Modifier = Modifier) {
    Text(
        "Set $currentSet of $setsPlanned",
        modifier = modifier.fillMaxWidth(),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/** One bar per step: filled when done, half-tone for the current one. */
@Composable
private fun ProgressSegments(done: Int, total: Int, current: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in 1..total) {
            val color = when {
                i <= done -> Teal
                i == current -> Teal.copy(alpha = 0.45f)
                else -> StatusGrey.copy(alpha = 0.3f)
            }
            Box(Modifier.weight(1f).height(12.dp).clip(CircleShape).background(color))
        }
    }
}

/** The whole rest screen: a large countdown in a ring that empties. [nextSet] starts when it ends. */
@Composable
fun RestCountdown(secondsLeft: Int, nextSet: Int, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 24.dp).clearAndSetSemantics {
            // Spoken once, not every second.
            liveRegion = LiveRegionMode.Polite
            contentDescription = "Rest for $REST_SECONDS seconds. Get ready for set $nextSet."
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(32.dp),
    ) {
        Text("Rest", style = MaterialTheme.typography.headlineMedium)
        Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { secondsLeft.toFloat() / REST_SECONDS },
                modifier = Modifier.fillMaxSize(),
                color = Teal,
                trackColor = TealLight,
                strokeWidth = 14.dp,
                gapSize = 0.dp,
            )
            Text("$secondsLeft", fontSize = 104.sp, lineHeight = 112.sp, fontWeight = FontWeight.Bold, color = Teal)
        }
        Text("Get ready for set $nextSet.", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    }
}

/** "Repetition 3 of 5" with one bar per repetition; [count] are the reps already counted. */
@Composable
fun RepetitionCounter(count: Int, target: Int, modifier: Modifier = Modifier) {
    val current = SetProgress.currentRep(count, target)
    Column(
        modifier.fillMaxWidth().padding(vertical = 16.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Repetition", style = MaterialTheme.typography.titleLarge)
        Text("$current", fontSize = 120.sp, lineHeight = 128.sp, fontWeight = FontWeight.Bold, color = Teal)
        if (target > 0) {
            Text("of $target", style = MaterialTheme.typography.titleLarge)
            ProgressSegments(done = count, total = target, current = current, modifier = Modifier.padding(top = 16.dp))
        }
    }
}

/** The verdict on the latest rep, as an icon, a short label and one tip. Changes once per rep. */
@Composable
fun RepFeedbackCard(feedback: RepFeedback, modifier: Modifier = Modifier) {
    val (icon, tint) = when (feedback.quality) {
        RepQuality.GOOD -> ReBandIcons.CheckCircle to Teal
        RepQuality.KEEP_GOING -> ReBandIcons.Repeat to Teal
        RepQuality.SLOW_DOWN -> ReBandIcons.Speed to Orange
        RepQuality.ADJUST -> ReBandIcons.Warning to Orange
    }
    val background by animateColorAsState(if (tint == Orange) Orange.copy(alpha = 0.12f) else TealLight, label = "feedback")
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .padding(16.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(40.dp))
        Column(Modifier.weight(1f)) {
            Text(feedback.quality.label, style = MaterialTheme.typography.titleLarge)
            Text(feedback.tip, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** Right end of the activation bar. Anything above fills the bar and reads "150%+". */
private const val ACTIVATION_BAR_MAX = 150

/** The working muscle, live, against the healthy arm's reference curl (the marked 100%). */
@Composable
fun ActivationBar(activation: LiveActivation, clipped: Boolean, modifier: Modifier = Modifier) {
    val percent = (activation as? LiveActivation.Level)?.percent
    val value = when {
        percent == null -> "—"
        percent > ACTIVATION_BAR_MAX -> "$ACTIVATION_BAR_MAX%+"
        else -> "$percent%"
    }
    val note = when {
        activation == LiveActivation.NoReference -> "No healthy-arm value to compare with"
        activation == LiveActivation.NoSignal -> "Waiting for the muscle signal…"
        clipped -> "Check band placement"
        else -> null
    }
    val fill by animateFloatAsState(
        (percent ?: 0).coerceAtMost(ACTIVATION_BAR_MAX) / ACTIVATION_BAR_MAX.toFloat(),
        tween(200, easing = LinearEasing),
        label = "activation",
    )
    Column(
        // Not a live region: it changes all the time.
        modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = "Muscle activation. " +
                (note ?: if (percent != null) "$value. Your healthy arm is 100%." else "")
        },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Muscle activation", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = TealDark)
        }
        if (activation != LiveActivation.NoReference) {
            val measurer = rememberTextMeasurer()
            val marker = MaterialTheme.colorScheme.onSurface
            val label = measurer.measure("Healthy arm 100%", MaterialTheme.typography.bodyMedium.copy(color = marker))
            Canvas(Modifier.fillMaxWidth().height(58.dp)) {
                val top = 4.dp.toPx()
                val bar = 24.dp.toPx()
                val reference = size.width * 100f / ACTIVATION_BAR_MAX
                val outline = Path().apply {
                    addRoundRect(RoundRect(0f, top, size.width, top + bar, CornerRadius(bar / 2)))
                }
                clipPath(outline) {
                    drawRect(StatusGrey.copy(alpha = 0.3f), Offset(0f, top), Size(size.width, bar))
                    drawRect(Teal, Offset(0f, top), Size(size.width * fill, bar))
                    if (size.width * fill > reference) {
                        drawRect(TealDark, Offset(reference, top), Size(size.width * fill - reference, bar))
                    }
                }
                drawLine(marker, Offset(reference, 0f), Offset(reference, 2 * top + bar), strokeWidth = 3.dp.toPx())
                drawText(
                    label,
                    topLeft = Offset(
                        (reference - label.size.width / 2f).coerceIn(0f, (size.width - label.size.width).coerceAtLeast(0f)),
                        2 * top + bar,
                    ),
                )
            }
        }
        note?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (clipped && percent != null) {
                    Icon(ReBandIcons.Warning, contentDescription = null, tint = Orange, modifier = Modifier.size(20.dp))
                }
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

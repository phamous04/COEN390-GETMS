package com.example.app.ui.exercise

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.app.ble.DeviceState
import com.example.app.ble.RepEvent
import com.example.app.data.SessionMetrics
import com.example.app.data.SessionMetrics.MetricUnit
import com.example.app.data.local.SessionWithReps
import com.example.app.ui.components.PrimaryButton
import com.example.app.ui.components.ReBandCard
import com.example.app.ui.history.SessionDetailContent
import com.example.app.ui.pairing.ConfirmDialog
import com.example.app.ui.pairing.LoadingBlock
import com.example.app.ui.pairing.MessageBanner
import com.example.app.ui.pairing.OutlineAction
import com.example.app.ui.pairing.PairingPage
import com.example.app.ui.theme.Teal
import kotlinx.coroutines.flow.Flow

/**
 * Bicep Curl session: setup → healthy-arm calibration → reference curl → switch arm →
 * exercising-arm calibration → recording → summary. One route; the ViewModel owns the step.
 */
@Composable
fun ExerciseFlowScreen(
    viewModel: ExerciseViewModel,
    savedSession: (String) -> Flow<SessionWithReps?>,
    onConnectWearable: () -> Unit,
    onOpenHistory: () -> Unit,
    onExit: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    var confirmLeave by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.onOpened() }

    val leave = {
        when (state.step) {
            FlowStep.RECORDING, FlowStep.FINISHING -> Unit // must Stop first (or end while disconnected)
            FlowStep.SETUP, FlowStep.SUMMARY -> { viewModel.cancelFlow(); onExit() }
            else -> confirmLeave = true
        }
    }
    BackHandler(enabled = state.step != FlowStep.SUMMARY) { leave() }

    // The real buttons: each one calls the same ViewModel function as before.
    val actions = remember(viewModel) {
        ExerciseActions(
            selectExercisingArm = viewModel::selectExercisingArm,
            confirmSetup = viewModel::confirmSetup,
            captureCalibrationStep = viewModel::captureCalibrationStep,
            restartCalibration = viewModel::restartCalibration,
            startReferenceCurl = viewModel::startReferenceCurl,
            stopReferenceCurl = viewModel::stopReferenceCurl,
            acceptReference = viewModel::acceptReference,
            confirmArmSwitched = viewModel::confirmArmSwitched,
            startRecording = viewModel::startRecording,
            stopRecording = viewModel::stopRecording,
            endInterruptedSession = viewModel::endInterruptedSession,
            clearMessages = viewModel::clearMessages,
        )
    }
    val canGoBack = state.step != FlowStep.RECORDING && state.step != FlowStep.FINISHING

    ExerciseFlowContent(
        state = state,
        actions = actions,
        savedSession = savedSession,
        onBack = if (canGoBack) leave else null,
        onConnectWearable = onConnectWearable,
        onOpenHistory = onOpenHistory,
        onDone = { viewModel.cancelFlow(); onExit() },
    )

    if (confirmLeave) {
        ConfirmDialog(
            title = "Leave this session?",
            text = "The reference and calibration done so far will be discarded. Nothing has been recorded on your exercising arm yet.",
            confirmLabel = "Leave",
            destructive = true,
            onConfirm = { confirmLeave = false; viewModel.cancelFlow(); onExit() },
            onDismiss = { confirmLeave = false },
        )
    }
}

/**
 * Everything a button on the exercise screens can do. The app fills it with [ExerciseViewModel]
 * functions; previews (src/debug/.../ReBandPreviews.kt) fill it with "do nothing" functions.
 */
class ExerciseActions(
    val selectExercisingArm: (Arm) -> Unit = {},
    val confirmSetup: () -> Unit = {},
    val captureCalibrationStep: () -> Unit = {},
    val restartCalibration: () -> Unit = {},
    val startReferenceCurl: () -> Unit = {},
    val stopReferenceCurl: () -> Unit = {},
    val acceptReference: () -> Unit = {},
    val confirmArmSwitched: () -> Unit = {},
    val startRecording: () -> Unit = {},
    val stopRecording: () -> Unit = {},
    val endInterruptedSession: () -> Unit = {},
    val clearMessages: () -> Unit = {},
)

/** Draws the current exercise step from [state]; no ViewModel or Bluetooth needed (used by previews). */
@Composable
internal fun ExerciseFlowContent(
    state: ExerciseUiState,
    actions: ExerciseActions,
    savedSession: (String) -> Flow<SessionWithReps?>,
    onBack: (() -> Unit)?,
    onConnectWearable: () -> Unit,
    onOpenHistory: () -> Unit,
    onDone: () -> Unit,
) {
    val title = when (state.step) {
        FlowStep.SETUP -> "Bicep Curl"
        FlowStep.REFERENCE_CALIBRATION, FlowStep.REFERENCE_RECORD, FlowStep.REFERENCE_REVIEW -> "Healthy Arm Reference"
        FlowStep.SWITCH_ARM -> "Switch Arms"
        FlowStep.EXERCISE_CALIBRATION -> "Prepare Exercising Arm"
        FlowStep.READY -> "Ready to Start"
        FlowStep.RECORDING, FlowStep.FINISHING -> "Bicep Curl"
        FlowStep.SUMMARY -> "Session Summary"
    }

    PairingPage(title, onBack = onBack) {
        if (state.step != FlowStep.SUMMARY) DeviceConnectionCard(state)
        if (!state.connected && state.step != FlowStep.SUMMARY && state.step != FlowStep.RECORDING && state.step != FlowStep.FINISHING) {
            OutlineAction("Connect wearable", Teal, onConnectWearable, Modifier.fillMaxWidth())
        }
        state.error?.let { MessageBanner(it, isError = true, onDismiss = actions.clearMessages) }
        state.notice?.let { MessageBanner(it, isError = false, onDismiss = actions.clearMessages) }

        when (state.step) {
            FlowStep.SETUP -> SetupStep(state, actions)
            FlowStep.REFERENCE_CALIBRATION -> CalibrationStep(
                state, actions,
                intro = "Put the ReBand on your healthy ${state.referenceArm?.label?.lowercase()}.",
            )
            FlowStep.REFERENCE_RECORD -> ReferenceRecordStep(state, actions)
            FlowStep.REFERENCE_REVIEW -> ReferenceReviewStep(state, actions)
            FlowStep.SWITCH_ARM -> SwitchArmStep(state, actions)
            FlowStep.EXERCISE_CALIBRATION -> CalibrationStep(
                state, actions,
                intro = "Now calibrate your exercising ${state.exercisingArm?.label?.lowercase()}.",
            )
            FlowStep.READY -> ReadyStep(state, actions)
            FlowStep.RECORDING, FlowStep.FINISHING -> RecordingStep(state, actions, onConnectWearable)
            FlowStep.SUMMARY -> SummaryStep(state, savedSession, onOpenHistory, onDone)
        }
    }
}

@Composable
private fun Waiting(state: ExerciseUiState) {
    state.waiting?.let { LoadingBlock(it) }
}

@Composable
private fun Instruction(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SetupStep(state: ExerciseUiState, actions: ExerciseActions) {
    Instruction("One reference curl with your healthy arm, then your set with the other arm.")
    Text("Which arm are you exercising?", style = MaterialTheme.typography.titleMedium)
    Arm.entries.forEach { arm ->
        val selected = state.exercisingArm == arm
        OutlinedCard(
            modifier = Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton) { actions.selectExercisingArm(arm) },
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Teal else MaterialTheme.colorScheme.outline),
        ) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected, onClick = null)
                Column(Modifier.padding(start = 8.dp)) {
                    Text(arm.label, style = MaterialTheme.typography.titleMedium)
                    Text("Reference: ${arm.other.label.lowercase()}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    PrimaryButton(
        "Continue",
        onClick = actions.confirmSetup,
        enabled = state.exercisingArm != null && state.connected && state.supportsExercise,
    )
}

@Composable
private fun CalibrationStep(state: ExerciseUiState, actions: ExerciseActions, intro: String) {
    Instruction(intro)
    CalibrationProgressCard(state.calibration)
    Waiting(state)
    val step = state.calibration.nextStep
    PrimaryButton(
        when (step) {
            1 -> "I'm relaxed — capture"
            2 -> "I'm holding the curl — capture"
            else -> "I'm squeezing — capture"
        },
        onClick = actions.captureCalibrationStep,
        enabled = state.connected && state.waiting == null && !state.calibration.complete,
        loading = state.waiting != null,
    )
    if (step > 1 && state.waiting == null) {
        OutlineAction("Restart calibration", Teal, actions.restartCalibration, Modifier.fillMaxWidth())
    }
    Hint("Each capture takes about 3 seconds. Stay still until it finishes.")
}

@Composable
private fun ReferenceRecordStep(state: ExerciseUiState, actions: ExerciseActions) {
    val recording = state.deviceState == DeviceState.RECORDING
    Instruction(
        "Do one slow curl with your healthy ${state.referenceArm?.label?.lowercase()}: start straight, curl all the way up, " +
            "then lower fully. Keep your elbow at your side.",
    )
    if (recording) {
        Text("Recording… do your curl now.", style = MaterialTheme.typography.titleMedium, color = Teal)
    }
    Waiting(state)
    if (!recording) {
        PrimaryButton("Record reference curl", onClick = actions.startReferenceCurl, enabled = state.connected && state.waiting == null)
        OutlineAction("Calibrate again", Teal, actions.restartCalibration, Modifier.fillMaxWidth())
    } else {
        OutlineAction("Cancel recording", MaterialTheme.colorScheme.error, actions.stopReferenceCurl, Modifier.fillMaxWidth(), enabled = state.waiting == null)
    }
}

@Composable
private fun ReferenceReviewStep(state: ExerciseUiState, actions: ExerciseActions) {
    val rep = state.referenceRep ?: return
    val warnings = SessionMetrics.flagNotes(rep.flags)
    ReferenceMeasurements(rep, state.referenceCalibration)
    if (warnings.isNotEmpty()) {
        MessageBanner("Flagged: ${warnings.joinToString(", ")}. Consider recording it again.", isError = true)
    }
    Waiting(state)
    PrimaryButton("Save and continue", onClick = actions.acceptReference, enabled = state.waiting == null)
    OutlineAction("Record again", Teal, actions.startReferenceCurl, Modifier.fillMaxWidth(), enabled = state.connected && state.waiting == null)
}

/** Key results first; the detailed numbers stay one tap away. */
@Composable
private fun ReferenceMeasurements(rep: RepEvent, cal: CalibrationValues?) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    ReBandCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Reference curl captured", style = MaterialTheme.typography.titleMedium)
            Metric("Range of motion", SessionMetrics.format(rep.romX10 / 10.0, MetricUnit.DEGREES))
            Metric("Duration", SessionMetrics.format(rep.durationMs / 1000.0, MetricUnit.SECONDS))
            Metric("Form check", if (rep.isClean) "Clean" else "Flagged")
            if (showAll) {
                Metric("Peak muscle activation", SessionMetrics.format(rep.peakActivationX10 / 10.0, MetricUnit.PERCENT_MVC))
                Metric("Mean muscle activation", SessionMetrics.format(rep.meanActivationX10 / 10.0, MetricUnit.PERCENT_MVC))
                Metric("Twist / swing / out of plane", "${rep.twistDeg}° / ${rep.swingDeg}° / ${rep.planeDeg}°")
                cal?.let {
                    Metric("Calibrated range of motion", SessionMetrics.format(it.romRefX10 / 10.0, MetricUnit.DEGREES))
                    Metric("Max squeeze / resting signal", "${it.mvcMv} mV / ${it.baselineMv} mV")
                }
            }
            TextButton(onClick = { showAll = !showAll }, contentPadding = PaddingValues(0.dp)) {
                Text(if (showAll) "Show less" else "Show all measurements", color = Teal)
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SwitchArmStep(state: ExerciseUiState, actions: ExerciseActions) {
    MessageBanner("Reference saved.", isError = false)
    Instruction(
        "Move the ReBand to your ${state.exercisingArm?.label?.lowercase()}, worn the same way: " +
            "upper-arm sensor above the elbow, forearm sensor below it, EMG sensor on the biceps.",
    )
    PrimaryButton("It's on my exercising arm", onClick = actions.confirmArmSwitched)
}

@Composable
private fun ReadyStep(state: ExerciseUiState, actions: ExerciseActions) {
    Instruction("Curl at a steady pace with full range. Press Stop when you're done.")
    if (state.targetReps > 0) Hint("The set ends automatically after ${state.targetReps} reps.")
    Waiting(state)
    PrimaryButton("Start", onClick = actions.startRecording, enabled = state.canStartRecording, loading = state.waiting != null, height = 64.dp)
    if (!state.canStartRecording && state.waiting == null) {
        Hint(
            when {
                !state.connected -> "Reconnect the wearable to start."
                state.deviceState != DeviceState.READY -> "The wearable isn't ready. Calibrate again."
                else -> "Waiting for the wearable…"
            },
        )
    }
    OutlineAction("Calibrate again", Teal, actions.restartCalibration, Modifier.fillMaxWidth(), enabled = state.waiting == null)
}

@Composable
private fun RecordingStep(state: ExerciseUiState, actions: ExerciseActions, onConnectWearable: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        RepetitionCounter(state.repCount, state.targetReps)
        ExerciseTimer(state.elapsedMs)
    }
    if (state.step == FlowStep.FINISHING) {
        LoadingBlock(state.waiting ?: "Saving session…")
        return
    }
    if (state.connectionLostWhileRecording) {
        MessageBanner(
            "Connection lost. The wearable keeps recording; reconnect to recover your reps. " +
                "If you end now, reps after the disconnect are not saved.",
            isError = true,
        )
        PrimaryButton("Reconnect wearable", onClick = onConnectWearable)
        OutlineAction("End session now", MaterialTheme.colorScheme.error, actions.endInterruptedSession, Modifier.fillMaxWidth())
    } else {
        Waiting(state)
        PrimaryButton("Stop", onClick = actions.stopRecording, enabled = state.connected && state.waiting == null, height = 64.dp)
    }
}

@Composable
private fun SummaryStep(
    state: ExerciseUiState,
    savedSession: (String) -> Flow<SessionWithReps?>,
    onOpenHistory: () -> Unit,
    onDone: () -> Unit,
) {
    val id = state.savedSessionId ?: return
    val flow = remember(id) { savedSession(id) }
    val data by flow.collectAsState(initial = null)
    val session = data
    if (session == null) {
        LoadingBlock("Loading saved session…")
    } else {
        MessageBanner("Session saved.", isError = false)
        SessionDetailContent(session)
    }
    Spacer(Modifier.height(4.dp))
    PrimaryButton("Done", onClick = onDone)
    OutlineAction("View history", Teal, onOpenHistory, Modifier.fillMaxWidth())
}

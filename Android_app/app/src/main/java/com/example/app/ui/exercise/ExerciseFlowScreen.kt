package com.example.app.ui.exercise

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.app.ble.DeviceState
import com.example.app.data.LiveActivation
import com.example.app.data.RepFeedback
import com.example.app.data.SessionMetrics
import com.example.app.data.local.SessionWithReps
import com.example.app.ui.components.PrimaryButton
import com.example.app.ui.components.ReBandIcons
import com.example.app.ui.history.PatientSessionReview
import com.example.app.ui.pairing.ConfirmDialog
import com.example.app.ui.pairing.LoadingBlock
import com.example.app.ui.pairing.MessageBanner
import com.example.app.ui.pairing.OutlineAction
import com.example.app.ui.pairing.PairingPage
import com.example.app.ui.theme.Orange
import com.example.app.ui.theme.Teal
import com.example.app.ui.theme.TealDark
import com.example.app.ui.theme.TealLight
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Bicep Curl session: setup → placement guide → exercising-arm calibration → set 1 → rest → set 2 → summary.
 * Only a patient without a saved healthy-arm reference first gets: placement guide → healthy-arm calibration →
 * curl tutorial → reference curl → save. One route; the ViewModel owns the step.
 */
@Composable
fun ExerciseFlowScreen(
    viewModel: ExerciseViewModel,
    savedSession: (String) -> Flow<SessionWithReps?>,
    /** The session before a saved one, for the review's "since last session". */
    previousSession: (String) -> Flow<SessionWithReps?>,
    onConnectWearable: () -> Unit,
    onExit: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    var confirmLeave by remember { mutableStateOf(false) }
    var confirmEnd by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.onOpened() }
    DisposableEffect(viewModel) {
        viewModel.onScreenVisible(true)
        onDispose { viewModel.onScreenVisible(false) }
    }
    // The patient isn't touching the phone during a set. If the screen turned off, the raw capture
    // would end and the next set would not start by itself.
    val view = LocalView.current
    val keepScreenOn = state.step != FlowStep.SETUP && state.step != FlowStep.SUMMARY
    DisposableEffect(view, keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    val scope = rememberCoroutineScope()
    // One pager per placement guide (healthy arm, then exercising arm), so each starts on its first page.
    val guidePager = key(state.sessionId, state.step == FlowStep.SWITCH_ARM) { rememberPagerState { PlacementPages.size } }

    val leave: () -> Unit = {
        when (backAction(state.step, guidePager.currentPage)) {
            BackAction.IGNORE -> Unit // must Stop first (or end while disconnected)
            BackAction.PREVIOUS_GUIDE_PAGE -> scope.launch { guidePager.animateScrollToPage(guidePager.currentPage - 1) }
            BackAction.BACK_TO_SETUP -> viewModel.backToSetup()
            BackAction.EXIT -> { viewModel.cancelFlow(); onExit() }
            BackAction.CONFIRM_LEAVE -> when {
                state.betweenSets -> confirmEnd = true // a set is already recorded: end and save, never discard
                state.step == FlowStep.SWITCH_ARM && state.referenceReused -> viewModel.backToSetup() // nothing to lose yet
                else -> confirmLeave = true
            }
        }
    }
    BackHandler(enabled = state.step != FlowStep.SUMMARY) { leave() }

    // The real buttons: each one calls the same ViewModel function as before.
    val actions = remember(viewModel) {
        ExerciseActions(
            selectExercisingArm = viewModel::selectExercisingArm,
            retryHealthyArm = viewModel::loadHealthyArm,
            confirmSetup = viewModel::confirmSetup,
            confirmPlacement = viewModel::confirmPlacement,
            confirmTutorial = viewModel::confirmTutorial,
            captureCalibrationStep = viewModel::captureCalibrationStep,
            restartCalibration = viewModel::restartCalibration,
            startReferenceCurl = viewModel::startReferenceCurl,
            stopReferenceCurl = viewModel::stopReferenceCurl,
            acceptReference = viewModel::acceptReference,
            confirmArmSwitched = viewModel::confirmArmSwitched,
            startRecording = viewModel::startRecording,
            startNextSet = viewModel::startNextSet,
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
        previousSession = previousSession,
        activation = viewModel.activation,
        emgClipped = viewModel.emgClipped,
        guidePager = guidePager,
        onBack = if (canGoBack) leave else null,
        onConnectWearable = onConnectWearable,
        onEndSession = { confirmEnd = true },
        onDone = { viewModel.cancelFlow(); onExit() },
    )

    if (confirmLeave) {
        LeaveSessionDialog(
            onLeave = { confirmLeave = false; viewModel.cancelFlow(); onExit() },
            onDismiss = { confirmLeave = false },
            healthyArmSaved = state.healthyArm is HealthyArmState.Saved,
        )
    }
    if (state.confirmNextSet) {
        SetStoppedEarlyDialog(state, onContinue = viewModel::continueToNextSet, onEndSession = viewModel::endSession)
    } else if (confirmEnd && state.betweenSets) {
        EndSessionDialog(
            state,
            onEnd = { confirmEnd = false; viewModel.endSession() },
            onDismiss = { confirmEnd = false },
        )
    }
}

@Composable
internal fun LeaveSessionDialog(onLeave: () -> Unit, onDismiss: () -> Unit, healthyArmSaved: Boolean = false) {
    ConfirmDialog(
        title = "Leave this session?",
        text = if (healthyArmSaved) "Your healthy arm stays saved. You will start this session again next time."
        else "Your healthy arm is not saved yet. You will need to measure it again.",
        confirmLabel = "Leave",
        destructive = true,
        onConfirm = onLeave,
        onDismiss = onDismiss,
    )
}

/** Stop was pressed before the set's target. The patient has to choose: no dismissing by tapping outside. */
@Composable
internal fun SetStoppedEarlyDialog(state: ExerciseUiState, onContinue: () -> Unit, onEndSession: () -> Unit) {
    ConfirmDialog(
        title = "Set ${state.currentSet - 1} stopped early",
        text = "Your ${state.repCount} of ${state.targetReps} reps are saved. Rest and do set ${state.currentSet}, or stop here?",
        confirmLabel = "Continue to set ${state.currentSet}",
        destructive = false,
        onConfirm = onContinue,
        onDismiss = onEndSession,
        dismissLabel = "End session",
        onDismissRequest = {},
    )
}

@Composable
internal fun EndSessionDialog(state: ExerciseUiState, onEnd: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = "End this session?",
        text = "Your reps are saved.",
        confirmLabel = "End session",
        destructive = true,
        onConfirm = onEnd,
        onDismiss = onDismiss,
        dismissLabel = "Keep going",
    )
}

/**
 * Everything a button on the exercise screens can do. The app fills it with [ExerciseViewModel]
 * functions; previews (src/debug/.../ReBandPreviews.kt) fill it with "do nothing" functions.
 */
class ExerciseActions(
    val selectExercisingArm: (Arm) -> Unit = {},
    val retryHealthyArm: () -> Unit = {},
    val confirmSetup: () -> Unit = {},
    val confirmPlacement: () -> Unit = {},
    val confirmTutorial: () -> Unit = {},
    val captureCalibrationStep: () -> Unit = {},
    val restartCalibration: () -> Unit = {},
    val startReferenceCurl: () -> Unit = {},
    val stopReferenceCurl: () -> Unit = {},
    val acceptReference: () -> Unit = {},
    val confirmArmSwitched: () -> Unit = {},
    val startRecording: () -> Unit = {},
    val startNextSet: () -> Unit = {},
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
    previousSession: (String) -> Flow<SessionWithReps?>,
    /** Flows, so that only the activation bar is drawn again when they change. */
    activation: StateFlow<LiveActivation>,
    emgClipped: StateFlow<Boolean>,
    guidePager: PagerState,
    onBack: (() -> Unit)?,
    onConnectWearable: () -> Unit,
    onEndSession: () -> Unit,
    onDone: () -> Unit,
) {
    val title = when (state.step) {
        FlowStep.SETUP -> "Bicep Curl"
        FlowStep.PLACEMENT -> "Put On Your ReBand"
        FlowStep.TUTORIAL -> "How to Curl"
        FlowStep.REFERENCE_CALIBRATION, FlowStep.REFERENCE_RECORD, FlowStep.REFERENCE_REVIEW -> "Healthy Arm"
        FlowStep.SWITCH_ARM -> if (state.referenceReused) "Put On Your ReBand" else "Switch Arms"
        FlowStep.EXERCISE_CALIBRATION -> "Get Ready"
        FlowStep.READY -> "Ready"
        FlowStep.RECORDING, FlowStep.FINISHING, FlowStep.REST_BETWEEN_SETS -> "Bicep Curl"
        FlowStep.SUMMARY -> "Session Summary"
    }

    PairingPage(title, onBack = onBack) {
        // Only a problem is worth the space: nothing is shown while the wearable works.
        if (state.step != FlowStep.SUMMARY && state.wearableNeedsAttention) DeviceConnectionCard(state)
        if (!state.connected && state.step != FlowStep.SUMMARY && state.step != FlowStep.RECORDING && state.step != FlowStep.FINISHING) {
            OutlineAction("Connect wearable", Teal, onConnectWearable, Modifier.fillMaxWidth())
        }
        state.error?.let { MessageBanner(it, isError = true, onDismiss = actions.clearMessages) }
        state.notice?.let { MessageBanner(it, isError = false, onDismiss = actions.clearMessages) }

        when (state.step) {
            FlowStep.SETUP -> SetupStep(state, actions)
            FlowStep.PLACEMENT -> PlacementStep(state, actions, guidePager)
            FlowStep.TUTORIAL -> TutorialStep(state, actions)
            FlowStep.REFERENCE_CALIBRATION -> CalibrationStep(
                state, actions,
                intro = "Healthy ${state.referenceArm?.label?.lowercase()}",
            )
            FlowStep.REFERENCE_RECORD -> ReferenceRecordStep(state, actions)
            FlowStep.REFERENCE_REVIEW -> ReferenceReviewStep(state, actions)
            FlowStep.SWITCH_ARM -> SwitchArmStep(state, actions, guidePager)
            FlowStep.EXERCISE_CALIBRATION -> CalibrationStep(
                state, actions,
                intro = "Exercising ${state.exercisingArm?.label?.lowercase()}",
            )
            FlowStep.READY -> ReadyStep(state, actions)
            FlowStep.RECORDING, FlowStep.FINISHING -> RecordingStep(state, actions, activation, emgClipped, onConnectWearable)
            FlowStep.REST_BETWEEN_SETS -> RestStep(state, actions, onEndSession)
            FlowStep.SUMMARY -> SummaryStep(state, savedSession, previousSession, onDone)
        }
    }
}

@Composable
private fun Waiting(state: ExerciseUiState) {
    state.waiting?.let { LoadingBlock(it) }
}

/** The one thing to do on a step, with at most a short line under it. */
@Composable
private fun Instruction(title: String, text: String? = null) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        text?.let {
            Text(
                it,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun CenteredCurl(arm: Arm?, frame: Dp) {
    arm ?: return
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CurlAnimation(arm, frame = frame) }
}

@Composable
private fun SetupStep(state: ExerciseUiState, actions: ExerciseActions) {
    when (val healthy = state.healthyArm) {
        HealthyArmState.Loading -> {
            LoadingBlock("Getting your exercise ready…")
            return
        }
        // Not the same as "no reference": the patient retries instead of calibrating again.
        is HealthyArmState.Failed -> {
            MessageBanner("Couldn't load your healthy arm. ${healthy.message}", isError = true)
            PrimaryButton("Try again", onClick = actions.retryHealthyArm)
            return
        }
        is HealthyArmState.Saved -> {
            CenteredCurl(state.exercisingArm, frame = 200.dp)
            Instruction(
                "Exercise your ${healthy.arm.other.label.lowercase()}",
                sessionSummary(state.plannedReps, state.deviceStatus?.targetReps ?: INTRO_REPS_PER_SET),
            )
        }
        HealthyArmState.Missing -> {
            Instruction("Which arm are you exercising?")
            Arm.entries.forEach { arm -> ArmOption(arm, selected = state.exercisingArm == arm) { actions.selectExercisingArm(arm) } }
            Hint("First, we measure your other arm. You only do this once.")
        }
    }
    PrimaryButton(
        if (state.healthyArm is HealthyArmState.Saved) "Start" else "Continue",
        onClick = actions.confirmSetup,
        enabled = state.exercisingArm != null && state.connected && state.supportsExercise,
        height = 64.dp,
    )
}

@Composable
private fun ArmOption(arm: Arm, selected: Boolean, onSelect: () -> Unit) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = if (selected) TealLight else MaterialTheme.colorScheme.surface),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Teal else MaterialTheme.colorScheme.outline),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected, onClick = null)
            Text(
                arm.label,
                style = MaterialTheme.typography.titleLarge,
                color = if (selected) TealDark else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}

@Composable
private fun CalibrationStep(state: ExerciseUiState, actions: ExerciseActions, intro: String) {
    Text(
        intro,
        style = MaterialTheme.typography.titleLarge,
        color = Teal,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
    CalibrationProgressCard(state.calibration)
    if (state.waiting != null) {
        Waiting(state)
        return
    }
    PrimaryButton(
        when (state.calibration.nextStep) {
            1 -> "I'm relaxed"
            2 -> "I'm holding"
            else -> "I'm squeezing"
        },
        onClick = actions.captureCalibrationStep,
        enabled = state.connected && !state.calibration.complete,
        height = 64.dp,
    )
    Hint("Then hold still for 3 seconds.")
    if (state.calibration.nextStep > 1) {
        OutlineAction("Start over", Teal, actions.restartCalibration, Modifier.fillMaxWidth())
    }
}

@Composable
private fun ReferenceRecordStep(state: ExerciseUiState, actions: ExerciseActions) {
    val recording = state.deviceState == DeviceState.RECORDING
    CenteredCurl(state.referenceArm, frame = 200.dp)
    Instruction(
        if (recording) "Curl now" else "Do one slow curl",
        "Go all the way up, then all the way down. Keep your elbow at your side.",
    )
    Waiting(state)
    if (!recording) {
        PrimaryButton("Record", onClick = actions.startReferenceCurl, enabled = state.connected && state.waiting == null, height = 64.dp)
        OutlineAction("Calibrate again", Teal, actions.restartCalibration, Modifier.fillMaxWidth())
    } else {
        OutlineAction("Cancel", MaterialTheme.colorScheme.error, actions.stopReferenceCurl, Modifier.fillMaxWidth(), enabled = state.waiting == null)
    }
}

/** Keep the curl or do it again. Its measurements are saved with the session, for the clinician. */
@Composable
private fun ReferenceReviewStep(state: ExerciseUiState, actions: ExerciseActions) {
    val rep = state.referenceRep ?: return
    val warnings = SessionMetrics.flagNotes(rep.flags)
    Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) {
        Icon(
            if (warnings.isEmpty()) ReBandIcons.CheckCircle else ReBandIcons.Info,
            contentDescription = null,
            tint = if (warnings.isEmpty()) Teal else Orange,
            modifier = Modifier.size(96.dp),
        )
    }
    if (warnings.isEmpty()) {
        Instruction("Curl recorded", "This is your healthy arm. You only do this once.")
    } else {
        Instruction("Try that again", warnings.joinToString(". ") + ".")
    }
    if (state.waiting != null) {
        Waiting(state)
        return
    }
    if (warnings.isEmpty()) {
        PrimaryButton("Save and continue", onClick = actions.acceptReference, height = 64.dp)
        OutlineAction("Record again", Teal, actions.startReferenceCurl, Modifier.fillMaxWidth(), enabled = state.connected)
    } else {
        PrimaryButton("Record again", onClick = actions.startReferenceCurl, enabled = state.connected, height = 64.dp)
        OutlineAction("Save anyway", Teal, actions.acceptReference, Modifier.fillMaxWidth())
    }
}

@Composable
private fun SwitchArmStep(state: ExerciseUiState, actions: ExerciseActions, pager: PagerState) {
    val arm = placementArm(state.step, state.exercisingArm) ?: return
    Instruction(if (state.referenceReused) "Wear it on your ${arm.label.lowercase()}" else "Move it to your ${arm.label.lowercase()}")
    PlacementGuide(arm, pager, onDone = actions.confirmArmSwitched)
}

@Composable
private fun ReadyStep(state: ExerciseUiState, actions: ExerciseActions) {
    SetLabel(state.currentSet, state.setsPlanned)
    CenteredCurl(state.exercisingArm, frame = 200.dp)
    Instruction("Curl slowly, all the way up and down")
    PrimaryButton("Start", onClick = actions.startRecording, enabled = state.canStartRecording, loading = state.waiting != null, height = 64.dp)
    if (!state.canStartRecording && state.waiting == null) {
        Hint(
            when {
                !state.connected -> "Connect your ReBand to start."
                state.deviceState != DeviceState.READY -> "Your ReBand isn't ready. Calibrate again."
                else -> "Waiting for your ReBand…"
            },
        )
    }
    OutlineAction("Calibrate again", Teal, actions.restartCalibration, Modifier.fillMaxWidth(), enabled = state.waiting == null)
}

/** During a set: the rep to do now, one after the other. */
@Composable
private fun RecordingStep(
    state: ExerciseUiState,
    actions: ExerciseActions,
    activation: StateFlow<LiveActivation>,
    emgClipped: StateFlow<Boolean>,
    onConnectWearable: () -> Unit,
) {
    if (state.step == FlowStep.FINISHING) {
        LoadingBlock(state.waiting ?: "Saving…")
        return
    }
    if (state.connectionLostWhileRecording) {
        SetLabel(state.currentSet, state.setsPlanned)
        MessageBanner(
            "Connection lost. Your ReBand is still recording: reconnect to keep your reps. " +
                "If you end now, reps done since then are not saved.",
            isError = true,
        )
        PrimaryButton("Reconnect", onClick = onConnectWearable, height = 64.dp)
        OutlineAction("End session", MaterialTheme.colorScheme.error, actions.endInterruptedSession, Modifier.fillMaxWidth())
        return
    }
    SetLabel(state.currentSet, state.setsPlanned)
    RepetitionCounter(state.repCount, state.targetReps)
    Instruction("Curl your arm")
    RepFeedbackCard(remember(state.lastRep, state.referenceRep) { RepFeedback.of(state.lastRep, state.referenceRep) })
    LiveActivationBar(activation, emgClipped)
    if (state.waiting != null) {
        Waiting(state)
    } else {
        OutlineAction("Stop", MaterialTheme.colorScheme.error, actions.stopRecording, Modifier.fillMaxWidth(), enabled = state.connected)
    }
}

@Composable
private fun LiveActivationBar(activation: StateFlow<LiveActivation>, emgClipped: StateFlow<Boolean>) {
    val level by activation.collectAsState()
    val clipped by emgClipped.collectAsState()
    ActivationBar(level, clipped)
}

/** Between two sets. "Start" only shows when the next set could not start by itself. */
@Composable
private fun RestStep(state: ExerciseUiState, actions: ExerciseActions, onEndSession: () -> Unit) {
    if (state.restSecondsLeft > 0) {
        RestCountdown(state.restSecondsLeft, state.currentSet)
    } else {
        SetLabel(state.currentSet, state.setsPlanned)
        Instruction("Ready for set ${state.currentSet}?")
        if (state.waiting != null) {
            Waiting(state)
            return
        }
        PrimaryButton("Start", onClick = actions.startNextSet, enabled = state.connected && !state.confirmNextSet, height = 64.dp)
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        TextButton(onClick = onEndSession, modifier = Modifier.height(48.dp)) {
            Text("End session", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun SummaryStep(
    state: ExerciseUiState,
    savedSession: (String) -> Flow<SessionWithReps?>,
    previousSession: (String) -> Flow<SessionWithReps?>,
    onDone: () -> Unit,
) {
    val id = state.savedSessionId ?: return
    val flow = remember(id) { savedSession(id) }
    val before = remember(id) { previousSession(id) }
    val data by flow.collectAsState(initial = null)
    val previous by before.collectAsState(initial = null)
    val session = data
    if (session == null) {
        LoadingBlock("Loading saved session…")
        PrimaryButton("Done", onClick = onDone)
    } else {
        PatientSessionReview(session, previous, onDone)
    }
}

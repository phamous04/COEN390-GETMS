package com.example.app

/*
 * ReBand screen previews — no wearable, no Bluetooth, no login needed.
 *
 * How to use: open this file in Android Studio and click "Split" (top-right). Every function
 * marked @Preview is drawn on the right with the made-up data below. Edit a screen's code and the
 * pictures refresh after a quick build. Buttons do nothing here.
 *
 * This file lives in src/debug, so it is only part of test (debug) builds, never a release.
 * To preview a new situation: copy a preview function, rename it, and change the sample data.
 */

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.example.app.ble.DeviceStatus
import com.example.app.ble.RepEvent
import com.example.app.ble.RepFlags
import com.example.app.data.WeeklyActivity
import com.example.app.data.local.ExerciseRepEntity
import com.example.app.data.local.ExerciseSessionEntity
import com.example.app.data.local.SessionStatus
import com.example.app.data.local.SessionWithReps
import com.example.app.data.local.SetType
import com.example.app.ui.components.WearableStatusCard
import com.example.app.ui.exercise.Arm
import com.example.app.ui.exercise.CalibrationProgress
import com.example.app.ui.exercise.CalibrationValues
import com.example.app.ui.exercise.ExerciseActions
import com.example.app.ui.exercise.ExerciseFlowContent
import com.example.app.ui.exercise.ExerciseUiState
import com.example.app.ui.exercise.FlowStep
import com.example.app.ui.screens.HomeScreen
import com.example.app.ui.screens.WearableStatus
import com.example.app.ui.screens.WearableUiState
import com.example.app.ui.theme.AppTheme
import kotlinx.coroutines.flow.flowOf
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

// --- Made-up sample data ---------------------------------------------------------------------

/** What the wearable reports about itself. state: 2 = READY, 3 = RECORDING. */
private fun sampleDevice(state: Int = 2) =
    DeviceStatus(state = state.toByte(), errorFlags = 0, fwVersion = 0x0002, targetReps = 10, extended = true)

private val sampleRep = RepEvent(
    repIndex = 1, startMs = 0, durationMs = 2400, romX10 = 1350, peakActivationX10 = 820,
    meanActivationX10 = 450, twistDeg = 5, swingDeg = 4, planeDeg = 3, flags = RepFlags.CLEAN,
)

private val sampleCalibration = CalibrationValues(romRefX10 = 1400, mvcMv = 1800, baselineMv = 120)

/** A connected wearable, right arm exercising, healthy left arm as reference. */
private val connected = ExerciseUiState(
    exercisingArm = Arm.RIGHT,
    connected = true,
    supportsExercise = true,
    deviceName = "ReBand-Demo",
    deviceStatus = sampleDevice(),
)

/** One finished session saved on the phone (8 reps, 6 clean). */
private fun sampleSession(daysAgo: Long = 0): SessionWithReps {
    val start = LocalDate.now().minusDays(daysAgo).atTime(10, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val id = "demo-$daysAgo"
    val reps = (1..8).map { i ->
        ExerciseRepEntity(
            sessionId = id, setType = SetType.EXERCISE, repIndex = i, startMs = i * 3000L, durationMs = 2500,
            romX10 = 1200 + i * 10, peakActivationX10 = 700 + i * 5, meanActivationX10 = 400, twistDeg = 6,
            swingDeg = 5, planeDeg = 4, flags = if (i <= 6) RepFlags.CLEAN else RepFlags.NOT_CLEAN_SWING,
        )
    } + ExerciseRepEntity(id, SetType.REFERENCE, 1, 0, 2400, 1350, 820, 450, 5, 4, 3, RepFlags.CLEAN)
    return SessionWithReps(
        ExerciseSessionEntity(
            id = id, patientId = "demo", exercisingArm = "right", referenceArm = "left",
            status = SessionStatus.COMPLETED, createdAtMillis = start, startedAtMillis = start,
            endedAtMillis = start + 30_000, durationMs = 30_000, repCount = 8, cleanRepCount = 6, targetReps = 10,
            referenceRomRefX10 = 1400, referenceMvcMv = 1800, referenceBaselineMv = 120,
            exerciseRomRefX10 = 1300, exerciseMvcMv = 1700, exerciseBaselineMv = 130,
            deviceName = "ReBand-Demo", updatedAtMillis = start,
        ),
        reps,
    )
}

private fun sampleWeek(sessions: List<SessionWithReps>) =
    WeeklyActivity.compute(sessions, LocalDate.now(), ZoneId.systemDefault(), DayOfWeek.SUNDAY)

@Composable
private fun ExercisePreview(state: ExerciseUiState) = AppTheme {
    ExerciseFlowContent(
        state = state,
        actions = ExerciseActions(), // every button does nothing in a preview
        savedSession = { flowOf(sampleSession()) },
        onBack = {},
        onConnectWearable = {},
        onOpenHistory = {},
        onDone = {},
    )
}

// --- Wearable status card (Home screen version) ----------------------------------------------

@Composable
private fun CardPreview(state: WearableUiState) = AppTheme { WearableStatusCard(state, simple = true) }

@Preview(name = "Card – Not connected", showBackground = true)
@Composable fun CardNotConnected() = CardPreview(WearableUiState(WearableStatus.NotConnected))

@Preview(name = "Card – Searching", showBackground = true)
@Composable fun CardSearching() = CardPreview(WearableUiState(WearableStatus.Scanning))

@Preview(name = "Card – Connecting", showBackground = true)
@Composable fun CardConnecting() = CardPreview(WearableUiState(WearableStatus.Connecting, deviceName = "Reband demo"))

@Preview(name = "Card – Ready", showBackground = true)
@Composable fun CardReady() = CardPreview(WearableUiState(WearableStatus.Connected, deviceName = "ReBand-Demo", deviceStatus = sampleDevice()))

@Preview(name = "Card – Failed", showBackground = true)
@Composable fun CardFailed() = CardPreview(WearableUiState(WearableStatus.Failed, error = "Readable not reached on device."))

@Preview(name = "Card – Bluetooth off", showBackfground = true)
@Composable fun CardBluetoothOff() = CardPreview(WearableUiState(WearableStatus.BluetoothOff))

// --- Patient Home screen ---------------------------------------------------------------------

@Composable
private fun HomePreview(name: String?, wearable: WearableUiState, sessions: List<SessionWithReps>) = AppTheme {
    HomeScreen(
        fullName = name,
        wearable = wearable,
        weekly = sampleWeek(sessions),
        onConnectWearable = {}, onStartExercise = {}, onOpenHistory = {}, onOpenSession = {},
    )
}

@Preview(name = "Home – New patient", showBackground = true, heightDp = 900)
@Composable fun HomeNewPatient() = HomePreview("Sara", WearableUiState(WearableStatus.NotConnected), emptyList())

@Preview(name = "Home – Workouts this week, wearable ready", showBackground = true, heightDp = 1000)
@Composable fun HomeActiveWeek() = HomePreview(
    "Sara",
    WearableUiState(WearableStatus.Connected, deviceName = "ReBand-Demo", deviceStatus = sampleDevice()),
    listOf(sampleSession(0), sampleSession(1), sampleSession(3)),
)

@Preview(name = "Home – No name set", showBackground = true, heightDp = 900)
@Composable fun HomeNoName() = HomePreview(null, WearableUiState(WearableStatus.NotConnected), emptyList())

// --- Bicep Curl exercise flow, one preview per step ------------------------------------------

@Preview(name = "Exercise 1 – Setup (pick arm)", showBackground = true, heightDp = 900)
@Composable fun ExSetup() = ExercisePreview(connected.copy(step = FlowStep.SETUP))

@Preview(name = "Exercise 1b – Setup, wearable not connected", showBackground = true, heightDp = 900)
@Composable fun ExSetupDisconnected() = ExercisePreview(ExerciseUiState(step = FlowStep.SETUP))

@Preview(name = "Exercise 2 – Healthy arm calibration (step 2 of 3)", showBackground = true, heightDp = 900)
@Composable fun ExReferenceCalibration() = ExercisePreview(
    connected.copy(step = FlowStep.REFERENCE_CALIBRATION, calibration = CalibrationProgress(nextStep = 2)),
)

@Preview(name = "Exercise 2b – Calibration capturing", showBackground = true, heightDp = 900)
@Composable fun ExCalibrationWaiting() = ExercisePreview(
    connected.copy(step = FlowStep.REFERENCE_CALIBRATION, calibration = CalibrationProgress(nextStep = 1, capturing = 1), waiting = "Capturing… hold still"),
)

@Preview(name = "Exercise 3 – Record reference curl", showBackground = true, heightDp = 900)
@Composable fun ExReferenceRecord() = ExercisePreview(
    connected.copy(step = FlowStep.REFERENCE_RECORD, calibration = CalibrationProgress(nextStep = 4)),
)

@Preview(name = "Exercise 3b – Recording reference curl", showBackground = true, heightDp = 900)
@Composable fun ExReferenceRecording() = ExercisePreview(
    connected.copy(step = FlowStep.REFERENCE_RECORD, deviceStatus = sampleDevice(state = 3)),
)

@Preview(name = "Exercise 4 – Review reference", showBackground = true, heightDp = 1000)
@Composable fun ExReferenceReview() = ExercisePreview(
    connected.copy(step = FlowStep.REFERENCE_REVIEW, referenceRep = sampleRep, referenceCalibration = sampleCalibration),
)

@Preview(name = "Exercise 5 – Switch arms", showBackground = true, heightDp = 900)
@Composable fun ExSwitchArm() = ExercisePreview(connected.copy(step = FlowStep.SWITCH_ARM))

@Preview(name = "Exercise 6 – Exercising arm calibration", showBackground = true, heightDp = 900)
@Composable fun ExExerciseCalibration() = ExercisePreview(
    connected.copy(step = FlowStep.EXERCISE_CALIBRATION, calibration = CalibrationProgress(nextStep = 3)),
)

@Preview(name = "Exercise 7 – Ready to start", showBackground = true, heightDp = 900)
@Composable fun ExReady() = ExercisePreview(
    connected.copy(
        step = FlowStep.READY, targetReps = 10, referenceRep = sampleRep,
        referenceCalibration = sampleCalibration, exerciseCalibration = sampleCalibration,
    ),
)

@Preview(name = "Exercise 8 – Recording (7 of 10 reps)", showBackground = true, heightDp = 900)
@Composable fun ExRecording() = ExercisePreview(
    connected.copy(step = FlowStep.RECORDING, deviceStatus = sampleDevice(state = 3), repCount = 7, cleanCount = 6, targetReps = 10, elapsedMs = 42_000),
)

@Preview(name = "Exercise 8b – Connection lost while recording", showBackground = true, heightDp = 900)
@Composable fun ExRecordingLost() = ExercisePreview(
    connected.copy(step = FlowStep.RECORDING, connected = false, repCount = 4, targetReps = 10, elapsedMs = 25_000, connectionLostWhileRecording = true),
)

@Preview(name = "Exercise 9 – Saving session", showBackground = true, heightDp = 900)
@Composable fun ExFinishing() = ExercisePreview(
    connected.copy(step = FlowStep.FINISHING, repCount = 10, targetReps = 10, elapsedMs = 60_000),
)

@Preview(name = "Exercise 10 – Session summary", showBackground = true, heightDp = 1600)
@Composable fun ExSummary() = ExercisePreview(
    connected.copy(step = FlowStep.SUMMARY, savedSessionId = "demo-0"),
)

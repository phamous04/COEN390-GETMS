package com.example.app

/* Previews: exercise steps 09–15, from set 1 to the summary. See ReBandPreviews.kt for how to use these files. */

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.example.app.data.LiveActivation
import com.example.app.ui.exercise.CalibrationProgress
import com.example.app.ui.exercise.FlowStep

@Preview(name = "Exercise 09 – Ready for set 1", heightDp = 900)
@Composable fun ExReady() = ExercisePreview(
    connected.copy(
        step = FlowStep.READY, referenceRep = sampleRep,
        referenceCalibration = sampleCalibration, exerciseCalibration = sampleCalibration,
    ),
)

@Preview(name = "Exercise 10 – Recording set 1 (3 of 5 reps)", heightDp = 900)
@Composable fun ExRecording() = ExercisePreview(
    connected.copy(step = FlowStep.RECORDING, deviceStatus = sampleDevice(state = 3), repCount = 3, cleanCount = 3, elapsedMs = 9_000),
)

@Preview(name = "Exercise 10a – Rep after a flagged one", heightDp = 900)
@Composable fun ExRepTip() = ExercisePreview(
    connected.copy(step = FlowStep.RECORDING, deviceStatus = sampleDevice(state = 3), repCount = 2, lastRep = flaggedRep),
    activation = LiveActivation.Level(118),
)

@Preview(name = "Exercise 10c – Good rep", heightDp = 900)
@Composable fun ExRepGood() = ExercisePreview(
    connected.copy(step = FlowStep.RECORDING, deviceStatus = sampleDevice(state = 3), repCount = 2, lastRep = sampleRep, referenceRep = sampleRep),
    activation = LiveActivation.Level(240), clipped = true,
)

@Preview(name = "Exercise 10d – Too fast, no healthy-arm value", heightDp = 900)
@Composable fun ExRepFast() = ExercisePreview(
    connected.copy(
        step = FlowStep.RECORDING, deviceStatus = sampleDevice(state = 3), repCount = 2,
        lastRep = sampleRep.copy(durationMs = 1000), referenceRep = sampleRep,
    ),
    activation = LiveActivation.NoReference,
)

@Preview(name = "Exercise 10b – Connection lost while recording", heightDp = 900)
@Composable fun ExRecordingLost() = ExercisePreview(
    connected.copy(step = FlowStep.RECORDING, connected = false, repCount = 3, elapsedMs = 9_000, connectionLostWhileRecording = true),
)

@Preview(name = "Exercise 11 – Rest between sets (countdown)", heightDp = 1500)
@Composable fun ExRest() = ExercisePreview(afterSet1.copy(step = FlowStep.REST_BETWEEN_SETS, restSecondsLeft = 8))

@Preview(name = "Exercise 11b – Rest is over", heightDp = 1500)
@Composable fun ExRestOver() = ExercisePreview(afterSet1.copy(step = FlowStep.REST_BETWEEN_SETS, restSecondsLeft = 0))

@Preview(name = "Exercise 11c – Rest, wearable disconnected", heightDp = 1500)
@Composable fun ExRestDisconnected() = ExercisePreview(
    afterSet1.copy(step = FlowStep.REST_BETWEEN_SETS, restSecondsLeft = 0, connected = false),
)

@Preview(name = "Exercise 12 – Calibrate again before set 2", heightDp = 900)
@Composable fun ExRecalibrateSet2() = ExercisePreview(
    afterSet1.copy(step = FlowStep.EXERCISE_CALIBRATION, calibration = CalibrationProgress(nextStep = 1)),
)

@Preview(name = "Exercise 12b – Ready for set 2", heightDp = 900)
@Composable fun ExReadySet2() = ExercisePreview(afterSet1.copy(step = FlowStep.READY))

@Preview(name = "Exercise 13 – Recording set 2", heightDp = 900)
@Composable fun ExRecordingSet2() = ExercisePreview(
    afterSet1.copy(step = FlowStep.RECORDING, deviceStatus = sampleDevice(state = 3), repCount = 2, cleanCount = 2, elapsedMs = 6_000),
)

@Preview(name = "Exercise 14 – Saving session", heightDp = 900)
@Composable fun ExFinishing() = ExercisePreview(afterSet1.copy(step = FlowStep.FINISHING, elapsedMs = 16_000))

@Preview(name = "Exercise 15 – Session summary", heightDp = 1900)
@Composable fun ExSummary() = ExercisePreview(connected.copy(step = FlowStep.SUMMARY, savedSessionId = "demo-0"))

package com.example.app

/* Previews: exercise steps 01–08, from setup to calibrating the exercising arm. See ReBandPreviews.kt for how to use these files. */

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.example.app.ui.exercise.Arm
import com.example.app.ui.exercise.CalibrationProgress
import com.example.app.ui.exercise.ExerciseUiState
import com.example.app.ui.exercise.FlowStep
import com.example.app.ui.exercise.HealthyArmState
import com.example.app.ui.exercise.PlacementPages

@Preview(name = "Exercise 01 – Setup (pick arm)", heightDp = 1200)
@Composable fun ExSetup() = ExercisePreview(connected.copy(step = FlowStep.SETUP))

@Preview(name = "Exercise 01 – Setup, healthy arm already saved", heightDp = 900)
@Composable fun ExSetupReturning() = ExercisePreview(
    connected.copy(step = FlowStep.SETUP, healthyArm = HealthyArmState.Saved(Arm.LEFT)),
)

@Preview(name = "Exercise 01 – Healthy arm couldn't be loaded", heightDp = 900)
@Composable fun ExSetupFailed() = ExercisePreview(
    connected.copy(step = FlowStep.SETUP, healthyArm = HealthyArmState.Failed(OFFLINE)),
)

@Preview(name = "Exercise 01b – Setup, wearable not connected", heightDp = 1200)
@Composable fun ExSetupDisconnected() = ExercisePreview(ExerciseUiState(step = FlowStep.SETUP))

@Preview(name = "Exercise 01c – Error and notice messages", heightDp = 1300)
@Composable fun ExMessages() = ExercisePreview(
    connected.copy(step = FlowStep.SETUP, error = "Sample error message.", notice = "Sample information message."),
)

@Preview(name = "Exercise 02 – Placement guide, first page", heightDp = 1000)
@Composable fun ExPlacementFirst() = ExercisePreview(connected.copy(step = FlowStep.PLACEMENT))

@Preview(name = "Exercise 02b – Placement guide, second page", heightDp = 1000)
@Composable fun ExPlacementSecond() = ExercisePreview(connected.copy(step = FlowStep.PLACEMENT), guidePage = 1)

@Preview(name = "Exercise 02c – Placement guide, last page", heightDp = 1000)
@Composable fun ExPlacementLast() = ExercisePreview(connected.copy(step = FlowStep.PLACEMENT), guidePage = PlacementPages.size - 1)

@Preview(name = "Exercise 03 – Healthy arm calibration (step 2 of 3)", heightDp = 900)
@Composable fun ExReferenceCalibration() = ExercisePreview(
    connected.copy(step = FlowStep.REFERENCE_CALIBRATION, calibration = CalibrationProgress(nextStep = 2)),
)

@Preview(name = "Exercise 03b – Calibration capturing", heightDp = 900)
@Composable fun ExCalibrationWaiting() = ExercisePreview(
    connected.copy(step = FlowStep.REFERENCE_CALIBRATION, calibration = CalibrationProgress(nextStep = 1, capturing = 1), waiting = "Capturing… hold still"),
)

@Preview(name = "Exercise 04 – Tutorial (how to curl)", heightDp = 900)
@Composable fun ExTutorial() = ExercisePreview(connected.copy(step = FlowStep.TUTORIAL))

@Preview(name = "Exercise 05 – Record reference curl", heightDp = 900)
@Composable fun ExReferenceRecord() = ExercisePreview(
    connected.copy(step = FlowStep.REFERENCE_RECORD, calibration = CalibrationProgress(nextStep = 4)),
)

@Preview(name = "Exercise 05b – Recording reference curl", heightDp = 900)
@Composable fun ExReferenceRecording() = ExercisePreview(
    connected.copy(step = FlowStep.REFERENCE_RECORD, deviceStatus = sampleDevice(state = 3)),
)

@Preview(name = "Exercise 06 – Review reference", heightDp = 900)
@Composable fun ExReferenceReview() = ExercisePreview(
    connected.copy(
        step = FlowStep.REFERENCE_REVIEW, referenceRep = sampleRep,
        referenceCalibration = sampleCalibration, referenceAnalysis = referenceAnalysis,
    ),
)

@Preview(name = "Exercise 06b – Review reference, flagged", heightDp = 1000)
@Composable fun ExReferenceFlagged() = ExercisePreview(
    connected.copy(step = FlowStep.REFERENCE_REVIEW, referenceRep = flaggedRep, referenceCalibration = sampleCalibration),
)

@Preview(name = "Exercise 07 – Switch arms", heightDp = 1100)
@Composable fun ExSwitchArm() = ExercisePreview(connected.copy(step = FlowStep.SWITCH_ARM))

@Preview(name = "Exercise 07b – Returning patient puts the ReBand on", heightDp = 1100)
@Composable fun ExWearReturning() = ExercisePreview(
    connected.copy(step = FlowStep.SWITCH_ARM, referenceReused = true, healthyArm = HealthyArmState.Saved(Arm.LEFT)),
)

@Preview(name = "Exercise 08 – Exercising arm calibration", heightDp = 900)
@Composable fun ExExerciseCalibration() = ExercisePreview(
    connected.copy(step = FlowStep.EXERCISE_CALIBRATION, calibration = CalibrationProgress(nextStep = 3)),
)

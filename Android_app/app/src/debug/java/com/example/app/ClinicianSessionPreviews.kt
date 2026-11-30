package com.example.app

/* Previews: what a clinician sees for one patient: trends, session details and raw EMG. See ReBandPreviews.kt for how to use these files. */

import com.example.app.data.local.toMeasure
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.example.app.data.SessionRecording
import com.example.app.data.analysis.RawSetInput
import com.example.app.data.analysis.RawTimeline
import com.example.app.data.local.ExerciseRepEntity
import com.example.app.data.local.SetType
import com.example.app.ui.history.RawEmgCard
import com.example.app.ui.pairing.ClinicianPatientHistoryContent
import com.example.app.ui.pairing.ClinicianSessionDetailContent
import com.example.app.ui.pairing.OverviewState
import com.example.app.ui.pairing.PairingPage
import com.example.app.ui.pairing.PatientProgressContent
import com.example.app.ui.pairing.PatientSessionsState
import com.example.app.ui.pairing.RawEmgState

@Composable
internal fun PatientPagePreview(
    overview: OverviewState = OverviewState.Ok(samplePatient),
    sessions: PatientSessionsState = PatientSessionsState.Loading,
) = Screen {
    PatientProgressContent(overview, emptySet(), {}, {}, {}) { ClinicianPatientHistoryContent(sessions, {}, {}) }
}

@Preview(name = "Patient page – Trends and sessions", heightDp = 2000)
@Composable fun PatientPageFull() = PatientPagePreview(sessions = PatientSessionsState.Ok("demo", sampleHistory))

@Preview(name = "Patient page – No sessions shared", heightDp = 900)
@Composable fun PatientPageEmpty() = PatientPagePreview(sessions = PatientSessionsState.Ok("demo", emptyList()))

@Preview(name = "Patient page – Loading sessions", heightDp = 800)
@Composable fun PatientPageLoading() = PatientPagePreview()

@Preview(name = "Patient page – Sessions couldn't load", heightDp = 800)
@Composable fun PatientPageError() = PatientPagePreview(sessions = PatientSessionsState.Failed(OFFLINE))

@Preview(name = "Patient page – No access", heightDp = 800)
@Composable fun PatientPageNoAccess() = PatientPagePreview(overview = OverviewState.NoAccess)

internal val sampleLinks = listOf(
    SessionRecording("rec-ref", SetType.REFERENCE, 1, 0),
    SessionRecording("rec-1", SetType.EXERCISE, 1, 0),
    SessionRecording("rec-2", SetType.EXERCISE, 2, 0),
)

internal fun rawInput(type: String, set: Int, reps: List<ExerciseRepEntity>) =
    RawSetInput(type, set, sampleEmg(reps, 1000), armCalibration, reps.map { it.toMeasure() })

internal val sampleTimeline by lazy {
    RawTimeline.of(
        listOf(
            rawInput(SetType.REFERENCE, 1, listOf(sampleReference("demo"))),
            rawInput(SetType.EXERCISE, 1, sampleSet("demo", 1, 0)),
            rawInput(SetType.EXERCISE, 2, sampleSet("demo", 2, 0)),
        ),
    )
}

@Composable
internal fun ClinicianSessionPreview(state: PatientSessionsState, rawEmg: RawEmgState = RawEmgState.Idle) = Screen {
    ClinicianSessionDetailContent(state, rawEmg, "demo", "demo-0", {}, {}, { _, _ -> })
}

@Preview(name = "Clinician session – Full details, top", heightDp = 2000)
@Composable fun ClinicianSessionFull() = ClinicianSessionPreview(
    PatientSessionsState.Ok("demo", listOf(sampleSession(0)), mapOf("demo-0" to sampleLinks)),
)

@Preview(name = "Clinician session – No access", heightDp = 800)
@Composable fun ClinicianSessionNoAccess() = ClinicianSessionPreview(PatientSessionsState.NoAccess)

@Composable
internal fun RawEmgPreview(state: RawEmgState, links: List<SessionRecording> = sampleLinks) = Screen {
    PairingPage("Raw EMG") { RawEmgCard(sampleSession(0), links, state) {} }
}

@Preview(name = "Raw EMG – Chart", heightDp = 800)
@Composable fun RawEmgChartShown() = RawEmgPreview(RawEmgState.Ready("demo-0", sampleTimeline, emptyList()))

@Preview(name = "Raw EMG – Before loading", heightDp = 500)
@Composable fun RawEmgBefore() = RawEmgPreview(RawEmgState.Idle)

@Preview(name = "Raw EMG – Downloading", heightDp = 500)
@Composable fun RawEmgLoading() = RawEmgPreview(RawEmgState.Loading("demo-0"))

@Preview(name = "Raw EMG – Failed", heightDp = 500)
@Composable fun RawEmgFailed() = RawEmgPreview(RawEmgState.Failed("demo-0", OFFLINE))

@Preview(name = "Raw EMG – No recording", heightDp = 500)
@Composable fun RawEmgNone() = RawEmgPreview(RawEmgState.Idle, emptyList())

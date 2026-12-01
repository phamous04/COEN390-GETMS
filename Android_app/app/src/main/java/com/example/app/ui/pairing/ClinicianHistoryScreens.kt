package com.example.app.ui.pairing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.example.app.data.SessionRecording
import com.example.app.data.local.SessionWithReps
import com.example.app.ui.components.ReBandIcons
import com.example.app.ui.history.ExportCsvAction
import com.example.app.ui.history.HealthyArmReferenceCard
import com.example.app.ui.history.PatientTrends
import com.example.app.ui.history.RawEmgCard
import com.example.app.ui.history.SessionDetailPage
import com.example.app.ui.history.SessionHistoryList
import com.example.app.ui.theme.Teal

/**
 * Assigned patient's sessions as the server returns them for this clinician (read-only): the
 * trends across them, a CSV export of every rep, then the list.
 */
@Composable
fun ClinicianPatientHistory(viewModel: ClinicianHistoryViewModel, onOpenSession: (String) -> Unit, onRetry: () -> Unit) {
    val state by viewModel.sessions.collectAsState()
    ClinicianPatientHistoryContent(state, onOpenSession, onRetry)
}

/** Draws the history from [state]; no ViewModel needed (used by previews). */
@Composable
internal fun ClinicianPatientHistoryContent(state: PatientSessionsState, onOpenSession: (String) -> Unit, onRetry: () -> Unit) {
    when (val s = state) {
        PatientSessionsState.Loading -> LoadingBlock("Loading exercise history…")
        is PatientSessionsState.Failed -> ErrorBlock(s.message, onRetry)
        PatientSessionsState.NoAccess -> EmptyState(
            ReBandIcons.People,
            "No access",
            "This patient's exercise records are not shared with you.",
        )
        is PatientSessionsState.Ok -> {
            if (s.sessions.isNotEmpty()) {
                HealthyArmReferenceCard(s.sessions)
                PatientTrends(s.sessions)
                ExportCsvAction("Export all sessions (CSV)", s.sessions)
            }
            SessionHistoryList(
                s.sessions,
                onOpenSession,
                emptyTitle = "No sessions shared yet",
                emptyMessage = "Sessions appear here after the patient finishes one and their phone uploads it.",
            )
        }
    }
}

/** One session in full, with its raw EMG on request and a CSV export of its reps. */
@Composable
fun ClinicianSessionDetail(viewModel: ClinicianHistoryViewModel, patientId: String, sessionId: String, onBack: () -> Unit) {
    val state by viewModel.sessions.collectAsState()
    val rawEmg by viewModel.rawEmg.collectAsState()
    // The raw signal is held in memory only while its session is on screen.
    DisposableEffect(sessionId) { onDispose { viewModel.clearRawEmg() } }
    ClinicianSessionDetailContent(
        state = state,
        rawEmg = rawEmg,
        patientId = patientId,
        sessionId = sessionId,
        onBack = onBack,
        onRetry = { viewModel.loadPatient(patientId) },
        onLoadRawEmg = viewModel::loadRawEmg,
    )
}

/** Draws one session from [state]; no ViewModel needed (used by previews). */
@Composable
internal fun ClinicianSessionDetailContent(
    state: PatientSessionsState,
    rawEmg: RawEmgState,
    patientId: String,
    sessionId: String,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onLoadRawEmg: (SessionWithReps, List<SessionRecording>) -> Unit,
) {
    when (val s = state) {
        PatientSessionsState.NoAccess -> PairingPage("Session details", onBack = onBack) {
            EmptyState(ReBandIcons.People, "No access", "This patient is no longer connected to you, so their records can't be shown.") {
                OutlineAction("Back", Teal, onBack)
            }
        }
        is PatientSessionsState.Failed -> PairingPage("Session details", onBack = onBack) {
            ErrorBlock(s.message, onRetry)
        }
        PatientSessionsState.Loading -> SessionDetailPage(null, loaded = false, onBack = onBack)
        is PatientSessionsState.Ok -> SessionDetailPage(
            data = if (s.patientId == patientId) s.sessions.firstOrNull { it.session.id == sessionId } else null,
            loaded = s.patientId == patientId,
            onBack = onBack,
        ) { data ->
            val recordings = s.recordings[data.session.id].orEmpty()
            RawEmgCard(data, recordings, rawEmg) { onLoadRawEmg(data, recordings) }
            ExportCsvAction("Export this session (CSV)", listOf(data))
        }
    }
}

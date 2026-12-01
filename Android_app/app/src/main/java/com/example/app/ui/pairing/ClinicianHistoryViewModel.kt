package com.example.app.ui.pairing

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.app.data.ExerciseSessionRepository
import com.example.app.data.PlanLimits
import com.example.app.data.RawEmgLoader
import com.example.app.data.RehabPlanRepository
import com.example.app.data.SessionRecording
import com.example.app.data.analysis.RawTimeline
import com.example.app.data.local.RehabPlanEntity
import com.example.app.data.local.SessionWithReps
import com.example.app.data.remote.PatientActivity
import com.example.app.data.remote.RemotePlans
import com.example.app.data.remote.RemoteSessions
import com.example.app.data.remote.SupabaseRecordingDownloader
import com.example.app.data.remote.pairingMessage
import com.example.app.data.rehabPlanMessage
import com.example.app.data.sessionSyncMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface PatientSessionsState {
    data object Loading : PatientSessionsState
    /** [recordings]: the raw sensor files linked to each session, by session id. */
    data class Ok(
        val patientId: String,
        val sessions: List<SessionWithReps>,
        val recordings: Map<String, List<SessionRecording>> = emptyMap(),
    ) : PatientSessionsState
    /** The server refused: not assigned, assignment revoked, or clinician not verified. */
    data object NoAccess : PatientSessionsState
    data class Failed(val message: String) : PatientSessionsState
}

/** The plan of the patient whose page is open. */
data class PatientPlanState(
    val patientId: String = "",
    /** Every version, newest first; null until the server has shared them. */
    val plans: List<RehabPlanEntity>? = null,
    val saving: Boolean = false,
    /** Why the plans could not be loaded, or why the last save failed. */
    val error: String? = null,
)

/** The raw EMG of the session the clinician asked for. It is only ever loaded on request. */
sealed interface RawEmgState {
    data object Idle : RawEmgState
    data class Loading(val sessionId: String) : RawEmgState
    /** [timeline] is null when none of the session's files could be shown; [notes] say why. */
    data class Ready(val sessionId: String, val timeline: RawTimeline?, val notes: List<String>) : RawEmgState
    data class Failed(val sessionId: String, val message: String) : RawEmgState
}

/**
 * Read-only clinician view of assigned patients' exercise sessions, and the plan the clinician
 * prescribes ([savePlan], the only thing this screen changes). Data is never cached on the
 * clinician's phone beyond this ViewModel, and every screen open re-asks the server, which checks
 * the live assignment (so a removed patient's records disappear on the next read). Raw EMG is
 * downloaded from Storage on request, again under the server's access check, and kept in memory only.
 */
class ClinicianHistoryViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ExerciseSessionRepository.get(app)
    private val planRepo = RehabPlanRepository.get(app)
    private val rawLoader = RawEmgLoader(File(app.cacheDir, "raw_emg"), SupabaseRecordingDownloader()::download)

    private val _activity = MutableStateFlow<Map<String, PatientActivity>>(emptyMap())
    val activity: StateFlow<Map<String, PatientActivity>> = _activity.asStateFlow()

    private val _sessions = MutableStateFlow<PatientSessionsState>(PatientSessionsState.Loading)
    val sessions: StateFlow<PatientSessionsState> = _sessions.asStateFlow()

    private val _rawEmg = MutableStateFlow<RawEmgState>(RawEmgState.Idle)
    val rawEmg: StateFlow<RawEmgState> = _rawEmg.asStateFlow()

    private val _plan = MutableStateFlow(PatientPlanState())
    val plan: StateFlow<PatientPlanState> = _plan.asStateFlow()

    private var loadJob: Job? = null
    private var planJob: Job? = null
    private var rawJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) { rawLoader.clear() }
    }

    fun refreshActivity() {
        viewModelScope.launch {
            runCatching { repo.assignedPatientsActivity() }
                .onSuccess { list -> _activity.value = list.associateBy { it.patientId } }
                .onFailure { _activity.value = emptyMap() }
        }
    }

    fun loadPatient(patientId: String) {
        loadPlan(patientId)
        loadJob?.cancel()
        val current = _sessions.value
        if (current !is PatientSessionsState.Ok || current.patientId != patientId) _sessions.value = PatientSessionsState.Loading
        loadJob = viewModelScope.launch {
            _sessions.value = try {
                when (val r = repo.patientSessions(patientId)) {
                    is RemoteSessions.Ok -> PatientSessionsState.Ok(patientId, r.sessions, r.recordings)
                    RemoteSessions.NoAccess -> {
                        clearRawEmg()
                        PatientSessionsState.NoAccess
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                PatientSessionsState.Failed(e.pairingMessage)
            }
        }
    }

    private fun loadPlan(patientId: String) {
        if (_plan.value.patientId != patientId) {
            _plan.value = PatientPlanState(patientId)
        } else if (_plan.value.saving) {
            return // The save answers with the same list, only newer.
        }
        planJob?.cancel()
        _plan.update { it.copy(error = null) }
        planJob = viewModelScope.launch {
            try {
                showPlans(patientId, planRepo.patientPlans(patientId))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // An old copy is not shown as the current plan, and can't be edited.
                updatePlan(patientId) { it.copy(plans = null, error = rehabPlanMessage(e)) }
            }
        }
    }

    /** Prescribes a plan. [onSaved] is called only after the server has stored it. */
    fun savePlan(patientId: String, sessionsPerWeek: Int, repsPerSession: Int, onSaved: () -> Unit) {
        val current = _plan.value
        if (current.patientId != patientId || current.saving) return
        if (!PlanLimits.valid(sessionsPerWeek, repsPerSession)) return
        planJob?.cancel()
        _plan.value = current.copy(saving = true, error = null)
        viewModelScope.launch {
            try {
                val answer = planRepo.prescribe(patientId, sessionsPerWeek, repsPerSession)
                showPlans(patientId, answer)
                if (answer is RemotePlans.Ok && _plan.value.patientId == patientId) onSaved()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                updatePlan(patientId) { it.copy(saving = false, error = rehabPlanMessage(e)) }
            }
        }
    }

    private fun showPlans(patientId: String, answer: RemotePlans) = updatePlan(patientId) {
        when (answer) {
            is RemotePlans.Ok -> PatientPlanState(patientId, answer.plans)
            RemotePlans.NoAccess ->
                PatientPlanState(patientId, error = "This patient is no longer connected to you, so their plan can't be shown or changed.")
        }
    }

    /** A late answer about one patient never changes another patient's page. */
    private fun updatePlan(patientId: String, change: (PatientPlanState) -> PatientPlanState) =
        _plan.update { if (it.patientId == patientId) change(it) else it }

    /**
     * Downloads and reads the raw sensor files of [session] ([recordings], as the server linked
     * them). Storage decides on every file whether this clinician may still read it.
     */
    fun loadRawEmg(session: SessionWithReps, recordings: List<SessionRecording>) {
        val sessionId = session.session.id
        rawJob?.cancel()
        _rawEmg.value = RawEmgState.Loading(sessionId)
        rawJob = viewModelScope.launch {
            _rawEmg.value = try {
                val raw = withContext(Dispatchers.IO) { rawLoader.load(session, recordings) }
                RawEmgState.Ready(sessionId, raw.timeline, raw.notes)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                RawEmgState.Failed(sessionId, sessionSyncMessage(e))
            }
        }
    }

    /** Drops the raw EMG held in memory, e.g. when the clinician leaves the session. */
    fun clearRawEmg() {
        rawJob?.cancel()
        _rawEmg.value = RawEmgState.Idle
    }

    /** Drops a patient's data from memory, e.g. right after the clinician removed them. */
    fun forget(patientId: String) {
        _activity.update { it - patientId }
        if (_plan.value.patientId == patientId) {
            planJob?.cancel()
            _plan.value = PatientPlanState()
        }
        val current = _sessions.value
        if (current is PatientSessionsState.Ok && current.patientId == patientId) {
            _sessions.value = PatientSessionsState.NoAccess
            clearRawEmg()
        }
    }
}

package com.example.app.ui.exercise

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.app.RecordingApplication
import com.example.app.ble.BleManager
import com.example.app.ble.DeviceErrors
import com.example.app.ble.DeviceState
import com.example.app.ble.DeviceStatus
import com.example.app.ble.GattConstants
import com.example.app.ble.RepEvent
import com.example.app.ble.RepFlags
import com.example.app.data.ExerciseSessionRepository
import com.example.app.data.ActivationMeter
import com.example.app.data.GoalProgress
import com.example.app.data.HealthyArmLookup
import com.example.app.data.HealthyArmRepository
import com.example.app.data.LiveActivation
import com.example.app.data.RecordingLabels
import com.example.app.data.RehabPlanRepository
import com.example.app.data.analysis.AnalysisJson
import com.example.app.data.analysis.ArmCalibration
import com.example.app.data.analysis.SampleBuffer
import com.example.app.data.analysis.SetAnalysis
import com.example.app.data.analysis.SetAnalyzer
import com.example.app.data.local.ExerciseRepEntity
import com.example.app.data.local.ExerciseSessionEntity
import com.example.app.data.local.ExerciseSetAnalysisEntity
import com.example.app.data.local.HealthyArmEntity
import com.example.app.data.local.InterruptionReason
import com.example.app.data.local.SessionStatus
import com.example.app.data.local.SetType
import com.example.app.data.local.toMeasure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

enum class Arm(val db: String, val label: String) {
    LEFT("left", "Left arm"), RIGHT("right", "Right arm");

    val other: Arm get() = if (this == LEFT) RIGHT else LEFT

    companion object {
        fun of(db: String) = entries.firstOrNull { it.db == db }
    }
}

enum class FlowStep {
    /** Pick the exercising arm (the healthy arm is the other one). */
    SETUP,
    /** How to wear the ReBand, shown for the healthy arm before its calibration. */
    PLACEMENT,
    /** Calibrate the wearable on the healthy arm. */
    REFERENCE_CALIBRATION,
    /** What one curl looks like, shown once the healthy arm is calibrated. */
    TUTORIAL,
    /** Record one controlled reference curl. */
    REFERENCE_RECORD,
    /** Show the captured reference rep: accept or redo. */
    REFERENCE_REVIEW,
    /** Move the wearable to the exercising arm (same placement guide, for that arm). */
    SWITCH_ARM,
    /** Calibrate again on the exercising arm. */
    EXERCISE_CALIBRATION,
    /** Calibrated; Start is available. */
    READY,
    RECORDING,
    /** A set is done and another one follows: rest countdown, then START again. */
    REST_BETWEEN_SETS,
    /** Saving a set or the session (rep recovery from the wearable). */
    FINISHING,
    SUMMARY,
}

/** Calibration progress of the arm being calibrated. [nextStep] is 1..3, or 4 when complete. */
data class CalibrationProgress(val nextStep: Int = 1, val capturing: Int = 0) {
    val complete get() = nextStep > GattConstants.CAL_STEP_MVC
}

/** The patient's saved healthy-arm reference, as the setup screen needs it. */
sealed interface HealthyArmState {
    data object Loading : HealthyArmState
    /** Confirmed: there is none yet, so the healthy arm is calibrated first. */
    data object Missing : HealthyArmState
    /** Measured earlier on [arm]: the healthy arm is not calibrated again. */
    data class Saved(val arm: Arm) : HealthyArmState
    /** Could not be looked up. The patient retries; this never starts a calibration. */
    data class Failed(val message: String) : HealthyArmState
}

data class ExerciseUiState(
    val step: FlowStep = FlowStep.SETUP,
    val healthyArm: HealthyArmState = HealthyArmState.Missing,
    /** This session uses the saved reference: its healthy-arm steps are skipped. */
    val referenceReused: Boolean = false,
    val exercisingArm: Arm? = null,
    val connected: Boolean = false,
    val supportsExercise: Boolean = false,
    val deviceName: String? = null,
    val deviceStatus: DeviceStatus? = null,
    val calibration: CalibrationProgress = CalibrationProgress(),
    /** A command was sent and the app is waiting for the device's answer. */
    val waiting: String? = null,
    val referenceRep: RepEvent? = null,
    val referenceCalibration: CalibrationValues? = null,
    val exerciseCalibration: CalibrationValues? = null,
    /** Analysis of the reference curl; its activation curve is the healthy-arm line of the charts. */
    val referenceAnalysis: SetAnalysis? = null,
    /** Analysis of the exercising-arm set that just ended, shown during the rest. */
    val setAnalysis: SetAnalysis? = null,
    /** Reps / clean reps of the set being recorded, or of the set that just ended (the firmware counts per START). */
    val repCount: Int = 0,
    val cleanCount: Int = 0,
    val targetReps: Int = 0,
    /** Recording time of that set. */
    val elapsedMs: Long = 0,
    /** Which set is next or running, and the totals of the sets that ended. */
    val sets: SetProgress = SetProgress(),
    /** The latest live rep of the running set, for the feedback on it. */
    val lastRep: RepEvent? = null,
    /** Reps per session of the clinician's plan; null without one. Fixed once the session starts. */
    val plannedReps: Int? = null,
    /** Seconds left of the rest before [currentSet]; 0 once the rest is over. */
    val restSecondsLeft: Int = 0,
    /** Stop was pressed before the previous set's target: ask whether to go on with [currentSet]. */
    val confirmNextSet: Boolean = false,
    /** BLE dropped during recording; the device keeps recording. */
    val connectionLostWhileRecording: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    val sessionId: String = "",
    val savedSessionId: String? = null,
) {
    val referenceArm: Arm? get() = exercisingArm?.other
    val deviceState: DeviceState? get() = if (connected) deviceStatus?.deviceState else null
    val currentSet: Int get() = sets.currentSet
    val setsPlanned: Int get() = sets.setsPlanned

    /** A set is recorded and the next one has not started: leaving now ends and saves the session. */
    val betweenSets: Boolean
        get() = currentSet > 1 &&
            (step == FlowStep.REST_BETWEEN_SETS || step == FlowStep.EXERCISE_CALIBRATION || step == FlowStep.READY)

    /** The wearable is not connected, too old, or reports an error. */
    val wearableNeedsAttention: Boolean
        get() = !connected || !supportsExercise || deviceState == DeviceState.ERROR

    /** Every precondition of the spec: connection, saved reference, calibrated exercising arm, device READY. */
    val canStartRecording: Boolean
        get() = step == FlowStep.READY && connected && supportsExercise && waiting == null &&
            referenceRep != null && exerciseCalibration != null && deviceState == DeviceState.READY
}

data class CalibrationValues(val romRefX10: Int, val mvcMv: Int, val baselineMv: Int)

/**
 * Bicep Curl workflow over the real firmware protocol (firmware/Reband/BLE_PROTOCOL.md):
 * CALIBRATE 1-3 on the healthy arm -> START, first Rep Event, STOP (reference) -> CALIBRATE 1-3 on
 * the exercising arm -> for each set ([SETS_PLANNED], or as many as the clinician's plan needs): START ... STOP (or the firmware's own
 * target-reps stop), with a rest in between. The device stays calibrated across the sets.
 *
 * The healthy arm is measured once per patient ([HealthyArmRepository]). Later sessions start at
 * the exercising arm and get a copy of the saved reference.
 *
 * The placement guide and the curl tutorial in between only change [FlowStep]; they send nothing.
 *
 * Only one command is in flight at a time ([pending]); each step waits for the Status notification
 * that confirms it, so no conflicting or repeated commands are sent. Reps are written to Room as
 * they arrive, so an interruption never loses recorded reps. The firmware restarts rep_index at
 * every START, so each rep is stored under its set ([SetProgress]).
 *
 * Every START (the reference curl and each set) is also captured twice: the raw EMG stream goes
 * to a durable file for the clinician ([sensorRecorder]), and the envelope is kept in memory
 * ([emgBuffer]) for the analysis that runs when that recording ends ([SetAnalyzer]) and is stored
 * with the session.
 */
class ExerciseViewModel(app: Application) : AndroidViewModel(app) {
    private val ble = BleManager.get(app)
    private val repo = ExerciseSessionRepository.get(app)
    private val recordingServices = (app as RecordingApplication).recordings
    /** Offline raw-sensor capture (teammate's RecordingManager); this flow owns the device commands. */
    private val sensorRecorder = recordingServices.manager
    private val sessionSync = recordingServices.sessionSync
    private val healthyArms = HealthyArmRepository.get(app)

    private val plans = RehabPlanRepository.get(app)

    private val _state = MutableStateFlow(ExerciseUiState(healthyArm = HealthyArmState.Loading))
    val state: StateFlow<ExerciseUiState> = _state.asStateFlow()

    /** Apart from [state]: it changes several times a second, and only the bar needs it. */
    private val _activation = MutableStateFlow<LiveActivation>(LiveActivation.NoReference)
    val activation: StateFlow<LiveActivation> = _activation.asStateFlow()

    /** The muscle signal reached the sensor's limit during this recording. */
    val emgClipped: StateFlow<Boolean> = ble.emgClipped

    private var patientId: String? = null
    private var planJob: Job? = null
    /** The plan's reps per session as of now; a session takes them over when it starts. */
    private var currentPlannedReps: Int? = null
    private var session: ExerciseSessionEntity? = null
    /** The saved reference, once it is known. Only ever replaced by another saved one. */
    private var healthyArm: HealthyArmEntity? = null
    private var healthyArmJob: Job? = null

    private sealed interface Pending {
        val sentAt: Long
        data class Calibrate(val step: Int, var seenCapture: Boolean = false, override val sentAt: Long) : Pending
        /** STOP sent because the device was still RECORDING (e.g. its standalone test) before CALIBRATE 1. */
        data class StopThenCalibrate(override val sentAt: Long) : Pending
        data class Start(override val sentAt: Long) : Pending
        data class Stop(override val sentAt: Long) : Pending
    }

    private var pending: Pending? = null
    private var timeoutJob: Job? = null
    private var tickerJob: Job? = null
    private var restJob: Job? = null
    private var referenceAnalysisJob: Job? = null
    private var screenVisible = false
    private var startElapsed: Long = 0
    /** Recording time of the sets that ended; rests are not counted. */
    private var recordedMs = 0L
    private var lastSetEndedAtMillis: Long? = null
    // Per set: the firmware restarts rep_index and the EMG seq at every START.
    /** The set whose Rep Events are being stored; null between sets, so a late replay is never filed under the next set. */
    private var recordingSet: Int? = null
    private var lastExerciseRepIndex = 0
    /** Rep Events of the set being recorded, by rep_index: what is stored, and what its analysis is made from. */
    private var setReps = mutableMapOf<Int, RepEvent>()
    private var lastEmgSeq = -1
    /** EMG envelope streamed since the last START (reference curl or set), until its analysis takes it. */
    private var emgBuffer = SampleBuffer()
    /** Live activation of the running set; null when the two arms can't be compared. */
    private var activationMeter: ActivationMeter? = null
    private var lastEmgAt = 0L
    private var activationShownAt = 0L
    /** The raw capture of the reference curl is running (this flow started it, so it also ends it). */
    private var referenceCapture = false
    // Per session.
    private var emgReceived = 0L
    private var emgLost = 0L
    private var errorFlagsSeen = 0

    /** Room writes run one at a time, in the order they were requested (session row before its reps). */
    private val writes = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    private fun db(block: suspend () -> Unit) {
        writes.trySend(block)
    }

    init {
        viewModelScope.launch { for (w in writes) w() }
        viewModelScope.launch { ble.statusUpdates.collect(::onStatus) }
        viewModelScope.launch { ble.repEvents.collect(::onRep) }
        viewModelScope.launch {
            ble.servicesReady.collect { ready ->
                _state.update { it.copy(connected = ready, deviceStatus = if (ready) ble.deviceStatus.value else it.deviceStatus) }
                if (!ready) onConnectionLost()
            }
        }
        viewModelScope.launch { ble.supportsExercise.collect { s -> _state.update { it.copy(supportsExercise = s) } } }
        viewModelScope.launch { ble.connectedDeviceName.collect { n -> _state.update { it.copy(deviceName = n ?: it.deviceName) } } }
        viewModelScope.launch {
            ble.emgPackets.collect { packet ->
                val step = _state.value.step
                if (step != FlowStep.RECORDING && step != FlowStep.REFERENCE_RECORD) return@collect
                packet.samples.forEach { emgBuffer.add(it.timestampUs, it.channelA.toFloat()) }
                // Stream quality is reported for the exercising arm only.
                if (step != FlowStep.RECORDING) return@collect
                emgReceived++
                if (lastEmgSeq >= 0) emgLost += ((packet.sequence - lastEmgSeq - 1) and 0xFFFF)
                lastEmgSeq = packet.sequence
                val meter = activationMeter ?: return@collect
                packet.samples.forEach { meter.add(it.timestampUs, it.channelA) }
                lastEmgAt = now()
                showActivation()
            }
        }
    }

    /** Binds the flow to the signed-in patient and closes flows an earlier app run left open. */
    fun bind(patientId: String) {
        if (this.patientId == patientId) return
        this.patientId = patientId
        resetState()
        loadHealthyArm()
        planJob?.cancel()
        planJob = viewModelScope.launch {
            plans.observe(patientId).collect { known ->
                currentPlannedReps = GoalProgress.activePlan(known.plans)?.repsPerSession
                // A plan that changes during a session applies to the next one.
                _state.update { if (it.step == FlowStep.SETUP) it.copy(plannedReps = currentPlannedReps) else it }
            }
        }
        viewModelScope.launch {
            repo.closeStale(patientId, currentSessionId = "")
            sessionSync.upload(patientId)
        }
    }

    /** Called when Start Exercise is opened: a finished flow starts over, a running one resumes. */
    fun onOpened() {
        if (_state.value.step == FlowStep.SUMMARY) resetState()
        loadHealthyArm()
        patientId?.let { patient -> viewModelScope.launch { plans.refresh(patient) } }
    }

    /** The flow screen is (or is no longer) shown; the next set only starts by itself while it is. */
    fun onScreenVisible(visible: Boolean) {
        screenVisible = visible
    }

    // --- Setup ----------------------------------------------------------------------------------

    /**
     * Looks up the saved reference while the setup screen is shown (also "Try again"). Continue
     * stays off until it is found or confirmed missing.
     */
    fun loadHealthyArm() {
        val patient = patientId ?: return
        if (_state.value.step != FlowStep.SETUP || healthyArmJob?.isActive == true) return
        if (healthyArm == null) _state.update { it.copy(healthyArm = HealthyArmState.Loading) }
        healthyArmJob = viewModelScope.launch {
            val result = healthyArms.load(patient)
            if (result is HealthyArmLookup.Found) healthyArm = result.reference
            // A reference that is already known stays in use if this lookup could not repeat it.
            val known = healthyArm
            if (_state.value.step != FlowStep.SETUP) return@launch
            _state.update {
                when {
                    known != null -> it.withHealthyArm(known)
                    result is HealthyArmLookup.Failed -> it.copy(healthyArm = HealthyArmState.Failed(result.message))
                    else -> it.copy(healthyArm = HealthyArmState.Missing)
                }
            }
        }
    }

    /** The exercising arm is the one that is not the saved healthy arm. */
    private fun ExerciseUiState.withHealthyArm(reference: HealthyArmEntity): ExerciseUiState {
        val arm = Arm.of(reference.arm) ?: return this
        return copy(healthyArm = HealthyArmState.Saved(arm), exercisingArm = arm.other)
    }

    fun selectExercisingArm(arm: Arm) {
        val s = _state.value
        if (s.step != FlowStep.SETUP || s.healthyArm != HealthyArmState.Missing) return
        _state.update { it.copy(exercisingArm = arm) }
    }

    fun confirmSetup() {
        val s = _state.value
        val arm = s.exercisingArm ?: return
        val patient = patientId ?: return
        if (s.step != FlowStep.SETUP) return
        val saved = healthyArm.takeIf { s.healthyArm is HealthyArmState.Saved }
        if (saved == null && s.healthyArm != HealthyArmState.Missing) return
        val sets = SetProgress.forPlan(s.plannedReps, s.deviceStatus?.targetReps ?: 0)
        val now = System.currentTimeMillis()
        session = ExerciseSessionEntity(
            id = s.sessionId,
            patientId = patient,
            exercisingArm = arm.db,
            referenceArm = arm.other.db,
            setsPlanned = sets.setsPlanned,
            plannedReps = sets.plannedReps,
            referenceCapturedAtMillis = saved?.capturedAtMillis,
            referenceRomRefX10 = saved?.romRefX10,
            referenceMvcMv = saved?.mvcMv,
            referenceBaselineMv = saved?.baselineMv,
            createdAtMillis = now,
            updatedAtMillis = now,
        )
        if (saved == null) {
            _state.update { it.copy(step = FlowStep.PLACEMENT, sets = sets, error = null) }
        } else {
            // Straight to the exercising arm. Its rows are stored with the session ([storeSavedReference]).
            _state.update {
                it.copy(
                    step = FlowStep.SWITCH_ARM,
                    sets = sets,
                    referenceReused = true,
                    referenceRep = saved.curl(s.sessionId).toEvent(),
                    referenceCalibration = CalibrationValues(saved.romRefX10, saved.mvcMv, saved.baselineMv),
                    referenceAnalysis = saved.analysisJson?.let(AnalysisJson::decode),
                    error = null,
                )
            }
        }
    }

    /** The saved reference's curl and analysis as this session's own, behind its session row. */
    private fun storeSavedReference() {
        val saved = healthyArm ?: return
        val sessionId = _state.value.sessionId
        db {
            repo.addReps(listOf(saved.curl(sessionId)))
            saved.analysis(sessionId)?.let { repo.saveAnalysis(it) }
        }
    }

    // --- Placement guide and curl tutorial (no device commands) ---------------------------------

    /** Back from the first placement guide of the session. Nothing is calibrated or stored yet. */
    fun backToSetup() {
        val s = _state.value
        if (s.step != FlowStep.PLACEMENT && !(s.step == FlowStep.SWITCH_ARM && s.referenceReused)) return
        session = null
        _state.update {
            it.copy(
                step = FlowStep.SETUP,
                sets = SetProgress(),
                plannedReps = currentPlannedReps,
                referenceReused = false,
                referenceRep = null,
                referenceCalibration = null,
                referenceAnalysis = null,
                error = null,
            )
        }
    }

    /** "I'm ready": the wearable is on the healthy arm. */
    fun confirmPlacement() {
        if (_state.value.step != FlowStep.PLACEMENT) return
        _state.update { it.copy(step = FlowStep.REFERENCE_CALIBRATION, calibration = CalibrationProgress(), error = null) }
    }

    /** "I'm ready" on the curl tutorial. A device error raised meanwhile stays on screen. */
    fun confirmTutorial() {
        if (_state.value.step != FlowStep.TUTORIAL) return
        _state.update { it.copy(step = FlowStep.REFERENCE_RECORD) }
    }

    // --- Calibration (both arms) ----------------------------------------------------------------

    /** Sends the CALIBRATE step the screen is showing the cue for. */
    fun captureCalibrationStep() {
        val s = _state.value
        if (s.step != FlowStep.REFERENCE_CALIBRATION && s.step != FlowStep.EXERCISE_CALIBRATION) return
        if (!readyForCommand()) return
        val step = s.calibration.nextStep
        if (step > GattConstants.CAL_STEP_MVC) return
        if (step == GattConstants.CAL_STEP_RELAX && s.deviceState == DeviceState.RECORDING) {
            send(Pending.StopThenCalibrate(now()), "Stopping the wearable's previous recording…", 6_000) { ble.stopRecording() }
            return
        }
        send(Pending.Calibrate(step, sentAt = now()), "Capturing… hold the position", 12_000) { ble.calibrate(step) }
    }

    /** Starts the current arm's calibration again from step 1. */
    fun restartCalibration() {
        val s = _state.value
        if (pending != null) return
        when (s.step) {
            FlowStep.REFERENCE_CALIBRATION, FlowStep.EXERCISE_CALIBRATION ->
                _state.update { it.copy(calibration = CalibrationProgress(), error = null) }
            FlowStep.TUTORIAL, FlowStep.REFERENCE_RECORD, FlowStep.REFERENCE_REVIEW -> {
                stopReferenceCapture("The healthy arm was calibrated again.")
                _state.update {
                    it.copy(
                        step = FlowStep.REFERENCE_CALIBRATION,
                        calibration = CalibrationProgress(),
                        referenceRep = null,
                        referenceAnalysis = null,
                        error = null,
                    )
                }
            }
            FlowStep.READY ->
                _state.update { it.copy(step = FlowStep.EXERCISE_CALIBRATION, calibration = CalibrationProgress(), exerciseCalibration = null, error = null) }
            else -> Unit
        }
    }

    private fun onCalibrationStepDone(step: Int, status: DeviceStatus) {
        val s = _state.value
        if (step < GattConstants.CAL_STEP_MVC) {
            _state.update { it.copy(calibration = CalibrationProgress(nextStep = step + 1), waiting = null, error = null) }
            return
        }
        // Step 3 done: device is READY and the Status carries ROM_ref, MVC and baseline.
        val values = CalibrationValues(status.romRefX10, status.mvcMv, status.baselineMv)
        val now = System.currentTimeMillis()
        if (s.step == FlowStep.REFERENCE_CALIBRATION) {
            session = session?.copy(
                referenceRomRefX10 = values.romRefX10,
                referenceMvcMv = values.mvcMv,
                referenceBaselineMv = values.baselineMv,
                firmwareVersion = status.fwVersion,
                deviceName = s.deviceName,
                updatedAtMillis = now,
            )
            persist()
            _state.update {
                it.copy(
                    step = FlowStep.TUTORIAL,
                    calibration = CalibrationProgress(nextStep = 4),
                    referenceCalibration = values,
                    waiting = null,
                    error = null,
                )
            }
        } else {
            session = session?.copy(
                exerciseRomRefX10 = values.romRefX10,
                exerciseMvcMv = values.mvcMv,
                exerciseBaselineMv = values.baselineMv,
                targetReps = status.targetReps,
                firmwareVersion = status.fwVersion,
                deviceName = s.deviceName,
                updatedAtMillis = now,
            )
            persist()
            if (s.referenceReused) storeSavedReference()
            _state.update {
                it.copy(
                    step = FlowStep.READY,
                    calibration = CalibrationProgress(nextStep = 4),
                    exerciseCalibration = values,
                    targetReps = it.sets.setTarget(status.targetReps),
                    waiting = null,
                    error = null,
                )
            }
        }
    }

    // --- Healthy-arm reference curl -------------------------------------------------------------

    /** START on the calibrated healthy arm; the first Rep Event is the reference, then STOP. */
    fun startReferenceCurl() {
        val s = _state.value
        if (s.step != FlowStep.REFERENCE_RECORD && s.step != FlowStep.REFERENCE_REVIEW) return
        if (!readyForCommand()) return
        val st = s.deviceState
        if (st != DeviceState.READY && st != DeviceState.STOPPED) {
            _state.update { it.copy(error = "The wearable is not calibrated for this arm any more. Calibrate again.") }
            return
        }
        val sessionId = s.sessionId
        db { repo.clearSet(sessionId, SetType.REFERENCE) }
        emgBuffer = SampleBuffer()
        _state.update { it.copy(step = FlowStep.REFERENCE_RECORD, referenceRep = null, referenceAnalysis = null) }
        send(Pending.Start(now()), "Starting…", 6_000) { ble.startRecording() }
    }

    /** Ends the reference recording without a rep (or cancels it). */
    fun stopReferenceCurl() {
        if (_state.value.step != FlowStep.REFERENCE_RECORD || pending != null) return
        if (_state.value.deviceState != DeviceState.RECORDING) return
        send(Pending.Stop(now()), "Stopping…", 6_000) { ble.stopRecording() }
    }

    /**
     * Saves the reference for good, for this and every later session. The flow only goes on once
     * it is stored on the phone; the upload is tried right away and otherwise done in the background.
     */
    fun acceptReference() {
        val s = _state.value
        val rep = s.referenceRep
        val arm = s.referenceArm
        val calibration = s.referenceCalibration
        val patient = patientId
        if (s.step != FlowStep.REFERENCE_REVIEW || s.waiting != null) return
        if (rep == null || arm == null || calibration == null || patient == null) return
        _state.update { it.copy(waiting = SAVING_HEALTHY_ARM, error = null, notice = null) }
        viewModelScope.launch {
            referenceAnalysisJob?.join()
            // Recorded again or left meanwhile: this curl was not accepted any more.
            fun current() = _state.value.let { it.step == FlowStep.REFERENCE_REVIEW && it.referenceRep === rep }
            if (!current()) return@launch
            val measured = HealthyArmEntity.of(
                patientId = patient,
                arm = arm.db,
                romRefX10 = calibration.romRefX10,
                mvcMv = calibration.mvcMv,
                baselineMv = calibration.baselineMv,
                capturedAtMillis = System.currentTimeMillis(),
                curl = rep.toEntity(s.sessionId, SetType.REFERENCE, setIndex = 1),
                analysisJson = _state.value.referenceAnalysis?.let(AnalysisJson::encode),
            )
            if (!measured.valid) {
                _state.update { it.copy(waiting = null, error = "This measurement is incomplete. Please record it again.") }
                return@launch
            }
            val saved = try {
                healthyArms.save(measured)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Healthy-arm reference not stored", e)
                _state.update { it.copy(waiting = null, error = "Couldn't save your healthy arm. Please try again.") }
                return@launch
            }
            healthyArm = saved
            val uploaded = withTimeoutOrNull(UPLOAD_WAIT_MS) { sessionSync.uploadReference(patient) } ?: false
            if (!current()) return@launch
            session = session?.copy(referenceCapturedAtMillis = saved.capturedAtMillis, updatedAtMillis = System.currentTimeMillis())
            persist()
            _state.update {
                it.copy(
                    step = FlowStep.SWITCH_ARM,
                    healthyArm = HealthyArmState.Saved(arm),
                    waiting = null,
                    error = null,
                    notice = if (uploaded) "Healthy arm saved." else "Healthy arm saved on this phone. It will sync when you're online.",
                )
            }
        }
    }

    fun confirmArmSwitched() {
        if (_state.value.step != FlowStep.SWITCH_ARM) return
        _state.update { it.copy(step = FlowStep.EXERCISE_CALIBRATION, calibration = CalibrationProgress(), error = null, notice = null) }
    }

    // --- Exercising-arm recording ---------------------------------------------------------------

    /** START of the set shown on the Ready screen: set 1, or a later set after a recalibration. */
    fun startRecording() {
        if (!_state.value.canStartRecording || !readyForCommand()) return
        send(Pending.Start(now()), "Starting…", 6_000) { ble.startRecording() }
    }

    fun stopRecording() {
        val s = _state.value
        if (s.step != FlowStep.RECORDING || pending != null) return
        if (!s.connected) return
        send(Pending.Stop(now()), "Stopping…", 6_000) { ble.stopRecording() }
    }

    /**
     * Ends the rest between two sets (the countdown reached zero, or "Start" after it) and starts
     * the next set. The device is still calibrated in READY / STOPPED, so START is sent directly; in
     * any other state the exercising arm is calibrated again first.
     */
    fun startNextSet() {
        val s = _state.value
        if (s.step != FlowStep.REST_BETWEEN_SETS || s.confirmNextSet || s.restSecondsLeft > 0) return
        if (!readyForCommand()) return
        restJob?.cancel()
        _state.update { it.copy(restSecondsLeft = 0) }
        if (SetProgress.canStartWithoutCalibration(s.deviceState)) {
            send(Pending.Start(now()), "Starting set ${s.currentSet}…", 6_000) { ble.startRecording() }
        } else {
            recalibrateForNextSet("The wearable is no longer calibrated.")
        }
    }

    /** "Continue to set N" after a set that was stopped early: rest first, as after a full set. */
    fun continueToNextSet() {
        val s = _state.value
        if (s.step != FlowStep.REST_BETWEEN_SETS || !s.confirmNextSet) return
        startRest()
    }

    /** Between two sets: skips the remaining sets and saves the session with the sets already recorded. */
    fun endSession() {
        val s = _state.value
        if (!s.betweenSets) return
        // STOP cancels a calibration in progress, and ends a recording whose START was just sent.
        val stopDevice = pending is Pending.Start ||
            s.deviceState == DeviceState.CALIBRATING || s.deviceState == DeviceState.RECORDING
        restJob?.cancel()
        clearPending()
        if (stopDevice && s.connected) ble.stopRecording()
        _state.update { it.copy(step = FlowStep.FINISHING, waiting = "Saving session…", confirmNextSet = false, restSecondsLeft = 0, error = null) }
        viewModelScope.launch { saveSession(interruption = null) }
    }

    /** While disconnected: save what was recorded so far as an interrupted session. */
    fun endInterruptedSession() {
        interrupt(InterruptionReason.DISCONNECTED)
    }

    /**
     * Leaves the flow before the exercising arm started recording, discarding the reference and
     * calibration. Once a set is recorded the session is ended with [endSession] instead, so
     * nothing recorded on the exercising arm is lost.
     */
    fun cancelFlow() {
        val s = _state.value
        if (s.step == FlowStep.RECORDING || s.step == FlowStep.FINISHING || s.betweenSets) return
        if (s.deviceState == DeviceState.CALIBRATING && s.connected) ble.stopRecording() // STOP cancels a calibration
        if (s.deviceState == DeviceState.RECORDING && s.connected) ble.stopRecording()
        stopReferenceCapture("The session was left before the exercising arm was recorded.")
        val patient = patientId
        resetState()
        // Queued behind the draft's own writes: a rep stored after its session row is deleted would fail.
        val newSessionId = _state.value.sessionId
        if (patient != null) db { repo.closeStale(patient, currentSessionId = newSessionId) }
    }

    fun clearMessages() = _state.update { it.copy(error = null, notice = null) }

    // --- Device events --------------------------------------------------------------------------

    private fun onStatus(status: DeviceStatus) {
        errorFlagsSeen = errorFlagsSeen or status.flags
        _state.update { it.copy(deviceStatus = status) }
        val s = _state.value
        val p = pending

        if (status.deviceState == DeviceState.ERROR) {
            onDeviceError(status)
            return
        }

        when (p) {
            is Pending.Calibrate -> {
                if (status.calActive == p.step) {
                    p.seenCapture = true
                    _state.update { it.copy(calibration = it.calibration.copy(capturing = p.step)) }
                } else if (p.seenCapture && status.calActive == 0 && status.calDone == p.step &&
                    (status.deviceState == DeviceState.CALIBRATING || status.deviceState == DeviceState.READY)
                ) {
                    clearPending()
                    onCalibrationStepDone(p.step, status)
                }
            }
            is Pending.StopThenCalibrate -> if (status.deviceState == DeviceState.STOPPED) {
                clearPending()
                captureCalibrationStep()
            }
            is Pending.Start -> if (status.deviceState == DeviceState.RECORDING) {
                clearPending()
                _state.update { it.copy(waiting = null) }
                if (s.step == FlowStep.READY || s.step == FlowStep.REST_BETWEEN_SETS) {
                    onExerciseRecordingStarted(status)
                } else if (s.step == FlowStep.REFERENCE_RECORD) {
                    // The clinician gets the reference curl's raw EMG as well, in its own file.
                    referenceCapture = true
                    startRawCapture(RecordingLabels.REFERENCE, s.referenceArm)
                }
            }
            is Pending.Stop -> if (status.deviceState == DeviceState.STOPPED) {
                clearPending()
                _state.update { it.copy(waiting = null) }
                if (s.step == FlowStep.REFERENCE_RECORD) onReferenceStopped()
                else if (s.step == FlowStep.RECORDING) onSetStopped(status, stoppedByUser = true)
            }
            null -> Unit
        }

        // Live recording updates. Skipped while a START/STOP/CALIBRATE answer is still awaited.
        if (_state.value.step == FlowStep.RECORDING && pending == null) {
            when (status.deviceState) {
                DeviceState.RECORDING -> {
                    _state.update { it.copy(repCount = status.repCount, cleanCount = status.cleanCount) }
                    if (_state.value.connectionLostWhileRecording) {
                        // Reconnected while the device kept recording: fetch the reps we missed.
                        _state.update { it.copy(connectionLostWhileRecording = false, notice = "Reconnected. Keep going.") }
                        ble.requestReps(lastExerciseRepIndex + 1)
                    }
                    stopAtPlannedReps()
                }
                // Target reps reached on the device, or STOP seen after a reconnect.
                DeviceState.STOPPED -> onSetStopped(status, stoppedByUser = false)
                DeviceState.IDLE, DeviceState.READY, DeviceState.CALIBRATING ->
                    interrupt("The wearable stopped recording unexpectedly (state ${status.deviceState.name.lowercase()}).")
                else -> Unit
            }
        }

        // The reference recording ended without our STOP being answered (e.g. it timed out).
        if (pending == null && status.deviceState != DeviceState.RECORDING) stopReferenceCapture(null)
    }

    private fun onDeviceError(status: DeviceStatus) {
        val message = DeviceErrors.message(status.errorCode)
        val s = _state.value
        val startRefused = pending is Pending.Start
        clearPending()
        when (s.step) {
            FlowStep.REFERENCE_CALIBRATION, FlowStep.EXERCISE_CALIBRATION ->
                // The firmware drops the calibration on a failed step: start this arm over at step 1.
                _state.update { it.copy(calibration = CalibrationProgress(), waiting = null, error = message) }
            FlowStep.TUTORIAL, FlowStep.REFERENCE_RECORD -> {
                stopReferenceCapture("Wearable error: $message")
                _state.update { it.copy(waiting = null, error = "$message Calibrate the healthy arm again.") }
            }
            FlowStep.READY ->
                _state.update { it.copy(waiting = null, error = message) }
            FlowStep.RECORDING -> interrupt("Wearable error: $message")
            FlowStep.REST_BETWEEN_SETS -> {
                // START for the next set was refused: the calibration is gone.
                if (startRefused) recalibrateForNextSet(message) else _state.update { it.copy(waiting = null, error = message) }
            }
            else -> _state.update { it.copy(waiting = null, error = message) }
        }
    }

    private fun onRep(rep: RepEvent) {
        val s = _state.value
        val sessionId = s.sessionId
        when (s.step) {
            FlowStep.REFERENCE_RECORD -> {
                if (s.referenceRep != null || rep.repIndex != 1) return
                _state.update { it.copy(referenceRep = rep) }
                db { repo.addReps(listOf(rep.toEntity(sessionId, SetType.REFERENCE, setIndex = 1))) }
                // One reference curl is all we need: stop the device right away.
                if (pending == null) send(Pending.Stop(now()), "Reference curl captured. Stopping…", 6_000) { ble.stopRecording() }
            }
            FlowStep.RECORDING, FlowStep.FINISHING -> {
                val set = recordingSet ?: return
                if (rep.repIndex in setReps) return
                setReps[rep.repIndex] = rep
                lastExerciseRepIndex = maxOf(lastExerciseRepIndex, rep.repIndex)
                db { repo.addReps(listOf(rep.toEntity(sessionId, SetType.EXERCISE, setIndex = set))) }
                val live = rep.flags and RepFlags.REPLAYED == 0
                _state.update {
                    it.copy(repCount = maxOf(it.repCount, rep.repIndex), lastRep = if (live) rep else it.lastRep)
                }
                stopAtPlannedReps()
            }
            else -> Unit
        }
    }

    private fun onReferenceStopped() {
        val rep = _state.value.referenceRep
        stopReferenceCapture(if (rep == null) "No reference curl was counted." else null)
        if (rep == null) {
            _state.update { it.copy(error = "No curl was detected. Curl fully up and back down, slowly, then try again.") }
            return
        }
        _state.update { it.copy(step = FlowStep.REFERENCE_REVIEW, error = null) }
        val emg = takeEmg()
        val calibration = _state.value.referenceCalibration
        referenceAnalysisJob = viewModelScope.launch {
            val analysis = analyze(emg, SetType.REFERENCE, setIndex = 1, listOf(rep), calibration) ?: return@launch
            // Recorded again (or the flow left) meanwhile: that curl gets its own analysis.
            if (_state.value.referenceRep !== rep) return@launch
            storeAnalysis(SetType.REFERENCE, setIndex = 1, analysis)
            _state.update { it.copy(referenceAnalysis = analysis) }
        }
    }

    private fun onExerciseRecordingStarted(status: DeviceStatus) {
        val now = System.currentTimeMillis()
        val set = _state.value.currentSet
        restJob?.cancel()
        startElapsed = SystemClock.elapsedRealtime()
        recordingSet = set
        lastExerciseRepIndex = 0
        setReps = mutableMapOf()
        lastEmgSeq = -1
        emgBuffer = SampleBuffer()
        startActivation()
        // startedAtMillis is the first set's START.
        session = session?.let { it.copy(startedAtMillis = it.startedAtMillis ?: now, targetReps = status.targetReps, updatedAtMillis = now) }
        persist()
        _state.update {
            it.copy(
                step = FlowStep.RECORDING,
                repCount = 0,
                cleanCount = 0,
                elapsedMs = 0,
                targetReps = it.sets.setTarget(status.targetReps),
                lastRep = null,
                restSecondsLeft = 0,
                confirmNextSet = false,
                setAnalysis = null,
                error = null,
            )
        }
        // Also keep the raw EMG stream of this set in a durable local file, linked to the session id
        // and uploaded to Storage in the background: one file per set, named after it, because the
        // EMG seq and t0_us restart with the set.
        startRawCapture(RecordingLabels.set(set), _state.value.exercisingArm)
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (isActive && _state.value.step == FlowStep.RECORDING) {
                _state.update { it.copy(elapsedMs = SystemClock.elapsedRealtime() - startElapsed) }
                showActivation()
                delay(250)
            }
        }
    }

    /** The device reported STOPPED for the running set: its target was reached, or it answered our STOP. */
    private fun onSetStopped(status: DeviceStatus, stoppedByUser: Boolean) {
        val before = _state.value.sets
        val waiting = if (before.hasNextSet) "Saving set ${before.currentSet}…" else "Saving session…"
        if (!closeRunningSet(captureNote = null, waiting = waiting)) return
        _state.update { it.copy(repCount = status.repCount, cleanCount = status.cleanCount) }
        viewModelScope.launch {
            // Before the next START: the device only keeps the reps since its last START.
            recoverMissingReps(status.repCount)
            analyzeRecordedSet()
            recordingSet = null
            val reps = maxOf(_state.value.repCount, status.repCount)
            val (sets, after) = before.setStopped(reps, status.cleanCount, before.setTarget(status.targetReps), stoppedByUser)
            _state.update { it.copy(sets = sets) }
            when (after) {
                AfterSet.FINISH -> saveSession(interruption = null)
                AfterSet.REST -> {
                    persistProgress()
                    startRest()
                }
                AfterSet.CONFIRM_NEXT_SET -> {
                    persistProgress()
                    _state.update {
                        it.copy(step = FlowStep.REST_BETWEEN_SETS, restSecondsLeft = REST_SECONDS, confirmNextSet = true, waiting = null)
                    }
                }
            }
        }
    }

    /**
     * The wearable always ends a set at its own target. When the plan needs a shorter one, the app
     * sends the same STOP as the button as soon as its last rep is counted. If STOP is not
     * answered, the Status the app then asks for brings it back here to try again.
     */
    private fun stopAtPlannedReps() {
        val s = _state.value
        val deviceTarget = s.deviceStatus?.targetReps ?: return
        if (s.plannedReps == null || s.targetReps <= 0 || s.targetReps == deviceTarget) return
        if (s.repCount >= s.targetReps) stopRecording()
    }

    /** Ends the session during a set the device did not finish. Everything recorded so far is kept. */
    private fun interrupt(reason: String) {
        if (!closeRunningSet(captureNote = reason, waiting = "Saving session…")) return
        viewModelScope.launch {
            recoverMissingReps(_state.value.repCount)
            analyzeRecordedSet()
            recordingSet = null
            _state.update { it.copy(sets = it.sets.setInterrupted(it.repCount, it.cleanCount)) }
            saveSession(interruption = reason)
        }
    }

    /** Stops the timer and the raw capture of the running set. False when no set is being recorded. */
    private fun closeRunningSet(captureNote: String?, waiting: String): Boolean {
        if (_state.value.step != FlowStep.RECORDING) return false
        tickerJob?.cancel()
        clearPending()
        sensorRecorder.stop(captureNote)
        val setDuration = SystemClock.elapsedRealtime() - startElapsed
        recordedMs += setDuration
        lastSetEndedAtMillis = System.currentTimeMillis()
        _state.update {
            it.copy(step = FlowStep.FINISHING, elapsedMs = setDuration, waiting = waiting, connectionLostWhileRecording = false)
        }
        return true
    }

    /**
     * Rep Events can be lost over BLE. The device keeps the reps since its last START (up to 32),
     * so a gap in the set that just ended is recovered once, while they are still there.
     */
    private suspend fun recoverMissingReps(expected: Int) {
        val missing = (1..expected).any { it !in setReps }
        // Asks the BLE link itself: right after a reconnect the Status that gets us here arrives
        // before this screen's `connected` is updated. False when there is no connection.
        if (missing && ble.requestReps(1)) delay(1_500)
    }

    // --- Live activation ------------------------------------------------------------------------

    private fun startActivation() {
        val s = _state.value
        activationMeter = ActivationMeter.create(
            calibration = s.exerciseCalibration?.let { ArmCalibration(baselineMv = it.baselineMv, mvcMv = it.mvcMv) },
            reference = s.referenceRep,
        )
        lastEmgAt = 0
        activationShownAt = 0
        _activation.value = if (activationMeter == null) LiveActivation.NoReference else LiveActivation.NoSignal
    }

    /** A few times a second is enough: the bar itself moves smoothly between two values. */
    private fun showActivation() {
        val meter = activationMeter ?: return
        val time = now()
        if (time - lastEmgAt > EMG_TIMEOUT_MS) {
            meter.reset()
            _activation.value = LiveActivation.NoSignal
        } else if (time - activationShownAt >= ACTIVATION_INTERVAL_MS) {
            activationShownAt = time
            _activation.value = meter.percent()?.let { LiveActivation.Level(it) } ?: LiveActivation.NoSignal
        }
    }

    // --- Analysis and raw capture ---------------------------------------------------------------

    /**
     * Durable raw capture of what the wearable streams from now on, in its own file (the EMG seq
     * and t0_us restart at every START). Capture only: it never sends START or STOP.
     */
    private fun startRawCapture(label: String, arm: Arm?) {
        arm ?: return
        sensorRecorder.start(
            exercise = label,
            arm = if (arm == Arm.LEFT) "Left" else "Right",
            controlDevice = false,
            sessionId = _state.value.sessionId,
        )
    }

    /** Ends the reference curl's raw capture, if this flow started one. [reason] is why it is not a normal recording. */
    private fun stopReferenceCapture(reason: String?) {
        if (!referenceCapture) return
        referenceCapture = false
        sensorRecorder.stop(reason)
    }

    /** Hands over the envelope of the recording that just ended; the next START fills a new buffer. */
    private fun takeEmg(): SampleBuffer = emgBuffer.also { emgBuffer = SampleBuffer() }

    /**
     * The analysis of the set that just ended ([recordingSet]), stored before the session is saved
     * and uploaded. Runs once its missing reps have been recovered, so they are part of it.
     */
    private suspend fun analyzeRecordedSet() {
        val set = recordingSet ?: return
        val sessionId = _state.value.sessionId
        val analysis = analyze(takeEmg(), SetType.EXERCISE, set, setReps.values.toList(), _state.value.exerciseCalibration) ?: return
        if (_state.value.sessionId != sessionId) return
        storeAnalysis(SetType.EXERCISE, set, analysis)
        _state.update { it.copy(setAnalysis = analysis) }
    }

    /**
     * Per-rep and per-set analysis of one START: [reps] are its Rep Events, [emg] the envelope
     * streamed meanwhile, [calibration] that of the arm wearing the ReBand. Null without a counted
     * rep. It must never keep a session from being saved, so a failure is logged, not thrown.
     */
    private suspend fun analyze(
        emg: SampleBuffer,
        setType: String,
        setIndex: Int,
        reps: List<RepEvent>,
        calibration: CalibrationValues?,
    ): SetAnalysis? {
        if (reps.isEmpty()) return null
        val sessionId = _state.value.sessionId
        val measures = reps.sortedBy { it.repIndex }.map { it.toEntity(sessionId, setType, setIndex).toMeasure() }
        val arm = calibration?.let { ArmCalibration(baselineMv = it.baselineMv, mvcMv = it.mvcMv) }
        return try {
            withContext(Dispatchers.Default) { SetAnalyzer.analyze(measures, emg, arm) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Analysis of $setType set $setIndex failed", e)
            null
        }
    }

    /** Queued behind the session row and the reps, like every other Room write of the flow. */
    private fun storeAnalysis(setType: String, setIndex: Int, analysis: SetAnalysis) {
        val row = ExerciseSetAnalysisEntity(_state.value.sessionId, setType, setIndex, AnalysisJson.encode(analysis))
        db {
            try {
                repo.saveAnalysis(row)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Analysis of $setType set $setIndex not stored", e)
            }
        }
    }

    // --- Between sets ---------------------------------------------------------------------------

    private fun startRest() {
        restJob?.cancel()
        _state.update {
            it.copy(step = FlowStep.REST_BETWEEN_SETS, restSecondsLeft = REST_SECONDS, confirmNextSet = false, waiting = null)
        }
        restJob = viewModelScope.launch {
            val end = SystemClock.elapsedRealtime() + REST_SECONDS * 1000L
            while (true) {
                val left = ((end - SystemClock.elapsedRealtime() + 999) / 1000).toInt().coerceAtLeast(0)
                _state.update { it.copy(restSecondsLeft = left) }
                if (left == 0) break
                delay(250)
            }
            restJob = null
            // The wearable is only started by itself while the patient is watching the countdown end
            // (not after the app was in the background or asleep); otherwise "Start" waits.
            val onTime = SystemClock.elapsedRealtime() - end < 1_000
            if (onTime && screenVisible && sensorRecorder.inForeground) startNextSet()
        }
    }

    /** The device lost its calibration between two sets: calibrate the exercising arm again, then Start. */
    private fun recalibrateForNextSet(reason: String) {
        restJob?.cancel()
        _state.update {
            it.copy(
                step = FlowStep.EXERCISE_CALIBRATION,
                calibration = CalibrationProgress(),
                exerciseCalibration = null,
                restSecondsLeft = 0,
                waiting = null,
                notice = null,
                error = "$reason Calibrate your exercising arm again to continue with set ${it.currentSet}.",
            )
        }
    }

    /** Keeps the totals of the sets recorded so far in Room, so they survive the app closing during a rest. */
    private fun persistProgress() {
        val sets = _state.value.sets
        session = session?.copy(
            endedAtMillis = lastSetEndedAtMillis,
            durationMs = recordedMs,
            repCount = sets.repCount,
            cleanRepCount = sets.cleanCount,
            setsCompleted = sets.setsCompleted,
            emgPacketsReceived = emgReceived,
            emgPacketsLost = emgLost,
            deviceErrorFlags = errorFlagsSeen,
            updatedAtMillis = System.currentTimeMillis(),
        )
        persist()
    }

    private fun onConnectionLost() {
        val s = _state.value
        val p = pending
        if (p != null) {
            clearPending()
            when (s.step) {
                FlowStep.REFERENCE_CALIBRATION, FlowStep.EXERCISE_CALIBRATION ->
                    _state.update { it.copy(calibration = CalibrationProgress(), waiting = null, error = "Connection lost during calibration. Reconnect and calibrate again.") }
                else -> _state.update { it.copy(waiting = null, error = "Connection lost. Reconnect the wearable to continue.") }
            }
        }
        if (s.step == FlowStep.RECORDING && !s.connectionLostWhileRecording) {
            _state.update { it.copy(connectionLostWhileRecording = true, notice = null) }
        }
    }

    // --- Finishing ------------------------------------------------------------------------------

    /**
     * Saves the session with the totals of every recorded set, shows the summary and uploads.
     * [interruption] is why a set ended without the device stopping it, null for a normal end.
     */
    private suspend fun saveSession(interruption: String?) {
        val sets = _state.value.sets
        val saved = session?.copy(
            status = when {
                interruption != null -> SessionStatus.INTERRUPTED
                sets.repCount > 0 -> SessionStatus.COMPLETED
                else -> SessionStatus.INCOMPLETE
            },
            endedAtMillis = lastSetEndedAtMillis ?: System.currentTimeMillis(),
            durationMs = recordedMs,
            repCount = sets.repCount,
            cleanRepCount = sets.cleanCount,
            setsPlanned = sets.setsPlanned,
            setsCompleted = sets.setsCompleted,
            emgPacketsReceived = emgReceived,
            emgPacketsLost = emgLost,
            deviceErrorFlags = errorFlagsSeen,
            interruptionReason = interruption,
            synced = false,
            updatedAtMillis = System.currentTimeMillis(),
        ) ?: return
        session = saved
        val done = CompletableDeferred<Unit>()
        db { repo.save(saved); done.complete(Unit) }
        done.await()
        _state.update {
            it.copy(
                step = FlowStep.SUMMARY,
                waiting = null,
                savedSessionId = saved.id,
                connectionLostWhileRecording = false,
                confirmNextSet = false,
                restSecondsLeft = 0,
            )
        }
        // Uploads now if it can; otherwise the background job sends it once the phone is online.
        sessionSync.upload(saved.patientId)
    }

    // --- Helpers --------------------------------------------------------------------------------

    private fun readyForCommand(): Boolean {
        val s = _state.value
        val problem = when {
            pending != null -> return false
            !s.connected -> "Connect your ReBand wearable first."
            !s.supportsExercise -> "This wearable's firmware has no rep counting. Update it to firmware v0.2 or later."
            else -> null
        }
        if (problem != null) _state.update { it.copy(error = problem) }
        return problem == null
    }

    private fun send(p: Pending, waitingText: String, timeoutMs: Long, write: () -> Boolean) {
        if (!write()) {
            _state.update { it.copy(error = "Couldn't reach the wearable. Reconnect and try again.") }
            return
        }
        pending = p
        _state.update { it.copy(waiting = waitingText, error = null) }
        timeoutJob?.cancel()
        timeoutJob = viewModelScope.launch {
            delay(timeoutMs)
            if (pending === p) {
                pending = null
                val calibrating = p is Pending.Calibrate
                _state.update {
                    it.copy(
                        waiting = null,
                        calibration = if (calibrating) CalibrationProgress() else it.calibration,
                        error = "The wearable didn't respond. Check that it is on and nearby, then try again.",
                    )
                }
                ble.requestState()
            }
        }
    }

    private fun clearPending() {
        pending = null
        timeoutJob?.cancel()
        _state.update { it.copy(calibration = it.calibration.copy(capturing = 0)) }
    }

    private fun persist() {
        val snapshot = session ?: return
        db { repo.save(snapshot) }
    }

    private fun resetState() {
        tickerJob?.cancel()
        restJob?.cancel()
        clearPending()
        stopReferenceCapture("The session was reset.")
        session = null
        recordingSet = null
        setReps = mutableMapOf()
        emgBuffer = SampleBuffer()
        activationMeter = null
        _activation.value = LiveActivation.NoReference
        lastExerciseRepIndex = 0
        recordedMs = 0
        lastSetEndedAtMillis = null
        lastEmgSeq = -1
        emgReceived = 0
        emgLost = 0
        errorFlagsSeen = 0
        val fresh = ExerciseUiState(
            // Known for good once it is saved; otherwise [loadHealthyArm] answers it.
            healthyArm = HealthyArmState.Loading,
            plannedReps = currentPlannedReps,
            sessionId = UUID.randomUUID().toString(),
            connected = ble.servicesReady.value,
            supportsExercise = ble.supportsExercise.value,
            deviceName = ble.connectedDeviceName.value,
            deviceStatus = ble.deviceStatus.value,
        )
        _state.value = healthyArm?.let { fresh.withHealthyArm(it) } ?: fresh
    }

    private fun now() = SystemClock.elapsedRealtime()

    private fun RepEvent.toEntity(sessionId: String, setType: String, setIndex: Int) = ExerciseRepEntity(
        sessionId = sessionId,
        setType = setType,
        setIndex = setIndex,
        repIndex = repIndex,
        startMs = startMs,
        durationMs = durationMs,
        romX10 = romX10,
        peakActivationX10 = peakActivationX10,
        meanActivationX10 = meanActivationX10,
        twistDeg = twistDeg,
        swingDeg = swingDeg,
        planeDeg = planeDeg,
        flags = flags and RepFlags.PERSISTED_MASK,
    )

    private fun ExerciseRepEntity.toEvent() = RepEvent(
        repIndex = repIndex,
        startMs = startMs,
        durationMs = durationMs,
        romX10 = romX10,
        peakActivationX10 = peakActivationX10,
        meanActivationX10 = meanActivationX10,
        twistDeg = twistDeg,
        swingDeg = swingDeg,
        planeDeg = planeDeg,
        flags = flags,
    )

    private companion object {
        const val TAG = "ExerciseFlow"
        const val SAVING_HEALTHY_ARM = "Saving your healthy arm…"
        /** How long the patient waits for the upload of a reference that is already saved on the phone. */
        const val UPLOAD_WAIT_MS = 8_000L
        /** Without muscle data for this long, the activation bar says so. */
        const val EMG_TIMEOUT_MS = 1_000L
        const val ACTIVATION_INTERVAL_MS = 200L
    }
}

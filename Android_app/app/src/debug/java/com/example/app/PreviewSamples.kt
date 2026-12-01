package com.example.app

/* Made-up sample data shared by all the preview files. There are no previews in this file. See ReBandPreviews.kt for how to use these files. */

import com.example.app.data.local.toMeasure
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.example.app.ble.DeviceStatus
import com.example.app.ble.RepEvent
import com.example.app.ble.RepFlags
import com.example.app.data.GoalState
import com.example.app.data.LiveActivation
import com.example.app.data.PatientPlans
import com.example.app.data.RestoreState
import com.example.app.data.WeeklyActivity
import com.example.app.data.analysis.AnalysisJson
import com.example.app.data.analysis.ArmCalibration
import com.example.app.data.analysis.SampleBuffer
import com.example.app.data.analysis.SetAnalyzer
import com.example.app.data.local.ExerciseRepEntity
import com.example.app.data.local.ExerciseSessionEntity
import com.example.app.data.local.ExerciseSetAnalysisEntity
import com.example.app.data.local.InterruptionReason
import com.example.app.data.local.RecordingEntity
import com.example.app.data.local.RecordingStatus
import com.example.app.data.local.SessionStatus
import com.example.app.data.local.RehabPlanEntity
import com.example.app.data.local.SessionWithReps
import com.example.app.data.local.SetType
import com.example.app.data.local.UploadStatus
import com.example.app.data.remote.AccountInfo
import com.example.app.data.remote.AccountRole
import com.example.app.data.remote.ApproveResult
import com.example.app.data.remote.AssignedPatient
import com.example.app.data.remote.AssignmentStatus
import com.example.app.data.remote.ClinicianCode
import com.example.app.data.remote.ClinicianConnection
import com.example.app.data.remote.ConfirmResult
import com.example.app.data.remote.ConnectionKind
import com.example.app.data.remote.LookupResult
import com.example.app.data.remote.MyClinicians
import com.example.app.data.remote.PairingRepository
import com.example.app.data.remote.PatientActivity
import com.example.app.data.remote.ReconnectionRequest
import com.example.app.ui.exercise.Arm
import com.example.app.ui.exercise.CalibrationValues
import com.example.app.ui.exercise.ExerciseActions
import com.example.app.ui.exercise.ExerciseFlowContent
import com.example.app.ui.exercise.ExerciseUiState
import com.example.app.ui.exercise.PlacementPages
import com.example.app.ui.exercise.SetProgress
import com.example.app.ui.pairing.ClinicianUiState
import com.example.app.ui.pairing.ClinicianViewModel
import com.example.app.ui.pairing.PatientClinicianUiState
import com.example.app.ui.pairing.PatientClinicianViewModel
import com.example.app.ui.screens.WearableStatus
import com.example.app.ui.screens.WearableUiState
import com.example.app.ui.theme.AppTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.sin

/** The app's theme and background around one screen. */
@Composable
internal fun Screen(content: @Composable () -> Unit) = AppTheme {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content)
}


/** What the wearable reports about itself. state: 2 = READY, 3 = RECORDING. */
internal fun sampleDevice(state: Int = 2) =
    DeviceStatus(state = state.toByte(), errorFlags = 0, fwVersion = 0x0002, targetReps = 5, extended = true)

internal val sampleRep = RepEvent(
    repIndex = 1, startMs = 0, durationMs = 2400, romX10 = 1350, peakActivationX10 = 820,
    meanActivationX10 = 450, twistDeg = 5, swingDeg = 4, planeDeg = 3, flags = RepFlags.CLEAN,
)
internal val flaggedRep = sampleRep.copy(swingDeg = 35, flags = RepFlags.NOT_CLEAN_SWING)

internal val sampleCalibration = CalibrationValues(romRefX10 = 1400, mvcMv = 1800, baselineMv = 120)
internal val armCalibration = ArmCalibration(baselineMv = 120, mvcMv = 1800)

/** A made-up muscle signal (one value every 10 ms): it rises and falls once per rep. */
internal fun sampleEmg(reps: List<ExerciseRepEntity>, peakMv: Int) = SampleBuffer(samplePeriodUs = 10_000).apply {
    val endMs = reps.maxOf { it.startMs + it.durationMs } + 500
    for (ms in 0..endMs step 10) {
        val rep = reps.firstOrNull { ms >= it.startMs && ms <= it.startMs + it.durationMs }
        val effort = if (rep == null) 0.0 else sin(PI * (ms - rep.startMs) / rep.durationMs) * (1.0 + 0.04 * rep.repIndex)
        add(ms * 1_000L, (130 + peakMv * effort + 15 * sin(ms / 40.0)).toFloat())
    }
}

internal fun startOfDay(daysAgo: Long): Long =
    LocalDate.now().minusDays(daysAgo).atTime(10, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** One set of 5 reps. Older sessions have a smaller range, and set 2 is a bit harder than set 1. */
internal fun sampleSet(id: String, set: Int, daysAgo: Long) = (1..5).map { i ->
    ExerciseRepEntity(
        sessionId = id, setType = SetType.EXERCISE, setIndex = set, repIndex = i, startMs = (i - 1) * 3000L + 500,
        durationMs = 2300 + set * 150 + i * 20, romX10 = 1260 - daysAgo.toInt() * 12 - set * 40 + i * 5,
        peakActivationX10 = 680 + set * 60, meanActivationX10 = 380 + set * 50, twistDeg = 5, swingDeg = 4 + i,
        planeDeg = 4, flags = if (i == 5) RepFlags.NOT_CLEAN_SWING else RepFlags.CLEAN,
    )
}

internal fun sampleReference(id: String) = ExerciseRepEntity(
    sessionId = id, setType = SetType.REFERENCE, repIndex = 1, startMs = 500, durationMs = 2400,
    romX10 = 1350, peakActivationX10 = 820, meanActivationX10 = 450, twistDeg = 5,
    swingDeg = 4, planeDeg = 3, flags = RepFlags.CLEAN,
)

internal val referenceAnalysis =
    sampleReference("demo").let { SetAnalyzer.analyze(listOf(it.toMeasure()), sampleEmg(listOf(it), 850), armCalibration) }

internal fun setAnalysis(reps: List<ExerciseRepEntity>) =
    SetAnalyzer.analyze(reps.map { it.toMeasure() }, sampleEmg(reps, 1050), armCalibration)

/** One finished session: the healthy-arm curl, then 2 sets of 5 reps, with the muscle charts. */
internal fun sampleSession(daysAgo: Long = 0, synced: Boolean = true): SessionWithReps {
    val start = startOfDay(daysAgo)
    val id = "demo-$daysAgo"
    val set1 = sampleSet(id, 1, daysAgo)
    val set2 = sampleSet(id, 2, daysAgo)
    return SessionWithReps(
        session = ExerciseSessionEntity(
            id = id, patientId = "demo", exercisingArm = "right", referenceArm = "left",
            status = SessionStatus.COMPLETED, createdAtMillis = start, startedAtMillis = start,
            endedAtMillis = start + 62_000, durationMs = 32_000, repCount = 10, cleanRepCount = 8, targetReps = 5,
            setsPlanned = 2, setsCompleted = 2,
            referenceRomRefX10 = 1400, referenceMvcMv = 1800, referenceBaselineMv = 120,
            exerciseRomRefX10 = 1300, exerciseMvcMv = 1500 - daysAgo.toInt() * 40, exerciseBaselineMv = 120,
            emgPacketsReceived = 1600, emgPacketsLost = 3,
            deviceName = "ReBand-Demo", synced = synced, updatedAtMillis = start,
        ),
        reps = set1 + set2 + sampleReference(id),
        analyses = listOf(
            ExerciseSetAnalysisEntity(id, SetType.REFERENCE, 1, AnalysisJson.encode(referenceAnalysis)),
            ExerciseSetAnalysisEntity(id, SetType.EXERCISE, 1, AnalysisJson.encode(setAnalysis(set1))),
            ExerciseSetAnalysisEntity(id, SetType.EXERCISE, 2, AnalysisJson.encode(setAnalysis(set2))),
        ),
    )
}

/** The wearable disconnected during set 1: only 3 reps, and not uploaded yet. */
internal fun interruptedSession(): SessionWithReps = sampleSession(2, synced = false).let { full ->
    full.copy(
        session = full.session.copy(
            status = SessionStatus.INTERRUPTED, interruptionReason = InterruptionReason.DISCONNECTED,
            repCount = 3, cleanRepCount = 3, setsCompleted = 0, durationMs = 9_000,
        ),
        reps = full.reps.filter { it.setType == SetType.REFERENCE || (it.setIndex == 1 && it.repIndex <= 3) },
        analyses = emptyList(),
    )
}

/** Stopped before any rep was counted. */
internal fun emptySession(): SessionWithReps = sampleSession(4).let { full ->
    full.copy(
        session = full.session.copy(
            status = SessionStatus.INCOMPLETE, repCount = 0, cleanRepCount = 0, setsCompleted = 0, durationMs = 4_000,
        ),
        reps = full.reps.filter { it.setType == SetType.REFERENCE },
        analyses = emptyList(),
    )
}

internal val sampleHistory by lazy { listOf(sampleSession(0, synced = false), interruptedSession(), sampleSession(5), sampleSession(12)) }

internal val sampleRecordings = listOf(
    RecordingEntity(
        id = "rec-1", exercise = "Bicep Curl · Set 1", arm = "Right", startedAtMillis = startOfDay(0),
        elapsedDurationMillis = 16_000, recordingStatus = RecordingStatus.COMPLETED, uploadStatus = UploadStatus.PENDING,
    ),
    RecordingEntity(
        id = "rec-2", exercise = "Bicep Curl · Reference", arm = "Left", startedAtMillis = startOfDay(5),
        elapsedDurationMillis = 3_000, recordingStatus = RecordingStatus.COMPLETED, uploadStatus = UploadStatus.UPLOADED,
    ),
)

internal fun sampleWeek(sessions: List<SessionWithReps>) =
    WeeklyActivity.compute(sessions, LocalDate.now(), ZoneId.systemDefault(), DayOfWeek.SUNDAY)

/** 3 sessions of 10 reps a week, prescribed 5 weeks ago. */
internal val samplePlan = RehabPlanEntity(
    id = "plan-1", patientId = "demo", sessionsPerWeek = 3, repsPerSession = 10,
    effectiveFromMillis = startOfDay(35), endedAtMillis = null, clinicianName = "Dr. Taylor",
)

/** Three sessions in this week (all today, so it works on any weekday) and in each of the two before. */
internal val sampleStreak by lazy {
    listOf(0L, 7L, 14L).flatMap { daysAgo ->
        (1..3).map { n ->
            sampleSession(daysAgo).let { it.copy(session = it.session.copy(id = "demo-$daysAgo-$n")) }
        }
    }
}

internal fun sampleGoal(sessions: List<SessionWithReps>, restore: RestoreState, plans: List<RehabPlanEntity>) = GoalState.of(
    sessions, restore, PatientPlans(plans, checked = true, failed = false),
    LocalDate.now(), ZoneId.systemDefault(), DayOfWeek.SUNDAY,
)

internal val notConnected = WearableUiState(WearableStatus.NotConnected)
internal val wearableReady = WearableUiState(WearableStatus.Connected, deviceName = "ReBand-Demo", deviceStatus = sampleDevice())

internal const val DATE = "2026-11-16T15:00:00Z"
internal const val OFFLINE = "Can't reach the server. Check your internet connection and try again."

internal val samplePatient = AssignedPatient("a1", "demo", "Alex Martin", "alex@example.com", DATE)
internal val samplePatients = listOf(samplePatient, AssignedPatient("a2", "demo-2", "Sam Lee", "sam@example.com", DATE))
internal val sampleRequest = ReconnectionRequest("r1", "demo-3", "Robin Roy", "robin@example.com", DATE)
internal val sampleActivity = mapOf("demo" to PatientActivity("demo", startOfDay(0), 3))
internal val sampleCode = ClinicianCode("ABCDEF23", DATE)
internal val clinicianAccount = AccountInfo("c1", "clinician@example.com", "Dr. Taylor", AccountRole.VerifiedClinician)
internal val sampleConnection =
    ClinicianConnection("a1", "c1", "Dr. Taylor", "c•••@example.com", AssignmentStatus.Active, DATE, DATE)
internal val sampleLookup = LookupResult.Found("ABCDEF23", "Dr. Taylor", "c•••@example.com", ConnectionKind.Direct, null)

/** Stands in for the server: it only returns sample data, and nothing is sent or saved. */
internal object PreviewServer : PairingRepository {
    override suspend fun getMyAccount() = clinicianAccount
    override suspend fun setMyFullName(name: String) = name
    override suspend fun getMyClinicianCode() = sampleCode
    override suspend fun generateClinicianCode() = sampleCode
    override suspend fun regenerateClinicianCode() = sampleCode
    override suspend fun getMyAssignedPatients() = samplePatients
    override suspend fun getPendingReconnectionRequests() = listOf(sampleRequest)
    override suspend fun getPatientOverview(patientId: String) = samplePatient
    override suspend fun removePatient(patientId: String) = true
    override suspend fun approveReconnection(requestId: String) = ApproveResult.Approved
    override suspend fun rejectReconnection(requestId: String) = true
    override suspend fun lookupClinicianCode(code: String) = sampleLookup
    override suspend fun confirmClinicianConnection(code: String, replaceCurrent: Boolean) = ConfirmResult.Connected("Dr. Taylor")
    override suspend fun getMyClinicians() = MyClinicians(listOf(sampleConnection), null)
    override suspend fun removeClinician(clinicianId: String) = true
}

internal fun clinicianModel(state: ClinicianUiState) = ClinicianViewModel(PreviewServer, state)
internal fun patientModel(state: PatientClinicianUiState) = PatientClinicianViewModel(PreviewServer, state)


/** A connected wearable, right arm exercising, healthy left arm as reference. */
internal val connected = ExerciseUiState(
    exercisingArm = Arm.RIGHT,
    connected = true,
    supportsExercise = true,
    deviceName = "ReBand-Demo",
    deviceStatus = sampleDevice(),
    targetReps = 5,
)

/** Set 1 is done (5 reps, 4 clean) and set 2 is next. */
internal val afterSet1 = connected.copy(
    sets = SetProgress(currentSet = 2, setsCompleted = 1, repCount = 5, cleanCount = 4),
    repCount = 5, cleanCount = 4,
    referenceRep = sampleRep, referenceCalibration = sampleCalibration, exerciseCalibration = sampleCalibration,
    referenceAnalysis = referenceAnalysis, setAnalysis = setAnalysis(sampleSet("demo", 1, 0)),
)

/** [guidePage]: which page of the placement guide is open, from 0. */
@Composable
internal fun ExercisePreview(
    state: ExerciseUiState,
    guidePage: Int = 0,
    activation: LiveActivation = LiveActivation.Level(72),
    clipped: Boolean = false,
) = Screen {
    ExerciseFlowContent(
        state = state,
        actions = ExerciseActions(), // every button does nothing in a preview
        savedSession = { flowOf(sampleSession()) },
        previousSession = { flowOf(sampleSession(5)) },
        activation = remember { MutableStateFlow(activation) },
        emgClipped = remember { MutableStateFlow(clipped) },
        guidePager = rememberPagerState(initialPage = guidePage) { PlacementPages.size },
        onBack = {},
        onConnectWearable = {},
        onEndSession = {},
        onDone = {},
    )
}

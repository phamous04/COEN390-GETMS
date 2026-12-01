package com.example.app

/*
 * ReBand screen previews — no phone, wearable, Bluetooth, login or internet needed.
 *
 * How to use: open one of these files in Android Studio, click "Split" (top-right), then
 * "Build & Refresh". They are separate files so that each one loads quickly:
 *   ReBandPreviews            Home, Exercises, History, Settings (this file)
 *   LoginPreviews             login, sign-up, loading
 *   ExercisePreviews          exercise steps 01–08
 *   ExerciseSetPreviews       exercise steps 09–15 (sets, rest, summary)
 *   SessionReviewPreviews     the patient's session review
 *   GoalPreviews              the walkthrough, the wearable guide and the clinician's plan
 *   WearablePreviews          finding and connecting a wearable
 *   MyClinicianPreviews       linking to a clinician
 *   ClinicianPreviews         the clinician's main screens
 *   ClinicianSessionPreviews  a patient's trends, session details, raw EMG
 *   PopupPreviews             pop-ups
 *   PreviewSamples            the made-up data they all use (no previews)
 *
 * Buttons that would open another screen do nothing here. Start "Interactive Mode" on a preview
 * to scroll it, swipe the placement guide, or tap things like "Log out".
 *
 * These files live in src/debug, so they are only part of test (debug) builds, never a release.
 * To preview a new situation: copy a preview function, rename it, and change the sample data.
 */

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.example.app.ble.SignalQuality
import com.example.app.data.RestoreState
import com.example.app.data.local.RecordingEntity
import com.example.app.data.local.RehabPlanEntity
import com.example.app.data.local.SessionWithReps
import com.example.app.ui.history.PatientHistoryScreen
import com.example.app.ui.screens.ExercisesScreen
import com.example.app.ui.screens.HomeScreen
import com.example.app.ui.screens.SettingsScreen
import com.example.app.ui.screens.WearableUiState

@Composable
internal fun HomePreview(
    name: String?,
    wearable: WearableUiState,
    sessions: List<SessionWithReps>,
    restore: RestoreState = RestoreState.Done,
    plans: List<RehabPlanEntity> = emptyList(),
) = Screen {
    HomeScreen(
        fullName = name,
        wearable = wearable,
        history = sessions,
        restore = restore,
        goal = sampleGoal(sessions, restore, plans),
        weekly = sampleWeek(sessions),
        onConnectWearable = {}, onStartExercise = {}, onRetryHistory = {},
    )
}

@Preview(name = "Home – New patient", heightDp = 900)
@Composable fun HomeNewPatient() = HomePreview("Sara", notConnected, emptyList())

@Preview(name = "Home – Workouts this week, wearable ready", heightDp = 1000)
@Composable fun HomeActiveWeek() = HomePreview("Sara", wearableReady, listOf(sampleSession(0), sampleSession(1), sampleSession(3)))

@Preview(name = "Home – Clinician plan, goal reached, streak", heightDp = 1100)
@Composable fun HomePlanReached() = HomePreview(
    "Sara", wearableReady.copy(batteryPercent = 82, signal = SignalQuality.GOOD), sampleStreak, plans = listOf(samplePlan),
)

@Preview(name = "Home – Check band placement", heightDp = 1000)
@Composable fun HomeCheckBand() =
    HomePreview("Sara", wearableReady.copy(signal = SignalQuality.CHECK_PLACEMENT), listOf(sampleSession(0)), plans = listOf(samplePlan))

@Preview(name = "Home – One session", heightDp = 1000)
@Composable fun HomeOneSession() = HomePreview("Sara", wearableReady, listOf(sampleSession(0)))

@Preview(name = "Home – Progress couldn't load", heightDp = 900)
@Composable fun HomeProgressFailed() = HomePreview("Sara", wearableReady, emptyList(), RestoreState.Failed(OFFLINE))

@Preview(name = "Home – No name set", heightDp = 900)
@Composable fun HomeNoName() = HomePreview(null, notConnected, emptyList())

@Preview(name = "Exercises – Wearable ready", heightDp = 800)
@Composable fun ExercisesReady() = Screen { ExercisesScreen(canStart = true, {}, {}) }

@Preview(name = "Exercises – Clinician plan of 12 reps", heightDp = 800)
@Composable fun ExercisesPlan() = Screen { ExercisesScreen(canStart = true, {}, {}, plannedReps = 12) }

@Preview(name = "Exercises – Wearable not connected", heightDp = 800)
@Composable fun ExercisesNotConnected() = Screen { ExercisesScreen(canStart = false, {}, {}) }

@Composable
internal fun HistoryPreview(
    history: List<SessionWithReps>?,
    recordings: List<RecordingEntity> = emptyList(),
    restore: RestoreState = RestoreState.Done,
) = Screen {
    PatientHistoryScreen(history, recordings, restore, refreshing = false, onRefresh = {}, onOpenSession = {}, onStartExercise = {})
}

@Preview(name = "History – Sessions and recordings", heightDp = 1300)
@Composable fun HistoryWithSessions() = HistoryPreview(sampleHistory, sampleRecordings)

@Preview(name = "History – Empty", heightDp = 800)
@Composable fun HistoryEmpty() = HistoryPreview(emptyList())

@Preview(name = "History – Loading", heightDp = 800)
@Composable fun HistoryLoading() = HistoryPreview(emptyList(), restore = RestoreState.Loading)

@Preview(name = "History – Checking for older sessions", heightDp = 1100)
@Composable fun HistoryChecking() = HistoryPreview(sampleHistory, restore = RestoreState.Loading)

@Preview(name = "History – Older sessions couldn't load", heightDp = 1200)
@Composable fun HistoryFailed() = HistoryPreview(sampleHistory, restore = RestoreState.Failed(OFFLINE))

@Composable
internal fun SettingsPreview(
    name: String? = "Sara",
    wearable: WearableUiState = wearableReady,
    waiting: Int = 0,
    syncing: Boolean = false,
    syncError: String? = null,
) = Screen {
    SettingsScreen(
        email = "patient@example.com", busy = false, error = null, wearable = wearable, fullName = name,
        sessionsWaiting = waiting, syncing = syncing, syncError = syncError,
        onSyncNow = {}, onEditName = {}, onOpenMyClinician = {}, onConnectWearable = {}, onDisconnectWearable = {},
        onOpenWearableGuide = {}, onLogout = {},
    )
}

@Preview(name = "Settings – Synced, wearable connected", heightDp = 1000)
@Composable fun SettingsSynced() = SettingsPreview()

@Preview(name = "Settings – Syncing", heightDp = 1000)
@Composable fun SettingsSyncing() = SettingsPreview(waiting = 2, syncing = true)

@Preview(name = "Settings – Sync failed, no wearable, no name", heightDp = 1100)
@Composable fun SettingsSyncError() = SettingsPreview(name = null, wearable = notConnected, waiting = 1, syncError = OFFLINE)

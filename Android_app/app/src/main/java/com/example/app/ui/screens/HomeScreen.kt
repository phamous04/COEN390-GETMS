package com.example.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.app.data.GoalState
import com.example.app.data.RestoreState
import com.example.app.data.WeeklyActivity
import com.example.app.data.local.SessionWithReps
import com.example.app.ui.components.PrimaryButton
import com.example.app.ui.components.ReBandLogo
import com.example.app.ui.components.WearableStatusCard
import com.example.app.ui.history.ForceProgressCard
import com.example.app.ui.history.WeeklyGoalCard

@Composable
fun HomeScreen(
    fullName: String?,
    wearable: WearableUiState,
    /** Null while the saved sessions are being read. */
    history: List<SessionWithReps>?,
    restore: RestoreState,
    goal: GoalState,
    weekly: WeeklyActivity?,
    onConnectWearable: () -> Unit,
    onStartExercise: () -> Unit,
    onRetryHistory: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        ReBandLogo()

        val name = fullName?.trim().orEmpty()
        Text(
            if (name.isNotEmpty()) "Hi, $name!" else "Hi!",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.semantics { heading() },
        )

        // One main button: connect first, then start.
        WearableStatusCard(wearable, simple = true)
        when {
            wearable.canStartExercise -> PrimaryButton("Start Exercise", onClick = onStartExercise, height = 72.dp)
            wearable.status == WearableStatus.Connected || wearable.status == WearableStatus.Connecting -> Unit
            wearable.needsReconnect -> PrimaryButton("Reconnect ReBand", onClick = onConnectWearable, height = 72.dp)
            else -> PrimaryButton("Connect ReBand", onClick = onConnectWearable, height = 72.dp)
        }

        WeeklyGoalCard(goal, weekly, onRetryHistory)
        ForceProgressCard(history, restore, onRetryHistory)
    }
}

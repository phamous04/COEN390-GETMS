package com.example.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.app.ui.components.IconBadge
import com.example.app.ui.components.PrimaryButton
import com.example.app.ui.components.ReBandCard
import com.example.app.ui.components.ReBandIcons
import com.example.app.ui.components.ScreenTitle
import com.example.app.ui.exercise.INTRO_REPS_PER_SET
import com.example.app.ui.exercise.sessionSummary
import com.example.app.ui.theme.Teal

@Composable
fun LoadingScreen() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Teal)
    }
}

/** Exercise selection. Bicep Curl is the only exercise the firmware supports. */
@Composable
fun ExercisesScreen(
    canStart: Boolean,
    onStartBicepCurl: () -> Unit,
    onConnectWearable: () -> Unit,
    /** Reps per session of the clinician's plan; null without one. */
    plannedReps: Int? = null,
    /** Reps after which the connected wearable ends a set. */
    setLength: Int = INTRO_REPS_PER_SET,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenTitle("Exercises")
        ReBandCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(ReBandIcons.Exercises)
                    Column(Modifier.padding(start = 14.dp)) {
                        Text("Bicep Curl", style = MaterialTheme.typography.titleLarge)
                        Text(
                            sessionSummary(plannedReps, setLength).substringAfter(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (canStart) {
                    PrimaryButton("Start", onClick = onStartBicepCurl, height = 64.dp)
                } else {
                    PrimaryButton("Connect ReBand", onClick = onConnectWearable, height = 64.dp)
                }
            }
        }
    }
}

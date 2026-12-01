package com.example.app

/* Previews: the walkthrough, the wearable guide and the clinician's rehabilitation plan. See ReBandPreviews.kt for how to use these files. */

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.example.app.ble.SignalQuality
import com.example.app.data.local.RehabPlanEntity
import com.example.app.ui.onboarding.OnboardingScreen
import com.example.app.ui.onboarding.WearableGuideScreen
import com.example.app.ui.pairing.PairingPage
import com.example.app.ui.pairing.PatientPlanState
import com.example.app.ui.pairing.PatientSessionsState
import com.example.app.ui.pairing.RehabPlanContent
import com.example.app.ui.screens.WearableUiState

@Composable
internal fun WalkthroughPreview(page: Int, wearable: WearableUiState = notConnected, saved: Boolean = false) = Screen {
    OnboardingScreen(page, wearable, saved, {}, {}, {}, {}, {})
}

@Preview(name = "Walkthrough 1 – Welcome", heightDp = 800)
@Composable fun Walkthrough1() = WalkthroughPreview(0)

@Preview(name = "Walkthrough 2 – Wear it", heightDp = 800)
@Composable fun Walkthrough2() = WalkthroughPreview(1)

@Preview(name = "Walkthrough 3 – Connect", heightDp = 800)
@Composable fun Walkthrough3() = WalkthroughPreview(2)

@Preview(name = "Walkthrough 4 – Signal", heightDp = 800)
@Composable fun Walkthrough4() =
    WalkthroughPreview(3, wearableReady.copy(batteryPercent = 82, signal = SignalQuality.GOOD))

@Preview(name = "Walkthrough 5 – Healthy arm", heightDp = 800)
@Composable fun Walkthrough5() = WalkthroughPreview(4)

@Preview(name = "Walkthrough 5b – Healthy arm already saved", heightDp = 800)
@Composable fun Walkthrough5Saved() = WalkthroughPreview(4, saved = true)

@Preview(name = "Walkthrough 6 – First session", heightDp = 800)
@Composable fun Walkthrough6() = WalkthroughPreview(5, wearableReady)

@Preview(name = "Wearable guide (Settings)", heightDp = 800)
@Composable fun WearableGuide() = Screen { WearableGuideScreen(notConnected, true, {}, {}) }

@Composable
internal fun PlanPreview(plans: List<RehabPlanEntity>?, error: String? = null, editing: Boolean = false) = Screen {
    PairingPage("Patient progress") {
        RehabPlanContent(
            PatientPlanState("demo", plans, error = error),
            PatientSessionsState.Ok("demo", sampleStreak),
            onSave = { _, _, _, _ -> }, onRetry = {}, startEditing = editing,
        )
    }
}

@Preview(name = "Plan – With progress", heightDp = 1000)
@Composable fun PlanWithProgress() = PlanPreview(listOf(samplePlan))

@Preview(name = "Plan – Editing", heightDp = 1100)
@Composable fun PlanEditing() = PlanPreview(listOf(samplePlan), editing = true)

@Preview(name = "Plan – None yet", heightDp = 500)
@Composable fun PlanNone() = PlanPreview(emptyList())

@Preview(name = "Plan – Couldn't load", heightDp = 500)
@Composable fun PlanError() = PlanPreview(null, error = OFFLINE)

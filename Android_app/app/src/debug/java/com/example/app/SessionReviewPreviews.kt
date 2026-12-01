package com.example.app

/* Previews: the patient's review of a session. See ReBandPreviews.kt for how to use these files. */

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import com.example.app.data.local.SessionWithReps
import com.example.app.ui.history.PatientSessionReview
import com.example.app.ui.history.PatientSessionReviewScreen
import com.example.app.ui.history.SessionDetailContent
import com.example.app.ui.pairing.PairingPage
import kotlinx.coroutines.flow.flowOf

@Composable
internal fun ReviewPreview(session: SessionWithReps, previous: SessionWithReps? = null) = Screen {
    PairingPage("Session Summary", onBack = {}) { PatientSessionReview(session, previous, onDone = {}) }
}

@Preview(name = "Review – Full session, compared with the last one", heightDp = 1900)
@Composable fun ReviewFull() = ReviewPreview(sampleSession(0), sampleSession(5))

@Preview(name = "Review – First session, not uploaded yet", heightDp = 1900)
@Composable fun ReviewFirst() = ReviewPreview(sampleSession(0, synced = false))

@Preview(name = "Review – Interrupted session", heightDp = 1300)
@Composable fun ReviewInterrupted() = ReviewPreview(interruptedSession())

@Preview(name = "Review – No reps counted", heightDp = 900)
@Composable fun ReviewNoReps() = ReviewPreview(emptySession())

@Preview(name = "Review – The clinician's details of the same session, top", heightDp = 2000)
@Composable fun ReviewDetails() = Screen { PairingPage("Session details", onBack = {}) { SessionDetailContent(sampleSession(0)) } }

@Preview(name = "Review – Session not found", heightDp = 800)
@Composable fun ReviewNotFound() = Screen { PatientSessionReviewScreen(remember { flowOf(null) }, remember { flowOf(null) }, onBack = {}) }

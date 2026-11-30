package com.example.app

/* Previews: how a patient links to a clinician. See ReBandPreviews.kt for how to use these files. */

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import com.example.app.data.remote.AssignmentStatus
import com.example.app.data.remote.ConnectionKind
import com.example.app.data.remote.EndedConnection
import com.example.app.data.remote.MyClinicians
import com.example.app.ui.pairing.ConfirmClinicianScreen
import com.example.app.ui.pairing.ConnectionOutcome
import com.example.app.ui.pairing.EnterClinicianCodeScreen
import com.example.app.ui.pairing.MyClinicianScreen
import com.example.app.ui.pairing.PatientClinicianUiState

internal val linked = PatientClinicianUiState(loading = false, clinicians = MyClinicians(listOf(sampleConnection), null))

@Composable
internal fun MyClinicianPreview(state: PatientClinicianUiState) = Screen { MyClinicianScreen(remember { patientModel(state) }, {}, {}) }

@Composable
internal fun EnterCodePreview(state: PatientClinicianUiState) = Screen { EnterClinicianCodeScreen(remember { patientModel(state) }, {}, {}) }

@Composable
internal fun ConfirmPreview(state: PatientClinicianUiState) = Screen { ConfirmClinicianScreen(remember { patientModel(state) }, {}, {}) }

@Preview(name = "My clinician – None", heightDp = 800)
@Composable fun MyClinicianNone() = MyClinicianPreview(linked.copy(clinicians = MyClinicians(emptyList(), null)))

@Preview(name = "My clinician – Connected", heightDp = 800)
@Composable fun MyClinicianConnected() = MyClinicianPreview(linked)

@Preview(name = "My clinician – Just connected", heightDp = 900)
@Composable fun MyClinicianJustConnected() = MyClinicianPreview(linked.copy(outcome = ConnectionOutcome.Connected("Dr. Taylor")))

@Preview(name = "My clinician – Waiting for approval", heightDp = 800)
@Composable fun MyClinicianPending() = MyClinicianPreview(
    linked.copy(clinicians = MyClinicians(listOf(sampleConnection.copy(status = AssignmentStatus.Pending, approvedAt = null)), null)),
)

@Preview(name = "My clinician – Removed by clinician", heightDp = 900)
@Composable fun MyClinicianRemoved() = MyClinicianPreview(
    linked.copy(clinicians = MyClinicians(emptyList(), EndedConnection("Dr. Taylor", AssignmentStatus.Revoked, DATE, true))),
)

@Preview(name = "My clinician – Request declined", heightDp = 900)
@Composable fun MyClinicianDeclined() = MyClinicianPreview(
    linked.copy(clinicians = MyClinicians(emptyList(), EndedConnection("Dr. Taylor", AssignmentStatus.Rejected, DATE, true))),
)

@Preview(name = "My clinician – Loading", heightDp = 800)
@Composable fun MyClinicianLoading() = MyClinicianPreview(PatientClinicianUiState())

@Preview(name = "My clinician – Couldn't load", heightDp = 800)
@Composable fun MyClinicianError() = MyClinicianPreview(PatientClinicianUiState(loading = false, loadError = OFFLINE))

@Preview(name = "Enter code – Empty", heightDp = 800)
@Composable fun EnterCodeEmpty() = EnterCodePreview(linked)

@Preview(name = "Enter code – Wrong code", heightDp = 800)
@Composable fun EnterCodeError() = EnterCodePreview(
    linked.copy(codeInput = "ABCD", codeError = "Clinician codes have 8 characters, for example ABCD-EF23."),
)

@Preview(name = "Confirm – New clinician", heightDp = 1000)
@Composable fun ConfirmNew() = ConfirmPreview(linked.copy(pending = sampleLookup))

@Preview(name = "Confirm – Replaces current clinician", heightDp = 1100)
@Composable fun ConfirmReplace() = ConfirmPreview(linked.copy(pending = sampleLookup.copy(currentClinicianName = "Dr. Morgan")))

@Preview(name = "Confirm – Needs approval", heightDp = 1100)
@Composable fun ConfirmNeedsApproval() = ConfirmPreview(linked.copy(pending = sampleLookup.copy(kind = ConnectionKind.NeedsApproval)))

@Preview(name = "Confirm – Already connected", heightDp = 1000)
@Composable fun ConfirmAlreadyConnected() = ConfirmPreview(linked.copy(pending = sampleLookup.copy(kind = ConnectionKind.AlreadyConnected)))

@Preview(name = "Confirm – Nothing to confirm", heightDp = 800)
@Composable fun ConfirmNothing() = ConfirmPreview(linked)

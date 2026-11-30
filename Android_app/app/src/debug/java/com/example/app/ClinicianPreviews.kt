package com.example.app

/* Previews: the clinician's dashboard, patients, code, requests and account. See ReBandPreviews.kt for how to use these files. */

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import com.example.app.data.remote.AccountInfo
import com.example.app.data.remote.AccountRole
import com.example.app.ui.pairing.ClinicianAccountScreen
import com.example.app.ui.pairing.ClinicianCodeScreen
import com.example.app.ui.pairing.ClinicianDashboardScreen
import com.example.app.ui.pairing.ClinicianUiState
import com.example.app.ui.pairing.ConnectedPatientsScreen
import com.example.app.ui.pairing.PendingVerificationScreen
import com.example.app.ui.pairing.ReconnectionRequestsScreen

internal val clinicianState = ClinicianUiState(
    loading = false, patients = samplePatients, requests = listOf(sampleRequest), code = sampleCode,
)
internal val newClinician = ClinicianUiState(loading = false)

@Composable
internal fun DashboardPreview(state: ClinicianUiState, account: AccountInfo = clinicianAccount) = Screen {
    ClinicianDashboardScreen(account, remember { clinicianModel(state) }, {}, {}, {}, {}, {}, sampleActivity)
}

@Preview(name = "Dashboard – With patients", heightDp = 1000)
@Composable fun DashboardFull() = DashboardPreview(clinicianState)

@Preview(name = "Dashboard – New clinician, no name", heightDp = 1000)
@Composable fun DashboardEmpty() = DashboardPreview(newClinician, clinicianAccount.copy(fullName = null))

@Preview(name = "Dashboard – Couldn't load", heightDp = 1000)
@Composable fun DashboardError() = DashboardPreview(newClinician.copy(error = OFFLINE))

@Preview(name = "Patients – List", heightDp = 800)
@Composable fun PatientsList() = Screen { ConnectedPatientsScreen(remember { clinicianModel(clinicianState) }, {}, {}, sampleActivity) }

@Preview(name = "Patients – None", heightDp = 800)
@Composable fun PatientsEmpty() = Screen { ConnectedPatientsScreen(remember { clinicianModel(newClinician) }, {}, {}) }

@Preview(name = "My code – Created", heightDp = 900)
@Composable fun CodeCreated() = Screen { ClinicianCodeScreen(remember { clinicianModel(clinicianState) }, onBack = null) }

@Preview(name = "My code – None yet", heightDp = 800)
@Composable fun CodeNone() = Screen { ClinicianCodeScreen(remember { clinicianModel(newClinician) }, onBack = null) }

@Preview(name = "Requests – One waiting", heightDp = 800)
@Composable fun RequestsWaiting() = Screen { ReconnectionRequestsScreen(remember { clinicianModel(clinicianState) }, {}) }

@Preview(name = "Requests – None", heightDp = 800)
@Composable fun RequestsEmpty() = Screen { ReconnectionRequestsScreen(remember { clinicianModel(newClinician) }, {}) }

@Preview(name = "Account – Clinician", heightDp = 800)
@Composable fun ClinicianAccount() = Screen { ClinicianAccountScreen(clinicianAccount, busy = false, {}, {}) }

@Preview(name = "Account – Clinician access paused", heightDp = 900)
@Composable fun ClinicianPaused() = Screen {
    PendingVerificationScreen(clinicianAccount.copy(role = AccountRole.PendingClinician), busy = false, {}, {}, {})
}

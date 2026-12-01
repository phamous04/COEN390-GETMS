package com.example.app.ui.onboarding

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.app.data.OnboardingRepository
import com.example.app.data.local.PatientStateEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface OnboardingState {
    /** Not known yet whether this account is new. Only for a moment, and only before its first answer. */
    data object Checking : OnboardingState
    /** A new patient, on [page] of the walkthrough. */
    data class Show(val page: Int) : OnboardingState
    /** Done, or it could not be found out (then nothing is shown). */
    data object Hidden : OnboardingState
}

/** The walkthrough of one patient account; the answer lives in Room and on the server. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = OnboardingRepository.get(app)
    private val patientId = MutableStateFlow<String?>(null)
    private val checked = MutableStateFlow(false)

    val state: StateFlow<OnboardingState> = combine(
        patientId.flatMapLatest { id -> if (id == null) emptyFlow() else repo.observe(id) },
        checked,
    ) { known, checked -> resolve(known, checked) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OnboardingState.Checking)

    private fun resolve(known: PatientStateEntity?, checked: Boolean): OnboardingState {
        val page = known?.onboardingPage
        return when {
            known?.onboardingDone == true -> OnboardingState.Hidden
            page != null -> OnboardingState.Show(page)
            checked -> OnboardingState.Hidden
            else -> OnboardingState.Checking
        }
    }

    fun bind(patientId: String) {
        if (this.patientId.value == patientId) return
        this.patientId.value = patientId
        viewModelScope.launch {
            repo.check(patientId)
            checked.value = true
        }
        // A slow connection must not keep the patient out of the app.
        viewModelScope.launch {
            delay(CHECK_WAIT_MS)
            checked.value = true
        }
    }

    fun savePage(page: Int) {
        val id = patientId.value ?: return
        viewModelScope.launch { repo.savePage(id, page) }
    }

    /** Finished or skipped. */
    fun complete() {
        val id = patientId.value ?: return
        viewModelScope.launch { repo.complete(id) }
    }

    private companion object {
        const val CHECK_WAIT_MS = 5_000L
    }
}

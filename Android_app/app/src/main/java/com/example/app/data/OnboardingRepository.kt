package com.example.app.data

import android.content.Context
import android.util.Log
import com.example.app.data.local.AppDatabase
import com.example.app.data.local.PatientStateDao
import com.example.app.data.local.PatientStateEntity
import com.example.app.data.remote.RehabPlanRemoteRepository
import com.example.app.data.remote.SupabaseProvider
import com.example.app.data.remote.isMissingServerFunction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

/**
 * The first-run walkthrough, per patient account. Room remembers the page the patient is on and
 * that they are done. The server remembers "done" as well, so it does not come back after a
 * reinstall or on another phone.
 */
class OnboardingRepository(
    private val state: PatientStateDao,
    private val remote: RehabPlanRemoteRepository,
    private val healthyArm: suspend (patientId: String) -> HealthyArmLookup,
    private val configured: () -> Boolean,
    private val currentUserId: () -> String?,
) {
    fun observe(patientId: String): Flow<PatientStateEntity?> = state.observe(patientId)

    /**
     * Decides once per account whether the walkthrough is needed, and stores the answer. A patient
     * who already has a healthy-arm reference is not new. When this cannot be found out (e.g.
     * offline), nothing is stored and nothing is shown; the next start asks again.
     */
    suspend fun check(patientId: String) {
        val known = state.get(patientId)
        if (known?.onboardingDone == true) return
        try {
            if (doneOnServer(patientId)) {
                state.setOnboardingDone(patientId, synced = true)
            } else if (known?.onboardingPage == null) {
                when (healthyArm(patientId)) {
                    is HealthyArmLookup.Found -> complete(patientId)
                    HealthyArmLookup.Missing -> state.setOnboardingPage(patientId, 0)
                    is HealthyArmLookup.Failed -> Unit
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not find out whether the walkthrough was done", e)
        }
    }

    suspend fun savePage(patientId: String, page: Int) = state.setOnboardingPage(patientId, page)

    /** Finished or skipped. Kept on the phone first; the upload is repeated by the next sync if it fails. */
    suspend fun complete(patientId: String) {
        state.setOnboardingDone(patientId, synced = false)
        sync(patientId)
    }

    /** Tells the server once the walkthrough is done. False: it could not be done, try again later. */
    suspend fun sync(patientId: String): Boolean {
        val known = state.get(patientId)
        if (!configured() || known?.onboardingDone != true || known.onboardingSynced) return true
        // The server files it under the JWT's account.
        if (currentUserId() != patientId) return false
        return try {
            remote.completeOnboarding()
            state.setOnboardingDone(patientId, synced = true)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Walkthrough not recorded on the server yet", e)
            // Nothing to wait for without the migration; a later sign-in tries again.
            isMissingServerFunction(e)
        }
    }

    private suspend fun doneOnServer(patientId: String): Boolean {
        if (!configured()) return false
        check(currentUserId() == patientId) { "Not connected" }
        return try {
            remote.onboardingDone()
        } catch (e: Exception) {
            if (e is CancellationException || !isMissingServerFunction(e)) throw e
            false
        }
    }

    companion object {
        private const val TAG = "Onboarding"

        @Volatile
        private var instance: OnboardingRepository? = null

        fun get(context: Context): OnboardingRepository = instance ?: synchronized(this) {
            instance ?: OnboardingRepository(
                state = AppDatabase.get(context).patientStateDao(),
                remote = RehabPlanRemoteRepository(),
                healthyArm = HealthyArmRepository.get(context)::load,
                configured = { SupabaseProvider.configured },
                currentUserId = { SupabaseProvider.auth.currentUserOrNull()?.id },
            ).also { instance = it }
        }
    }
}

package com.example.app.data

import android.content.Context
import android.util.Log
import com.example.app.data.local.AppDatabase
import com.example.app.data.local.PatientStateDao
import com.example.app.data.local.RehabPlanDao
import com.example.app.data.local.RehabPlanEntity
import com.example.app.data.remote.RehabPlanRemoteRepository
import com.example.app.data.remote.RemotePlans
import com.example.app.data.remote.SupabaseProvider
import com.example.app.data.remote.isMissingServerFunction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What this phone knows about a patient's plans. */
data class PatientPlans(
    /** Every version, newest first. */
    val plans: List<RehabPlanEntity>,
    /** The server has answered for this account, so an empty list really means "no plan". */
    val checked: Boolean,
    /** The latest attempt to ask the server failed. */
    val failed: Boolean,
) {
    val known: Boolean get() = checked || plans.isNotEmpty()
}

/**
 * Rehabilitation plans. Clinicians write them on the server ([prescribe]). The patient's phone
 * keeps a copy ([refresh]), so the goals and the exercise flow also work offline.
 */
class RehabPlanRepository(
    private val dao: RehabPlanDao,
    private val state: PatientStateDao,
    private val remote: RehabPlanRemoteRepository,
    private val configured: () -> Boolean,
    private val currentUserId: () -> String?,
) {
    /** A refresh and the sign-out cleanup take turns, so a late answer can't put plans back. */
    private val lock = Mutex()

    /** The account whose latest [refresh] failed. */
    private val failedFor = MutableStateFlow<String?>(null)

    fun observe(patientId: String): Flow<PatientPlans> =
        combine(dao.observe(patientId), state.observe(patientId), failedFor) { plans, known, failed ->
            PatientPlans(plans, checked = known?.plansCheckedAtMillis != null, failed = failed == patientId)
        }

    /** Copies the signed-in patient's plans from the server. False: it could not be done, try again later. */
    suspend fun refresh(patientId: String): Boolean = lock.withLock {
        if (!configured()) return true
        if (currentUserId() != patientId) {
            failedFor.value = patientId
            return false
        }
        try {
            val plans = try {
                when (val answer = remote.plans(patientId)) {
                    is RemotePlans.Ok -> answer.plans
                    RemotePlans.NoAccess -> error("The server did not share this account's plans")
                }
            } catch (e: Exception) {
                // A server without the function has no plans at all: the default goal applies.
                if (e is CancellationException || !isMissingServerFunction(e)) throw e
                Log.w(TAG, "The rehabilitation plan migration is not applied on the server")
                emptyList()
            }
            // Signed out, or another account signed in, while the server was answering.
            if (currentUserId() != patientId) return false
            dao.replaceAll(patientId, plans)
            state.setPlansChecked(patientId, System.currentTimeMillis())
            failedFor.value = null
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not load the rehabilitation plans", e)
            failedFor.value = patientId
            false
        }
    }

    /** Clinician: a patient's plans as the server shares them right now. Never stored on this phone. */
    suspend fun patientPlans(patientId: String): RemotePlans = remote.plans(patientId)

    /** Clinician: prescribes a plan. The server checks the assignment and the numbers again. */
    suspend fun prescribe(patientId: String, sessionsPerWeek: Int, repsPerSession: Int): RemotePlans {
        require(PlanLimits.valid(sessionsPerWeek, repsPerSession)) { "Invalid plan" }
        return remote.save(patientId, sessionsPerWeek, repsPerSession)
    }

    /** On sign-out: the server has every plan, so the next sign-in brings them back. */
    suspend fun clearLocalCopy() = lock.withLock {
        dao.deleteAll()
        state.clearPlansChecked()
        failedFor.value = null
    }

    companion object {
        private const val TAG = "RehabPlans"

        @Volatile
        private var instance: RehabPlanRepository? = null

        fun get(context: Context): RehabPlanRepository = instance ?: synchronized(this) {
            instance ?: AppDatabase.get(context).let { db ->
                RehabPlanRepository(
                    dao = db.rehabPlanDao(),
                    state = db.patientStateDao(),
                    remote = RehabPlanRemoteRepository(),
                    configured = { SupabaseProvider.configured },
                    currentUserId = { SupabaseProvider.auth.currentUserOrNull()?.id },
                ).also { instance = it }
            }
        }
    }
}

/**
 * What a plan may contain; the server checks the same limits. They are technical, not clinical:
 * [MAX_REPS] is 10 of the wearable's 5-rep sets.
 */
object PlanLimits {
    const val MAX_SESSIONS = 14
    const val MAX_REPS = 50

    fun valid(sessionsPerWeek: Int, repsPerSession: Int): Boolean =
        sessionsPerWeek in 1..MAX_SESSIONS && repsPerSession in 1..MAX_REPS
}

const val PLANS_NOT_ON_SERVER =
    "Rehabilitation plans aren't set up on the server yet. Ask your team to apply every file in supabase/migrations, in order."

/** Why a plan could not be loaded or saved, in words for the clinician. */
fun rehabPlanMessage(e: Throwable): String = if (isMissingServerFunction(e)) PLANS_NOT_ON_SERVER else sessionSyncMessage(e)

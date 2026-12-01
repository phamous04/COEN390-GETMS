package com.example.app.data.remote

import com.example.app.data.local.RehabPlanEntity
import com.example.app.data.remote.ExerciseJson.int
import com.example.app.data.remote.ExerciseJson.string
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

sealed interface RemotePlans {
    /** Every version of the patient's plan, newest first. */
    data class Ok(val plans: List<RehabPlanEntity>) : RemotePlans
    /** The caller is neither the patient nor their connected, verified clinician. */
    data object NoAccess : RemotePlans
}

/**
 * Server side of the rehabilitation plans and the walkthrough. See
 * supabase/migrations/20261202000000_rehab_plans_and_onboarding.sql. The server decides who may
 * read or prescribe on every call; the clinician's id always comes from the session JWT.
 */
class RehabPlanRemoteRepository {
    suspend fun plans(patientId: String): RemotePlans =
        RehabPlanJson.plans(callRpc("get_rehab_plans", buildJsonObject { put("p_patient_id", patientId) }), patientId)

    /** Prescribes a plan and returns the patient's plans as the server now holds them. */
    suspend fun save(patientId: String, sessionsPerWeek: Int, repsPerSession: Int): RemotePlans = RehabPlanJson.plans(
        callRpc(
            "save_rehab_plan",
            buildJsonObject {
                put("p_patient_id", patientId)
                put("p_sessions_per_week", sessionsPerWeek)
                put("p_reps_per_session", repsPerSession)
            },
        ),
        patientId,
    )

    /** Whether the signed-in patient has finished the walkthrough on any phone. */
    suspend fun onboardingDone(): Boolean {
        val answer = callRpc("get_my_onboarding") as? JsonObject ?: error("Unexpected response from server")
        return answer.string("completed_at") != null
    }

    suspend fun completeOnboarding() {
        callRpc("complete_my_onboarding")
    }
}

/** Reads the plan RPCs' JSON. An answer that is not understood throws, so it is never taken for "no plan". */
object RehabPlanJson {
    fun plans(json: JsonElement, patientId: String): RemotePlans {
        val o = json as? JsonObject ?: error("Unexpected response from server")
        when (o.string("result")) {
            "ok" -> Unit
            "no_access" -> return RemotePlans.NoAccess
            else -> error("Unexpected response from server")
        }
        val list = o["plans"] as? JsonArray ?: error("The server sent no plans")
        return RemotePlans.Ok(
            list.map { item ->
                val p = item as JsonObject
                val sessions = p.int("sessions_per_week") ?: 0
                val reps = p.int("reps_per_session") ?: 0
                check(sessions > 0 && reps > 0) { "The server's plan is not complete" }
                RehabPlanEntity(
                    id = checkNotNull(p.string("id")),
                    patientId = patientId,
                    sessionsPerWeek = sessions,
                    repsPerSession = reps,
                    effectiveFromMillis = checkNotNull(ExerciseJson.millis(p.string("effective_from"))),
                    endedAtMillis = p.string("ended_at")?.let { checkNotNull(ExerciseJson.millis(it)) },
                    clinicianName = p.string("clinician_name"),
                )
            },
        )
    }
}

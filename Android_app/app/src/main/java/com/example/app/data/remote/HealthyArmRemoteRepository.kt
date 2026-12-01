package com.example.app.data.remote

import com.example.app.data.local.HealthyArmEntity
import com.example.app.data.remote.ExerciseJson.int
import com.example.app.data.remote.ExerciseJson.string
import io.github.jan.supabase.exceptions.RestException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The server calls behind the healthy-arm reference. */
interface HealthyArmRemote {
    /** The patient's reference; null when the server answered that there is none. Any other answer throws. */
    suspend fun load(patientId: String): HealthyArmEntity?

    /** Stores [reference] unless the patient already has one. Returns the one the server holds. */
    suspend fun save(reference: HealthyArmEntity): HealthyArmEntity
}

/**
 * Supabase side of the healthy-arm reference. See
 * supabase/migrations/20261201000000_healthy_arm_reference.sql. The patient id of a write is taken
 * from the session JWT, and a stored reference is never replaced.
 */
class HealthyArmRemoteRepository : HealthyArmRemote {
    override suspend fun load(patientId: String): HealthyArmEntity? {
        val json = callRpc("get_healthy_arm_reference", buildJsonObject { put("p_patient_id", patientId) })
        val answer = json as? JsonObject
        if (answer?.string("result") != "ok") error("The server did not share the healthy-arm reference")
        return answer["reference"]?.takeIf { it !is JsonNull }?.let { HealthyArmJson.decode(it, patientId) }
    }

    override suspend fun save(reference: HealthyArmEntity): HealthyArmEntity {
        val json = callRpc("save_healthy_arm_reference", buildJsonObject { put("p_reference", HealthyArmJson.encode(reference)) })
        return HealthyArmJson.decode((json as JsonObject).getValue("reference"), reference.patientId)
    }
}

/**
 * The server does not have the function that was called (a migration has not been applied), so it
 * cannot hold its data either. Other schema-cache errors are temporary and are not this one.
 */
internal fun isMissingServerFunction(e: Throwable): Boolean {
    val cause = (e as? PairingException)?.cause as? RestException ?: return false
    return "could not find the function" in "${cause.error} ${cause.description} ${cause.message}".lowercase()
}

/** Pure mapping between the Room row and the RPC JSON. */
object HealthyArmJson {
    fun encode(r: HealthyArmEntity): JsonObject = buildJsonObject {
        put("arm", r.arm)
        put("rom_ref_deg_x10", r.romRefX10)
        put("mvc_mv", r.mvcMv)
        put("baseline_mv", r.baselineMv)
        put("captured_at", ExerciseJson.iso(r.capturedAtMillis))
        put("curl", ExerciseJson.repsToJson(listOf(r.curl(sessionId = ""))).first())
        put("analysis", r.analysisJson?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() } as? JsonObject ?: JsonNull)
    }

    /** Throws for an answer that is not a reference, so it is never taken for "no reference". */
    fun decode(json: JsonElement, patientId: String): HealthyArmEntity {
        val o = json as JsonObject
        return HealthyArmEntity.of(
            patientId = patientId,
            arm = o.string("arm").orEmpty(),
            romRefX10 = o.int("rom_ref_deg_x10") ?: 0,
            mvcMv = o.int("mvc_mv") ?: 0,
            baselineMv = o.int("baseline_mv") ?: 0,
            capturedAtMillis = ExerciseJson.millis(o.string("captured_at")) ?: 0L,
            curl = ExerciseJson.rep(o.getValue("curl") as JsonObject, sessionId = ""),
            analysisJson = (o["analysis"] as? JsonObject)?.toString(),
            synced = true,
        ).also { check(it.valid) { "The server's healthy-arm reference is not complete" } }
    }
}

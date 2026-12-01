package com.example.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert

/**
 * A patient's healthy-arm reference. It is measured once and reused by every later session: the
 * reference force (maximum squeeze above the resting signal) and the reference curl, in the same
 * firmware units as [ExerciseSessionEntity]. Each session still gets its own copy of these values,
 * so the comparisons, the export and the clinician's screens keep reading them from the session.
 */
@Entity(tableName = "healthy_arm_references")
data class HealthyArmEntity(
    /** One reference per patient account. */
    @PrimaryKey val patientId: String,
    /** The healthy arm: "left" or "right". */
    val arm: String,
    // Calibration of the healthy arm
    val romRefX10: Int,
    val mvcMv: Int,
    val baselineMv: Int,
    val capturedAtMillis: Long,
    // The reference curl, as its Rep Event
    val curlStartMs: Long,
    val curlDurationMs: Int,
    val curlRomX10: Int,
    val curlPeakActivationX10: Int,
    val curlMeanActivationX10: Int,
    val curlTwistDeg: Int,
    val curlSwingDeg: Int,
    val curlPlaneDeg: Int,
    val curlFlags: Int,
    /** The stored analysis of the reference curl; null when its EMG could not be analysed. */
    val analysisJson: String?,
    /** The server has this reference. */
    val synced: Boolean,
) {
    /** Only a complete measurement may replace the calibration. */
    val valid: Boolean
        get() = (arm == "left" || arm == "right") && romRefX10 > 0 && baselineMv >= 0 && mvcMv > baselineMv &&
            curlRomX10 > 0 && curlDurationMs > 0

    /** The reference curl as the reference rep of [sessionId]. */
    fun curl(sessionId: String) = ExerciseRepEntity(
        sessionId = sessionId,
        setType = SetType.REFERENCE,
        repIndex = 1,
        startMs = curlStartMs,
        durationMs = curlDurationMs,
        romX10 = curlRomX10,
        peakActivationX10 = curlPeakActivationX10,
        meanActivationX10 = curlMeanActivationX10,
        twistDeg = curlTwistDeg,
        swingDeg = curlSwingDeg,
        planeDeg = curlPlaneDeg,
        flags = curlFlags,
    )

    /** The analysis of the reference curl as a row of [sessionId]. */
    fun analysis(sessionId: String): ExerciseSetAnalysisEntity? =
        analysisJson?.let { ExerciseSetAnalysisEntity(sessionId, SetType.REFERENCE, 1, it) }

    companion object {
        fun of(
            patientId: String,
            arm: String,
            romRefX10: Int,
            mvcMv: Int,
            baselineMv: Int,
            capturedAtMillis: Long,
            curl: ExerciseRepEntity,
            analysisJson: String?,
            synced: Boolean = false,
        ) = HealthyArmEntity(
            patientId = patientId,
            arm = arm,
            romRefX10 = romRefX10,
            mvcMv = mvcMv,
            baselineMv = baselineMv,
            capturedAtMillis = capturedAtMillis,
            curlStartMs = curl.startMs,
            curlDurationMs = curl.durationMs,
            curlRomX10 = curl.romX10,
            curlPeakActivationX10 = curl.peakActivationX10,
            curlMeanActivationX10 = curl.meanActivationX10,
            curlTwistDeg = curl.twistDeg,
            curlSwingDeg = curl.swingDeg,
            curlPlaneDeg = curl.planeDeg,
            curlFlags = curl.flags,
            analysisJson = analysisJson,
            synced = synced,
        )

        /** The reference a saved session was compared with; null when it is missing or not [valid]. */
        fun fromSession(data: SessionWithReps): HealthyArmEntity? {
            val s = data.session
            return of(
                patientId = s.patientId,
                arm = s.referenceArm,
                romRefX10 = s.referenceRomRefX10 ?: return null,
                mvcMv = s.referenceMvcMv ?: return null,
                baselineMv = s.referenceBaselineMv ?: return null,
                capturedAtMillis = s.referenceCapturedAtMillis ?: s.startedAtMillis ?: s.createdAtMillis,
                curl = data.referenceRep ?: return null,
                analysisJson = data.analyses.firstOrNull { it.setType == SetType.REFERENCE && it.setIndex == 1 }?.json,
            ).takeIf { it.valid }
        }

        /**
         * The reference of an account that calibrated before references were kept: the one of its
         * latest session that has a complete one.
         */
        fun fromHistory(sessions: List<SessionWithReps>): HealthyArmEntity? =
            sessions.sortedByDescending { it.session.startedAtMillis ?: it.session.createdAtMillis }
                .firstNotNullOfOrNull(::fromSession)
    }
}

@Dao
interface HealthyArmDao {
    @Query("SELECT * FROM healthy_arm_references WHERE patientId = :patientId")
    suspend fun get(patientId: String): HealthyArmEntity?

    @Upsert
    suspend fun upsert(reference: HealthyArmEntity)

    /** On sign-out, like the sessions: only what is already on the server is removed. */
    @Query("DELETE FROM healthy_arm_references WHERE synced = 1")
    suspend fun deleteSynced()
}

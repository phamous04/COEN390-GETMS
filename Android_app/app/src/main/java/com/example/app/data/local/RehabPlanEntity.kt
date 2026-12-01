package com.example.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * One version of a clinician's plan for a patient. This is a copy of the server's row, kept so the
 * goals also work offline. The phone never writes a plan of its own.
 */
@Entity(tableName = "rehab_plans", indices = [Index("patientId")])
data class RehabPlanEntity(
    @PrimaryKey val id: String,
    val patientId: String,
    val sessionsPerWeek: Int,
    val repsPerSession: Int,
    /** Server time from which it applies, until a later plan replaces it. */
    val effectiveFromMillis: Long,
    /** When the patient and the clinician who wrote it were disconnected; null while connected. */
    val endedAtMillis: Long?,
    val clinicianName: String?,
) {
    /** Always calculated, never entered. */
    val repsPerWeek: Int get() = sessionsPerWeek * repsPerSession
}

/** What the app remembers about a patient account besides its exercise data. */
@Entity(tableName = "patient_state")
data class PatientStateEntity(
    @PrimaryKey val patientId: String,
    /** The walkthrough page to continue on; null until the walkthrough was shown. */
    val onboardingPage: Int? = null,
    /** The walkthrough was finished or skipped, or this patient never needed it. */
    val onboardingDone: Boolean = false,
    /** The server knows [onboardingDone]. */
    val onboardingSynced: Boolean = false,
    /**
     * When the server last said which plans there are; null until it has. Without it, "no plan on
     * this phone" does not mean "no plan".
     */
    val plansCheckedAtMillis: Long? = null,
)

@Dao
abstract class RehabPlanDao {
    @Query("SELECT * FROM rehab_plans WHERE patientId = :patientId ORDER BY effectiveFromMillis DESC")
    abstract fun observe(patientId: String): Flow<List<RehabPlanEntity>>

    @Query("DELETE FROM rehab_plans WHERE patientId = :patientId")
    protected abstract suspend fun deleteFor(patientId: String)

    @Insert
    protected abstract suspend fun insert(plans: List<RehabPlanEntity>)

    /** Replaces the patient's copy with what the server holds. */
    @Transaction
    open suspend fun replaceAll(patientId: String, plans: List<RehabPlanEntity>) {
        deleteFor(patientId)
        insert(plans)
    }

    @Query("DELETE FROM rehab_plans")
    abstract suspend fun deleteAll()
}

/** Each write changes its own columns only, so the plans and the walkthrough never undo each other. */
@Dao
abstract class PatientStateDao {
    @Query("SELECT * FROM patient_state WHERE patientId = :patientId")
    abstract fun observe(patientId: String): Flow<PatientStateEntity?>

    @Query("SELECT * FROM patient_state WHERE patientId = :patientId")
    abstract suspend fun get(patientId: String): PatientStateEntity?

    @Query("INSERT OR IGNORE INTO patient_state (patientId, onboardingDone, onboardingSynced) VALUES (:patientId, 0, 0)")
    protected abstract suspend fun ensure(patientId: String)

    @Query("UPDATE patient_state SET onboardingPage = :page WHERE patientId = :patientId")
    protected abstract suspend fun updatePage(patientId: String, page: Int)

    @Query("UPDATE patient_state SET onboardingDone = 1, onboardingSynced = MAX(onboardingSynced, :synced) WHERE patientId = :patientId")
    protected abstract suspend fun updateDone(patientId: String, synced: Boolean)

    @Query("UPDATE patient_state SET plansCheckedAtMillis = :at WHERE patientId = :patientId")
    protected abstract suspend fun updatePlansChecked(patientId: String, at: Long)

    @Transaction
    open suspend fun setOnboardingPage(patientId: String, page: Int) {
        ensure(patientId)
        updatePage(patientId, page)
    }

    /** [synced]: the server has it too. A walkthrough the server already knows about stays synced. */
    @Transaction
    open suspend fun setOnboardingDone(patientId: String, synced: Boolean) {
        ensure(patientId)
        updateDone(patientId, synced)
    }

    @Transaction
    open suspend fun setPlansChecked(patientId: String, at: Long) {
        ensure(patientId)
        updatePlansChecked(patientId, at)
    }

    @Query("UPDATE patient_state SET plansCheckedAtMillis = NULL")
    abstract suspend fun clearPlansChecked()
}

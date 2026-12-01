package com.example.app.data

import android.content.Context
import android.util.Log
import com.example.app.data.local.AppDatabase
import com.example.app.data.local.HealthyArmDao
import com.example.app.data.local.HealthyArmEntity
import com.example.app.data.local.SessionWithReps
import com.example.app.data.remote.HealthyArmRemote
import com.example.app.data.remote.HealthyArmRemoteRepository
import com.example.app.data.remote.PairingException
import com.example.app.data.remote.RemoteSessions
import com.example.app.data.remote.SupabaseProvider
import com.example.app.data.remote.isMissingServerFunction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Whether a patient has a healthy-arm reference. "None" and "could not find out" are different answers. */
sealed interface HealthyArmLookup {
    data class Found(val reference: HealthyArmEntity) : HealthyArmLookup
    /** Confirmed by everything that could hold one: this patient has to calibrate the healthy arm. */
    data object Missing : HealthyArmLookup
    /** Offline, signed out or a server error. Never a reason to calibrate again. */
    data class Failed(val message: String) : HealthyArmLookup
}

/**
 * The healthy-arm reference of each patient, measured once. Room keeps it on the phone and
 * Supabase brings it back after a sign-in, a reinstall or on another phone. A valid reference is
 * never overwritten, on the phone or on the server.
 */
class HealthyArmRepository(
    private val dao: HealthyArmDao,
    private val remote: HealthyArmRemote,
    private val localSessions: suspend (patientId: String) -> List<SessionWithReps>,
    private val serverSessions: suspend (patientId: String) -> RemoteSessions,
    private val configured: () -> Boolean,
    private val currentUserId: () -> String?,
    private val log: (String, Throwable) -> Unit = { _, _ -> },
) {
    private val lock = Mutex()

    /**
     * Looks on the phone, then on the server, then in the sessions recorded before references were
     * kept (on the phone and on the server). What it finds is kept, so this happens once.
     */
    suspend fun load(patientId: String): HealthyArmLookup = lock.withLock {
        try {
            find(patientId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Could not look up the healthy-arm reference", e)
            HealthyArmLookup.Failed(sessionSyncMessage(e))
        }
    }

    private suspend fun find(patientId: String): HealthyArmLookup {
        stored(patientId)?.let { return HealthyArmLookup.Found(it) }
        val fromPhone = HealthyArmEntity.fromHistory(localSessions(patientId))
        if (!configured()) return fromPhone?.let { keep(it) } ?: HealthyArmLookup.Missing
        if (currentUserId() != patientId) return fromPhone?.let { keep(it) } ?: HealthyArmLookup.Failed(NOT_CONNECTED)

        val onServer = try {
            remote.load(patientId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A server without the function has no references: the sessions below still decide.
            if (!isMissingServerFunction(e)) {
                if (fromPhone == null) throw e
                return keep(fromPhone)
            }
            log("The healthy-arm reference migration is not applied on the server", e)
            null
        }
        if (onServer != null) return keep(onServer)
        if (fromPhone != null) return keep(fromPhone)

        val sessions = try {
            when (val result = serverSessions(patientId)) {
                is RemoteSessions.Ok -> result.sessions
                RemoteSessions.NoAccess -> return HealthyArmLookup.Failed(NOT_CONNECTED)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isMissingServerFunction(e)) throw e
            emptyList()
        }
        return HealthyArmEntity.fromHistory(sessions)?.let { keep(it) } ?: HealthyArmLookup.Missing
    }

    /**
     * Stores a newly measured reference and reads it back. Returns the stored one, which is the
     * earlier reference if the patient already had a valid one. Throws when it could not be stored.
     */
    suspend fun save(reference: HealthyArmEntity): HealthyArmEntity = lock.withLock {
        require(reference.valid) { "Incomplete healthy-arm reference" }
        stored(reference.patientId) ?: run {
            dao.upsert(reference)
            checkNotNull(stored(reference.patientId)) { "The healthy-arm reference was not stored" }
        }
    }

    /** Uploads the reference if it is only on this phone. True when nothing is left to upload. */
    suspend fun syncPending(patientId: String): Boolean = lock.withLock {
        if (!configured()) return true
        try {
            val waiting = stored(patientId)?.takeIf { !it.synced } ?: return true
            // The server files it under the JWT's account.
            if (currentUserId() != patientId) return false
            // The server keeps its own reference if another phone was first; this phone then uses that one.
            val kept = remote.save(waiting)
            if (currentUserId() != patientId) return false
            dao.upsert(kept)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Healthy-arm reference not uploaded yet", e)
            false
        }
    }

    /** On sign-out: a reference already on the server comes back at the next sign-in. */
    suspend fun clearSyncedLocalCopy() = lock.withLock { dao.deleteSynced() }

    private suspend fun stored(patientId: String) = dao.get(patientId)?.takeIf { it.valid }

    /** Keeps a reference found on the server or in older sessions. */
    private suspend fun keep(reference: HealthyArmEntity): HealthyArmLookup {
        dao.upsert(reference)
        return HealthyArmLookup.Found(reference)
    }

    companion object {
        private val NOT_CONNECTED = PairingException(PairingException.Kind.Network).userMessage

        @Volatile
        private var instance: HealthyArmRepository? = null

        fun get(context: Context): HealthyArmRepository = instance ?: synchronized(this) {
            instance ?: run {
                val db = AppDatabase.get(context)
                val sessions = ExerciseSessionRepository.get(context)
                HealthyArmRepository(
                    dao = db.healthyArmDao(),
                    remote = HealthyArmRemoteRepository(),
                    localSessions = { sessions.observeHistory(it).first() },
                    serverSessions = sessions::patientSessions,
                    configured = { SupabaseProvider.configured },
                    currentUserId = { SupabaseProvider.auth.currentUserOrNull()?.id },
                    log = { message, error -> Log.w("HealthyArm", message, error) },
                ).also { instance = it }
            }
        }
    }
}

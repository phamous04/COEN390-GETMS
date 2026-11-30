package com.example.app.data.remote

import com.example.app.BuildConfig
import com.example.app.data.SessionRecordings
import com.example.app.data.local.RecordingFrames
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The file is not in Storage (the patient's phone has not uploaded it yet) or the account may not read it. */
class RecordingNotAvailable : IOException("Recording is not available")

/**
 * Reads one raw sensor file from the private recordings bucket with the signed-in account's own
 * token, so Storage's policies decide on every download whether it may be read (the owner, or an
 * actively assigned clinician: `recordings_select_assigned_clinician`). No signed URL is created.
 */
class SupabaseRecordingDownloader internal constructor(
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(5, TimeUnit.MINUTES).build(),
    private val credentials: suspend () -> RecordingUploadCredentials = ::signedInCredentials,
) {
    /**
     * Streams `recordings/<patientId>/<recordingId>.getms` into [target]; nothing is left there on failure.
     *
     * @throws RecordingNotAvailable when Storage has no such file for this account.
     */
    suspend fun download(patientId: String, recordingId: String, target: File) {
        // Both become part of the object path.
        require(SessionRecordings.isUuid(patientId) && SessionRecordings.isUuid(recordingId)) { "Invalid recording path" }
        val current = credentials()
        val request = Request.Builder()
            .url("${current.serverUrl.trimEnd('/')}/storage/v1/object/authenticated/recordings/$patientId/$recordingId.getms")
            .header("apikey", current.key)
            .header("Authorization", "Bearer ${current.token}")
            .get()
            .build()
        suspendCancellableCoroutine<Unit> { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { continuation.resumeWithException(e) }
                override fun onResponse(call: Call, response: Response) = store(response, target, continuation)
            })
        }
    }

    private fun store(response: Response, target: File, continuation: CancellableContinuation<Unit>) {
        try {
            response.use {
                // Storage answers 400 or 404 for an object that is missing or hidden by its policies.
                if (it.code == 400 || it.code == 404) throw RecordingNotAvailable()
                if (!it.isSuccessful) throw IOException("Recording download failed (HTTP ${it.code})")
                val body = it.body ?: throw IOException("Recording download failed (empty response)")
                target.parentFile?.mkdirs()
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    val input = body.byteStream()
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > RecordingFrames.MAX_FILE_BYTES) throw IOException("Recording exceeds the size limit")
                        output.write(buffer, 0, read)
                    }
                }
            }
            continuation.resume(Unit)
        } catch (e: Exception) {
            target.delete()
            continuation.resumeWithException(e)
        }
    }
}

@OptIn(kotlin.time.ExperimentalTime::class)
private suspend fun signedInCredentials(): RecordingUploadCredentials {
    check(SupabaseProvider.configured) { "Supabase is not configured" }
    SupabaseProvider.auth.awaitInitialization()
    val session = SupabaseProvider.auth.currentSessionOrNull()
    check(session != null) { "Sign in to view recordings" }
    if (session.expiresAt.epochSeconds <= java.time.Instant.now().epochSecond + 60) {
        SupabaseProvider.auth.refreshCurrentSession()
    }
    val current = SupabaseProvider.auth.currentSessionOrNull()
    val userId = current?.user?.id
    check(current != null && userId != null) { "Sign in to view recordings" }
    return RecordingUploadCredentials(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY, current.accessToken, userId)
}

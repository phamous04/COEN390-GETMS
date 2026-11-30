package com.example.app.data

import com.example.app.data.local.RecordingEntity
import com.example.app.data.local.RecordingStatus
import com.example.app.data.local.SetType
import java.util.UUID

/**
 * The `exercise` label of the raw sensor files the Bicep Curl flow records: one file per START
 * (OFFLINE_RECORDINGS.md). The label is also in the archive header, and it is how a file is
 * matched to its set.
 */
object RecordingLabels {
    const val REFERENCE = "Bicep Curl · Reference"
    private const val SET_PREFIX = "Bicep Curl · Set "

    fun set(index: Int): String = SET_PREFIX + index

    /** Set type and 1-based set index of a label; null for any other recording (e.g. the developer sensor screen). */
    fun parse(label: String): Pair<String, Int>? = when {
        label == REFERENCE -> SetType.REFERENCE to 1
        label.startsWith(SET_PREFIX) ->
            label.removePrefix(SET_PREFIX).toIntOrNull()?.takeIf { it >= 1 }?.let { SetType.EXERCISE to it }
        else -> null
    }
}

/**
 * Which raw sensor file holds one set of a session. Sent with the session, so that a clinician
 * can find `recordings/<patient>/<recordingId>.getms` in Storage; the phone itself needs no copy
 * (the link is derived from the `recordings` table when the session is uploaded).
 */
data class SessionRecording(
    val recordingId: String,
    val setType: String,
    /** 1-based set of the exercising arm; always 1 for the reference curl. */
    val setIndex: Int,
    /** When the capture started (phone wall clock). */
    val startedAtMillis: Long,
)

object SessionRecordings {
    /**
     * The files of one session, the reference curl first and then the sets in order. [rows] are
     * the session's `recordings` rows. Of several captures of the same set only the latest is
     * kept: a reference curl that was recorded again leaves one file per attempt, and the last one
     * is the curl saved with the session. Files that can never be uploaded are left out, and so is
     * an id that is not a UUID (Storage paths and the server column are UUIDs).
     */
    fun of(rows: List<RecordingEntity>): List<SessionRecording> = rows
        .filter { it.recordingStatus != RecordingStatus.CORRUPTED && isUuid(it.id) }
        .mapNotNull { row ->
            RecordingLabels.parse(row.exercise)?.let { (type, index) -> SessionRecording(row.id, type, index, row.startedAtMillis) }
        }
        .groupBy { it.setType to it.setIndex }
        .map { (_, captures) -> captures.maxBy { it.startedAtMillis } }
        .sortedWith(compareBy({ it.setType != SetType.REFERENCE }, { it.setIndex }))

    /** A canonical UUID, as [java.util.UUID] prints it. */
    fun isUuid(text: String): Boolean = runCatching { UUID.fromString(text).toString() == text }.getOrDefault(false)
}

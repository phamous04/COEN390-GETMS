package com.example.app.data

import com.example.app.data.analysis.ArmCalibration
import com.example.app.data.analysis.RawSetInput
import com.example.app.data.analysis.RawTimeline
import com.example.app.data.local.InvalidRecordingFile
import com.example.app.data.local.RecordingFrames
import com.example.app.data.local.SessionWithReps
import com.example.app.data.local.SetType
import com.example.app.data.local.toMeasure
import com.example.app.data.remote.RecordingNotAvailable
import kotlinx.coroutines.CancellationException
import java.io.File

/** The raw EMG of one session, ready to draw. [notes] say which of its files could not be shown, and why. */
class RawEmg(val timeline: RawTimeline?, val notes: List<String>)

/**
 * Fetches the raw sensor files of a session for the clinician and puts them on one timeline.
 * Each file is downloaded again every time ([download] asks Storage, which checks the clinician's
 * access on every call), written to [cacheDirectory] only for as long as it takes to read it, and
 * deleted. Nothing is kept on the clinician's phone.
 *
 * [download] writes `<patient>/<recording>.getms` into the given file, or throws
 * [RecordingNotAvailable] when Storage has no such file for this account.
 */
class RawEmgLoader(
    private val cacheDirectory: File,
    private val download: suspend (patientId: String, recordingId: String, target: File) -> Unit,
) {
    /** Removes files a stopped process left behind. */
    fun clear() {
        cacheDirectory.listFiles()?.forEach { it.delete() }
    }

    /**
     * Run it on an IO dispatcher. A file that is missing or damaged becomes a note and the others
     * are still shown; a failure that says nothing about the file (no network, signed out) is thrown.
     */
    suspend fun load(session: SessionWithReps, recordings: List<SessionRecording>): RawEmg {
        val s = session.session
        val notes = mutableListOf<String>()
        val inputs = recordings.mapNotNull { recording ->
            val name = setName(recording)
            val target = File(cacheDirectory, "${recording.recordingId}.getms")
            try {
                cacheDirectory.mkdirs()
                download(s.patientId, recording.recordingId, target)
                val raw = RecordingFrames.readEmg(target)
                if (raw.header.id != recording.recordingId || raw.header.sessionId != s.id) {
                    notes += "$name: the file on the server belongs to another recording."
                    return@mapNotNull null
                }
                if (raw.emg.size == 0) {
                    notes += "$name: the recording holds no EMG samples."
                    return@mapNotNull null
                }
                raw.footer?.error?.let { notes += "$name: ${it.take(200)}" }
                val reference = recording.setType == SetType.REFERENCE
                RawSetInput(
                    setType = recording.setType,
                    setIndex = recording.setIndex,
                    emg = raw.emg,
                    calibration = calibration(
                        baselineMv = if (reference) s.referenceBaselineMv else s.exerciseBaselineMv,
                        mvcMv = if (reference) s.referenceMvcMv else s.exerciseMvcMv,
                    ),
                    reps = session.reps
                        .filter { it.setType == recording.setType && it.setIndex == recording.setIndex }
                        .map { it.toMeasure() },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: RecordingNotAvailable) {
                notes += "$name: not on the server. The patient's phone uploads raw recordings in the background, after the session."
                null
            } catch (e: InvalidRecordingFile) {
                notes += "$name: the file could not be read (${e.message})."
                null
            } finally {
                target.delete()
            }
        }
        val timeline = RawTimeline.of(inputs)
        if (timeline != null && !timeline.percentMvc) {
            notes += "A calibration value is missing, so the signal is shown in mV instead of % MVC."
        }
        return RawEmg(timeline, notes)
    }

    private fun calibration(baselineMv: Int?, mvcMv: Int?): ArmCalibration? =
        if (baselineMv != null && mvcMv != null) ArmCalibration(baselineMv, mvcMv).takeIf { it.valid } else null

    companion object {
        /** "Reference curl", "Set 2". */
        fun setName(recording: SessionRecording): String = setName(recording.setType, recording.setIndex)

        fun setName(setType: String, setIndex: Int): String =
            if (setType == SetType.REFERENCE) "Reference curl" else "Set $setIndex"
    }
}

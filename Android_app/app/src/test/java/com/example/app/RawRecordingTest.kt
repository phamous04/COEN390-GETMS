package com.example.app

import com.example.app.ble.EmgPacket
import com.example.app.ble.EmgSample
import com.example.app.ble.ImuPacket
import com.example.app.ble.ImuSample
import com.example.app.ble.Quaternion
import com.example.app.data.RawEmgLoader
import com.example.app.data.RecordingLabels
import com.example.app.data.SessionRecording
import com.example.app.data.SessionRecordings
import com.example.app.data.local.ExerciseRepEntity
import com.example.app.data.local.ExerciseSessionEntity
import com.example.app.data.local.InvalidRecordingFile
import com.example.app.data.local.RecordingEntity
import com.example.app.data.local.RecordingFileStore
import com.example.app.data.local.RecordingFrames
import com.example.app.data.local.RecordingStatus
import com.example.app.data.local.SessionStatus
import com.example.app.data.local.SessionWithReps
import com.example.app.data.local.SetType
import com.example.app.data.remote.RecordingNotAvailable
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Raw sensor files as the clinician's viewer reads them: archives written by [RecordingFileStore]
 * (what the patient's phone uploads), read back by [RecordingFrames], and put on one timeline.
 * The EMG values are made up so the expected numbers can be worked out by hand.
 */
class RawRecordingTest {
    @get:Rule val temporary = TemporaryFolder()

    private val store by lazy { RecordingFileStore(temporary.newFolder("phone")) }
    private val cache by lazy { temporary.newFolder("cache") }

    private fun id(n: Int) = "00000000-0000-4000-8000-%012d".format(n)

    private fun recording(n: Int, label: String, startedAt: Long = 1_000L * n, sessionId: String = SESSION, status: RecordingStatus = RecordingStatus.COMPLETED) =
        RecordingEntity(id(n), label, "Right", startedAt, userId = PATIENT, sessionId = sessionId, recordingStatus = status,
            localFilePath = store.fileFor(id(n)).canonicalPath)

    /** One sample per ms from 0 to [durationMs] at a constant [mv], in packets of 500 samples, then a footer. */
    private fun archive(recording: RecordingEntity, durationMs: Int, mv: Int, seal: Boolean = true): File {
        store.create(recording).use { writer ->
            (0..durationMs).chunked(500).forEachIndexed { i, chunk ->
                val packet = EmgPacket(i, chunk.first() * 1_000L, chunk.map { EmgSample(mv, it * 1_000L) })
                writer.append(packet, recording.startedAtMillis + chunk.last(), chunk.last().toLong())
            }
            writer.append(ImuPacket(1, 0, listOf(ImuSample(Quaternion(1f, 0f, 0f, 0f), 0))), recording.startedAtMillis + durationMs, durationMs.toLong())
            if (seal) writer.finish(RecordingFileStore.Footer(recording.startedAtMillis + durationMs, durationMs.toLong(), RecordingStatus.COMPLETED, null))
        }
        return store.fileFor(recording.id)
    }

    private fun session(calibrated: Boolean = true) = ExerciseSessionEntity(
        id = SESSION,
        patientId = PATIENT,
        exercisingArm = "right",
        referenceArm = "left",
        status = SessionStatus.COMPLETED,
        createdAtMillis = 0,
        // Baseline 100 mV, MVC 1100 mV: 10 mV above the baseline is 1 % MVC.
        referenceBaselineMv = if (calibrated) 100 else null,
        referenceMvcMv = if (calibrated) 1_100 else null,
        exerciseBaselineMv = if (calibrated) 100 else null,
        exerciseMvcMv = if (calibrated) 1_100 else null,
        updatedAtMillis = 0,
    )

    private fun rep(type: String, set: Int, index: Int, startMs: Long, durationMs: Int = 800) =
        ExerciseRepEntity(SESSION, type, set, index, startMs, durationMs, 1_000, 500, 400, 0, 0, 0, 1)

    @Test
    fun readerReturnsTheHeaderEverySampleAndTheFooter() {
        val recording = recording(1, RecordingLabels.set(1))
        val raw = RecordingFrames.readEmg(archive(recording, durationMs = 1_200, mv = 600))

        assertEquals(recording.id, raw.header.id)
        assertEquals(PATIENT, raw.header.userId)
        assertEquals(SESSION, raw.header.sessionId)
        assertEquals("Bicep Curl · Set 1", raw.header.exercise)
        assertEquals("Right", raw.header.arm)
        assertEquals(recording.startedAtMillis, raw.header.startedAtMillis)
        // 1201 EMG samples in three packets; the IMU packet adds none.
        assertEquals(1_201, raw.emg.size)
        assertEquals(0L, raw.emg.timeUs(0))
        assertEquals(1_200_000L, raw.emg.timeUs(1_200))
        assertEquals(600f, raw.emg.value(700), 0f)
        assertEquals(RecordingStatus.COMPLETED, raw.footer!!.status)
        assertEquals(1_200L, raw.footer!!.elapsed)
    }

    @Test
    fun readerKeepsCompleteFramesOfAnUnsealedFileAndRejectsADamagedOne() {
        val file = archive(recording(1, RecordingLabels.set(1)), durationMs = 600, mv = 600, seal = false)
        // The tail of the last frame never reached the disk: the frames before it are still read.
        RandomAccessFile(file, "rw").use { it.setLength(it.length() - 3) }
        val torn = RecordingFrames.readEmg(file)
        assertNull(torn.footer)
        assertEquals(601, torn.emg.size)

        RandomAccessFile(file, "rw").use {
            it.seek(40)
            val original = it.readByte().toInt()
            it.seek(40)
            it.writeByte(original xor 0xFF)
        }
        assertThrows(InvalidRecordingFile::class.java) { RecordingFrames.readEmg(file) }
        val notAnArchive = temporary.newFile().apply { writeText("not a recording") }
        assertThrows(InvalidRecordingFile::class.java) { RecordingFrames.readEmg(notAnArchive) }
    }

    @Test
    fun labelsSayWhichSetAFileRecorded() {
        assertEquals(SetType.REFERENCE to 1, RecordingLabels.parse(RecordingLabels.REFERENCE))
        assertEquals(SetType.EXERCISE to 2, RecordingLabels.parse("Bicep Curl · Set 2"))
        assertEquals(SetType.EXERCISE to 3, RecordingLabels.parse(RecordingLabels.set(3)))
        assertNull(RecordingLabels.parse("Bicep Curl · Set 0"))
        assertNull(RecordingLabels.parse("Bicep Curl · Set two"))
        assertNull(RecordingLabels.parse("Shoulder flexion"))
    }

    @Test
    fun sessionLinksTheLatestCaptureOfEachSet() {
        val rows = listOf(
            recording(1, RecordingLabels.REFERENCE, startedAt = 1_000),
            // The reference curl was recorded again: this is the curl saved with the session.
            recording(2, RecordingLabels.REFERENCE, startedAt = 2_000, status = RecordingStatus.INTERRUPTED),
            recording(3, "Shoulder flexion", startedAt = 3_000),
            recording(4, RecordingLabels.set(2), startedAt = 6_000, status = RecordingStatus.RECORDING),
            recording(5, RecordingLabels.set(1), startedAt = 4_000),
            // Can never be uploaded.
            recording(6, RecordingLabels.set(1), startedAt = 5_000, status = RecordingStatus.CORRUPTED),
        )
        assertEquals(
            listOf(
                SessionRecording(id(2), SetType.REFERENCE, 1, 2_000),
                SessionRecording(id(5), SetType.EXERCISE, 1, 4_000),
                SessionRecording(id(4), SetType.EXERCISE, 2, 6_000),
            ),
            SessionRecordings.of(rows),
        )
        assertTrue(SessionRecordings.of(listOf(recording(1, RecordingLabels.REFERENCE).copy(id = "not-a-uuid"))).isEmpty())
    }

    @Test
    fun sessionFilesBecomeOneTimelineWithRepsAndSeparators() = runBlocking {
        val server = mapOf(
            id(1) to archive(recording(1, RecordingLabels.REFERENCE), durationMs = 1_000, mv = 600),
            id(2) to archive(recording(2, RecordingLabels.set(1)), durationMs = 2_000, mv = 1_100),
        )
        val asked = mutableListOf<String>()
        val loader = RawEmgLoader(cache) { patientId, recordingId, target ->
            asked += "$patientId/$recordingId"
            (server[recordingId] ?: throw RecordingNotAvailable()).copyTo(target)
        }
        val data = SessionWithReps(
            session(),
            listOf(
                rep(SetType.REFERENCE, 1, 1, startMs = 100),
                rep(SetType.EXERCISE, 1, 1, startMs = 200),
                rep(SetType.EXERCISE, 1, 2, startMs = 1_100),
                rep(SetType.EXERCISE, 2, 1, startMs = 300),
            ),
        )
        val linked = listOf(
            SessionRecording(id(1), SetType.REFERENCE, 1, 1_000),
            SessionRecording(id(2), SetType.EXERCISE, 1, 2_000),
            SessionRecording(id(3), SetType.EXERCISE, 2, 3_000),
        )

        val raw = loader.load(data, linked)

        assertEquals(listOf("$PATIENT/${id(1)}", "$PATIENT/${id(2)}", "$PATIENT/${id(3)}"), asked)
        val timeline = raw.timeline!!
        assertTrue(timeline.percentMvc)
        assertEquals("% MVC", timeline.unit)
        // The reference curl's second, then set 1's two: each file's clock restarts at its START.
        assertEquals(listOf(0.0, 1.0), timeline.segments.map { it.startS })
        assertEquals(listOf(1.0, 2.0), timeline.segments.map { it.durationS })
        assertEquals(3.0, timeline.durationS, 1e-9)
        assertEquals(listOf(SetType.REFERENCE to 1, SetType.EXERCISE to 1), timeline.segments.map { it.setType to it.setIndex })
        // 600 mV is 50 % of the healthy arm's range, 1100 mV all of the exercising arm's.
        assertEquals(50.0, timeline.valueAt(0.5)!!, 1e-6)
        assertEquals(100.0, timeline.valueAt(2.0)!!, 1e-6)
        assertEquals(100.0, timeline.peak, 1e-6)
        assertNull(timeline.valueAt(3.5))
        // Rep spans sit on the timeline, after the recordings before them.
        val reps = timeline.segments[1].reps
        assertEquals(listOf(1, 2), reps.map { it.repIndex })
        assertEquals(1.2, reps[0].startS, 1e-9)
        assertEquals(2.0, reps[0].endS, 1e-9)
        assertEquals(2.1, reps[1].startS, 1e-9)
        assertEquals(0.1, timeline.segments[0].reps.single().startS, 1e-9)
        // Set 2's file has not been uploaded: it is named, and the rest is still shown.
        assertEquals(1, raw.notes.size)
        assertTrue(raw.notes.single().startsWith("Set 2: not on the server."))
        // Nothing stays on the clinician's phone.
        assertTrue(cache.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun withoutCalibrationTheSignalStaysInMillivolts() = runBlocking {
        val file = archive(recording(1, RecordingLabels.set(1)), durationMs = 1_000, mv = 600)
        val loader = RawEmgLoader(cache) { _, _, target -> file.copyTo(target) }
        val raw = loader.load(SessionWithReps(session(calibrated = false), emptyList()), listOf(SessionRecording(id(1), SetType.EXERCISE, 1, 1_000)))
        val timeline = raw.timeline!!
        assertFalse(timeline.percentMvc)
        assertEquals("mV", timeline.unit)
        assertEquals(600.0, timeline.valueAt(0.5)!!, 1e-6)
        assertTrue(raw.notes.single().contains("mV instead of % MVC"))
    }

    @Test
    fun fileOfAnotherSessionIsNotShownAndANetworkFailureIsNotHidden() = runBlocking {
        val other = archive(recording(1, RecordingLabels.set(1), sessionId = "another-session"), durationMs = 1_000, mv = 600)
        val linked = listOf(SessionRecording(id(1), SetType.EXERCISE, 1, 1_000))
        val data = SessionWithReps(session(), emptyList())

        val raw = RawEmgLoader(cache) { _, _, target -> other.copyTo(target) }.load(data, linked)
        assertNull(raw.timeline)
        assertTrue(raw.notes.single().contains("belongs to another recording"))

        val offline = RawEmgLoader(cache) { _, _, _ -> throw IOException("Network unavailable") }
        try {
            offline.load(data, linked)
            throw AssertionError("Expected the network failure")
        } catch (e: IOException) {
            assertNotNull(e.message)
        }
        assertTrue(cache.listFiles().orEmpty().isEmpty())
    }

    private companion object {
        const val PATIENT = "patient-1"
        const val SESSION = "session-1"
    }
}

package com.example.app.data.local

import com.example.app.data.analysis.SampleBuffer
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.CRC32

/** One decoded frame of a version 1 `.getms` archive (OFFLINE_RECORDINGS.md, "Archive format"). */
sealed interface RecordingFrame {
    data class Header(
        val id: String,
        val userId: String,
        val sessionId: String,
        val exercise: String,
        val arm: String,
        val startedAtMillis: Long,
    ) : RecordingFrame

    /** A sensor packet: when the phone received it (wall time) and how long after the recording started. */
    sealed interface Packet : RecordingFrame {
        val receivedAtMillis: Long
        val elapsedMillis: Long
    }

    /** [timesUs] are the samples' sensor times (µs since the wearable's START), [channelAMv] the envelope in mV. */
    class Emg(
        override val receivedAtMillis: Long,
        override val elapsedMillis: Long,
        val sequence: Int,
        val t0Us: Long,
        val timesUs: LongArray,
        val channelAMv: IntArray,
    ) : Packet

    /** The quaternions are checked but not kept: nothing reads them back yet. */
    class Imu(
        override val receivedAtMillis: Long,
        override val elapsedMillis: Long,
        val sequence: Int,
        val t0Us: Long,
        val sampleCount: Int,
    ) : Packet

    data class Footer(val end: Long, val elapsed: Long, val status: RecordingStatus, val error: String?) : RecordingFrame
}

/** The EMG of one archive, as the analysis reads it, with the archive's own description of itself. */
class RawEmgRecording(val header: RecordingFrame.Header, val emg: SampleBuffer, val footer: RecordingFrame.Footer?)

/**
 * Reads version 1 archives: big-endian `int32 length`, payload, `int32 CRC32(payload)` frames.
 * The one reader behind [RecordingFileStore] (validation and recovery on the patient's phone) and
 * the clinician's raw EMG viewer (a file downloaded from Storage).
 */
object RecordingFrames {
    const val MAX_FRAME_BYTES = 64 * 1024
    const val MAX_FILE_BYTES = 50L * 1024 * 1024

    /**
     * Hands every complete frame of [input] to [onFrame], in file order, and returns the offset
     * just after the last one. The frames must be a header, then packets whose elapsed time never
     * goes back, then at most one footer with nothing after it. With [allowPartial], an incomplete
     * frame at the end of a file that has its header ends the reading instead of failing it.
     *
     * @throws InvalidRecordingFile for anything else that is not a valid archive.
     */
    fun read(input: RandomAccessFile, allowPartial: Boolean = false, onFrame: (RecordingFrame) -> Unit): Long {
        var header = false
        var footer = false
        var elapsed = 0L
        var valid = 0L
        while (input.filePointer < input.length()) {
            if (footer) throw InvalidRecordingFile("Data found after recording footer")
            if (input.length() - input.filePointer < 4) {
                if (allowPartial && header) break
                throw InvalidRecordingFile("Incomplete frame length")
            }
            val length = input.readInt()
            if (length !in 1..MAX_FRAME_BYTES) throw InvalidRecordingFile("Invalid frame length")
            if (input.length() - input.filePointer < length + 4L) {
                if (allowPartial && header) break
                throw InvalidRecordingFile("Incomplete sensor frame")
            }
            val bytes = ByteArray(length)
            input.readFully(bytes)
            if (input.readInt() != CRC32().apply { update(bytes) }.value.toInt()) {
                throw InvalidRecordingFile("Sensor frame checksum failed")
            }
            val frame = try {
                decode(bytes, header, elapsed)
            } catch (e: InvalidRecordingFile) {
                throw e
            } catch (e: Exception) {
                throw InvalidRecordingFile("Malformed sensor frame: ${e.javaClass.simpleName}")
            }
            when (frame) {
                is RecordingFrame.Header -> header = true
                is RecordingFrame.Packet -> elapsed = frame.elapsedMillis
                is RecordingFrame.Footer -> footer = true
            }
            onFrame(frame)
            valid = input.filePointer
        }
        if (!header) throw InvalidRecordingFile("Recording header is missing or incomplete")
        return valid
    }

    /**
     * The EMG samples of a whole archive. A missing footer is accepted, because every complete
     * frame is still good data; a damaged frame is not.
     */
    fun readEmg(file: File): RawEmgRecording {
        if (file.length() > MAX_FILE_BYTES) throw InvalidRecordingFile("Recording exceeds the size limit")
        var header: RecordingFrame.Header? = null
        var footer: RecordingFrame.Footer? = null
        val emg = SampleBuffer()
        RandomAccessFile(file, "r").use { input ->
            read(input, allowPartial = true) { frame ->
                when (frame) {
                    is RecordingFrame.Header -> header = frame
                    is RecordingFrame.Emg -> for (i in frame.timesUs.indices) emg.add(frame.timesUs[i], frame.channelAMv[i].toFloat())
                    is RecordingFrame.Imu -> Unit
                    is RecordingFrame.Footer -> footer = frame
                }
            }
        }
        return RawEmgRecording(header ?: throw InvalidRecordingFile("Recording header is missing or incomplete"), emg, footer)
    }

    private fun decode(bytes: ByteArray, headerSeen: Boolean, elapsedSoFar: Long): RecordingFrame =
        DataInputStream(ByteArrayInputStream(bytes)).use { frame ->
            val decoded: RecordingFrame = when (val type = frame.readUnsignedByte()) {
                1 -> {
                    if (headerSeen || frame.readUTF() != "GETMS" || frame.readInt() != 1) {
                        throw InvalidRecordingFile("Recording header does not match metadata")
                    }
                    RecordingFrame.Header(
                        id = frame.readUTF(),
                        userId = frame.readUTF(),
                        sessionId = frame.readUTF(),
                        exercise = frame.readUTF(),
                        arm = frame.readUTF(),
                        startedAtMillis = frame.readLong(),
                    )
                }
                2, 3 -> {
                    if (!headerSeen) throw InvalidRecordingFile("Missing recording header")
                    // Receipt wall time and monotonic elapsed time of the packet, then what the wearable sent.
                    val receivedAt = frame.readLong()
                    val elapsed = frame.readLong()
                    if (elapsed < elapsedSoFar) throw InvalidRecordingFile("Invalid packet time")
                    val sequence = frame.readInt()
                    val t0Us = frame.readLong()
                    val count = frame.readInt()
                    if (count !in 1..1024) throw InvalidRecordingFile("Invalid sample count")
                    if (type == 2) {
                        val times = LongArray(count)
                        val values = IntArray(count)
                        for (i in 0 until count) {
                            times[i] = frame.readLong()
                            values[i] = frame.readInt()
                        }
                        RecordingFrame.Emg(receivedAt, elapsed, sequence, t0Us, times, values)
                    } else {
                        for (i in 0 until count) {
                            frame.readLong()
                            for (component in 0 until 4) {
                                if (!frame.readFloat().isFinite()) throw InvalidRecordingFile("Invalid IMU value")
                            }
                        }
                        RecordingFrame.Imu(receivedAt, elapsed, sequence, t0Us, count)
                    }
                }
                4 -> {
                    if (!headerSeen) throw InvalidRecordingFile("Missing recording header")
                    val end = frame.readLong()
                    val duration = frame.readLong()
                    val status = RecordingStatus.valueOf(frame.readUTF())
                    if (duration < elapsedSoFar || status !in setOf(RecordingStatus.COMPLETED, RecordingStatus.INTERRUPTED)) {
                        throw InvalidRecordingFile("Invalid recording footer")
                    }
                    RecordingFrame.Footer(end, duration, status, frame.readUTF().ifEmpty { null })
                }
                else -> throw InvalidRecordingFile("Unsupported sensor frame")
            }
            if (frame.available() != 0) throw InvalidRecordingFile("Unexpected frame data")
            decoded
        }
}

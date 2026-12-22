package com.fernandogodinho.teclado.dictation

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Where a dictation listens: the microphone or, in tests, a recording. */
internal interface AudioSource {
    /** False when another app is holding the microphone. */
    fun start(): Boolean
    /** Fills [frame] completely. Returns false when [keepGoing] turned false first; throws on errors. */
    fun read(frame: FloatArray, keepGoing: () -> Boolean): Boolean
    fun close()
}

/** Plays a 16-bit, 16 kHz mono WAV at the speed of real speech, then silence. Test builds only. */
internal class RecordedVoice(file: File) : AudioSource {
    private val pcm = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).run { position(44); asShortBuffer() }
    private var next = 0L
    override fun start(): Boolean = true.also { next = System.nanoTime() }
    override fun read(frame: FloatArray, keepGoing: () -> Boolean): Boolean {
        next += frame.size * 1_000_000_000L / Recorder.RATE
        ((next - System.nanoTime()) / 1_000_000).takeIf { it > 0 }?.let(Thread::sleep)
        for (i in frame.indices) frame[i] = if (pcm.hasRemaining()) pcm.get() / 32768f else 0f
        return keepGoing()
    }
    override fun close() = Unit
}

/** Opens the microphone at 16 kHz mono, trying the configurations phones support, best first. */
internal class Recorder private constructor(private val record: AudioRecord) : AudioSource {
    private val isFloat = record.audioFormat == AudioFormat.ENCODING_PCM_FLOAT
    private val shorts = if (isFloat) ShortArray(0) else ShortArray(FRAME)

    override fun start(): Boolean {
        record.startRecording()
        return record.recordingState == AudioRecord.RECORDSTATE_RECORDING
    }

    override fun read(frame: FloatArray, keepGoing: () -> Boolean): Boolean {
        var filled = 0
        while (filled < frame.size) {
            if (!keepGoing()) return false
            val n = if (isFloat) {
                record.read(frame, filled, frame.size - filled, AudioRecord.READ_BLOCKING)
            } else {
                val r = record.read(shorts, filled, frame.size - filled)
                for (i in 0 until max(r, 0)) frame[filled + i] = shorts[filled + i] / 32768f
                r
            }
            if (n < 0) throw IllegalStateException("AudioRecord error $n")
            filled += n
        }
        return true
    }

    override fun close() {
        runCatching { record.stop() }
        record.release()
    }

    companion object {
        const val RATE = 16_000
        /** 32 ms, the window the voice detector works with. */
        const val FRAME = 512

        /** [recording] replaces the microphone in test builds. */
        @SuppressLint("MissingPermission")
        fun open(recording: File?): AudioSource? {
            if (recording?.isFile == true) return RecordedVoice(recording)
            for (source in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
                for (encoding in intArrayOf(AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_16BIT)) {
                    val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, encoding)
                    if (minBuf <= 0) continue
                    val record = runCatching {
                        AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO, encoding, max(minBuf, FRAME * 32))
                    }.getOrNull() ?: continue
                    if (record.state == AudioRecord.STATE_INITIALIZED) return Recorder(record)
                    record.release()
                }
            }
            return null
        }

        /** Perceptual loudness: about -60 dBFS is 0 and -12 dBFS is 1. */
        fun level(frame: FloatArray): Float {
            val db = 20 * log10(rms(frame).coerceAtLeast(1e-6f))
            return ((db + 60f) / 48f).coerceIn(0f, 1f)
        }

        /** [history] one step to the left, with [level] at the end. Always a new array, so that the screen notices. */
        fun shifted(history: FloatArray, level: Float): FloatArray =
            FloatArray(history.size) { if (it + 1 < history.size) history[it + 1] else level }

        fun rms(frame: FloatArray): Float {
            var sum = 0.0
            for (s in frame) sum += s * s
            return sqrt(sum / frame.size).toFloat()
        }
    }
}

/** The audio of one dictation, kept only in memory and wiped as soon as it is no longer needed. */
internal class AudioBuffer {
    private var pcm = FloatArray(Recorder.RATE * 30)
    @Volatile
    var size = 0
        private set

    @Synchronized
    fun append(frame: FloatArray) {
        if (size + frame.size > pcm.size) {
            val bigger = pcm.copyOf(min(MAX + Recorder.FRAME, pcm.size * 2))
            pcm.fill(0f)
            pcm = bigger
        }
        System.arraycopy(frame, 0, pcm, size, frame.size)
        size += frame.size
    }

    @Synchronized
    fun copy(from: Int, to: Int): FloatArray {
        val a = from.coerceIn(0, size)
        return pcm.copyOfRange(a, to.coerceIn(a, size))
    }

    @Synchronized
    fun read(from: Int, into: FloatArray): Boolean {
        if (from + into.size > size) return false
        System.arraycopy(pcm, from, into, 0, into.size)
        return true
    }

    @Synchronized
    fun wipe() {
        pcm.fill(0f)
        size = 0
    }

    companion object {
        /** Ten minutes: far beyond any real dictation. */
        const val MAX = Recorder.RATE * 60 * 10
    }
}

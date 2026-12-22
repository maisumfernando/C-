package com.fernandogodinho.teclado.engine

import com.fernandogodinho.teclado.models.ModelSpec
import com.fernandogodinho.teclado.models.SpeechFamily
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.ceil

data class Transcript(val text: String, val language: String)

/**
 * Runs [block] on [dispatcher] and calls [onCancel] at the very moment the caller is cancelled.
 * (withContext would wait for the blocking native call to end before reporting the cancellation.)
 */
internal suspend fun <T> CoroutineScope.runNative(dispatcher: CoroutineDispatcher, onCancel: () -> Unit, block: () -> T?): T? =
    suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { onCancel() }
        this@runNative.launch(dispatcher) {
            val result = if (cont.isActive) runCatching(block).getOrNull() else null
            if (cont.isActive) cont.resume(result)
        }
    }

/** Speech-to-text bound to one loaded model (Parakeet or Whisper). */
class SpeechEngine(
    val handle: Long,
    val spec: ModelSpec,
    private val dispatcher: CoroutineDispatcher,
    private val scope: CoroutineScope,
) {
    @Volatile
    private var closed = false

    /** Parakeet is fast enough to show the words while they are being said. */
    val live: Boolean get() = spec.family == SpeechFamily.PARAKEET

    fun close() {
        closed = true
        NativeBridge.asrAbort(handle, Long.MAX_VALUE)
    }

    /**
     * Transcribes [length] samples of 16 kHz mono PCM starting at [offset]. Returns null when it
     * was stopped or failed. [urgent] requests go ahead of the text model.
     */
    suspend fun transcribe(
        samples: FloatArray, offset: Int, length: Int, language: String, prompt: String, fast: Boolean, urgent: Boolean = true,
    ): Transcript? {
        if (closed || length <= 0) return null
        val seconds = length / SAMPLE_RATE.toDouble()
        // A shorter audio context makes the small Whisper models faster, but Large v3 Turbo starts
        // repeating whole sentences with it (18% of wrong words in our measurements).
        val reduced = if (fast && spec.family == SpeechFamily.WHISPER && !spec.id.contains("large")) reducedAudioContext(seconds) else 0
        val first = run(samples, offset, length, language, prompt, reduced, urgent)
        if (reduced > 0 && first != null && TranscriptCleaner.looksDegenerate(first.text, seconds)) {
            return run(samples, offset, length, language, prompt, 0, urgent)
        }
        return first
    }

    private suspend fun run(
        samples: FloatArray, offset: Int, length: Int, language: String, prompt: String, audioCtx: Int, urgent: Boolean,
    ): Transcript? {
        val ticket = NativeBridge.nextTicket()
        val beam = if (spec.id.contains("large")) 2 else 1
        return scope.runNative(dispatcher, onCancel = { NativeBridge.asrAbort(handle, ticket) }) {
            if (closed) {
                null
            } else {
                NativeBridge.asrRun(handle, samples, offset, length, language, prompt, beam, audioCtx, urgent, ticket)
                    ?.let { Transcript(it[0], it[1]) }
            }
        }
    }

    private fun reducedAudioContext(seconds: Double): Int {
        // 50 encoder frames per second of audio, plus margin. Never below 15 s: very small
        // contexts make Whisper prone to repetitions.
        val frames = ceil(seconds * 50).toInt() + 128
        return if (frames >= FULL_CONTEXT - 100) 0 else frames.coerceAtLeast(MIN_REDUCED_CONTEXT)
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        private const val FULL_CONTEXT = 1500
        private const val MIN_REDUCED_CONTEXT = 750
    }
}

/** Streaming Silero voice-activity detector (32 ms windows). */
class VadEngine(private val handle: Long) {
    fun reset() = NativeBridge.vadReset(handle)

    /** Returns one speech probability per 512 samples. */
    fun process(samples: FloatArray, length: Int): FloatArray = NativeBridge.vadProcess(handle, samples, length)

    companion object {
        const val WINDOW = 512
    }
}

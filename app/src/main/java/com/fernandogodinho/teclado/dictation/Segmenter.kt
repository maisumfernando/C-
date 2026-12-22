package com.fernandogodinho.teclado.dictation

import kotlin.math.max
import kotlin.math.min

/** A stretch of speech to transcribe. [pauseMs] is the silence that followed it. */
data class Segment(val from: Int, val to: Int, val pauseMs: Int)

/**
 * Decides where to cut the audio so each piece can be transcribed while the user keeps talking.
 * Pure logic (no Android, no models): it only sees one speech probability per 32 ms frame.
 *
 * [live] engines are fast enough to redo a whole phrase several times, so cuts wait for a real
 * pause: the recogniser punctuates better when it hears complete sentences.
 */
class Segmenter(private val live: Boolean, private val cutOnPauses: Boolean, private val emit: (Segment) -> Unit) {
    private val frame = Recorder.FRAME
    private val rate = Recorder.RATE

    @Volatile
    var start = 0
        private set
    /** Where speech was last heard in the current segment. */
    @Volatile
    var lastSpeechEnd = 0
        private set
    @Volatile
    var speechSamples = 0
        private set
    @Volatile
    var speaking = false
        private set
    @Volatile
    var silence = 0
        private set
    private val recent = ArrayDeque<Float>()

    /** Handles the frame that ends at sample [pos]. */
    fun push(prob: Float, pos: Int) {
        speaking = if (speaking) prob > OFF else prob > ON
        if (speaking) {
            speechSamples += frame
            silence = 0
            lastSpeechEnd = pos
        } else {
            silence += frame
        }
        recent.addLast(prob)
        if (recent.size > LOOKBACK) recent.removeFirst()

        val length = pos - start
        if (!speaking && speechSamples < MIN_SPEECH && silence >= SKIP_SILENCE) {
            // Silence before anything was said (or after a cough): never transcribed.
            start = max(start, pos - PAD)
            speechSamples = 0
            return
        }
        if (!cutOnPauses) return
        val pauseNeeded = when {
            !live -> rate * 650 / 1000
            length >= rate * 14 -> rate * 450 / 1000
            else -> rate * 1100 / 1000
        }
        if (silence >= pauseNeeded && speechSamples >= MIN_SPEECH && length >= MIN_SEGMENT) {
            cut(min(pos, lastSpeechEnd + PAD))
        } else if (length >= MAX_SEGMENT) {
            // No pause for a long time: cut at the quietest moment of the last seconds.
            var quietest = recent.size - 1
            for (i in recent.indices) if (recent[i] < recent[quietest]) quietest = i
            cut(max(pos - (recent.size - 1 - quietest) * frame, start + MIN_SEGMENT))
        }
    }

    /** The user stopped: whatever is left becomes the last segment. */
    fun finish(end: Int) {
        if (speechSamples >= MIN_SPEECH && end > start) emit(Segment(start, min(end, lastSpeechEnd + PAD * 2), 0))
        start = end
        speechSamples = 0
    }

    private fun cut(at: Int) {
        if (speechSamples >= MIN_SPEECH) emit(Segment(start, at, silence * 1000 / rate))
        start = at
        speechSamples = 0
        recent.clear()
    }

    companion object {
        private const val ON = 0.5f
        private const val OFF = 0.35f
        private const val PAD = Recorder.RATE * 250 / 1000
        const val MIN_SPEECH = Recorder.RATE * 200 / 1000
        private const val MIN_SEGMENT = Recorder.RATE * 3
        private const val MAX_SEGMENT = Recorder.RATE * 24
        private const val SKIP_SILENCE = Recorder.RATE * 2
        private const val LOOKBACK = Recorder.RATE * 5 / Recorder.FRAME
    }
}

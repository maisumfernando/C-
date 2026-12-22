package com.fernandogodinho.teclado

import com.fernandogodinho.teclado.dictation.AudioBuffer
import com.fernandogodinho.teclado.dictation.Recorder
import com.fernandogodinho.teclado.dictation.Segment
import com.fernandogodinho.teclado.dictation.Segmenter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The part of the dictation between the microphone and the speech model. */
class DictationAudioTest {

    @Test
    fun levelsMoveToTheLeft() {
        assertArrayEquals(floatArrayOf(2f, 3f, 9f), Recorder.shifted(floatArrayOf(1f, 2f, 3f), 9f), 0f)
    }

    @Test
    fun levelStaysBetweenZeroAndOne() {
        assertEquals(0f, Recorder.level(FloatArray(512)), 0f)
        assertEquals(1f, Recorder.level(FloatArray(512) { 1f }), 0f)
    }

    @Test
    fun bufferGrowsAndIsWiped() {
        val b = AudioBuffer()
        val frame = FloatArray(Recorder.FRAME) { 0.5f }
        val frames = Recorder.RATE * 70 / Recorder.FRAME
        repeat(frames) { b.append(frame) }
        assertEquals(frames * Recorder.FRAME, b.size)
        assertTrue(b.copy(0, b.size).all { it == 0.5f })
        assertEquals(0, b.copy(b.size + 5, b.size + 9).size)
        b.wipe()
        assertEquals(0, b.size)
    }

    /** Pushes [seconds] of speech or silence and returns where the audio ends. */
    private fun Segmenter.hear(from: Int, seconds: Double, speech: Boolean): Int {
        var pos = from
        repeat((seconds * Recorder.RATE / Recorder.FRAME).toInt()) { pos += Recorder.FRAME; push(if (speech) 0.9f else 0.05f, pos) }
        return pos
    }

    private fun seconds(samples: Int) = samples.toDouble() / Recorder.RATE

    @Test
    fun cutsAtPausesAndKeepsEverySecondOfSpeech() {
        val cuts = ArrayList<Segment>()
        val s = Segmenter(live = true, cutOnPauses = true) { cuts += it }
        var p = s.hear(0, 5.0, true)
        p = s.hear(p, 1.5, false)
        p = s.hear(p, 4.0, true)
        s.finish(p)
        assertEquals(2, cuts.size)
        assertEquals(5.25, seconds(cuts[0].to), 0.1)
        assertTrue("a fala depois da pausa entra inteira", seconds(cuts[1].from) <= 6.5 && cuts[1].to >= p - Recorder.FRAME)
    }

    @Test
    fun silenceIsNeverTranscribed() {
        val cuts = ArrayList<Segment>()
        val s = Segmenter(live = true, cutOnPauses = true) { cuts += it }
        s.finish(s.hear(0, 12.0, false))
        assertTrue(cuts.isEmpty())
    }

    @Test
    fun speechWithoutPausesIsCutBeforeItGetsTooLong() {
        val cuts = ArrayList<Segment>()
        val s = Segmenter(live = true, cutOnPauses = true) { cuts += it }
        val end = s.hear(0, 60.0, true)
        s.finish(end)
        assertTrue(cuts.size >= 2)
        assertTrue(cuts.all { seconds(it.to - it.from) <= 24.1 })
        // Nothing is skipped between one piece and the next.
        cuts.zipWithNext().forEach { (a, b) -> assertEquals(a.to, b.from) }
    }
}

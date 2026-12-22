package com.fernandogodinho.teclado

import com.fernandogodinho.teclado.engine.TranscriptCleaner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptCleanerTest {

    @Test
    fun spanishSpellingThatNobodyDictatedIsFixed() {
        assertEquals("de Portugal e das Espanhas.", TranscriptCleaner.keepPortugueseSpelling("de portugal e das espanhas", "de Portugal e das Españas."))
        assertEquals("El niño llegó.", TranscriptCleaner.keepPortugueseSpelling("el niño llegó", "El niño llegó."))
    }

    @Test
    fun removesWhisperHallucinations() {
        assertEquals("", TranscriptCleaner.cleanSegment(" Legendas pela comunidade Amara.org"))
        assertEquals("Vamos almoçar.", TranscriptCleaner.cleanSegment(" Vamos almoçar. Obrigado por assistir!"))
        assertEquals("Oi, tudo bem?", TranscriptCleaner.cleanSegment("[Música] Oi, tudo bem?"))
    }

    @Test
    fun keepsLegitimateShortReplies() {
        assertEquals("Obrigado!", TranscriptCleaner.cleanSegment(" Obrigado!"))
        assertEquals("Tchau.", TranscriptCleaner.cleanSegment("Tchau."))
    }

    @Test
    fun detectsDegenerateOutput() {
        assertTrue(TranscriptCleaner.looksDegenerate("a a a a a a a a a a", 3.0))
        assertTrue(TranscriptCleaner.looksDegenerate("eu acho que eu acho que eu acho que eu acho que", 4.0))
        assertTrue(TranscriptCleaner.looksDegenerate("", 5.0))
        assertFalse(TranscriptCleaner.looksDegenerate("Amanhã vou chegar mais tarde porque tenho médico.", 4.0))
    }

    @Test
    fun basicPolishCleansFillers() {
        val out = TranscriptCleaner.basicPolish("ééé eu eu vou pra reunião amanhã, né")
        assertEquals("Eu vou para reunião amanhã.", out)
    }

    @Test
    fun sanitizesModelOutput() {
        assertEquals("Texto final.", TranscriptCleaner.sanitizeModelOutput("<think>\nhmm\n</think>\nTexto final."))
        assertEquals("Texto final.", TranscriptCleaner.sanitizeModelOutput("Texto revisado: Texto final."))
        assertEquals("Texto final.", TranscriptCleaner.sanitizeModelOutput("\"Texto final.\""))
        assertEquals("Olá", TranscriptCleaner.sanitizeModelOutput("<ditado>\nOlá\n</ditado>"))
    }
}

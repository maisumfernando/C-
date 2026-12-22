package com.fernandogodinho.teclado

import com.fernandogodinho.teclado.core.PolishStyle
import com.fernandogodinho.teclado.dictation.Recorder
import com.fernandogodinho.teclado.dictation.Segment
import com.fernandogodinho.teclado.dictation.Segmenter
import com.fernandogodinho.teclado.engine.Quick
import com.fernandogodinho.teclado.engine.VocabularyMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickTest {
    @Test fun cleanPhrasesSkipTheModel() {
        for (s in listOf("Já estou chegando.", "Oi, tudo bem?", "Obrigado pela ajuda!", "Bom dia, como você está?", "Pode mandar o arquivo."))
            assertTrue(s, Quick.isAlreadyClean(s, PolishStyle.MESSAGE))
        for (s in listOf(
            "é então tipo eu queria saber", "Eu tô chegando.", "Passo aí às sete.", "Vai pra casa.", "Marca na quinta, não, na sexta.", "Eu eu acho que sim.",
            "Custa cinquenta reais.", "oi tudo bem", "Sem ponto no fim",
        )) assertFalse(s, Quick.isAlreadyClean(s, PolishStyle.MESSAGE))
        assertFalse(Quick.isAlreadyClean("A gente se fala amanhã.", PolishStyle.FORMAL))
    }

    @Test fun joinsPhrasesCutByAPause() {
        assertEquals("Eu queria saber se você vem.", Quick.join("Eu queria saber.", "Se você vem.", 1100))
        assertEquals("Eu fui, mas não achei.", Quick.join("Eu fui.", "Mas não achei.", 1100))
        assertEquals("Cheguei agora. Vamos começar.", Quick.join("Cheguei agora.", "Vamos começar.", 1100))
        assertEquals("Terminei. E você?", Quick.join("Terminei.", "E você?", 4000))
        assertEquals("Oi.", Quick.join("", "Oi.", 0))
    }

    @Test fun vocabularyFixesNamesWrittenByEar() {
        val m = VocabularyMatcher(listOf("Kubernetes", "Georgia", "Capim Dourado", "Esleide", "LocalSend", "WhatsApp"))
        assertEquals("Instalei o Kubernetes ontem.", m.apply("Instalei o cubernetis ontem."))
        assertEquals("A Georgia chegou.", m.apply("A Jorgia chegou."))
        assertEquals("No shopping Capim Dourado.", m.apply("No shopping capim dourado."))
        assertEquals("A Esleide ligou.", m.apply("A Esleidi ligou."))
        assertEquals("Manda pelo LocalSend.", m.apply("Manda pelo local send."))
        // Ordinary words are never replaced.
        for (s in listOf("O local estava cheio.", "Ele sente falta.", "A jornada acabou.", "Comprei capim.")) assertEquals(s, m.apply(s))
    }

    private fun run(live: Boolean, script: List<Pair<Int, Boolean>>): List<Segment> {
        val out = ArrayList<Segment>()
        val s = Segmenter(live, cutOnPauses = true) { out += it }
        var pos = 0
        for ((ms, speech) in script) repeat(ms / 32) {
            pos += Recorder.FRAME
            s.push(if (speech) 0.95f else 0.02f, pos)
        }
        s.finish(pos)
        return out
    }

    @Test fun shortAnswersAreNotLost() {
        assertEquals(1, run(live = true, listOf(600 to false, 300 to true, 500 to false)).size)
        assertEquals(0, run(live = true, listOf(5000 to false)).size)
    }

    @Test fun longSpeechIsCutAtPausesAndNothingIsSkipped() {
        val parts = run(live = true, listOf(200 to false, 6000 to true, 1300 to false, 5000 to true, 400 to false, 3000 to true, 300 to false))
        assertEquals(2, parts.size)
        assertTrue(parts[0].to <= parts[1].from)
        // Non-stop talking still produces pieces the model can handle.
        val endless = run(live = true, listOf(70_000 to true))
        assertTrue(endless.size >= 3)
        for (i in 1 until endless.size) assertEquals(endless[i - 1].to, endless[i].from)
        assertTrue(endless.all { it.to - it.from <= Recorder.RATE * 25 })
    }

    @Test fun silenceBeforeSpeechIsDropped() {
        val s = run(live = true, listOf(10_000 to false, 1500 to true, 300 to false)).single()
        assertTrue(s.from > Recorder.RATE * 9)
    }
}

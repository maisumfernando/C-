package com.fernandogodinho.teclado

import com.fernandogodinho.teclado.core.PolishStyle
import com.fernandogodinho.teclado.engine.Prompts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PromptsTest {
    private val prompts = Prompts.parse(File("src/main/assets/prompts/revisao.txt").readLines())

    @Test fun everyStyleHasInstructionsAndExamples() {
        for (style in listOf(PolishStyle.FORMAL, PolishStyle.NATURAL, PolishStyle.MESSAGE)) {
            val prefix = prompts.prefix(style)
            assertEquals("system", prefix.first().role)
            assertTrue(prefix.first().content.contains("Regras:"))
            assertTrue(prefix.size >= 7)
            assertTrue(prefix.drop(1).chunked(2).all { it[0].role == "user" && it[1].role == "assistant" && it[1].content.isNotBlank() })
        }
    }

    /** The engine keeps the instructions evaluated: they must be identical in every request. */
    @Test fun instructionsAreTheSameInEveryRequest() {
        val a = prompts.conversation(PolishStyle.FORMAL, "oi", null)
        val b = prompts.conversation(PolishStyle.FORMAL, "outra coisa", "Ana")
        assertEquals(a.dropLast(1), b.dropLast(1))
        assertEquals(prompts.prefix(PolishStyle.FORMAL), a.dropLast(1))
        assertTrue(b.last().content.startsWith("Vocabulário: Ana\n<ditado>"))
    }
}

package com.fernandogodinho.teclado

import com.fernandogodinho.teclado.engine.TranscriptCleaner.basicPolish
import org.junit.Assert.assertEquals
import org.junit.Test

/** Clean-up without the language model: used in "Sem IA" and whenever the model cannot help. */
class BasicPolishTest {
    private fun check(said: String, written: String) = assertEquals(written, basicPolish(said))

    @Test fun removesHesitationsAndCrutches() {
        check("É, então, tipo, eu queria saber se você vem.", "Eu queria saber se você vem.")
        check("Ficou bom, né?", "Ficou bom?")
        check("Eu, hum, acho que sim.", "Eu acho que sim.")
        check("O cliente pediu, sabe? Vamos fazer.", "O cliente pediu. Vamos fazer.")
    }

    @Test fun writesSpokenFormsInFull() {
        check("Tô indo pra casa.", "Estou indo para casa.")
        check("Manda pro João que ele tá esperando", "Manda para o João que ele está esperando.")
    }

    @Test fun keepsMeaningfulRepetition() {
        check("Ficou muito, muito bom.", "Ficou muito, muito bom.")
        check("O o cliente chegou.", "O cliente chegou.")
        check("Então vamos.", "Então vamos.")
        check("A praia é linda.", "A praia é linda.")
    }

    @Test fun numbersAndAddressesStayIntact() {
        check("custa R$ 1.250,00 no site exemplo.com hoje", "Custa R$ 1.250,00 no site exemplo.com hoje.")
        check("Primeira linha\n\nsegunda linha", "Primeira linha.\n\nSegunda linha.")
    }
}

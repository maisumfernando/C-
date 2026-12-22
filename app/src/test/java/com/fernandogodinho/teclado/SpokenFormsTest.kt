package com.fernandogodinho.teclado

import com.fernandogodinho.teclado.core.PolishStyle
import com.fernandogodinho.teclado.engine.SpokenForms
import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenFormsTest {
    private fun formal(said: String, written: String) = assertEquals(written, SpokenForms.write(said, PolishStyle.FORMAL))
    private fun message(said: String, written: String) = assertEquals(written, SpokenForms.write(said, PolishStyle.MESSAGE))

    @Test fun money() {
        formal("O valor ficou em mil duzentos e cinquenta reais.", "O valor ficou em R$ 1.250,00.")
        formal("Custa cinquenta reais e noventa centavos", "Custa R$ 50,90")
        formal("Paguei cinquenta mil reais no carro", "Paguei R$ 50 mil no carro")
        formal("A obra custou dois milhões e meio de reais", "A obra custou R$ 2,5 milhões")
        formal("São vinte dólares", "São US$ 20,00")
        formal("Tenho dez reais", "Tenho R$ 10,00")
        formal("Ficou em 1250 reais", "Ficou em R$ 1.250,00")
    }

    @Test fun percentagesAndDecimals() {
        formal("Cresceu dezoito por cento", "Cresceu 18%")
        formal("Subiu três vírgula cinco por cento", "Subiu 3,5%")
        formal("A tela tem seis vírgula oito polegadas", "A tela tem 6,8 polegadas")
    }

    @Test fun largeNumbersAndYears() {
        formal("Faturou dois milhões e meio em dois mil e vinte e cinco", "Faturou 2,5 milhões em 2025")
        formal("Tem duzentos e vinte e cinco mil inscritos", "Tem 225 mil inscritos")
        formal("Vieram trinta e oito pessoas", "Vieram 38 pessoas")
        formal("Comprei três livros e dois cadernos", "Comprei três livros e dois cadernos")
        formal("Foi em mil novecentos e oitenta e sete", "Foi em 1987")
        formal("Mil pessoas foram", "Mil pessoas foram")
    }

    @Test fun times() {
        formal("Passo aí às sete e meia", "Passo aí às 7h30")
        formal("A reunião é às três da tarde", "A reunião é às 15h")
        message("A reunião é às três da tarde", "A reunião é às 3 da tarde")
        formal("Abre às oito e fecha às dezoito", "Abre às 8h e fecha às 18h")
        message("Passo aí umas seis e meia", "Passo aí umas 6h30")
        formal("As três meninas chegaram", "As três meninas chegaram")
        formal("Fui a farmácia as três horas", "Fui a farmácia às 3h")
        formal("Chego às nove e quinze da noite", "Chego às 21h15")
        formal("Entreguei às duas pessoas que pediram", "Entreguei às duas pessoas que pediram")
        formal("O atendimento antes das dez", "O atendimento antes das dez")
        formal("Almoço ao meio-dia e meia", "Almoço ao 12h30")
    }

    @Test fun dates() {
        formal("Nasceu em três de maio de dois mil e dez", "Nasceu em 3 de maio de 2010")
        formal("Vence dia quinze", "Vence dia 15")
        formal("No primeiro de janeiro", "No primeiro de janeiro")
    }

    @Test fun digitSequences() {
        formal("Meu número é nove nove dois um três quatro cinco meia sete", "Meu número é 992134567")
        formal("Um dois três testando", "Um dois três testando")
    }

    @Test fun corrections() {
        message("Marca com o Rodrigo na quinta, não, na sexta às três da tarde.", "Marca com o Rodrigo na sexta às 3 da tarde.")
        message("Apresentar na reunião de segunda, não, pera, na terça de manhã.", "Apresentar na reunião de terça de manhã.")
        formal("Ficou em mil duzentos e cinquenta reais, não, desculpa, mil trezentos e cinquenta reais em três vezes.", "Ficou em R$ 1.350,00 em três vezes.")
        message("Manda para o João, não, para o Pedro.", "Manda para o Pedro.")
        message("Chego às oito, aliás, às nove.", "Chego às 9h.")
        // A contrast is not a correction.
        formal("Vai abrir às oito, não às sete e meia.", "Vai abrir às 8h, não às 7h30.")
        formal("Não, na segunda eu não posso.", "Não, na segunda eu não posso.")
        formal("Eu não quero, não.", "Eu não quero, não.")
    }

    @Test fun spokenPunctuation() {
        message("Prezado João vírgula segue o contrato ponto novo parágrafo qualquer dúvida estou à disposição ponto", "Prezado João, segue o contrato.\n\nQualquer dúvida estou à disposição.")
        message("Prezado João, vírgula, segue o contrato. Ponto. Novo parágrafo. Obrigado.", "Prezado João, segue o contrato.\n\nObrigado.")
        message("Você vem ponto de interrogação", "Você vem?")
        message("Lista nova linha arroz nova linha feijão", "Lista\nArroz\nFeijão")
        message("Coloca uma vírgula ali", "Coloca uma vírgula ali")
        message("Esse é o ponto principal", "Esse é o ponto principal")
        message("Os dois pontos de vista", "Os dois pontos de vista")
    }

    @Test fun languages() {
        assertEquals("inglês", SpokenForms.foreignLanguage("Hey Sarah, just wanted to let you know that the package arrived this morning."))
        assertEquals("espanhol", SpokenForms.foreignLanguage("Hola, muchas gracias por el video, pero tengo una pregunta."))
        assertEquals(null, SpokenForms.foreignLanguage("Eu queria saber se você pode me mandar o relatório até sexta."))
        assertEquals(null, SpokenForms.foreignLanguage("Fiz o deploy da versão nova e o feedback foi ótimo"))
        assertEquals(null, SpokenForms.foreignLanguage("Ok"))
    }

    @Test fun untouched() {
        for (s in listOf("Oi, tudo bem?", "Um abraço e até amanhã.", "Estou chegando.", "Uma coisa é uma coisa, outra coisa é outra coisa.", "O Galaxy S26 Ultra tem 200 MP.", "Às vezes eu demoro."))
            formal(s, s)
    }
}

package com.fernandogodinho.teclado.engine

import com.fernandogodinho.teclado.core.PolishStyle
import java.text.Normalizer

/** Decisions that save work without costing quality. Pure functions, unit-tested. */
object Quick {

    private val spokenMarks = setOf(
        // fillers and hesitations
        "ne", "tipo", "ai", "dai", "ta", "to", "ce", "ahn", "hum", "ham", "eh", "uh", "hein", "viu", "sabe", "entendeu", "tava", "tavam",
        "pra", "pro", "pras", "pros", "enfim", "mano", "cara", "entao", "assim",
        // the speaker correcting themselves
        "pera", "perai", "desculpa", "digo", "alias", "corrigindo", "melhor",
        // spoken punctuation
        "virgula", "ponto", "interrogacao", "exclamacao", "paragrafo", "linha", "aspas", "parenteses",
        // numbers, dates and amounts that should become digits
        "dois", "duas", "tres", "quatro", "cinco", "seis", "sete", "oito", "nove", "dez", "onze", "doze", "treze", "quatorze", "catorze", "quinze",
        "dezesseis", "dezessete", "dezoito", "dezenove", "vinte", "trinta", "quarenta", "cinquenta", "sessenta", "setenta", "oitenta", "noventa",
        "cem", "cento", "duzentos", "trezentos", "quinhentos", "mil", "milhao", "milhoes", "reais", "real", "centavos", "meia", "porcento", "horas",
        // lists
        "primeiro", "segundo", "terceiro",
    )
    private val formalOnly = setOf("gente", "me", "tem", "tinha", "legal", "beleza", "top", "ok")
    private val lastWord = Regex("[\\p{L}\\d]+[.!?…]+[\"”)]*$")

    fun fold(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    fun words(text: String): List<String> = Regex("[\\p{L}\\d'-]+").findAll(text).map { it.value }.toList()

    /**
     * True when a short, already punctuated phrase has nothing for the AI to improve ("Já estou
     * chegando."). Such phrases go straight into the field. When in doubt, the answer is no.
     */
    fun isAlreadyClean(text: String, style: PolishStyle): Boolean {
        val t = text.trim()
        val words = words(t)
        if (words.isEmpty() || words.size > 14) return false
        if (!t.first().isUpperCase() || !lastWord.containsMatchIn(t)) return false
        val folded = words.map(::fold)
        if (folded.any { it in spokenMarks }) return false
        if (style == PolishStyle.FORMAL && folded.any { it in formalOnly }) return false
        // "na segunda, não, na terça"
        if (Regex("[,.]\\s*(não|no|nao)\\s*[,.]", RegexOption.IGNORE_CASE).containsMatchIn(t)) return false
        for (i in 1 until folded.size) if (folded[i] == folded[i - 1]) return false
        return true
    }

    private val connectors = setOf(
        "e", "que", "mas", "porque", "pois", "se", "para", "com", "sem", "de", "do", "da", "dos", "das", "em", "no", "na", "nos", "nas", "por", "pelo", "pela",
        "quando", "onde", "como", "ou", "nem", "ate", "ja", "enquanto", "embora", "a", "ao", "aos", "as", "the", "and", "but", "or", "to", "of", "y", "pero",
    )

    /**
     * Joins two stretches transcribed separately. The recogniser ends each one like a sentence, so
     * a short pause in the middle of an idea would leave "Eu queria saber. Se você vem."
     */
    fun join(before: String, after: String, pauseMs: Int): String {
        if (before.isBlank()) return after.trim()
        if (after.isBlank()) return before.trim()
        val a = before.trim()
        val b = after.trim()
        val first = b.substringBefore(' ').trimEnd(',', '.')
        if (a.endsWith(".") && !a.endsWith("..") && pauseMs < 2500 && fold(first) in connectors && first.drop(1).none { it.isUpperCase() }) {
            return a.dropLast(1) + (if (fold(first) in setOf("mas", "pois", "but", "pero")) ", " else " ") + b.replaceFirstChar { it.lowercase() }
        }
        return "$a $b"
    }
}

/**
 * Fixes names from the user's vocabulary that the recogniser wrote by ear ("cubernetis" →
 * "Kubernetes"). A rough phonetic key for Portuguese makes different spellings of the same sound
 * equal; what remains must be almost identical, so ordinary words are never replaced.
 */
class VocabularyMatcher(terms: Collection<String>) {
    private class Term(val text: String, val key: String, val words: Int)

    private val entries = terms.map { it.trim() }.filter { it.length >= 3 }
        .map { Term(it, key(it), it.split(Regex("\\s+")).size) }
        .filter { it.key.length >= 3 }
        .sortedByDescending { it.key.length }

    fun apply(text: String): String {
        if (entries.isEmpty()) return text
        val tokens = Regex("[\\p{L}\\d]+(?:[-'][\\p{L}\\d]+)*").findAll(text).toList()
        val out = StringBuilder()
        var copied = 0
        var i = 0
        while (i < tokens.size) {
            val hit = entries.firstNotNullOfOrNull { term -> match(term, text, tokens, i)?.let { term to it } }
            if (hit == null) {
                i++
                continue
            }
            val (term, count) = hit
            out.append(text, copied, tokens[i].range.first).append(term.text)
            copied = tokens[i + count - 1].range.last + 1
            i += count
        }
        return out.append(text, copied, text.length).toString()
    }

    /** How many tokens from [i] on sound like [term], or null. The recogniser may split or merge words. */
    private fun match(term: Term, text: String, tokens: List<MatchResult>, i: Int): Int? {
        for (count in intArrayOf(term.words, term.words + 1, term.words - 1)) {
            if (count < 1 || i + count > tokens.size) continue
            val span = text.substring(tokens[i].range.first, tokens[i + count - 1].range.last + 1)
            if (span == term.text) return count
            if (span.any { it in ",.;:!?\n" }) continue
            val k = key(span)
            if (k == term.key) return count
            // Near misses only for long, unusual terms.
            if (count == term.words && term.key.length >= 6 && k.isNotEmpty() && k[0] == term.key[0] && distance(k, term.key) <= term.key.length / 6) return count
        }
        return null
    }

    companion object {
        fun key(s: String): String {
            var t = Quick.fold(s).filter { it.isLetterOrDigit() }
            for ((from, to) in rules) t = t.replace(from, to)
            val sb = StringBuilder()
            for (c in t) if (sb.isEmpty() || sb.last() != c) sb.append(c)
            // Unstressed final vowels are barely heard.
            while (sb.length > 3 && sb.last() in "eiou") sb.setLength(sb.length - 1)
            return sb.toString()
        }

        private val rules = listOf(
            "ph" to "f", "th" to "t", "sch" to "x", "sh" to "x", "ch" to "x", "lh" to "li", "nh" to "ni", "qu" to "k", "ck" to "k",
            "ce" to "se", "ci" to "si", "cy" to "si", "c" to "k", "q" to "k", "ge" to "je", "gi" to "ji", "y" to "i", "w" to "u", "z" to "s", "h" to "",
            "m" to "n",
        )

        private fun distance(a: String, b: String): Int {
            var prev = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val cur = IntArray(b.length + 1)
                cur[0] = i
                for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = cur
            }
            return prev[b.length]
        }
    }
}

package com.fernandogodinho.teclado.engine

import android.content.Context
import com.fernandogodinho.teclado.core.PolishStyle

/**
 * Instructions and worked examples that teach the local model to turn raw dictation into clean
 * written text. They live in assets/prompts/revisao.txt, read both by the app and by the test
 * bench (bancada/), so what is measured is exactly what runs on the phone.
 *
 * The whole prefix (instructions + examples) is constant per style. The engine keeps it evaluated
 * in memory and on disk: only the user's words are processed on each request.
 */
class Prompts private constructor(
    private val rules: String,
    private val styles: Map<String, Pair<String, String>>,
    private val examples: List<Map<String, String>>,
) {
    fun systemPrompt(style: PolishStyle): String {
        val (opening, extra) = styles.getValue(style.key())
        return "$opening\n\n$rules\n$extra"
    }

    /** The constant part of every conversation: instructions followed by worked examples. */
    fun prefix(style: PolishStyle): List<ChatMessage> = buildList {
        add(ChatMessage.system(systemPrompt(style)))
        for (ex in examples) {
            add(ChatMessage.user(userMessage(ex.getValue("entrada"), ex["vocabulario"], ex["idioma"])))
            add(ChatMessage.assistant(ex.getValue(style.key())))
        }
    }

    /** [language] is named only when it is not Portuguese: small models tend to translate. */
    fun conversation(style: PolishStyle, transcript: String, vocabulary: String?, language: String? = null): List<ChatMessage> =
        prefix(style) + ChatMessage.user(userMessage(transcript, vocabulary, language))

    companion object {
        const val OPEN = "<ditado>"
        const val CLOSE = "</ditado>"

        private fun PolishStyle.key() = when (this) {
            PolishStyle.NATURAL -> "natural"
            PolishStyle.MESSAGE -> "mensagem"
            else -> "formal"
        }

        fun userMessage(transcript: String, vocabulary: String?, language: String? = null): String = buildString {
            if (!language.isNullOrBlank()) append("Idioma: ").append(language).append('\n')
            if (!vocabulary.isNullOrBlank()) append("Vocabulário: ").append(vocabulary).append('\n')
            append(OPEN).append('\n').append(transcript.trim()).append('\n').append(CLOSE)
        }

        @Volatile
        private var loaded: Prompts? = null

        fun get(context: Context): Prompts = loaded ?: synchronized(this) {
            loaded ?: parse(context.assets.open("prompts/revisao.txt").bufferedReader().readLines()).also { loaded = it }
        }

        fun parse(lines: List<String>): Prompts {
            val rules = StringBuilder()
            val openings = LinkedHashMap<String, StringBuilder>()
            val extras = HashMap<String, StringBuilder>()
            val examples = ArrayList<MutableMap<String, String>>()
            var block = ""
            var style = ""
            var extra = false
            for (line in lines) {
                if (line.startsWith("@@")) {
                    val parts = line.substring(2).trim().split(' ')
                    block = parts[0]
                    style = parts.getOrElse(1) { "" }
                    extra = false
                    if (block == "exemplo") examples += HashMap<String, String>()
                    continue
                }
                when (block) {
                    "regras" -> rules.append(line).append('\n')
                    "estilo" -> if (line == "+") {
                        extra = true
                    } else {
                        (if (extra) extras else openings).getOrPut(style) { StringBuilder() }.append(line).append('\n')
                    }
                    "exemplo" -> line.indexOf(": ").takeIf { it > 0 }?.let { i ->
                        examples.last()[line.substring(0, i)] = line.substring(i + 2).replace("\\n", "\n")
                    }
                }
            }
            return Prompts(
                rules.toString().trim(),
                openings.mapValues { (k, v) -> v.toString().trim() to extras[k]?.toString().orEmpty().trim() },
                examples,
            )
        }
    }
}

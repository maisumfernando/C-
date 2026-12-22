package com.fernandogodinho.teclado.engine

import android.util.Log
import com.fernandogodinho.teclado.core.PolishStyle
import kotlinx.coroutines.CancellationException

data class PolishResult(
    val text: String,
    /** True when the language model produced the text; false when the rule-based clean-up was used. */
    val usedModel: Boolean,
)

/**
 * Turns a raw transcript into polished text with the local language model, guarding against the
 * typical failure modes of small models (answering instead of rewriting, truncating, rambling).
 */
class TextPolisher(private val engines: EngineManager) {

    /** Long texts are revised in pieces that fit the model's memory. */
    suspend fun polish(raw: String, style: PolishStyle, vocabulary: Collection<String>, onPartial: (String) -> Unit): PolishResult {
        val source = raw.trim()
        if (source.isEmpty()) return PolishResult("", usedModel = false)
        val done = StringBuilder()
        var usedModel = false
        chunk(source).forEachIndexed { i, piece ->
            val prefix = if (i == 0) "" else done.toString() + "\n\n"
            val r = polishPiece(piece, style, vocabulary) { onPartial(prefix + it) }
            usedModel = usedModel || r.usedModel
            done.setLength(0)
            done.append(prefix).append(r.text)
        }
        return PolishResult(done.toString().trim(), usedModel)
    }

    /** Revises one stretch of dictation. */
    suspend fun polishPiece(piece: String, style: PolishStyle, vocabulary: Collection<String>, onPartial: (String) -> Unit): PolishResult {
        val fallback = { PolishResult(TranscriptCleaner.basicPolish(piece), usedModel = false) }
        if (style == PolishStyle.OFF) return fallback()
        val engine = engines.text() ?: return fallback()
        val streamed = StringBuilder()
        val output = try {
            val inputTokens = engine.countTokens(piece).takeIf { it > 0 } ?: (piece.length / 3)
            engine.generate(engines.prompts.conversation(style, piece, relevant(vocabulary, piece)), piece, (inputTokens * 2 + 64).coerceAtMost(MAX_OUTPUT_TOKENS)) {
                streamed.append(it)
                onPartial(TranscriptCleaner.sanitizeModelOutput(streamed.toString()))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "generation failed", e)
            null
        }
        val cleaned = output?.let { TranscriptCleaner.sanitizeModelOutput(it) }
        return if (cleaned != null && isPlausibleRewrite(piece, cleaned)) PolishResult(cleaned, usedModel = true) else fallback()
    }

    /** Only the terms that may appear in this text: a long list slows the model and invites it to use them. */
    private fun relevant(vocabulary: Collection<String>, piece: String): String? {
        val heard = Quick.words(piece).map { VocabularyMatcher.key(it) }.toSet()
        return vocabulary.filter { term ->
            term.isNotBlank() && Quick.words(term).any { w ->
                val k = VocabularyMatcher.key(w)
                k.length >= 2 && heard.any { it == k || (k.length >= 4 && it.length >= 4 && it.take(3) == k.take(3)) }
            }
        }.take(MAX_VOCAB).joinToString(", ").ifBlank { null }
    }

    companion object {
        private const val TAG = "TextPolisher"
        private const val CHUNK_WORDS = 180
        private const val MAX_OUTPUT_TOKENS = 1200
        private const val MAX_VOCAB = 24

        /** Rejects outputs that are clearly not a faithful rewrite of [source]. */
        fun isPlausibleRewrite(source: String, output: String): Boolean {
            if (output.isBlank()) return false
            val ratio = output.length.toDouble() / source.length
            if (source.length > 60 && ratio < 0.35) return false // summarised or truncated
            if (ratio > 2.2 && output.length > 80) return false // answered or rambled
            if (TranscriptCleaner.looksDegenerate(output, 0.0)) return false
            // A rewrite keeps the substance: most long words of the answer come from the source.
            val from = Quick.words(source).map { Quick.fold(it).take(4) }.toSet()
            val long = Quick.words(output).map { Quick.fold(it) }.filter { it.length >= 6 }
            if (long.size >= 5 && long.count { it.take(4) in from } < long.size * 0.3) return false
            return true
        }

        /** Splits long texts at sentence boundaries. */
        fun chunk(text: String): List<String> {
            fun count(s: String) = s.split(Regex("\\s+")).count { it.isNotEmpty() }
            if (count(text) <= CHUNK_WORDS) return listOf(text)
            val sentences = text.split(Regex("(?<=[.!?…])\\s+")).flatMap { s ->
                // Text without punctuation: cut by number of words.
                if (count(s) <= CHUNK_WORDS) listOf(s) else s.split(Regex("\\s+")).chunked(CHUNK_WORDS - 20).map { it.joinToString(" ") }
            }
            val chunks = mutableListOf<String>()
            val current = StringBuilder()
            var words = 0
            for (s in sentences) {
                val n = count(s)
                if (words > 0 && words + n > CHUNK_WORDS) {
                    chunks += current.toString().trim()
                    current.clear()
                    words = 0
                }
                current.append(s).append(' ')
                words += n
            }
            if (current.isNotBlank()) chunks += current.toString().trim()
            return chunks
        }
    }
}

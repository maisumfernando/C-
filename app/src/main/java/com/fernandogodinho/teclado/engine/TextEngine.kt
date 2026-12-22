package com.fernandogodinho.teclado.engine

import com.fernandogodinho.teclado.BuildConfig
import com.fernandogodinho.teclado.models.ModelSpec
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withContext

data class ChatMessage(val role: String, val content: String) {
    companion object {
        fun system(text: String) = ChatMessage("system", text)
        fun user(text: String) = ChatMessage("user", text)
        fun assistant(text: String) = ChatMessage("assistant", text)
    }
}

/** How the last answer was produced (used by the speed test). */
data class GenerationStats(
    val promptEvaluated: Int, val promptMs: Double, val outputTokens: Int, val outputMs: Double, val steps: Int,
)

/** How long each step took, never what was said. Test builds only (tools/emulador.py reads it). */
internal fun timing(message: String) {
    if (BuildConfig.DEBUG) android.util.Log.w("TEMPOS", message)
}

/** A loaded instruction-tuned language model. */
class TextEngine(
    val handle: Long,
    val spec: ModelSpec,
    private val dispatcher: CoroutineDispatcher,
    private val scope: CoroutineScope,
) {
    @Volatile
    private var closed = false

    fun close() {
        closed = true
        NativeBridge.llmAbort(handle, Long.MAX_VALUE)
    }

    /** Leaves the fixed instructions ready. See [NativeBridge.llmWarmup] for the result. */
    suspend fun warmup(messages: List<ChatMessage>): Int {
        val ticket = NativeBridge.nextTicket()
        return scope.runNative(dispatcher, onCancel = { NativeBridge.llmAbort(handle, ticket) }) {
            if (closed) 0 else NativeBridge.llmWarmup(handle, messages.roles(), messages.contents(), ticket)
        } ?: 0
    }

    suspend fun countTokens(text: String): Int = withContext(dispatcher) {
        if (closed) -1 else NativeBridge.llmCountTokens(handle, text)
    }

    suspend fun stats(): GenerationStats? = withContext(dispatcher) {
        if (closed) null else NativeBridge.llmStats(handle).let {
            GenerationStats(it[1].toInt(), it[2], it[3].toInt(), it[4], it[5].toInt())
        }
    }

    /**
     * Generates a reply, streaming pieces to [onToken]. [source] is the text being rewritten, used
     * only to go faster. Cancelling the coroutine stops the model immediately.
     */
    suspend fun generate(messages: List<ChatMessage>, source: String, maxTokens: Int, onToken: (String) -> Unit): String? {
        val ticket = NativeBridge.nextTicket()
        return scope.runNative(dispatcher, onCancel = { NativeBridge.llmAbort(handle, ticket) }) {
            if (closed) {
                null
            } else {
                NativeBridge.llmGenerate(handle, messages.roles(), messages.contents(), source, maxTokens, ticket) { piece ->
                    onToken(piece)
                    true
                }
            }
        }
    }

    private fun List<ChatMessage>.roles() = Array(size) { this[it].role }
    private fun List<ChatMessage>.contents() = Array(size) { this[it].content }

    companion object {
        const val CONTEXT_SIZE = 4096
    }
}

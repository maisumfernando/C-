package com.fernandogodinho.teclado.engine

import android.content.Context
import java.util.concurrent.atomic.AtomicLong

/** Receives generated text incrementally from native code. Return false to stop. */
fun interface TokenCallback {
    fun onToken(piece: String): Boolean
}

/**
 * Thin JNI surface over the native engine (see app/src/main/cpp).
 * Handles are opaque native pointers; 0 means "not loaded".
 *
 * Every request carries a ticket. Stopping a ticket works even when the order arrives before the
 * request has started, so a cancelled dictation never keeps a model busy in the background.
 */
object NativeBridge {

    @Volatile
    private var initialized = false

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            System.loadLibrary("teclado")
            nativeInit(context.applicationInfo.nativeLibraryDir)
            initialized = true
        }
    }

    private val tickets = AtomicLong(1)
    fun nextTicket(): Long = tickets.incrementAndGet()

    private external fun nativeInit(nativeLibDir: String)

    /** {fast physical cores, physical cores, logical CPUs}. */
    external fun cpuPlan(): IntArray

    // Speech recognition -------------------------------------------------------------------
    const val ASR_WHISPER = 0
    const val ASR_PARAKEET = 1
    external fun asrLoad(path: String, kind: Int, threads: Int): Long
    external fun asrFree(handle: Long)
    external fun asrAbort(handle: Long, ticket: Long)
    external fun asrRun(
        handle: Long, samples: FloatArray, offset: Int, length: Int, language: String, prompt: String,
        beam: Int, audioCtx: Int, urgent: Boolean, ticket: Long,
    ): Array<String>?

    // Voice activity detection -------------------------------------------------------------
    external fun vadLoad(path: String): Long
    external fun vadReset(handle: Long)
    external fun vadProcess(handle: Long, samples: FloatArray, length: Int): FloatArray

    // Language model -----------------------------------------------------------------------
    external fun llmLoad(path: String, drafter: String, cacheDir: String, contextSize: Int, threads: Int): Long
    external fun llmFree(handle: Long)
    external fun llmAbort(handle: Long, ticket: Long)
    external fun llmCountTokens(handle: Long, text: String): Int
    /** 0 = failed, 1 = computed, 2 = already in memory, 3 = read from disk. */
    external fun llmWarmup(handle: Long, roles: Array<String>, contents: Array<String>, ticket: Long): Int
    external fun llmStats(handle: Long): DoubleArray
    external fun llmGenerate(
        handle: Long, roles: Array<String>, contents: Array<String>, source: String, maxTokens: Int, ticket: Long,
        callback: TokenCallback,
    ): String?
}

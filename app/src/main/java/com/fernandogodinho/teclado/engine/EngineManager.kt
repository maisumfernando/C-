package com.fernandogodinho.teclado.engine

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import android.util.Log
import com.fernandogodinho.teclado.BuildConfig
import com.fernandogodinho.teclado.core.AppSettings
import com.fernandogodinho.teclado.core.DeviceProfile
import com.fernandogodinho.teclado.core.PolishStyle
import com.fernandogodinho.teclado.core.SettingsRepository
import com.fernandogodinho.teclado.models.ModelCatalog
import com.fernandogodinho.teclado.models.ModelRepository
import com.fernandogodinho.teclado.models.ModelSpec
import com.fernandogodinho.teclado.models.SpeechFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

data class EngineStatus(
    val speechLoading: Boolean = false,
    val speechReady: Boolean = false,
    val textLoading: Boolean = false,
    val textReady: Boolean = false,
    val lastError: String? = null,
)

/**
 * Owns the native models. Loads them on demand, keeps them warm while dictation is in use
 * and frees the memory after a period of inactivity (or when the system is low on memory).
 */
class EngineManager(
    private val context: Context,
    private val settings: SettingsRepository,
    private val models: ModelRepository,
    private val scope: CoroutineScope,
) {
    /** One thread per engine: native contexts are not thread-safe and must not block each other. */
    // Large stacks: template rendering and model loading in native code can recurse deeply.
    val speechDispatcher = Executors.newSingleThreadExecutor { r -> Thread(null, r, "teclado-speech", NATIVE_STACK) }.asCoroutineDispatcher()
    val textDispatcher = Executors.newSingleThreadExecutor { r -> Thread(null, r, "teclado-text", NATIVE_STACK) }.asCoroutineDispatcher()

    private val speechMutex = Mutex()
    private val textMutex = Mutex()

    private var speech: SpeechEngine? = null
    private var text: TextEngine? = null
    private var vad: VadEngine? = null

    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private var idleJob: Job? = null
    private var speechThreads = 0
    private var textThreads = 0

    /** The fixed instructions of the text model (assets/prompts). */
    val prompts: Prompts get() = Prompts.get(context)

    /** The emulator draws the screen on the same processor: tools/emulador.py leaves room for it. */
    private val testThreads: Int? by lazy { if (BuildConfig.DEBUG) runCatching { File(context.filesDir, "nucleos").readText().trim().toInt() }.getOrNull() else null }

    /** Inference threads: what the speed test found best on this phone, or one per fast core. */
    val threads: Int get() = testThreads ?: settings.current.tunedThreads.takeIf { it > 0 } ?: DeviceProfile.fastCores(context)

    /** Dictations in progress: nothing is unloaded while one of them needs the models. */
    private val working = java.util.concurrent.atomic.AtomicInteger(0)
    fun beginWork() { working.incrementAndGet() }
    fun endWork() { working.updateAndGet { (it - 1).coerceAtLeast(0) }; touch() }

    init {
        // Swap engines when the user picks a different model.
        scope.launch {
            settings.settings.map { it.speechModelId to it.tunedThreads }.distinctUntilChanged().collect { (id, _) ->
                speechMutex.withLock {
                    val e = speech
                    if (e != null && (e.spec.id != id || speechThreads != threads)) releaseSpeechLocked()
                }
            }
        }
        scope.launch {
            settings.settings.map { it.textModelId to it.tunedThreads }.distinctUntilChanged().collect { (id, _) ->
                textMutex.withLock {
                    val e = text
                    if (e != null && (e.spec.id != id || textThreads != threads)) releaseTextLocked()
                }
            }
        }
        context.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = freeMemory(everything = true)
            override fun onTrimMemory(level: Int) {
                @Suppress("DEPRECATION")
                when {
                    // The text model is by far the largest and reloads quickly; speech stays ready.
                    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level == ComponentCallbacks2.TRIM_MEMORY_MODERATE -> freeMemory(everything = false)
                    level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> freeMemory(everything = true)
                }
            }
        })
    }

    private fun freeMemory(everything: Boolean) {
        // Unloading in the middle of a dictation would lose what the user is saying.
        if (working.get() > 0) return
        scope.launch {
            textMutex.withLock { releaseTextLocked() }
            if (everything) speechMutex.withLock { releaseSpeechLocked() }
        }
    }

    fun ensureNative() = NativeBridge.ensureInitialized(context)

    fun selectedSpeechModel(s: AppSettings = settings.current): ModelSpec? =
        ModelCatalog.byId(s.speechModelId)?.takeIf { models.isInstalled(it) }
            ?: ModelCatalog.speechModels.firstOrNull { models.isInstalled(it) }

    fun selectedTextModel(s: AppSettings = settings.current): ModelSpec? =
        ModelCatalog.byId(s.textModelId)?.takeIf { models.isInstalled(it) }
            ?: ModelCatalog.textModels.firstOrNull { models.isInstalled(it) }

    fun polishingAvailable(s: AppSettings = settings.current): Boolean =
        s.polishStyle != PolishStyle.OFF && selectedTextModel(s) != null

    // ---------------------------------------------------------------------------------------
    // Speech
    // ---------------------------------------------------------------------------------------

    suspend fun speech(): SpeechEngine? = speechMutex.withLock {
        touch()
        val spec = selectedSpeechModel() ?: return@withLock null
        speech?.takeIf { it.spec.id == spec.id }?.let { return@withLock it }
        releaseSpeechLocked()
        _status.update { it.copy(speechLoading = true, lastError = null) }
        val engine = withContext(speechDispatcher) {
            openSpeech(spec, threads)
        }
        speechThreads = threads
        speech = engine
        _status.update {
            it.copy(
                speechLoading = false,
                speechReady = engine != null,
                lastError = if (engine == null) "Não foi possível carregar o modelo de voz" else null,
            )
        }
        engine
    }

    /** Streaming VAD used while recording. Cheap (under 1 MB) so it is kept for the app lifetime. */
    fun vad(): VadEngine? {
        vad?.let { return it }
        return synchronized(this) {
            vad ?: run {
                ensureNative()
                val handle = NativeBridge.vadLoad(vadModelPath())
                if (handle == 0L) null else VadEngine(handle).also { vad = it }
            }
        }
    }

    private fun vadModelPath(): String {
        val file = File(context.filesDir, "silero-vad.bin")
        val bytes = context.assets.open("models/silero-vad.bin").use { it.readBytes() }
        if (file.length() != bytes.size.toLong()) {
            // Written aside and renamed: a copy cut short would leave dictation broken for good.
            val part = File(context.filesDir, "silero-vad.part")
            part.writeBytes(bytes)
            part.renameTo(file)
        }
        return file.absolutePath
    }

    // ---------------------------------------------------------------------------------------
    // Text
    // ---------------------------------------------------------------------------------------

    suspend fun text(): TextEngine? = textMutex.withLock {
        touch()
        val spec = selectedTextModel() ?: return@withLock null
        text?.takeIf { it.spec.id == spec.id }?.let { return@withLock it }
        releaseTextLocked()
        _status.update { it.copy(textLoading = true, lastError = null) }
        val engine = withContext(textDispatcher) {
            openText(spec)
        }
        textThreads = threads
        text = engine
        _status.update {
            it.copy(
                textLoading = false,
                textReady = engine != null,
                lastError = if (engine == null) "Não foi possível carregar o modelo de texto" else null,
            )
        }
        engine
    }

    private fun openSpeech(spec: ModelSpec, threads: Int): SpeechEngine? {
        ensureNative()
        val kind = if (spec.family == SpeechFamily.PARAKEET) NativeBridge.ASR_PARAKEET else NativeBridge.ASR_WHISPER
        val handle = NativeBridge.asrLoad(models.file(spec).absolutePath, kind, threads)
        return if (handle == 0L) null else SpeechEngine(handle, spec, speechDispatcher, scope)
    }

    private fun openText(spec: ModelSpec): TextEngine? {
        ensureNative()
        // The companion model (when there is one) guesses the next words and makes writing faster.
        val drafter = spec.companion?.takeIf { models.isInstalled(it) }?.let { models.file(it).absolutePath }.orEmpty()
        val cache = File(context.noBackupFilesDir, "instrucoes").apply { mkdirs() }
        // Saved instructions of older versions or models that are gone.
        cache.listFiles()?.sortedByDescending { it.lastModified() }?.drop(MAX_SAVED_PROMPTS)?.forEach { it.delete() }
        val handle = NativeBridge.llmLoad(models.file(spec).absolutePath, drafter, cache.absolutePath, TextEngine.CONTEXT_SIZE, threads)
        return if (handle == 0L) null else TextEngine(handle, spec, textDispatcher, scope)
    }

    /** Gets both models ready in the background. [style] is null when no revision is needed. */
    fun prewarm(style: PolishStyle?) {
        scope.launch {
            runCatching { speech() }.onFailure { Log.w(TAG, "speech prewarm failed", it) }
        }
        if (style != null) scope.launch { readInstructions(style) }
    }

    private suspend fun readInstructions(style: PolishStyle) {
        val started = SystemClock.elapsedRealtime()
        runCatching { text()?.warmup(prompts.prefix(style)) }
            .onSuccess { timing("instructions ready ($it) in ${SystemClock.elapsedRealtime() - started} ms") }
            .onFailure { Log.w(TAG, "text prewarm failed", it) }
    }

    /**
     * The first reading of the instructions takes several seconds and is then kept on disk. Doing it
     * right after the download, or when the user picks another style, spares the first dictation from that wait.
     */
    suspend fun prepareRevision(style: PolishStyle = settings.current.polishStyle) {
        val s = settings.current
        val spec = selectedTextModel(s) ?: return
        // The companion is still on its way: it comes back here when it arrives.
        if (style == PolishStyle.OFF || spec.companion?.let { !models.isInstalled(it) } == true) return
        beginWork()
        try { readInstructions(style) } finally { endWork() }
    }

    /**
     * The keyboard appeared: people who dictate should not wait for the model to load. Speech is
     * light; the text model is only woken up when the phone has memory to spare.
     */
    fun onKeyboardShown() {
        val s = settings.current
        if (!s.keepReady || selectedSpeechModel(s) == null) return
        if (_status.value.speechReady || _status.value.speechLoading) return touch()
        scope.launch { runCatching { speech() } }
    }

    // ---------------------------------------------------------------------------------------
    // Speed test: load a specific model on its own, run [block], free it again
    // ---------------------------------------------------------------------------------------

    /**
     * Loads [spec] as a dedicated speech engine (the one used for dictation is released first, so
     * only one model occupies memory), runs [block] and frees it. Returns the load time and the
     * block's result, or null if the model could not be loaded.
     */
    suspend fun <T> withDedicatedSpeech(spec: ModelSpec, threads: Int = this.threads, block: suspend (SpeechEngine) -> T): Pair<Long, T>? =
        speechMutex.withLock {
            releaseSpeechLocked()
            val started = SystemClock.elapsedRealtime()
            val engine = withContext(speechDispatcher) { openSpeech(spec, threads) } ?: return@withLock null
            val loadMs = SystemClock.elapsedRealtime() - started
            try {
                loadMs to block(engine)
            } finally {
                withContext(NonCancellable) { free(engine) }
            }
        }

    /** Same as [withDedicatedSpeech] for a language model. */
    suspend fun <T> withDedicatedText(spec: ModelSpec, block: suspend (TextEngine) -> T): Pair<Long, T>? =
        textMutex.withLock {
            releaseTextLocked()
            val started = SystemClock.elapsedRealtime()
            val engine = withContext(textDispatcher) { openText(spec) } ?: return@withLock null
            val loadMs = SystemClock.elapsedRealtime() - started
            try {
                loadMs to block(engine)
            } finally {
                withContext(NonCancellable) { free(engine) }
            }
        }

    /** Frees both engines and waits until the memory is actually released. */
    suspend fun releaseAllNow() {
        speechMutex.withLock { releaseSpeechLocked() }
        textMutex.withLock { releaseTextLocked() }
    }

    /** The text model's files changed: the next use loads them again. */
    fun reloadText() {
        if (working.get() == 0) scope.launch { textMutex.withLock { releaseTextLocked() } }
    }

    /** Marks the engines as used and (re)schedules automatic unloading. */
    @Synchronized
    fun touch() {
        idleJob?.cancel()
        val minutes = settings.current.keepModelsLoadedMinutes
        idleJob = scope.launch {
            delay(minutes.coerceAtLeast(1) * 60_000L)
            releaseAll()
        }
    }

    fun releaseAll() {
        if (working.get() > 0) return
        scope.launch { releaseAllNow() }
    }

    private suspend fun free(engine: SpeechEngine) {
        engine.close()
        withContext(speechDispatcher) { NativeBridge.asrFree(engine.handle) }
    }

    private suspend fun free(engine: TextEngine) {
        engine.close()
        withContext(textDispatcher) { NativeBridge.llmFree(engine.handle) }
    }

    private suspend fun releaseSpeechLocked() {
        val engine = speech ?: return
        speech = null
        free(engine)
        _status.update { it.copy(speechReady = false) }
    }

    private suspend fun releaseTextLocked() {
        val engine = text ?: return
        text = null
        free(engine)
        _status.update { it.copy(textReady = false) }
    }

    companion object {
        private const val TAG = "EngineManager"
        private const val MAX_SAVED_PROMPTS = 8
        private const val NATIVE_STACK = 16L * 1024 * 1024
    }
}

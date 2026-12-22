package com.fernandogodinho.teclado.dictation

import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.fernandogodinho.teclado.BuildConfig
import com.fernandogodinho.teclado.TecladoApp
import com.fernandogodinho.teclado.core.DictationLanguage
import com.fernandogodinho.teclado.core.PolishStyle
import com.fernandogodinho.teclado.engine.Quick
import com.fernandogodinho.teclado.engine.SpeechEngine
import com.fernandogodinho.teclado.engine.SpokenForms
import com.fernandogodinho.teclado.engine.SpokenText
import com.fernandogodinho.teclado.engine.TextPolisher
import com.fernandogodinho.teclado.engine.TranscriptCleaner
import com.fernandogodinho.teclado.engine.VadEngine
import com.fernandogodinho.teclado.engine.VocabularyMatcher
import com.fernandogodinho.teclado.engine.timing
import com.fernandogodinho.teclado.models.SpeechFamily
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

enum class DictationPhase { STARTING, LISTENING, FINISHING, POLISHING, DONE, ERROR, CANCELLED }

/** How speech becomes text, chosen from the focused field. */
enum class DictationMode {
    /** Prose: transcribed, then rewritten by the language model in the chosen style. */
    TEXT,
    /** Verification codes and numbers: digits only, inserted immediately. */
    CODE,
    /** Alphanumeric codes (e.g. "G-58A2"). */
    CODE_ALNUM,
    /** Passwords spelled out loud. Never revised, never auto-inserted, never stored. */
    SECRET,
    /** E-mail addresses and links ("arroba", "ponto com"...). */
    ADDRESS,
    /** A spoken instruction for the writing tools (not inserted into the field). */
    INSTRUCTION,
}

data class DictationUiState(
    val phase: DictationPhase = DictationPhase.STARTING,
    /** Raw (cleaned) transcript of everything transcribed so far, including the phrase in progress. */
    val transcript: String = "",
    /** How much of [transcript] is final; the rest may still change while the user speaks. */
    val settled: Int = 0,
    /** True while a stretch of audio is being transcribed. */
    val transcribing: Boolean = false,
    /** Revised text. While the user is speaking it covers the beginning of the transcript. */
    val polished: String = "",
    /** While speaking: how many characters of [transcript] are already covered by [polished]. */
    val polishedUpTo: Int = 0,
    val usedModel: Boolean = false,
    val speaking: Boolean = false,
    val elapsedMs: Long = 0,
    val language: String = "",
    val error: String? = null,
    val modelLoading: Boolean = false,
    val mode: DictationMode = DictationMode.TEXT,
    /** From the moment the user stopped talking to the finished text. */
    val waitMs: Long = 0,
) {
    val finalText: String get() = polished.ifBlank { transcript }
}

/**
 * One dictation from microphone to finished text.
 *
 * Everything that can be done while the user is still talking is done while the user is still
 * talking: phrases are transcribed as they are said, and stretches that are already complete are
 * revised in the background. When the user stops, only the last few words remain.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DictationSession(
    private val app: TecladoApp,
    private val scope: CoroutineScope,
    private val style: PolishStyle,
    private val language: DictationLanguage,
    val mode: DictationMode = DictationMode.TEXT,
    private val vocabulary: Collection<String>,
    private val onFinished: (DictationUiState) -> Unit,
) {
    private val _state = MutableStateFlow(DictationUiState(mode = mode))
    val state: StateFlow<DictationUiState> = _state.asStateFlow()

    /** Recent input levels (0..1), newest last, for the waveform. */
    private val _levels = MutableStateFlow(FloatArray(LEVEL_HISTORY))
    val levels: StateFlow<FloatArray> = _levels.asStateFlow()

    private val engines = app.engines
    private val settings = app.settings.current
    private val audio = AudioBuffer()
    private val matcher = VocabularyMatcher(if (mode == DictationMode.SECRET) emptyList() else vocabulary)

    @Volatile private var recording = false
    @Volatile private var cancelled = false
    @Volatile private var stoppedAt = 0L
    @Volatile private var skipPolishRequested = false
    private var job: Job? = null
    private var reviseJob: Job? = null

    private val segments = Channel<Segment>(Channel.UNLIMITED)
    private lateinit var segmenter: Segmenter

    /** Finished pieces of the transcript, in order. Written only by the transcriber. */
    private class Piece(val text: String, val pauseMs: Int)
    private val pieces = ArrayList<Piece>()

    private class Revised(val pieces: Int, val text: String, val usedModel: Boolean)

    private val revises: Boolean get() = mode == DictationMode.TEXT && style != PolishStyle.OFF

    fun start() {
        val revise = revises && engines.polishingAvailable()
        engines.prewarm(style.takeIf { revise })
        engines.beginWork()
        _state.update { it.copy(modelLoading = !engines.status.value.speechReady) }
        recording = true
        Thread({ recordLoop() }, "teclado-audio").start()
        job = scope.launch(Dispatchers.Default) {
            try {
                run(revise)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "dictation failed", t)
                fail("Não foi possível concluir o ditado")
            } finally {
                audio.wipe()
                engines.endWork()
            }
        }
    }

    /** Stops listening and produces the final text. */
    fun finish() {
        if (!recording) return
        stoppedAt = SystemClock.elapsedRealtime()
        recording = false
    }

    /** Lets screenshot tests render the panel in any state without a microphone. */
    @androidx.annotation.VisibleForTesting
    internal fun showPreviewState(state: DictationUiState, levels: FloatArray? = null) {
        _state.value = state
        if (levels != null) _levels.value = levels
    }

    /** Stops the AI revision and uses the cleaned-up transcript instead. */
    fun skipPolish() {
        skipPolishRequested = true
        reviseJob?.cancel()
    }

    fun cancel() {
        cancelled = true
        recording = false
        segments.close()
        job?.cancel()
        audio.wipe()
        _state.update { it.copy(phase = DictationPhase.CANCELLED) }
    }

    // ---------------------------------------------------------------------------------------
    // Audio capture (own thread, never blocked by the models)
    // ---------------------------------------------------------------------------------------

    private fun recordLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val recorder = Recorder.open(if (BuildConfig.DEBUG) File(app.filesDir, "ditado.wav") else null) ?: return fail("Não foi possível acessar o microfone")
        // The microphone opens first: the first word must not be lost while things load.
        val live = engines.selectedSpeechModel()?.let { it.family == SpeechFamily.PARAKEET } ?: false
        segmenter = Segmenter(live = live, cutOnPauses = settings.pauseToTranscribe) { segments.trySend(it) }
        val detector = scope.async(Dispatchers.IO) { runCatching { engines.vad()?.also { it.reset() } }.getOrNull() }
        var vad: VadEngine? = null
        var analysed = 0
        val frame = FloatArray(Recorder.FRAME)
        val window = FloatArray(Recorder.FRAME)

        fun analyse() {
            while (audio.read(analysed, window)) {
                val prob = vad?.process(window, window.size)?.firstOrNull() ?: if (Recorder.rms(window) > 0.01f) 0.9f else 0.1f
                analysed += window.size
                segmenter.push(prob, analysed)
            }
        }

        val started = SystemClock.elapsedRealtime()
        var lastUi = 0L
        try {
            if (!recorder.start()) return fail("O microfone está sendo usado por outro aplicativo")
            _state.update { it.copy(phase = DictationPhase.LISTENING) }
            while (recording && !cancelled) {
                if (!recorder.read(frame) { recording && !cancelled }) break
                audio.append(frame)
                pushLevel(Recorder.level(frame))
                val elapsed = SystemClock.elapsedRealtime() - started
                if (detector.isCompleted || elapsed > 3000) {
                    if (vad == null && detector.isCompleted) vad = detector.getCompleted()
                    analyse()
                }
                if (elapsed - lastUi >= 200 || segmenter.speaking != _state.value.speaking) {
                    lastUi = elapsed
                    _state.update { it.copy(elapsedMs = elapsed, speaking = segmenter.speaking) }
                }
                if (audio.size >= AudioBuffer.MAX) break
            }
        } catch (t: Throwable) {
            Log.e(TAG, "recording failed", t)
            return fail("Falha na gravação")
        } finally {
            recorder.close()
        }
        recording = false
        if (cancelled) return
        if (stoppedAt == 0L) stoppedAt = SystemClock.elapsedRealtime()
        if (vad == null) vad = kotlinx.coroutines.runBlocking { withTimeoutOrNull(1500) { detector.await() } }
        analyse()
        segmenter.finish(audio.size)
        segments.close()
    }

    private fun pushLevel(level: Float) {
        _levels.value = Recorder.shifted(_levels.value, level)
    }

    // ---------------------------------------------------------------------------------------
    // Transcription
    // ---------------------------------------------------------------------------------------

    private suspend fun run(revise: Boolean) {
        val engine = engines.speech()
        _state.update { it.copy(modelLoading = false) }
        if (engine == null) return fail(engines.status.value.lastError ?: "Nenhum modelo de voz instalado")

        var revised: Revised? = null
        coroutineScope {
            val background = if (revise && settings.reviseWhileSpeaking) launch { reviseWhileSpeaking { revised = it } } else null
            reviseJob = background
            transcribeAll(engine)
            _state.update { if (it.phase == DictationPhase.LISTENING || it.phase == DictationPhase.STARTING) it.copy(phase = DictationPhase.FINISHING) else it }
            // A stretch being revised is part of the answer: it goes on, now shown on screen.
            background?.join()
        }
        audio.wipe()
        if (cancelled || _state.value.phase == DictationPhase.ERROR) return
        finishText(revise, revised)
    }

    private suspend fun transcribeAll(engine: SpeechEngine) = coroutineScope {
        var draftEnd = -1 // where the audio of the last draft ended
        var draftText = ""
        var draftFrom = -1
        var draftJob: Job? = null
        var lastDraftAt = 0L
        var draftCost = 300L

        while (true) {
            // Drafts only make sense while the user is talking and nothing else is waiting.
            val received = select {
                segments.onReceiveCatching { it }
                onTimeout(DRAFT_TICK_MS) { null }
            }
            if (received == null) {
                if (!engine.live || draftJob?.isActive == true || !recording || !::segmenter.isInitialized) continue
                val from = segmenter.start
                val speechEnd = segmenter.lastSpeechEnd
                val end = audio.size
                val grew = speechEnd - maxOf(if (draftFrom == from) draftEnd else from, from)
                val now = SystemClock.elapsedRealtime()
                // Redo the phrase every so often, and as soon as the user pauses: if they stop
                // there, the text is already done.
                val paused = segmenter.silence in (Recorder.RATE / 5)..Recorder.RATE * 2
                val due = grew > Recorder.RATE / 2 && now - lastDraftAt > maxOf(450L, draftCost * 2) || paused && grew > 0
                if (segmenter.speechSamples < Segmenter.MIN_SPEECH || !due) continue
                lastDraftAt = now
                timing("draft of ${(end - from) / 16} ms starts at ${_state.value.elapsedMs} ms")
                draftJob = launch {
                    val text = transcribe(engine, from, end, "", urgent = true) ?: return@launch
                    draftCost = SystemClock.elapsedRealtime() - now
                    draftFrom = from
                    draftEnd = end
                    draftText = text
                    if (recording && segmenter.start == from) publish(draft = text)
                }
                continue
            }
            val segment = received.getOrNull() ?: break
            // The draft already covers every word of this segment: reuse it.
            if (draftJob?.isActive == true) {
                if (recording) draftJob?.join() else withTimeoutOrNull(draftCost) { draftJob?.join() }
            }
            draftJob?.cancelAndJoin()
            val text = if (draftFrom == segment.from && draftEnd >= segment.to - Recorder.RATE * 3 / 10) {
                draftText
            } else {
                _state.update { it.copy(transcribing = true) }
                // One retry: the model may have been unloaded by the system in the meantime.
                transcribe(engine, segment.from, segment.to, whisperPrompt(engine))
                    ?: engines.speech()?.let { transcribe(it, segment.from, segment.to, whisperPrompt(it)) }.orEmpty()
            }
            if (text.isNotBlank()) synchronized(pieces) { pieces += Piece(text, segment.pauseMs) }
            publish(draft = "")
        }
    }

    private suspend fun transcribe(engine: SpeechEngine, from: Int, to: Int, prompt: String, urgent: Boolean = true): String? {
        val samples = audio.copy(from, to)
        if (samples.isEmpty()) return ""
        val started = SystemClock.elapsedRealtime()
        val result = engine.transcribe(samples, 0, samples.size, language.code, prompt, settings.fastTranscription, urgent)
        timing("${samples.size / 16} ms of voice in ${SystemClock.elapsedRealtime() - started} ms")
        samples.fill(0f)
        result ?: return null
        if (result.language.isNotBlank()) _state.update { it.copy(language = result.language) }
        val clean = TranscriptCleaner.cleanSegment(result.text, trusted = engine.live)
        return if (mode == DictationMode.SECRET) clean else matcher.apply(clean)
    }

    private fun joined(list: List<Piece>): String {
        var text = ""
        var pause = 0
        for (p in list) {
            text = Quick.join(text, p.text, pause)
            pause = p.pauseMs
        }
        return text
    }

    private fun publish(draft: String) {
        val (settled, pause) = synchronized(pieces) { joined(pieces) to (pieces.lastOrNull()?.pauseMs ?: 0) }
        val full = if (draft.isBlank()) settled else Quick.join(settled, draft, pause)
        _state.update { it.copy(transcript = full, settled = settled.length.coerceAtMost(full.length), transcribing = false) }
    }

    /**
     * Whisper conditions on the prompt as if it were the preceding text: the user's vocabulary
     * teaches spelling and the tail of the transcript keeps sentences flowing across segments.
     */
    private fun whisperPrompt(engine: SpeechEngine): String {
        if (engine.live) return "" // Parakeet takes no prompt
        when (mode) {
            // Bias Whisper towards writing digits rather than words.
            DictationMode.CODE, DictationMode.CODE_ALNUM -> return "Código: 4 8 2 9 1 3. 7 0 5 5 1 2."
            DictationMode.ADDRESS -> return "fernando.godinho@gmail.com, www.exemplo.com.br"
            // No context at all for passwords: nothing about the user leaks into the decoder.
            DictationMode.SECRET -> return ""
            else -> Unit
        }
        val tail = synchronized(pieces) { joined(pieces) }.takeLast(180).let { t -> t.substring(t.indexOf(' ').coerceAtLeast(0)).trim() }
        val seed = if (language == DictationLanguage.PT || language == DictationLanguage.AUTO) "Olá, tudo bem? Esta é uma transcrição em português, com pontuação." else ""
        return listOf(vocabulary.take(30).joinToString(", "), tail.ifEmpty { seed }).filter { it.isNotEmpty() }.joinToString(". ")
    }

    // ---------------------------------------------------------------------------------------
    // Revision
    // ---------------------------------------------------------------------------------------

    /**
     * Revises complete stretches while the user is still talking. The most recent piece is always
     * left for later: the next words may correct it ("na segunda… não, na terça").
     */
    private suspend fun reviseWhileSpeaking(onProgress: (Revised) -> Unit) {
        val polisher = TextPolisher(engines)
        var done = Revised(0, "", false)
        while (recording) {
            kotlinx.coroutines.delay(150)
            val ready = synchronized(pieces) { pieces.subList(done.pieces, (pieces.size - 1).coerceAtLeast(done.pieces)).toList() }
            val text = joined(ready)
            if (Quick.words(text).size < BACKGROUND_WORDS || !text.trimEnd().last().let { it in ".!?…" }) continue
            val before = done.text
            val r = polisher.polish(written(text), style, vocabulary) { partial ->
                if (!recording && !skipPolishRequested) {
                    _state.update { if (it.phase.ordinal < DictationPhase.DONE.ordinal) it.copy(phase = DictationPhase.POLISHING, polished = glue(before, partial)) else it }
                }
            }
            done = Revised(done.pieces + ready.size, glue(done.text, r.text), done.usedModel || r.usedModel)
            onProgress(done)
            val covered = synchronized(pieces) { joined(pieces.take(done.pieces)).length }
            _state.update { if (it.phase == DictationPhase.LISTENING) it.copy(polished = done.text, polishedUpTo = covered) else it }
        }
    }

    /** Numbers, money, times, corrections and spoken punctuation, the way they are written. */
    private fun written(text: String): String {
        val portuguese = language == DictationLanguage.PT || language == DictationLanguage.AUTO && SpokenForms.foreignLanguage(text) == null
        return if (portuguese) SpokenForms.write(text, style) else text.trim()
    }

    /** Joins two revised stretches, starting a new paragraph when the current one is already long. */
    private fun glue(before: String, after: String): String {
        if (before.isBlank()) return after
        val paragraph = before.substringAfterLast("\n\n")
        return before + (if (Quick.words(paragraph).size >= PARAGRAPH_WORDS) "\n\n" else " ") + after
    }

    private suspend fun finishText(revise: Boolean, early: Revised?) {
        val raw = synchronized(pieces) { joined(pieces) }.trim()
        _state.update { it.copy(transcript = raw, settled = raw.length) }
        if (raw.isEmpty()) return done("", usedModel = false)
        if (mode != DictationMode.TEXT) {
            return done(
                when (mode) {
                    DictationMode.CODE -> SpokenText.code(raw, allowLetters = false)
                    DictationMode.CODE_ALNUM -> SpokenText.code(raw, allowLetters = true)
                    DictationMode.SECRET -> SpokenText.secret(raw)
                    DictationMode.ADDRESS -> SpokenText.address(raw)
                    else -> TranscriptCleaner.tidy(raw)
                },
                usedModel = false,
            )
        }
        val before = early?.text.orEmpty()
        val rest = written(synchronized(pieces) { joined(pieces.drop(early?.pieces ?: 0)) })
        if (!revise || skipPolishRequested) {
            // Without the AI the rules still write numbers, money, times and spoken punctuation.
            return done(TranscriptCleaner.basicPolish(written(raw)), usedModel = false)
        }
        if (rest.isEmpty()) return done(before, early?.usedModel == true)
        if (before.isEmpty() && Quick.isAlreadyClean(rest, style)) return done(rest, usedModel = false)

        _state.update { it.copy(phase = DictationPhase.POLISHING, polished = before) }
        var text: String? = null
        var usedModel = false
        coroutineScope {
            reviseJob = launch {
                val r = TextPolisher(engines).polish(rest, style, vocabulary) { partial ->
                    if (!skipPolishRequested) _state.update { it.copy(polished = glue(before, partial)) }
                }
                text = glue(before, r.text)
                usedModel = r.usedModel || early?.usedModel == true
            }
            reviseJob?.join()
        }
        if (cancelled) return
        done(text?.ifBlank { null } ?: glue(before, TranscriptCleaner.basicPolish(rest)), usedModel)
    }

    private fun done(text: String, usedModel: Boolean) {
        val wait = if (stoppedAt > 0) SystemClock.elapsedRealtime() - stoppedAt else 0
        _state.update { it.copy(phase = DictationPhase.DONE, polished = text, usedModel = usedModel, transcribing = false, waitMs = wait) }
        onFinished(_state.value)
    }

    private fun fail(message: String) {
        recording = false
        segments.close()
        if (cancelled) return
        _state.update { it.copy(phase = DictationPhase.ERROR, error = message, transcribing = false) }
    }

    companion object {
        private const val TAG = "DictationSession"
        const val LEVEL_HISTORY = 48
        private const val DRAFT_TICK_MS = 80L
        private const val BACKGROUND_WORDS = 30
        private const val PARAGRAPH_WORDS = 60
    }
}

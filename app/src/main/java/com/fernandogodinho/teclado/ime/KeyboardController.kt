package com.fernandogodinho.teclado.ime

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.fernandogodinho.teclado.TecladoApp
import com.fernandogodinho.teclado.core.PolishStyle
import com.fernandogodinho.teclado.core.OneHandedMode
import com.fernandogodinho.teclado.dictation.DictationMode
import com.fernandogodinho.teclado.dictation.DictationPhase
import com.fernandogodinho.teclado.dictation.DictationSession
import com.fernandogodinho.teclado.dictation.DictationUiState
import com.fernandogodinho.teclado.ime.layout.FieldKind
import com.fernandogodinho.teclado.ime.layout.KeyAction
import com.fernandogodinho.teclado.ime.layout.KeySpec
import com.fernandogodinho.teclado.ime.layout.LayoutMode
import com.fernandogodinho.teclado.engine.TextPolisher
import com.fernandogodinho.teclado.engine.TextTools
import com.fernandogodinho.teclado.engine.WritingTool
import com.fernandogodinho.teclado.ime.suggest.Dictionary
import com.fernandogodinho.teclado.ui.MainActivity
import com.fernandogodinho.teclado.ui.PermissionActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.BreakIterator

enum class ShiftState { OFF, ON, LOCKED }

enum class Panel { KEYBOARD, EMOJI, CLIPBOARD, DICTATION, TOOLS, SNIPPETS, PREVIEW }

data class PasteChip(val label: String, val text: String)

enum class EnterKind { NEWLINE, GO, SEARCH, SEND, NEXT, DONE, PREVIOUS }

data class Suggestion(val text: String, val verbatim: Boolean = false, val autoCorrect: Boolean = false)

enum class SmartKind { CALCULATOR, CONVERSION, SNIPPET, REMINDER, EMAIL_DOMAIN }

/** A one-tap action offered above the keys: a calculation, a conversion, a saved reply… */
data class SmartChip(val label: String, val kind: SmartKind, val key: String, val action: () -> Unit) {
    override fun equals(other: Any?) = other is SmartChip && other.key == key && other.label == label
    override fun hashCode() = key.hashCode() * 31 + label.hashCode()
}

/** A text revision applied by the AI, kept so it can be undone. */
data class Revision(val original: String, val revised: String)

/** Text inserted by the last dictation, so the user can swap between polished and original. */
data class InsertedDictation(val polished: String, val raw: String, val inserted: String, val showingOriginal: Boolean, val waitMs: Long = 0)

/** The result of an AI tool, shown for review before anything changes in the field. */
data class ToolResult(
    val tool: WritingTool,
    val original: String,
    val output: String,
    val replaceSelection: Boolean,
    val beforeLen: Int,
    val afterLen: Int,
    /** The AI is still writing [output]. */
    val writing: Boolean = false,
)

/** A dictation that finished when its field was no longer on screen, waiting to be inserted. */
data class PendingDictation(val state: DictationUiState, val at: Long)

/**
 * Keyboard state and all editing logic. The Compose UI only renders this state and forwards
 * key events; everything that touches the text field lives here.
 */
class KeyboardController(
    private val service: TecladoIme,
    private val app: TecladoApp,
    private val scope: CoroutineScope,
) {
    // ---------------------------------------------------------------------------------------
    // Observable UI state
    // ---------------------------------------------------------------------------------------
    var layoutMode by mutableStateOf(LayoutMode.LETTERS)
        private set
    var shift by mutableStateOf(ShiftState.OFF)
        private set
    var panel by mutableStateOf(Panel.KEYBOARD)
        private set
    var fieldKind by mutableStateOf(FieldKind.TEXT)
        private set
    /**
     * True in password fields and in fields that ask for no personalised learning (incognito
     * browser tabs, banking apps...). Nothing typed there is learned, suggested, recorded in the
     * clipboard history or shown in key previews.
     */
    var privateField by mutableStateOf(false)
        private set
    var privateReason by mutableStateOf(PrivateReason.NONE)
        private set
    /** Private mode switched on by the user with the toolbar button (kept until switched off). */
    private var manualPrivate = false
    /** Password fields: the keyboard window is also protected from screenshots and recording. */
    val secureField: Boolean get() = fieldKind == FieldKind.PASSWORD
    var enterKind by mutableStateOf(EnterKind.NEWLINE)
        private set
    var suggestions by mutableStateOf<List<Suggestion>>(emptyList())
        private set
    var dictation by mutableStateOf<DictationSession?>(null)
        private set
    var lastDictation by mutableStateOf<InsertedDictation?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var revising by mutableStateOf(false)
        private set
    var revisingLabel by mutableStateOf("Revisando o texto…")
        private set
    var pasteChip by mutableStateOf<PasteChip?>(null)
        private set
    private var dismissedPaste: String? = null
    /** Kept in memory only, for a while, until the user inserts or dismisses it. */
    var pendingDictation by mutableStateOf<PendingDictation?>(null)
        private set
    /** The field the current dictation belongs to. */
    private var dictationTarget: String? = null
    var lastRevision by mutableStateOf<Revision?>(null)
        private set
    private var revisionJob: Job? = null
    /** Calculator, conversions, saved replies and other local helpers for the text being typed. */
    var smartChips by mutableStateOf<List<SmartChip>>(emptyList())
        private set
    /** AI tool output waiting for the user's decision (replace, insert, copy or discard). */
    var toolResult by mutableStateOf<ToolResult?>(null)
        private set
    /** True while the trackpad extends a selection (second finger on the keyboard). */
    var trackpadSelecting by mutableStateOf(false)
        private set
    private var sensitiveWarned = mutableSetOf<com.fernandogodinho.teclado.ime.smart.SensitiveData.Kind>()
    private var pendingSensitiveSnippet: String? = null
    private var pendingSensitiveAt = 0L

    /** Toolbar buttons on screen. They give way to the suggestions while the user types. */
    var toolsOpen by mutableStateOf(true)
        private set
    fun toggleTools() { toolsOpen = !toolsOpen }
    /** In the preview of an AI tool: compare with the text as it was. */
    var showingOriginal by mutableStateOf(false)
        private set
    fun toggleOriginal() { showingOriginal = !showingOriginal }

    val clipboard = ClipboardHistory(service)

    private var dictionary: Dictionary? = null
    private var swipeDecoder: com.fernandogodinho.teclado.ime.suggest.SwipeDecoder? = null

    /** The last word written by swiping: its alternatives stay in the bar until the user moves on. */
    private data class SwipeInsert(val inserted: String, val prefix: String, val options: List<String>)
    private var lastSwipe: SwipeInsert? = null
    private var editorInfo: EditorInfo? = null
    /** Text around the cursor, remembered so that typing does not wait for the app. */
    private val field = Field { service.currentInputConnection }

    private val settings get() = app.settings.current

    // Typing state
    private val word = StringBuilder()
    private var resyncJob: Job? = null
    private var confirmJob: Job? = null
    private var suggestJob: Job? = null
    private var noticeJob: Job? = null
    /** The last automatic correction: backspace right after it brings back what was typed. */
    private data class Correction(val typed: String, val fixed: String, val tail: String)
    private var lastCorrection: Correction? = null
    /** Correction already worked out for the word being typed (computed with the suggestions). */
    @Volatile private var readyCorrection: Pair<String, String?>? = null
    private var autoSpace = false
    private var lastSpaceAt = 0L
    private var lastShiftTapAt = 0L
    private var backspaceRepeats = 0

    init {
        clipboard.onChange = { refreshPasteChip() }
        scope.launch(Dispatchers.Default) {
            val dict = runCatching { Dictionary.load(service) }.getOrNull() ?: return@launch
            dict.addUserWords(app.settings.current.vocabulary + app.learnedWords.words.value)
            dictionary = dict
            swipeDecoder = com.fernandogodinho.teclado.ime.suggest.SwipeDecoder(dict.swipeEntries())
                .also { it.setUserWords(dict.userWords(), SWIPE_USER_SCORE) }
        }
        scope.launch {
            app.learnedWords.words.collect { learned ->
                dictionary?.addUserWords(app.settings.current.vocabulary + learned)
                dictionary?.let { d -> swipeDecoder?.setUserWords(d.userWords(), SWIPE_USER_SCORE) }
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------------------------

    /**
     * A field got the focus. Only here is the cursor in [info] the real one: when the keyboard is hidden
     * and shown again on the same field, Android hands over this same, by then outdated, description.
     */
    fun onFieldFocused(info: EditorInfo) = field.start(info.initialSelStart, info.initialSelEnd)

    /** The keyboard is about to appear (or to continue) on the field described by [info]. */
    fun onStartInput(info: EditorInfo, restarting: Boolean = false) {
        // Some apps restart the input on every change; keep open panels when it is the same field.
        val sameField = restarting && editorInfo?.let { it.packageName == info.packageName && it.fieldId == info.fieldId } == true
        editorInfo = info
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        fieldKind = when {
            cls == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS) -> FieldKind.EMAIL
            cls == InputType.TYPE_CLASS_TEXT && variation == InputType.TYPE_TEXT_VARIATION_URI -> FieldKind.URL
            isPasswordField(info) -> FieldKind.PASSWORD
            else -> FieldKind.TEXT
        }
        layoutMode = when (cls) {
            InputType.TYPE_CLASS_NUMBER -> LayoutMode.NUMBERS
            InputType.TYPE_CLASS_PHONE -> LayoutMode.PHONE
            InputType.TYPE_CLASS_DATETIME -> LayoutMode.NUMBERS
            else -> LayoutMode.LETTERS
        }
        enterKind = enterKindFor(info)
        applyPrivacy(info)
        if (!sameField) {
            if (panel != Panel.DICTATION) panel = Panel.KEYBOARD
            // What the AI was writing belonged to the other field.
            revisionJob?.cancel()
            revising = false
            toolResult = null
            lastRevision = null
            toolsOpen = true
        }
        shift = ShiftState.OFF
        lastCorrection = null
        autoSpace = false
        if (pendingDictation?.let { SystemClock.elapsedRealtime() - it.at > PENDING_MS } == true) pendingDictation = null
        if (dictation == null) lastDictation = null
        sensitiveWarned.clear()
        pendingSensitiveSnippet = null
        resyncWord()
        updateAutoCaps()
        refreshPasteChip()
        deliverComposerText(info)
    }

    /** Decides whether this field is private: passwords, incognito tabs, privacy apps or the user's toggle. */
    private fun applyPrivacy(info: EditorInfo) {
        privateReason = when {
            fieldKind == FieldKind.PASSWORD -> PrivateReason.PASSWORD
            (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0 -> PrivateReason.INCOGNITO
            settings.autoPrivateApps && PrivacyApps.matches(info.packageName) -> PrivateReason.PRIVACY_APP
            manualPrivate -> PrivateReason.MANUAL
            else -> PrivateReason.NONE
        }
        privateField = privateReason != PrivateReason.NONE
        clipboard.paused = privateField
        field.remember = !privateField
        if (privateField) pasteChip = pasteChip?.takeIf { codeLikeField() }
    }

    /** Toolbar button: private mode on/off, like the incognito switch of other keyboards. */
    fun togglePrivateMode() {
        val automatic = privateReason == PrivateReason.PASSWORD || privateReason == PrivateReason.INCOGNITO ||
            privateReason == PrivateReason.PRIVACY_APP
        if (automatic && !manualPrivate) {
            showNotice("Modo privado automático: ${privateReason.label.lowercase()}")
            return
        }
        manualPrivate = !manualPrivate
        editorInfo?.let { applyPrivacy(it) }
        showNotice(
            if (manualPrivate) "Modo privado ligado: nada do que você digitar será aprendido ou guardado"
            else "Modo privado desligado",
        )
    }

    fun onFinishInput() {
        word.clear()
        field.forget()
        suggestions = emptyList()
        suggestJob?.cancel()
        resyncJob?.cancel()
        confirmJob?.cancel()
    }

    fun onUpdateSelection(newSelStart: Int, newSelEnd: Int) {
        // Confirmations of our own edits, even when they arrive late, change nothing.
        if (!field.onSelection(newSelStart, newSelEnd)) return
        resyncJob?.cancel()
        resyncJob = scope.launch {
            delay(45)
            if (field.hasSelection) {
                word.clear()
                publishSuggestions()
                return@launch
            }
            resyncWord()
            updateAutoCaps()
        }
    }

    /** Some apps refuse or rewrite what is typed (length limits, phone masks): notice it and catch up. */
    private fun watchEdit() {
        confirmJob?.cancel()
        confirmJob = scope.launch {
            delay(320)
            if (field.checkUnconfirmed()) resyncWord()
        }
    }

    fun onWindowHidden() {
        val session = dictation
        when (session?.state?.value?.phase) {
            // Closing the keyboard (a call, the back gesture…) must not throw away what was said:
            // the microphone stops and the text waits on the keyboard, one tap away.
            DictationPhase.LISTENING, DictationPhase.STARTING -> if (session.mode == DictationMode.TEXT) session.finish() else cancelDictation()
            DictationPhase.DONE -> if (session.mode == DictationMode.TEXT) keepForLater(session.state.value) else cancelDictation()
            DictationPhase.ERROR -> cancelDictation()
            else -> Unit
        }
        if (panel == Panel.EMOJI || panel == Panel.CLIPBOARD) panel = Panel.KEYBOARD
    }

    // ---------------------------------------------------------------------------------------
    // Keys
    // ---------------------------------------------------------------------------------------

    fun onKey(key: KeySpec) = onAction(key.action)

    fun onAction(action: KeyAction) {
        when (action) {
            is KeyAction.Text -> commitCharacter(action.text)
            KeyAction.Space -> onSpace()
            KeyAction.Backspace -> onBackspace(repeat = false)
            KeyAction.Enter -> onEnter()
            KeyAction.Shift -> onShift()
            KeyAction.ToSymbols -> { layoutMode = LayoutMode.SYMBOLS; shift = ShiftState.OFF }
            KeyAction.ToMoreSymbols -> layoutMode = LayoutMode.MORE_SYMBOLS
            KeyAction.ToLetters -> { layoutMode = LayoutMode.LETTERS; updateAutoCaps() }
            KeyAction.Emoji -> showPanel(Panel.EMOJI)
            KeyAction.Mic -> startDictation()
        }
    }

    /** Text chosen from a long-press popup, the emoji panel or the clipboard. */
    fun commitText(text: String, fromPopup: Boolean = false) {
        if (fromPopup && text.length == 1) commitCharacter(text) else commitRaw(text)
    }

    fun displayLabel(key: KeySpec): String {
        if (!key.isCharacter || layoutMode != LayoutMode.LETTERS) return key.label
        return if (shift != ShiftState.OFF) key.label.uppercase() else key.label
    }

    fun displayAlternate(text: String): String =
        if (shift != ShiftState.OFF && layoutMode == LayoutMode.LETTERS) text.uppercase() else text

    /** The user is typing: offers about earlier text leave the toolbar. */
    private fun onTyping() {
        if (settings.suggestions && !secureField) toolsOpen = false
        lastDictation = null
        lastRevision = null
    }

    private fun commitCharacter(raw: String) {
        if (!field.connected) return
        onTyping()
        val text = if (shift != ShiftState.OFF && layoutMode == LayoutMode.LETTERS) raw.uppercase() else raw
        val single = text.singleOrNull()
        val isWordChar = single != null && (single.isLetterOrDigit() || single == '\'' || single == '-')
        var correction: Correction? = null
        when {
            isWordChar -> {
                field.commit(text)
                word.append(text)
                autoSpace = false
            }
            // "palavra |" + "," -> "palavra, |"
            autoSpace && single != null && single in SMART_PUNCTUATION && field.before(1) == " " -> {
                field.edit(1, "$text ")
                word.clear()
            }
            else -> {
                val typed = word.toString()
                val fixed = if (single != null && single in ENDS_WORD) correctionFor(typed) else null
                if (fixed != null) {
                    field.edit(typed.length, fixed + text)
                    correction = Correction(typed, fixed, text)
                } else {
                    field.commit(text)
                }
                word.clear()
                autoSpace = false
            }
        }
        lastCorrection = correction
        if (shift == ShiftState.ON) shift = ShiftState.OFF
        if (!isWordChar) updateAutoCaps()
        publishSuggestions()
        watchEdit()
    }

    /** The automatic correction for a finished word, or null when it should be left as typed. */
    private fun correctionFor(typed: String): String? {
        if (typed.isEmpty() || layoutMode != LayoutMode.LETTERS || !autoCorrectAllowed() || typed.any { it.isDigit() }) return null
        // Parts of addresses, handles and file names are not words: "@fulano", "exemplo.com".
        field.before(typed.length + 1)?.takeIf { it.length > typed.length }?.first()?.let { if (it in "@#./_\\:") return null }
        val ready = readyCorrection
        val fixed = if (ready != null && ready.first == typed) ready.second else dictionary?.autoCorrection(typed)?.let { matchCase(it, typed) }
        return fixed?.takeIf { it != typed }
    }

    private fun commitRaw(text: String) {
        if (!field.connected) return
        checkSensitive(text)
        field.commit(text)
        word.clear()
        autoSpace = false
        lastCorrection = null
        publishSuggestions()
        updateAutoCaps()
        watchEdit()
    }

    private fun onSpace() {
        if (!field.connected) return
        val now = SystemClock.uptimeMillis()
        val typed = word.toString()
        val quickSecond = now - lastSpaceAt < 450
        lastSpaceAt = now

        if (settings.doubleSpacePeriod && quickSecond && typed.isEmpty() && fieldKind == FieldKind.TEXT) {
            val before = field.before(2).orEmpty()
            if (before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()) {
                field.edit(1, ". ")
                lastSpaceAt = 0
                autoSpace = true
                updateAutoCaps()
                publishSuggestions()
                watchEdit()
                return
            }
        }
        // The space after a suggestion or a swiped word is already there.
        if (autoSpace && typed.isEmpty() && field.before(1) == " ") {
            autoSpace = false
            return
        }

        val fixed = correctionFor(typed)
        if (fixed != null) {
            field.edit(typed.length, "$fixed ")
            lastCorrection = Correction(typed, fixed, " ")
        } else {
            field.commit(" ")
            lastCorrection = null
        }
        word.clear()
        autoSpace = false
        if (layoutMode == LayoutMode.SYMBOLS || layoutMode == LayoutMode.MORE_SYMBOLS) layoutMode = LayoutMode.LETTERS
        checkSensitive(field.before(40).orEmpty())
        publishSuggestions()
        updateAutoCaps()
        watchEdit()
    }

    fun onBackspace(repeat: Boolean) {
        if (!field.connected) return
        if (!repeat) backspaceRepeats = 0 else backspaceRepeats++

        // Right after a swipe, backspace removes the whole word (as on the big keyboards).
        lastSwipe?.let { ls ->
            lastSwipe = null
            if (!repeat && field.before(ls.inserted.length) == ls.inserted) {
                autoSpace = false
                deleteAndRefresh(ls.inserted.length)
                return
            }
        }
        lastCorrection?.let { c ->
            lastCorrection = null
            val written = c.fixed + c.tail
            if (field.before(written.length) == written) {
                // "não " goes back to "nao", "não." to "nao.".
                val back = if (c.tail == " ") c.typed else c.typed + c.tail
                field.edit(written.length, back)
                word.clear()
                if (c.tail == " ") word.append(c.typed)
                learn(c.typed) // the user rejected the correction: remember the word
                publishSuggestions()
                watchEdit()
                return
            }
        }
        autoSpace = false

        if (field.hasSelection || field.cursor < 0 && field.selected().isNotEmpty()) {
            field.commit("")
            resyncWord()
            updateAutoCaps()
            return
        }
        val before = field.before(64)
        if (before.isNullOrEmpty()) {
            // Nothing to delete in our view: let the app handle it (e.g. deleting a contact chip).
            field.outside { sendKey(it, KeyEvent.KEYCODE_DEL) }
            return
        }
        // Long presses accelerate to deleting whole words.
        deleteAndRefresh(if (backspaceRepeats > 18) lastWordLength(before) else lastGraphemeLength(before))
    }

    private fun deleteAndRefresh(count: Int) {
        field.delete(count)
        if (word.length >= count) {
            word.setLength(word.length - count)
            if (word.isEmpty()) resyncWord() else publishSuggestions()
        } else {
            resyncWord()
        }
        updateAutoCaps()
        watchEdit()
    }

    /** The last word and the spaces after it. */
    private fun lastWordLength(before: String): Int {
        val start = before.trimEnd().lastIndexOfAny(charArrayOf(' ', '\n')) + 1
        return (before.length - start).coerceAtLeast(1)
    }

    private fun sendKey(ic: InputConnection, code: Int, meta: Int = 0) {
        val t = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0, meta))
    }

    private fun onEnter() {
        if (!field.connected) return
        val action = editorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        lastCorrection = null
        autoSpace = false
        if (enterKind != EnterKind.NEWLINE && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            word.clear()
            field.outside { it.performEditorAction(action) }
        } else {
            val typed = word.toString()
            val fixed = correctionFor(typed)
            if (fixed != null) {
                field.edit(typed.length, fixed + "\n")
                lastCorrection = Correction(typed, fixed, "\n")
            } else {
                field.commit("\n")
            }
            word.clear()
            watchEdit()
        }
        publishSuggestions()
        updateAutoCaps()
    }

    private fun onShift() {
        val now = SystemClock.uptimeMillis()
        shift = when (shift) {
            ShiftState.OFF -> ShiftState.ON
            ShiftState.ON -> if (now - lastShiftTapAt < 350) ShiftState.LOCKED else ShiftState.OFF
            ShiftState.LOCKED -> ShiftState.OFF
        }
        lastShiftTapAt = now
    }

    /**
     * Moves the cursor [chars] characters. Never moves past the ends of the text: an arrow key
     * pressed at the edge would make the app move the focus to another field.
     */
    fun moveCursor(chars: Int) {
        if (chars == 0) return
        val wanted = kotlin.math.abs(chars)
        val room = if (chars < 0) field.before(wanted)?.length ?: wanted else field.after(wanted).length
        val steps = minOf(wanted, room)
        if (steps == 0) return
        val code = if (chars < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        field.outside { ic -> repeat(steps) { sendArrow(ic, code) } }
        lastCorrection = null
        autoSpace = false
    }

    /** True when the field has several lines, so the trackpad can also move up and down. */
    val multiLineField: Boolean
        get() = (editorInfo?.inputType ?: 0) and android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0

    /** Moves the cursor [lines] lines up (negative) or down, only in multi-line fields. */
    fun moveCursorLines(lines: Int) {
        if (lines == 0 || !multiLineField) return
        repeat(kotlin.math.abs(lines)) {
            // At the very start/end an arrow would move the focus out of the field instead.
            val edge = if (lines < 0) field.before(1) else field.after(1)
            if (edge.isNullOrEmpty()) return@repeat
            field.outside { sendArrow(it, if (lines < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN) }
        }
        lastCorrection = null
        autoSpace = false
    }

    private fun sendArrow(ic: InputConnection, code: Int) {
        // With the second finger down, Shift+arrow extends the selection (like a hardware keyboard).
        sendKey(ic, code, if (trackpadSelecting) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0)
    }

    /** A second finger on the trackpad starts (or stops) selecting text. */
    fun toggleTrackpadSelection() {
        if (!trackpadActive) return
        trackpadSelecting = !trackpadSelecting
    }

    /** Called when the space bar trackpad starts/ends (pending word state no longer applies). */
    fun onTrackpad(active: Boolean) {
        trackpadActive = active
        if (!active) trackpadSelecting = false
        if (active) {
            word.clear()
            suggestions = emptyList()
        } else {
            publishSuggestions()
        }
    }

    /** While true the keyboard shows blank keys: the whole surface is a trackpad. */
    var trackpadActive by mutableStateOf(false)
        private set

    fun showInputMethodPicker() {
        val imm = service.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
        imm?.showInputMethodPicker()
    }

    fun showPanel(p: Panel) {
        panel = p
    }

    fun openApp(route: String? = null) {
        val intent = Intent(service, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (route != null) intent.putExtra(MainActivity.EXTRA_ROUTE, route)
        service.startActivity(intent)
    }

    // ---------------------------------------------------------------------------------------
    // Suggestions
    // ---------------------------------------------------------------------------------------

    fun pickSuggestion(s: Suggestion) {
        if (!field.connected) return
        lastSwipe?.let { ls ->
            if (s.text in ls.options && field.before(ls.inserted.length) == ls.inserted) {
                val replacement = ls.prefix + s.text + " "
                field.edit(ls.inserted.length, replacement)
                val swapped = ls.copy(inserted = replacement, options = listOf(s.text) + (ls.options - s.text))
                lastSwipe = swapped
                autoSpace = true
                suggestions = swipeAlternatives(swapped)
                return
            }
        }
        // Addresses have no spaces.
        val space = if (fieldKind == FieldKind.EMAIL || fieldKind == FieldKind.URL) "" else " "
        field.edit(word.length, s.text + space)
        if (s.verbatim && dictionary?.isWord(s.text) != true) learn(s.text)
        word.clear()
        if (space.isEmpty()) word.append(s.text)
        autoSpace = space.isNotEmpty()
        lastCorrection = null
        if (shift == ShiftState.ON) shift = ShiftState.OFF
        publishSuggestions()
        updateAutoCaps()
        watchEdit()
    }

    /** Long press on a suggestion: the keyboard stops offering a word it learned from the user. */
    fun forgetWord(word: String) {
        if (app.learnedWords.words.value.none { it.equals(word, ignoreCase = true) }) return
        app.learnedWords.words.value.filter { it.equals(word, ignoreCase = true) }.forEach { app.learnedWords.remove(it) }
        suggestions = suggestions.filterNot { it.text.equals(word, ignoreCase = true) }
        showNotice("“$word” não será mais sugerida")
    }

    /** Remembers a word typed by the user, never in private fields and never digits-only tokens. */
    private fun learn(word: String) {
        if (privateField || !settings.learnWords) return
        if (word.any { it.isDigit() } || word.length > 30) return
        app.learnedWords.add(word)
    }

    private fun publishSuggestions() {
        refreshSmartChips()
        suggestJob?.cancel()
        lastSwipe?.let { ls ->
            if (word.isEmpty() && field.before(ls.inserted.length) == ls.inserted) {
                suggestions = swipeAlternatives(ls)
                return
            }
            lastSwipe = null
        }
        val typed = word.toString()
        if (typed.isNotEmpty()) pasteChip = null
        if (typed.isEmpty() || !settings.suggestions || secureField || layoutMode != LayoutMode.LETTERS) {
            if (suggestions.isNotEmpty()) suggestions = emptyList()
            return
        }
        val dict = dictionary ?: run {
            suggestions = listOf(Suggestion(typed, verbatim = true))
            return
        }
        val auto = autoCorrectAllowed()
        suggestJob = scope.launch {
            val result = withContext(Dispatchers.Default) {
                val correction = if (auto) dict.autoCorrection(typed)?.let { matchCase(it, typed) } else null
                if (auto) readyCorrection = typed to correction
                val candidates = dict.candidates(typed, 4).map { matchCase(it.word, typed) }
                buildSuggestions(typed, correction, candidates)
            }
            suggestions = result
        }
    }

    private fun buildSuggestions(typed: String, correction: String?, candidates: List<String>): List<Suggestion> {
        val list = mutableListOf<Suggestion>()
        val rest = candidates.filter { it != typed && it != correction }
        val center = correction ?: rest.firstOrNull()
        list += Suggestion(typed, verbatim = true)
        if (center != null) list += Suggestion(center, autoCorrect = correction != null)
        rest.filter { it != center }.firstOrNull()?.let { list += Suggestion(it) }
        return list
    }

    private fun autoCorrectAllowed(): Boolean {
        val type = editorInfo?.inputType ?: 0
        val noSuggestions = type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0
        return settings.autoCorrect && fieldKind == FieldKind.TEXT && !noSuggestions &&
            enterKind != EnterKind.SEARCH && enterKind != EnterKind.GO
    }

    private fun matchCase(word: String, typed: String): String = when {
        typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> word.uppercase()
        typed.firstOrNull()?.isUpperCase() == true -> word.replaceFirstChar { it.uppercaseChar() }
        else -> word
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    private fun resyncWord() {
        val before = field.before(48).orEmpty()
        word.clear()
        var i = before.length
        while (i > 0) {
            val c = before[i - 1]
            if (c.isLetterOrDigit() || c == '\'' || c == '-') i-- else break
        }
        word.append(before, i, before.length)
        publishSuggestions()
    }

    fun updateAutoCaps() {
        if (!settings.autoCapitalize || layoutMode != LayoutMode.LETTERS || shift == ShiftState.LOCKED) return
        val info = editorInfo ?: return
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        if (cls != InputType.TYPE_CLASS_TEXT || fieldKind != FieldKind.TEXT) {
            if (shift == ShiftState.ON) shift = ShiftState.OFF
            return
        }
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        val searchLike = enterKind == EnterKind.SEARCH || enterKind == EnterKind.GO
        val before = field.before(64) ?: return
        val wantsCaps = if (variation in SENTENCE_VARIATIONS && !searchLike) {
            sentenceStart(before)
        } else {
            TextUtils.getCapsMode(before, before.length, info.inputType) != 0
        }
        shift = if (wantsCaps) ShiftState.ON else ShiftState.OFF
    }

    private fun sentenceStart(before: String): Boolean {
        val trimmed = before.trimEnd(' ', ' ')
        if (trimmed.isEmpty()) return true
        if (trimmed.length < before.length || before.endsWith("\n")) {
            val last = trimmed.last()
            return last == '.' || last == '!' || last == '?' || last == '\n' || last == '…'
        }
        return false
    }

    private val graphemes = BreakIterator.getCharacterInstance()

    private fun lastGraphemeLength(text: String): Int {
        graphemes.setText(text)
        val end = graphemes.last()
        val start = graphemes.previous()
        return if (start == BreakIterator.DONE) 1 else (end - start).coerceAtLeast(1)
    }

    private fun isPasswordField(info: EditorInfo): Boolean {
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        return (cls == InputType.TYPE_CLASS_TEXT && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)) ||
            (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
    }

    private fun enterKindFor(info: EditorInfo): EnterKind {
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return EnterKind.NEWLINE
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> EnterKind.GO
            EditorInfo.IME_ACTION_SEARCH -> EnterKind.SEARCH
            EditorInfo.IME_ACTION_SEND -> EnterKind.SEND
            EditorInfo.IME_ACTION_NEXT -> EnterKind.NEXT
            EditorInfo.IME_ACTION_DONE -> EnterKind.DONE
            EditorInfo.IME_ACTION_PREVIOUS -> EnterKind.PREVIOUS
            else -> EnterKind.NEWLINE
        }
    }

    private fun showNotice(message: String) {
        notice = message
        noticeJob?.cancel()
        noticeJob = scope.launch {
            delay(3500)
            notice = null
        }
    }

    // ---------------------------------------------------------------------------------------
    // AI writing tools (everything runs on the device)
    // ---------------------------------------------------------------------------------------

    fun hideKeyboard() {
        service.requestHideSelf(0)
    }

    /** Opens the writing tools for the selected text, or for the whole field. */
    fun openWritingTools() {
        if (secureField) {
            showNotice("As ferramentas de IA ficam desligadas em campos de senha")
            return
        }
        if (app.engines.selectedTextModel() == null) {
            showNotice("Baixe um modelo de texto no app do teclado para usar a IA")
            openApp(MainActivity.ROUTE_MODELS)
            return
        }
        // Start loading the model while the user picks a tool.
        app.appScope.launch { runCatching { app.engines.text() } }
        panel = Panel.TOOLS
    }

    /** Short description of what the tools will change, for the panel header. */
    fun toolTarget(): String {
        val selected = if (field.hasSelection || field.cursor < 0) field.selected() else ""
        return if (selected.isNotBlank()) "Trecho selecionado · ${selected.length} caracteres" else "Todo o texto do campo"
    }

    fun reviseText() = runTool(WritingTool.REVISE)

    /** Applies [tool] (or a spoken [instruction]) to the selection or the whole field. */
    fun runTool(tool: WritingTool, instruction: String? = null) {
        panel = Panel.KEYBOARD
        if (!field.connected || secureField) return
        val selected = field.selected()
        val replaceSelection = selected.isNotBlank()
        val before = if (replaceSelection) "" else field.before(MAX_REVISION_CHARS).orEmpty()
        val after = if (replaceSelection) "" else field.after(MAX_REVISION_CHARS)
        val target = if (replaceSelection) selected else before + after
        val copied = if (tool.usesCopiedMessage) clipboard.recent()?.text?.takeIf { it.isNotBlank() } else null
        if (tool.usesCopiedMessage && copied == null) {
            showNotice("Copie primeiro a mensagem recebida (toque e segure nela e escolha Copiar)")
            return
        }
        if (target.isBlank() && tool != WritingTool.REPLY) {
            showNotice("Escreva ou selecione um texto primeiro")
            return
        }
        if (target.length >= MAX_REVISION_CHARS) {
            showNotice("Texto muito longo: selecione o trecho que deseja alterar")
            return
        }
        val style = settings.polishStyle.takeIf { it != PolishStyle.OFF } ?: PolishStyle.FORMAL
        revising = true
        revisingLabel = tool.progressLabel
        lastRevision = null
        revisionJob?.cancel()
        // The preview opens right away and fills in as the AI writes. Nothing changes in the field
        // until the user decides.
        showingOriginal = false
        toolResult = ToolResult(tool, target, "", replaceSelection, before.length, after.length, writing = true)
        panel = Panel.PREVIEW
        revisionJob = scope.launch {
            val show: (String) -> Unit = { partial -> toolResult?.let { if (it.writing) toolResult = it.copy(output = partial) } }
            val result = withContext(Dispatchers.Default) {
                app.engines.beginWork()
                try {
                    if (tool == WritingTool.REVISE) {
                        TextPolisher(app.engines).polish(target, style, settings.vocabulary, show).takeIf { it.usedModel || it.text != target }?.text
                    } else {
                        TextTools(app.engines).apply(tool, target, instruction, copied, show)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                } finally {
                    app.engines.endWork()
                }
            }
            revising = false
            if (result.isNullOrBlank()) {
                closeToolResult()
                showNotice(if (tool == WritingTool.REVISE) "O texto já está certo" else "Não foi possível concluir agora. Tente de novo.")
                return@launch
            }
            toolResult = toolResult?.copy(output = result, writing = false)
        }
    }

    /** Replaces the original text with the tool's output (after checking it did not change). */
    fun applyToolResult() {
        val r = toolResult?.takeIf { !it.writing } ?: return
        val same = if (r.replaceSelection) {
            field.selected() == r.original
        } else {
            val before = field.before(MAX_REVISION_CHARS).orEmpty()
            before.length == r.beforeLen && before + field.after(MAX_REVISION_CHARS) == r.original
        }
        if (!same) {
            showNotice("O texto mudou enquanto a IA trabalhava")
            return
        }
        field.outside { conn ->
            conn.beginBatchEdit()
            if (!r.replaceSelection) conn.deleteSurroundingText(r.beforeLen, r.afterLen)
            conn.commitText(r.output, 1)
            conn.endBatchEdit()
        }
        closeToolResult()
        lastRevision = Revision(r.original, r.output)
    }

    /** Inserts the output after the text (keeps the original). */
    fun insertToolResult() {
        val r = toolResult?.takeIf { !it.writing } ?: return
        if (r.replaceSelection || r.afterLen > 0) {
            // Go to the end of the original first, so that it stays intact. Arrow keys would arrive
            // after the text and split the original in two: the position is set directly.
            field.outside { conn ->
                val end = conn.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)?.let { it.startOffset + it.selectionEnd } ?: field.cursor
                if (end >= 0) (end + if (r.replaceSelection) 0 else r.afterLen).let { conn.setSelection(it, it) }
            }
        }
        val before = field.before(2).orEmpty()
        val sep = when {
            before.isEmpty() || before.endsWith("\n\n") -> ""
            before.endsWith("\n") -> "\n"
            else -> "\n\n"
        }
        field.commit(sep + r.output)
        closeToolResult()
    }

    /** Puts the output on the clipboard. */
    fun copyToolResult() {
        val r = toolResult?.takeIf { !it.writing } ?: return
        val cm = service.getSystemService(android.content.ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(android.content.ClipData.newPlainText(r.tool.label, r.output))
        showNotice("Copiado")
        closeToolResult()
    }

    /** Replaces the selected word with one of the synonyms. */
    fun replaceWith(text: String) {
        val r = toolResult ?: return
        if (r.replaceSelection && field.selected() == r.original) {
            field.commit(text)
        } else {
            showNotice("Selecione de novo a palavra a substituir")
        }
        closeToolResult()
    }

    fun closeToolResult() {
        toolResult = null
        panel = Panel.KEYBOARD
        resyncWord()
        updateAutoCaps()
    }

    /** Dictate an instruction ("transforme em um e-mail para o meu chefe") for the selected text. */
    fun startVoiceInstruction() {
        startDictation(forcedMode = DictationMode.INSTRUCTION)
    }

    fun cancelRevision() {
        revisionJob?.cancel()
        revising = false
        if (toolResult?.writing == true) closeToolResult()
    }

    fun undoRevision() {
        val rev = lastRevision ?: return
        lastRevision = null
        if (field.before(rev.revised.length) != rev.revised) {
            showNotice("O texto foi alterado; não é possível desfazer")
            return
        }
        field.edit(rev.revised.length, rev.original)
        resyncWord()
        updateAutoCaps()
    }

    fun dismissRevision() {
        lastRevision = null
    }

    // ---------------------------------------------------------------------------------------
    // Smart paste and quick editing
    // ---------------------------------------------------------------------------------------

    /** Offers what was just copied (or the code inside it) as a one-tap paste. */
    fun refreshPasteChip() {
        val clip = clipboard.recent()
        pasteChip = when {
            !settings.smartPaste || clip == null || clip.text == dismissedPaste -> null
            codeLikeField() -> OTP_REGEX.find(clip.text)?.value?.let { PasteChip("Colar código $it", it) }
            privateField -> null
            else -> PasteChip("Colar “${clip.text.replace('\n', ' ').take(28)}${if (clip.text.length > 28) "…" else ""}”", clip.text)
        }
    }

    fun pastePasteChip() {
        val chip = pasteChip ?: return
        commitRaw(chip.text)
        dismissedPaste = clipboard.recent()?.text
        pasteChip = null
    }

    fun dismissPasteChip() {
        dismissedPaste = clipboard.recent()?.text
        pasteChip = null
    }

    /** Deletes the word before the cursor (backspace swipe). */
    fun deleteWordBefore() {
        val before = field.before(64).orEmpty()
        if (before.isEmpty()) return
        lastCorrection = null
        autoSpace = false
        deleteAndRefresh(lastWordLength(before))
    }

    fun toggleOneHanded() {
        app.settings.setOneHanded(if (settings.oneHanded == OneHandedMode.OFF) OneHandedMode.RIGHT else OneHandedMode.OFF)
    }

    fun switchOneHandedSide() {
        app.settings.setOneHanded(if (settings.oneHanded == OneHandedMode.LEFT) OneHandedMode.RIGHT else OneHandedMode.LEFT)
    }

    private fun codeLikeField(): Boolean {
        val info = editorInfo ?: return false
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        return cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || looksLikeCodeField(info)
    }

    private fun looksLikeCodeField(info: EditorInfo): Boolean {
        val hint = listOfNotNull(info.hintText, info.label, info.fieldName).joinToString(" ").lowercase()
        if (hint.isBlank()) return false
        return CODE_HINTS.any { it in hint }
    }

    // ---------------------------------------------------------------------------------------
    // Dictation
    // ---------------------------------------------------------------------------------------

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(service, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** The kind of text the focused field expects. */
    private fun dictationModeForField(): DictationMode {
        val info = editorInfo ?: return DictationMode.TEXT
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        return when {
            fieldKind == FieldKind.PASSWORD -> if (cls == InputType.TYPE_CLASS_NUMBER) DictationMode.CODE else DictationMode.SECRET
            cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME -> DictationMode.CODE
            looksLikeCodeField(info) -> DictationMode.CODE_ALNUM
            fieldKind == FieldKind.EMAIL || fieldKind == FieldKind.URL -> DictationMode.ADDRESS
            else -> DictationMode.TEXT
        }
    }

    /** Adapts the tone to the app when the user enabled it (messages vs. e-mail). */
    private fun effectiveStyle(): PolishStyle {
        val s = settings
        if (!s.adaptToneToApp || s.polishStyle == PolishStyle.OFF) return s.polishStyle
        val pkg = editorInfo?.packageName ?: return s.polishStyle
        return when {
            MESSAGING_APPS.any { pkg.startsWith(it) } -> PolishStyle.MESSAGE
            EMAIL_APPS.any { pkg.startsWith(it) } -> PolishStyle.FORMAL
            else -> s.polishStyle
        }
    }

    fun startDictation(forcedMode: DictationMode? = null) {
        if (dictation != null) return
        if (!hasMicPermission()) {
            service.startActivity(
                Intent(service, PermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        if (app.engines.selectedSpeechModel() == null) {
            showNotice("Baixe um modelo de voz no app do teclado para ditar")
            openApp(MainActivity.ROUTE_MODELS)
            return
        }
        val s = settings
        val mode = forcedMode ?: dictationModeForField()
        val session = DictationSession(
            app = app,
            scope = app.appScope,
            style = if (mode == DictationMode.TEXT) effectiveStyle() else PolishStyle.OFF,
            language = s.language,
            mode = mode,
            // Passwords never see the personal vocabulary or any other context.
            vocabulary = if (mode == DictationMode.SECRET) emptyList() else s.vocabulary.toList(),
            onFinished = { state -> scope.launch { onDictationFinished(state) } },
        )
        lastDictation = null
        pasteChip = null
        dictationTarget = fieldKey()
        dictation = session
        panel = Panel.DICTATION
        session.start()
    }

    @androidx.annotation.VisibleForTesting
    internal fun showSmartPreview(chips: List<SmartChip> = emptyList(), result: ToolResult? = null) {
        smartChips = chips
        toolResult = result
        if (result != null) panel = Panel.PREVIEW
    }

    @androidx.annotation.VisibleForTesting
    internal fun showPreview(session: DictationSession?, suggestions: List<Suggestion> = emptyList(), shift: ShiftState = ShiftState.OFF) {
        dictation = session
        panel = if (session != null) Panel.DICTATION else Panel.KEYBOARD
        this.suggestions = suggestions
        toolsOpen = suggestions.isEmpty()
        this.shift = shift
    }

    fun finishDictation() {
        dictation?.finish()
    }

    fun cancelDictation() {
        dictation?.cancel()
        endDictation()
        updateAutoCaps()
    }

    private fun endDictation() {
        dictation = null
        panel = Panel.KEYBOARD
    }

    private fun fieldKey(): String? = editorInfo?.let { "${it.packageName}/${it.fieldId}/${it.inputType}" }

    /** True while the field where the dictation started is still the one on screen. */
    private fun atDictationTarget(): Boolean = service.isInputViewShown && field.connected && fieldKey() == dictationTarget

    private fun keepForLater(state: DictationUiState) {
        endDictation()
        // A second dictation left behind joins the first: nothing that was said is thrown away.
        val waiting = pendingDictation?.state
        val all = if (waiting == null) state else state.copy(
            polished = waiting.finalText.trim() + "\n\n" + state.finalText.trim(),
            transcript = waiting.transcript.trim() + "\n\n" + state.transcript.trim(),
        )
        pendingDictation = PendingDictation(all, SystemClock.elapsedRealtime())
    }

    /** Inserts, where the cursor is now, a dictation that finished while its field was away. */
    fun insertPendingDictation() {
        val p = pendingDictation ?: return
        pendingDictation = null
        insertDictation(p.state)
    }

    fun dismissPendingDictation() {
        pendingDictation = null
    }

    private fun onDictationFinished(state: DictationUiState) {
        val session = dictation ?: return
        val text = state.finalText.trim()
        if (text.isEmpty()) {
            endDictation()
            showNotice("Não ouvi nada. Tente falar mais perto do microfone.")
            return
        }
        val here = atDictationTarget()
        when {
            session.mode == DictationMode.INSTRUCTION -> {
                endDictation()
                if (!here) return
                // "Me lembre amanhã às 8h de ligar para o banco": a reminder, not a text edit.
                val reminder = com.fernandogodinho.teclado.ime.smart.Reminders.parse(text)
                if (reminder != null) {
                    smartChips = listOf(SmartChip("⏰ ${reminder.summary}", SmartKind.REMINDER, "reminder-voice") { confirmReminder(reminder, 0) })
                } else {
                    runTool(WritingTool.CUSTOM, instruction = text)
                }
            }
            // The user went somewhere else meanwhile: never write into a field they did not choose.
            !here -> if (session.mode == DictationMode.TEXT) keepForLater(state) else endDictation()
            // Passwords are always confirmed on screen (masked) before they go into the field.
            session.mode == DictationMode.SECRET || fieldKind == FieldKind.PASSWORD -> panel = Panel.DICTATION
            session.mode != DictationMode.TEXT || settings.autoInsert -> insertDictation(state)
            else -> panel = Panel.DICTATION
        }
    }

    /** Inserts the dictated text at the cursor with sensible spacing and capitalisation. */
    fun insertDictation(state: DictationUiState, original: Boolean = false) {
        val mode = state.mode
        val polished = state.finalText.trim()
        val raw = state.transcript.trim().ifEmpty { polished }
        val text = if (original) raw else polished
        endDictation()
        if (text.isEmpty()) return
        if (!field.connected) {
            if (mode == DictationMode.TEXT) keepForLater(state)
            return
        }
        val inserted = if (mode == DictationMode.TEXT) adaptToContext(text) else text
        if (mode == DictationMode.TEXT) checkSensitive(inserted)
        field.commit(inserted)
        // Codes and passwords leave no trace: no "original" toggle is kept for them.
        lastDictation = if (mode == DictationMode.TEXT) InsertedDictation(polished, raw, inserted, showingOriginal = original, waitMs = state.waitMs) else null
        word.clear()
        autoSpace = false
        lastCorrection = null
        publishSuggestions()
        updateAutoCaps()
        watchEdit()
    }

    /** Swaps the inserted dictation between the polished and the original transcript. */
    fun toggleDictationVersion() {
        val last = lastDictation ?: return
        if (field.before(last.inserted.length) != last.inserted) {
            showNotice("O texto foi alterado; não é possível trocar a versão")
            lastDictation = null
            return
        }
        val target = if (last.showingOriginal) last.polished else last.raw
        val replacement = adaptToContext(target, ignoreChars = last.inserted.length)
        field.edit(last.inserted.length, replacement)
        lastDictation = last.copy(inserted = replacement, showingOriginal = !last.showingOriginal)
    }

    /** Removes the text inserted by the last dictation. */
    fun undoDictation() {
        val last = lastDictation ?: return
        lastDictation = null
        if (field.before(last.inserted.length) != last.inserted) {
            showNotice("O texto foi alterado; não é possível desfazer")
            return
        }
        field.delete(last.inserted.length)
        resyncWord()
        updateAutoCaps()
    }

    fun dismissDictationChip() {
        lastDictation = null
    }

    /** Fits a dictated text into what is already written: spaces, and no capital in mid-sentence. */
    private fun adaptToContext(text: String, ignoreChars: Int = 0): String {
        val before = field.before(ignoreChars + 2)?.dropLast(ignoreChars).orEmpty()
        val last = before.lastOrNull()
        var t = text
        // Mid-sentence insertion: continue the sentence instead of starting a new one.
        val midSentence = last != null && (last.isLetterOrDigit() || last == ',' ||
            (last == ' ' && before.dropLast(1).lastOrNull()?.let { it.isLetterOrDigit() || it == ',' } == true))
        if (midSentence) {
            val firstWord = t.substringBefore(' ').trimEnd(',', '.', '!', '?')
            if (firstWord.lowercase() in SENTENCE_STARTERS && firstWord.firstOrNull()?.isUpperCase() == true) {
                t = t[0].lowercaseChar() + t.substring(1)
            }
        }
        if (last != null && !last.isWhitespace() && last !in "([{“‘¿¡" && t.firstOrNull()?.let { it in ",.;:!?)" } != true) {
            t = " $t"
        }
        // Dictating in the middle of a text: the next word must not be glued to this one.
        if (field.after(1).firstOrNull()?.isLetterOrDigit() == true) t += " "
        return t
    }

    // ---------------------------------------------------------------------------------------
    // Swipe typing
    // ---------------------------------------------------------------------------------------

    /** Swiping works on the letter keys, everywhere except password fields. */
    val swipeAllowed: Boolean
        get() = settings.swipeTyping && layoutMode == LayoutMode.LETTERS && fieldKind != FieldKind.PASSWORD && swipeDecoder != null

    /** The finger was lifted after sliding over the letters: decode and write the word. */
    fun onSwipe(xs: FloatArray, ys: FloatArray, centers: Map<Char, FloatArray>, keyWidth: Float) {
        val decoder = swipeDecoder ?: return
        scope.launch {
            val words = withContext(Dispatchers.Default) { runCatching { decoder.decode(xs, ys, centers, keyWidth, 4) }.getOrDefault(emptyList()) }
            if (words.isNotEmpty()) commitSwipe(words)
        }
    }

    private fun commitSwipe(words: List<String>) {
        if (!field.connected) return
        val state = shift
        fun cased(w: String) = when (state) {
            ShiftState.LOCKED -> w.uppercase()
            ShiftState.ON -> w.replaceFirstChar { it.uppercaseChar() }
            ShiftState.OFF -> w
        }
        val options = words.map(::cased).distinct()
        val before = field.before(1).orEmpty()
        // A space before the word unless we are at the start or right after an opening sign.
        val prefix = if (before.isNotEmpty() && !before.last().isWhitespace() && before.last() !in "([{\"'“‘¿¡@#/") " " else ""
        val inserted = prefix + options.first() + " "
        onTyping()
        field.commit(inserted)
        word.clear()
        autoSpace = true
        lastCorrection = null
        pasteChip = null
        if (shift == ShiftState.ON) shift = ShiftState.OFF
        SwipeInsert(inserted, prefix, options).let { lastSwipe = it; suggestions = swipeAlternatives(it) }
        updateAutoCaps()
        watchEdit()
    }

    private fun swipeAlternatives(ls: SwipeInsert): List<Suggestion> =
        ls.options.drop(1).take(3).map { Suggestion(it) }

    // ---------------------------------------------------------------------------------------
    // Local helpers: calculator, conversions, saved replies, reminders, e-mail domains
    // ---------------------------------------------------------------------------------------

    private fun refreshSmartChips() {
        if (privateField || panel != Panel.KEYBOARD || dictation != null) {
            if (smartChips.isNotEmpty()) smartChips = emptyList()
            return
        }
        val before = field.before(160).orEmpty()
        // Almost every key press ends here: without digits, "/" or "@" there is nothing to offer
        // except a saved reply, which is a simple lookup.
        val special = before.any { it.isDigit() || it == '/' || it == '@' }
        if (before.isEmpty() || !special && (word.isEmpty() || app.snippets.items.value.isEmpty())) {
            if (smartChips.isNotEmpty()) smartChips = emptyList()
            return
        }
        val chips = mutableListOf<SmartChip>()
        val line = before.substringAfterLast('\n')

        // "/lembrete amanhã às 8h ligar para o banco", "/timer 10 min"
        if (line.trimStart().startsWith("/") && com.fernandogodinho.teclado.ime.smart.Reminders.looksLikeCommand(line.trim())) {
            com.fernandogodinho.teclado.ime.smart.Reminders.parse(line.trim())?.let { r ->
                val typedLength = line.length - (line.length - line.trimStart().length)
                chips += SmartChip("⏰ ${r.summary}", SmartKind.REMINDER, "reminder") { confirmReminder(r, typedLength) }
            }
        }
        // Saved replies: "/assin" (prefix) or a word that is exactly a shortcut.
        val slash = SLASH_SHORTCUT.find(before)
        val shortcutTyped = slash?.groupValues?.get(1)
        val snippets = when {
            shortcutTyped != null -> app.snippets.matching(shortcutTyped).map { it to shortcutTyped.length + 1 }
            word.isNotEmpty() -> app.snippets.items.value
                .filter { it.shortcut.isNotEmpty() && it.shortcut == com.fernandogodinho.teclado.core.SnippetStore.normalizeShortcut(word.toString()) }
                .map { it to word.length }
            else -> emptyList()
        }
        if (chips.none { it.kind == SmartKind.REMINDER }) {
            snippets.forEach { (snip, remove) ->
                val label = if (snip.sensitive) "🔒 ${snip.title}" else "↳ ${snip.title.ifBlank { snip.text.take(24) }}"
                chips += SmartChip(label, SmartKind.SNIPPET, "snippet:${snip.id}") { insertSnippet(snip, remove) }
            }
        }
        com.fernandogodinho.teclado.ime.smart.Calculator.detect(before)?.let { m ->
            chips += SmartChip("${m.expression} = ${m.result}", SmartKind.CALCULATOR, "calc") {
                val needsSpace = before.endsWith("=") && !before.endsWith(" =")
                commitRaw(if (before.endsWith(" ")) m.result else if (needsSpace) m.result else " ${m.result}")
            }
        }
        com.fernandogodinho.teclado.ime.smart.UnitConverter.detect(before)?.let { m ->
            chips += SmartChip(m.label, SmartKind.CONVERSION, "conv") {
                val t = before.trimEnd()
                commitRaw(if (t.endsWith("=") || t.endsWith("?")) " ${m.insert}" else " = ${m.insert}")
            }
        }
        if (fieldKind == FieldKind.EMAIL) {
            EMAIL_AT.find(before)?.let { m ->
                val partial = m.groupValues[1].lowercase()
                EMAIL_DOMAINS.filter { it.startsWith(partial) && it != partial }.take(3).forEach { domain ->
                    chips += SmartChip("@$domain", SmartKind.EMAIL_DOMAIN, "mail:$domain") { commitRaw(domain.removePrefix(partial)) }
                }
            }
        }
        if (chips != smartChips) smartChips = chips
    }

    private fun insertSnippet(s: com.fernandogodinho.teclado.core.Snippet, removeChars: Int) {
        if (!field.connected) return
        if (s.sensitive) {
            val now = SystemClock.uptimeMillis()
            if (pendingSensitiveSnippet != s.id || now - pendingSensitiveAt > 5_000) {
                pendingSensitiveSnippet = s.id
                pendingSensitiveAt = now
                showNotice("Conteúdo protegido: toque de novo para inserir “${s.title}”")
                return
            }
            pendingSensitiveSnippet = null
        }
        val typed = field.before(removeChars).orEmpty()
        field.edit(if (typed.length == removeChars) removeChars else 0, s.text)
        word.clear()
        autoSpace = false
        publishSuggestions()
        updateAutoCaps()
        watchEdit()
    }

    /** Inserts a saved reply from the panel (no shortcut typed). */
    fun insertSnippetFromPanel(s: com.fernandogodinho.teclado.core.Snippet) {
        panel = Panel.KEYBOARD
        insertSnippet(s, 0)
    }

    private fun confirmReminder(r: com.fernandogodinho.teclado.ime.smart.Reminders.Request, typedLength: Int) {
        // Remove the "/lembrete …" command from the field, then let the user confirm in the app.
        val before = field.before(typedLength).orEmpty()
        if (before.isNotEmpty() && before.length == typedLength && before.trimStart().startsWith("/")) field.delete(typedLength)
        smartChips = emptyList()
        word.clear()
        publishSuggestions()
        val intent = when (r) {
            is com.fernandogodinho.teclado.ime.smart.Reminders.Request.Event -> {
                val start = r.at.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                Intent(Intent.ACTION_INSERT)
                    .setData(android.provider.CalendarContract.Events.CONTENT_URI)
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, start + 30 * 60_000L)
                    .putExtra(android.provider.CalendarContract.Events.TITLE, r.title.ifBlank { "Lembrete" })
                    .putExtra(android.provider.CalendarContract.Events.HAS_ALARM, 1)
            }
            is com.fernandogodinho.teclado.ime.smart.Reminders.Request.Timer -> Intent(android.provider.AlarmClock.ACTION_SET_TIMER)
                .putExtra(android.provider.AlarmClock.EXTRA_LENGTH, r.seconds)
                .putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, r.title)
                .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { service.startActivity(intent) }
            .onFailure { showNotice("Nenhum app de agenda ou relógio encontrado para criar o lembrete") }
    }

    /** Warns once per field about card numbers, CPF or CNPJ about to be sent. Nothing is stored. */
    private fun checkSensitive(text: String) {
        if (privateField || fieldKind != FieldKind.TEXT) return
        val kind = com.fernandogodinho.teclado.ime.smart.SensitiveData.detect(text) ?: return
        if (sensitiveWarned.add(kind)) showNotice(kind.warning)
    }

    // ---------------------------------------------------------------------------------------
    // Composition editor ("Escrever com calma")
    // ---------------------------------------------------------------------------------------

    /** Opens a full-screen editor for long messages; the result comes back into this field. */
    fun openComposer() {
        if (privateField) {
            showNotice("O editor fica desligado em campos privados")
            return
        }
        val info = editorInfo ?: return
        val selected = field.selected()
        app.composer.begin(info.packageName.orEmpty(), info.fieldId, selected)
        service.startActivity(
            Intent(service, com.fernandogodinho.teclado.ui.ComposerActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }

    /** When the field the composer was opened from gets focus again, insert the composed text. */
    private fun deliverComposerText(info: EditorInfo) {
        val pending = app.composer.takeFor(info.packageName.orEmpty(), info.fieldId) ?: return
        scope.launch {
            delay(150)
            if (!field.connected) return@launch
            val replaces = pending.replaceSelection && field.selected() == pending.original
            field.commit(if (replaces) pending.text else adaptToContext(pending.text))
            word.clear()
            publishSuggestions()
            updateAutoCaps()
        }
    }

    companion object {
        private val SLASH_SHORTCUT = Regex("(?:^|\\s)/([\\p{L}\\d_-]{1,24})$")
        private val EMAIL_AT = Regex("[\\w.+-]+@([\\w.-]*)$")
        private val EMAIL_DOMAINS = listOf(
            "gmail.com", "hotmail.com", "outlook.com", "yahoo.com.br", "icloud.com", "live.com", "uol.com.br",
            "bol.com.br", "terra.com.br", "yahoo.com", "outlook.com.br", "hotmail.com.br",
        )
        private const val MAX_REVISION_CHARS = 4000
        /** Prior for the user's own words when swiping (as frequent as common words). */
        private const val SWIPE_USER_SCORE = 12f
        private val OTP_REGEX = Regex("(?<![0-9])[0-9]{4,8}(?![0-9])")
        private val CODE_HINTS = listOf("código", "codigo", "code", "otp", "verifica", "token", "2fa", "pin", "uso único")
        private val MESSAGING_APPS = listOf(
            "com.whatsapp", "org.telegram", "com.facebook.orca", "com.instagram.android", "org.thoughtcrime.securesms",
            "com.discord", "com.Slack", "com.google.android.apps.messaging", "com.samsung.android.messaging",
            "jp.naver.line.android", "com.viber.voip", "com.snapchat.android", "com.twitter.android", "com.huawei.message",
            "com.android.mms", "com.google.android.apps.dynamite",
        )
        private val EMAIL_APPS = listOf(
            "com.google.android.gm", "com.microsoft.office.outlook", "com.samsung.android.email", "com.huawei.email",
            "ch.protonmail.android", "com.yahoo.mobile.client.android.mail", "com.microsoft.office.word",
            "com.google.android.apps.docs", "com.linkedin.android",
        )
        private const val SMART_PUNCTUATION = ".,;:!?)"
        /** Signs that finish a word and so trigger its automatic correction. */
        private const val ENDS_WORD = ".,;:!?)…\""
        /** How long a dictation that lost its field waits to be inserted. */
        private const val PENDING_MS = 30 * 60_000L
        /** Common words that are safe to lowercase when dictation continues an existing sentence. */
        private val SENTENCE_STARTERS = setOf(
            "eu", "a", "o", "as", "os", "um", "uma", "e", "mas", "que", "se", "não", "para", "por", "com", "como",
            "quando", "então", "também", "já", "ele", "ela", "nós", "eles", "elas", "isso", "isto", "este", "esta",
            "esse", "essa", "aqui", "lá", "hoje", "amanhã", "ontem", "depois", "antes", "agora", "ainda", "só",
            "muito", "mais", "porque", "pois", "porém", "além", "talvez", "acho", "vou", "estou", "tenho", "preciso",
        )
        private val SENTENCE_VARIATIONS = setOf(
            InputType.TYPE_TEXT_VARIATION_NORMAL,
            InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE,
            InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
            InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT,
            InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT,
        )
    }
}

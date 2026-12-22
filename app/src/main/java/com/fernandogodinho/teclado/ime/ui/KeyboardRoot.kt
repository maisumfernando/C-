package com.fernandogodinho.teclado.ime.ui

import android.content.res.Configuration
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fernandogodinho.teclado.core.OneHandedMode
import com.fernandogodinho.teclado.dictation.DictationPhase
import com.fernandogodinho.teclado.ime.Feedback
import com.fernandogodinho.teclado.ime.KeyboardController
import com.fernandogodinho.teclado.ime.Panel
import com.fernandogodinho.teclado.ime.Suggestion
import com.fernandogodinho.teclado.ime.TecladoIme
import com.fernandogodinho.teclado.ime.layout.LayoutMode
import com.fernandogodinho.teclado.ime.layout.Layouts
import com.fernandogodinho.teclado.tecladoApp
import com.fernandogodinho.teclado.ui.theme.Ic
import com.fernandogodinho.teclado.ui.theme.isDark
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Transparent strip above the keyboard where the enlarged letters of the first row appear. */
private val PopupSpace = 44.dp
private val ToolbarHeight = 48.dp

/**
 * Row height at 100%: grows with the screen so tall phones (e.g. 20:9 and taller) get a keyboard
 * as comfortable as the system ones, while small screens and landscape keep room for the app.
 */
internal fun fullRowHeight(config: Configuration): Dp {
    val h = config.screenHeightDp.toFloat()
    val dp = if (config.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        (h * 0.105f).coerceIn(36f, 50f)
    } else {
        (h * 0.066f).coerceIn(52f, 64f)
    }
    return dp.dp
}

@Composable
fun KeyboardRoot(service: TecladoIme, controller: KeyboardController) {
    val app = service.tecladoApp
    val settings by app.settings.settings.collectAsState()
    val dark = isDark(settings.theme)
    val colors = remember(settings.keyboardTheme, dark) { KeyboardPalette.of(settings.keyboardTheme, dark) }
    val feedback = remember { Feedback(service) }

    val layout = remember(controller.layoutMode, controller.fieldKind, settings.numberRow) {
        when (controller.layoutMode) {
            LayoutMode.LETTERS -> Layouts.letters(settings.numberRow, controller.fieldKind)
            LayoutMode.SYMBOLS -> Layouts.symbols(controller.fieldKind)
            LayoutMode.MORE_SYMBOLS -> Layouts.moreSymbols(controller.fieldKind)
            LayoutMode.NUMBERS -> Layouts.numbers()
            LayoutMode.PHONE -> Layouts.phone()
        }
    }
    val baseRows = if (settings.numberRow) 5 else 4
    val rowHeight: Dp = fullRowHeight(LocalConfiguration.current) * (if (settings.numberRow) 0.9f else 1f) * settings.keyboardHeight
    val keysArea = rowHeight * baseRows

    CompositionLocalProvider(LocalKeyboardColors provides colors, LocalContentColor provides colors.text) {
        Column(Modifier.fillMaxWidth()) {
            Spacer(Modifier.height(PopupSpace))
            Column(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { service.keyboardHeightPx = it.height }
                    .background(colors.background)
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .padding(bottom = 4.dp),
            ) {
                Toolbar(controller, settings.haptics)
                Box(Modifier.fillMaxWidth().height(keysArea)) {
                    val panel = if (controller.panel == Panel.DICTATION && controller.dictation == null) Panel.KEYBOARD else controller.panel
                    AnimatedContent(
                        targetState = panel,
                        transitionSpec = { (fadeIn(tween(150)) + slideInVertically(tween(210)) { it / 14 }) togetherWith fadeOut(tween(80)) },
                        label = "painel",
                    ) { p ->
                        when (p) {
                            Panel.DICTATION -> controller.dictation?.let { DictationPanel(session = it, controller = controller) } ?: Spacer(Modifier.fillMaxSize())
                            Panel.EMOJI -> EmojiPanel(controller)
                            Panel.CLIPBOARD -> ClipboardPanel(controller)
                            Panel.TOOLS -> WritingToolsPanel(controller)
                            Panel.SNIPPETS -> SnippetsPanel(controller)
                            Panel.PREVIEW -> ToolPreviewPanel(controller)
                            Panel.KEYBOARD -> OneHandedFrame(settings.oneHanded, controller) {
                                KeyGrid(
                                    layout = layout,
                                    controller = controller,
                                    settings = settings,
                                    rowHeight = keysArea / layout.rows.size,
                                    feedback = feedback,
                                    modifier = Modifier.padding(horizontal = 3.dp),
                                )
                                if (controller.privateField) PrivateWatermark()
                            }
                        }
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------------------------
// Toolbar: one line whose content follows what the user is doing
// -------------------------------------------------------------------------------------------

private enum class Bar { DICTATION, PANEL, NOTICE, CHIPS, DICTATED, REVISED, PENDING, PASTE, TOOLS, SUGGESTIONS }

@Composable
private fun Toolbar(controller: KeyboardController, haptics: Boolean) {
    val bar = when {
        controller.dictation != null -> Bar.DICTATION
        controller.panel != Panel.KEYBOARD && controller.panel != Panel.DICTATION -> Bar.PANEL
        controller.notice != null -> Bar.NOTICE
        controller.smartChips.isNotEmpty() -> Bar.CHIPS
        controller.lastDictation != null -> Bar.DICTATED
        controller.lastRevision != null -> Bar.REVISED
        controller.pendingDictation != null && !controller.privateField -> Bar.PENDING
        controller.pasteChip != null -> Bar.PASTE
        controller.toolsOpen -> Bar.TOOLS
        else -> Bar.SUGGESTIONS
    }
    Row(
        Modifier.fillMaxWidth().height(ToolbarHeight).padding(start = 5.dp, end = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // While typing, a button switches between the suggestions and the tools.
        val switches = bar == Bar.SUGGESTIONS || bar == Bar.TOOLS && controller.suggestions.isNotEmpty()
        if (switches) {
            IconKey(if (controller.toolsOpen) Ic.left else Ic.grid, if (controller.toolsOpen) "Esconder ferramentas" else "Ferramentas", size = 38.dp) { controller.toggleTools() }
        }
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
            AnimatedContent(
                targetState = bar,
                transitionSpec = {
                    val side = if (targetState == Bar.TOOLS || targetState == Bar.SUGGESTIONS) -1 else 1
                    (fadeIn(tween(170)) + slideInHorizontally(tween(220)) { side * it / 16 }) togetherWith fadeOut(tween(90))
                },
                contentAlignment = Alignment.CenterStart,
                label = "barra",
            ) { b ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                    when (b) {
                        Bar.DICTATION -> controller.dictation?.let { DictationStatus(it) }
                        Bar.PANEL -> PanelBar(controller)
                        Bar.NOTICE -> NoticeRow(controller.notice.orEmpty())
                        Bar.CHIPS -> SmartChipRow(controller.smartChips)
                        Bar.DICTATED -> DictatedRow(controller)
                        Bar.REVISED -> OfferRow({ controller.dismissRevision() }) { OfferChip("Texto trocado · desfazer", Ic.undo, it) { controller.undoRevision() } }
                        Bar.PENDING -> controller.pendingDictation?.let { p ->
                            OfferRow({ controller.dismissPendingDictation() }) {
                                OfferChip("Inserir ditado: “${p.state.finalText.trim().take(40)}…”", Ic.micFill, it) { controller.insertPendingDictation() }
                            }
                        }
                        Bar.PASTE -> controller.pasteChip?.let { chip ->
                            OfferRow({ controller.dismissPasteChip() }) { OfferChip(chip.label, Ic.clipboard, it) { controller.pastePasteChip() } }
                        }
                        Bar.TOOLS -> ToolButtons(controller)
                        Bar.SUGGESTIONS -> SuggestionStrip(controller)
                    }
                }
            }
        }
        val panel = controller.panel
        if (panel == Panel.KEYBOARD || panel == Panel.DICTATION || controller.dictation != null) {
            MicButton(controller, haptics, wide = bar == Bar.TOOLS && !switches)
        }
    }
}

@Composable
private fun ToolButtons(controller: KeyboardController) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val each = Modifier.weight(1f)
        ToolButton(each, Ic.sparkle, "Ferramentas de IA") { controller.openWritingTools() }
        ToolButton(each, Ic.clipboard, "Área de transferência") { controller.showPanel(Panel.CLIPBOARD) }
        ToolButton(each, Ic.bookmark, "Respostas salvas") { controller.showPanel(Panel.SNIPPETS) }
        ToolButton(each, Ic.compose, "Escrever em tela cheia") { controller.openComposer() }
        ToolButton(
            each, if (controller.privateField) Ic.incognitoOn else Ic.incognito,
            if (controller.privateField) "Modo privado ligado" else "Ligar modo privado", active = controller.privateField,
        ) { controller.togglePrivateMode() }
        ToolButton(each, Ic.oneHand, "Usar com uma mão") { controller.toggleOneHanded() }
        ToolButton(each, Ic.gear, "Configurações") { controller.openApp() }
    }
}

@Composable
private fun ToolButton(modifier: Modifier, icon: ImageVector, description: String, active: Boolean = false, onClick: () -> Unit) {
    Box(modifier, contentAlignment = Alignment.Center) { IconKey(icon, description, active = active, size = 40.dp, onClick = onClick) }
}

/** Up to three words. The one in the middle is what the space bar will write. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SuggestionStrip(controller: KeyboardController) {
    val colors = LocalKeyboardColors.current
    val items = controller.suggestions
    Row(Modifier.fillMaxSize().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        items.forEach { s: Suggestion ->
            val source = remember { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            Box(
                Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (pressed) colors.keyPressed else if (s.autoCorrect) colors.chip else Color.Transparent)
                    .combinedClickable(
                        source, indication = null, role = Role.Button,
                        onLongClickLabel = "Esquecer esta palavra", onLongClick = { controller.forgetWord(s.text) }, onClick = { controller.pickSuggestion(s) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = s.text,
                    color = if (s.autoCorrect) colors.accent else if (s.verbatim && items.size > 1) colors.textMuted else colors.text,
                    style = KType.body,
                    fontWeight = if (s.autoCorrect) FontWeight.SemiBold else FontWeight.Medium,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun NoticeRow(text: String) {
    val colors = LocalKeyboardColors.current
    Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Ic.info, null, tint = colors.accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(9.dp))
        Text(text, color = colors.text, style = KType.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** An offer that can be accepted or dismissed. */
@Composable
private fun OfferRow(onDismiss: () -> Unit, chip: @Composable (Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        chip(Modifier.weight(1f, fill = false))
        IconKey(Ic.x, "Dispensar", size = 38.dp, onClick = onDismiss)
    }
}

@Composable
private fun DictatedRow(controller: KeyboardController) {
    val last = controller.lastDictation ?: return
    OfferRow({ controller.dismissDictationChip() }) { modifier ->
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            if (last.raw != last.polished) {
                OfferChip(
                    if (last.showingOriginal) "Usar o revisado" else "Ver como falei",
                    if (last.showingOriginal) Ic.sparkle else Ic.swap,
                    Modifier.weight(1f, fill = false),
                ) { controller.toggleDictationVersion() }
                Spacer(Modifier.width(4.dp))
            }
            OfferChip("Desfazer", Ic.undo) { controller.undoDictation() }
        }
    }
}

/** Tap to dictate and tap again to finish, or hold while talking and let go. */
@Composable
private fun MicButton(controller: KeyboardController, haptics: Boolean, wide: Boolean) {
    val colors = LocalKeyboardColors.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val phase = controller.dictation?.state?.collectAsState()?.value?.phase
    val listening = phase == DictationPhase.LISTENING || phase == DictationPhase.STARTING
    val busy = phase == DictationPhase.FINISHING || phase == DictationPhase.POLISHING
    val active = listening || busy
    // Finished: the decision is in the panel below.
    if (phase == DictationPhase.DONE || phase == DictationPhase.ERROR) return
    Row(
        Modifier
            .padding(start = 6.dp)
            .height(38.dp)
            .widthIn(min = 38.dp)
            .clip(CircleShape)
            .background(if (listening) colors.recording else if (busy) colors.chip else colors.accent)
            .semantics {
                role = Role.Button
                contentDescription = if (listening) "Concluir ditado" else if (busy) "Preparando o texto" else "Ditar"
                onClick { if (controller.dictation != null) controller.finishDictation() else controller.startDictation(); true }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        if (controller.dictation != null) {
                            if (tryAwaitRelease()) controller.finishDictation()
                            return@detectTapGestures
                        }
                        // The microphone opens at the touch, not at the release: no word is lost.
                        if (haptics) view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                        controller.startDictation()
                        var held = false
                        val hold: Job = scope.launch {
                            delay(450)
                            held = true
                            if (haptics) view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        }
                        tryAwaitRelease()
                        hold.cancel()
                        if (held) controller.finishDictation()
                    },
                )
            }
            .animateContentSize(tween(180))
            .padding(horizontal = if (wide && !active) 14.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        when {
            listening -> Icon(Ic.stop, null, tint = Color.White, modifier = Modifier.size(20.dp))
            busy -> CircularProgressIndicator(color = colors.accent, trackColor = Color.Transparent, strokeWidth = 2.2.dp, modifier = Modifier.size(20.dp))
            else -> {
                Icon(Ic.micFill, null, tint = colors.onAccent, modifier = Modifier.size(21.dp))
                if (wide) {
                    Spacer(Modifier.width(6.dp))
                    Text("Ditar", color = colors.onAccent, style = KType.body, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

/** One-handed mode: a narrower keyboard pushed to one side, with controls in the free gutter. */
@Composable
private fun OneHandedFrame(mode: OneHandedMode, controller: KeyboardController, content: @Composable () -> Unit) {
    if (mode == OneHandedMode.OFF) {
        Box { content() }
        return
    }
    val gutter = @Composable {
        Column(
            Modifier.fillMaxHeight().width(56.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconKey(if (mode == OneHandedMode.RIGHT) Ic.left else Ic.right, "Trocar de lado", fill = LocalKeyboardColors.current.functionKey, size = 44.dp) { controller.switchOneHandedSide() }
            IconKey(Ic.expand, "Teclado inteiro", fill = LocalKeyboardColors.current.functionKey, size = 44.dp) { controller.toggleOneHanded() }
        }
    }
    Row(Modifier.fillMaxSize()) {
        if (mode == OneHandedMode.RIGHT) gutter()
        Box(Modifier.weight(1f)) { content() }
        if (mode == OneHandedMode.LEFT) gutter()
    }
}

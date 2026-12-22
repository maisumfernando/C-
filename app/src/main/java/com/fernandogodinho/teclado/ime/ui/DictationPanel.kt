package com.fernandogodinho.teclado.ime.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fernandogodinho.teclado.dictation.DictationMode
import com.fernandogodinho.teclado.dictation.DictationPhase
import com.fernandogodinho.teclado.dictation.DictationSession
import com.fernandogodinho.teclado.dictation.DictationUiState
import com.fernandogodinho.teclado.engine.SpokenText
import com.fernandogodinho.teclado.ime.KeyboardController
import com.fernandogodinho.teclado.ui.theme.Ic
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

private val DictationPhase.listening get() = this == DictationPhase.LISTENING || this == DictationPhase.STARTING
private val DictationPhase.working get() = this == DictationPhase.FINISHING || this == DictationPhase.POLISHING

/** Dictation: the words fill the keyboard area as they are said, the voice runs underneath. */
@Composable
fun DictationPanel(session: DictationSession, controller: KeyboardController, modifier: Modifier = Modifier) {
    val state by session.state.collectAsState()
    var revealSecret by remember(session) { mutableStateOf(false) }
    Column(modifier.fillMaxSize()) {
        val area = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp)
        when (state.mode) {
            DictationMode.SECRET -> SecretText(state, revealSecret, area)
            DictationMode.CODE, DictationMode.CODE_ALNUM, DictationMode.ADDRESS -> ExactText(state, area)
            else -> LiveText(state, area)
        }
        Controls(state, session, controller, revealSecret, onToggleReveal = { revealSecret = !revealSecret })
    }
}

// -------------------------------------------------------------------------------------------
// Text
// -------------------------------------------------------------------------------------------

/**
 * Three stages in one text: already revised, heard for good, and still being heard. Each is a
 * little fainter than the one before.
 */
@Composable
private fun LiveText(state: DictationUiState, modifier: Modifier) {
    val colors = LocalKeyboardColors.current
    val scroll = rememberScrollState()
    val speaking = state.phase.listening || state.phase == DictationPhase.FINISHING
    val text: AnnotatedString = remember(state.transcript, state.settled, state.polished, state.polishedUpTo, state.phase, colors) {
        buildAnnotatedString {
            val upTo = if (!speaking) state.transcript.length else state.polishedUpTo.coerceIn(0, state.transcript.length)
            if (state.polished.isNotBlank()) withStyle(SpanStyle(color = colors.text)) { append(state.polished) }
            if (speaking || state.polished.isBlank()) {
                val from = if (state.polished.isBlank()) 0 else upTo
                val settled = state.settled.coerceIn(from, state.transcript.length)
                val heard = state.transcript.substring(from, settled)
                if (state.polished.isNotBlank() && heard.isNotEmpty() && !heard[0].isWhitespace()) append(' ')
                withStyle(SpanStyle(color = colors.text.copy(alpha = 0.86f))) { append(heard) }
                withStyle(SpanStyle(color = colors.textMuted)) { append(state.transcript.substring(settled)) }
            } else if (state.phase == DictationPhase.POLISHING) {
                // The revision replaces the raw words from the beginning, in place: what is still
                // to be revised stays visible, faint, after what is ready.
                val ready = state.polished.count { it == ' ' } + 1
                val waiting = state.transcript.split(' ').drop(ready).joinToString(" ")
                if (waiting.isNotEmpty()) withStyle(SpanStyle(color = colors.textMuted.copy(alpha = 0.7f))) { append(" "); append(waiting) }
            }
        }
    }
    LaunchedEffect(text.length) { scroll.animateScrollTo(scroll.maxValue, tween(220)) }

    Box(modifier) {
        when {
            state.phase == DictationPhase.ERROR ->
                Text(state.error ?: "Não foi possível concluir o ditado.", color = colors.danger, style = KType.reading, modifier = Modifier.padding(top = 10.dp))
            text.isBlank() -> {
                val hint = when {
                    state.phase == DictationPhase.FINISHING || state.transcribing -> "Escrevendo o que você disse…"
                    state.mode == DictationMode.INSTRUCTION -> "Diga o que fazer com o texto. Por exemplo: “transforme em um e-mail educado pedindo folga na sexta”."
                    else -> "Pode falar."
                }
                Text(hint, color = colors.textMuted, style = KType.reading, modifier = Modifier.padding(top = 10.dp))
            }
            else -> Column(
                Modifier
                    .fillMaxSize()
                    // The first line fades out instead of being cut when the text scrolls.
                    .drawWithContent {
                        drawContent()
                        if (scroll.value > 0) drawRect(Brush.verticalGradient(listOf(colors.background, colors.background.copy(alpha = 0f)), endY = 26.dp.toPx()), size = Size(size.width, 26.dp.toPx()))
                    }
                    .verticalScroll(scroll)
                    .padding(top = 10.dp, bottom = 6.dp),
            ) {
                Text(text, style = KType.reading)
            }
        }
    }
}

/** Codes, numbers, e-mails and links: the exact characters appear live, large and monospaced. */
@Composable
private fun ExactText(state: DictationUiState, modifier: Modifier) {
    val colors = LocalKeyboardColors.current
    val address = state.mode == DictationMode.ADDRESS
    val live = when (state.mode) {
        DictationMode.CODE -> SpokenText.code(state.transcript, allowLetters = false)
        DictationMode.CODE_ALNUM -> SpokenText.code(state.transcript, allowLetters = true)
        else -> SpokenText.address(state.transcript)
    }
    val value = state.polished.ifBlank { live }
    Column(modifier, verticalArrangement = Arrangement.Center) {
        if (state.phase == DictationPhase.ERROR) {
            Text(state.error ?: "Não foi possível concluir.", color = colors.danger, style = KType.reading)
        } else if (value.isBlank()) {
            Text(
                if (address) "Diga o endereço: “fernando ponto godinho arroba gmail ponto com”." else "Diga o código, número por número: “quatro, oito, dois, nove”.",
                color = colors.textMuted, style = KType.reading,
            )
        } else {
            Text(value, color = colors.text, fontFamily = FontFamily.Monospace, fontSize = if (address) 22.sp else 38.sp, lineHeight = if (address) 28.sp else 46.sp, letterSpacing = if (address) 0.sp else 5.sp, maxLines = 2)
        }
    }
}

/** Passwords: nothing readable is shown until the user asks to reveal it. */
@Composable
private fun SecretText(state: DictationUiState, reveal: Boolean, modifier: Modifier) {
    val colors = LocalKeyboardColors.current
    Column(modifier, verticalArrangement = Arrangement.Center) {
        val secret = state.polished
        when {
            state.phase == DictationPhase.ERROR -> Text(state.error ?: "Não foi possível concluir.", color = colors.danger, style = KType.reading)
            secret.isNotEmpty() -> Text(
                if (reveal) secret else "•".repeat(secret.length.coerceAtMost(32)),
                color = colors.text, fontSize = 30.sp, lineHeight = 38.sp, fontFamily = FontFamily.Monospace, maxLines = 2,
            )
            else -> Text("Soletre a senha: “A maiúsculo, b, um, dois, arroba”.", color = colors.textMuted, style = KType.reading)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.lock, null, tint = colors.accent, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(7.dp))
            Text("Fica oculta, não passa pela IA e não é guardada.", color = colors.textMuted, style = KType.small)
        }
    }
}

// -------------------------------------------------------------------------------------------
// Toolbar line while dictating
// -------------------------------------------------------------------------------------------

@Composable
fun DictationStatus(session: DictationSession) {
    val colors = LocalKeyboardColors.current
    val state by session.state.collectAsState()
    val label = when (state.phase) {
        DictationPhase.STARTING -> "Abrindo o microfone"
        DictationPhase.LISTENING -> when {
            state.modelLoading -> "Ouvindo e preparando o modelo"
            state.mode == DictationMode.SECRET -> "Ouvindo a senha"
            state.mode == DictationMode.CODE || state.mode == DictationMode.CODE_ALNUM -> "Ouvindo o código"
            state.mode == DictationMode.ADDRESS -> "Ouvindo o endereço"
            state.mode == DictationMode.INSTRUCTION -> "Ouvindo o comando"
            else -> "Ouvindo"
        }
        DictationPhase.FINISHING -> "Escrevendo"
        DictationPhase.POLISHING -> "Revisando"
        DictationPhase.DONE -> "Pronto"
        DictationPhase.ERROR -> "Não deu certo"
        DictationPhase.CANCELLED -> "Cancelado"
    }
    Row(Modifier.fillMaxWidth().padding(start = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        AnimatedContent(label, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(110)) }, label = "fase", modifier = Modifier.weight(1f, fill = false)) {
            Text(it, color = if (state.phase == DictationPhase.ERROR) colors.danger else colors.text, style = KType.title, maxLines = 1)
        }
        if (state.phase.listening) {
            Spacer(Modifier.width(9.dp))
            Text(formatElapsed(state.elapsedMs), color = colors.textMuted, style = KType.body, fontSize = 14.sp)
        }
    }
}

// -------------------------------------------------------------------------------------------
// Voice and controls
// -------------------------------------------------------------------------------------------

/**
 * The voice as a ribbon: its thickness follows what the microphone heard in the last seconds,
 * newest on the right. While the text is being prepared it becomes a calm, regular wave.
 */
@Composable
private fun VoiceRibbon(levels: StateFlow<FloatArray>, phase: DictationPhase, speaking: Boolean, modifier: Modifier) {
    val colors = LocalKeyboardColors.current
    // Collected here so only the ribbon redraws at audio rate, not the whole panel.
    val history by levels.collectAsState()
    val live by animateFloatAsState(if (phase.listening) 1f else 0f, tween(400), label = "voz")
    val energy by animateFloatAsState(if (speaking || phase.working) 1f else 0.45f, tween(300), label = "energia")
    val clock = rememberInfiniteTransition(label = "onda")
    val turn by clock.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(if (phase.working) 1500 else 2600, easing = LinearEasing)), label = "fase")
    val path = remember { Path() }
    Canvas(modifier) {
        val mid = size.height / 2
        val steps = 56
        fun level(x: Float): Float {
            val at = x * (history.size - 1)
            val i = at.toInt().coerceAtMost(history.size - 2)
            return history[i] + (history[i + 1] - history[i]) * (at - i)
        }
        for (layer in 0..2) {
            path.rewind()
            for (s in 0..steps) {
                val x = s / steps.toFloat()
                val edge = sin(PI * x).toFloat().coerceAtLeast(0f)
                val voice = 0.06f + sqrt(level(x)) * 0.94f
                val calm = 0.30f + 0.12f * sin(turn + layer)
                val height = (voice * live + calm * (1f - live)) * edge * energy
                val y = mid + sin(x * (9f + layer * 3.4f) + turn * (if (layer == 1) -1 else 1) + layer * 1.7f) * height * mid * (0.95f - layer * 0.22f)
                if (s == 0) path.moveTo(0f, y) else path.lineTo(x * size.width, y)
            }
            val color = if (layer == 2) colors.swirl else colors.accent
            drawPath(path, color.copy(alpha = if (layer == 0) 1f else 0.45f), style = Stroke((3.2f - layer * 0.7f).dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
private fun Controls(state: DictationUiState, session: DictationSession, controller: KeyboardController, revealSecret: Boolean, onToggleReveal: () -> Unit) {
    val colors = LocalKeyboardColors.current
    val clipboard = LocalClipboardManager.current
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IconKey(if (state.phase == DictationPhase.DONE) Ic.trash else Ic.x, if (state.phase == DictationPhase.DONE) "Descartar" else "Cancelar ditado", size = 48.dp, fill = colors.functionKey, tint = colors.text) {
            controller.cancelDictation()
        }
        when (state.phase) {
            DictationPhase.DONE -> {
                if (state.mode == DictationMode.SECRET) {
                    IconKey(if (revealSecret) Ic.eyeOff else Ic.eye, if (revealSecret) "Ocultar" else "Mostrar", size = 48.dp, fill = colors.functionKey, tint = colors.text, onClick = onToggleReveal)
                } else {
                    IconKey(Ic.copy, "Copiar", size = 48.dp, fill = colors.functionKey, tint = colors.text) { clipboard.setText(AnnotatedString(state.finalText)) }
                }
                Spacer(Modifier.weight(1f))
                if (state.mode == DictationMode.TEXT && state.transcript.trim() != state.finalText.trim()) {
                    PillKey("Como falei", height = 48.dp) { controller.insertDictation(state, original = true) }
                }
                PillKey("Inserir", icon = Ic.check, primary = true, height = 48.dp) { controller.insertDictation(state) }
            }
            DictationPhase.ERROR, DictationPhase.CANCELLED -> {
                Spacer(Modifier.weight(1f))
                PillKey("Tentar de novo", icon = Ic.micFill, primary = true, height = 48.dp) {
                    controller.cancelDictation()
                    controller.startDictation()
                }
            }
            else -> {
                VoiceRibbon(session.levels, state.phase, state.speaking, Modifier.weight(1f).height(46.dp))
                if (state.phase == DictationPhase.POLISHING) {
                    PillKey("Usar sem revisar", height = 48.dp) { session.skipPolish() }
                } else {
                    PillKey("Concluir", primary = true, height = 48.dp, enabled = state.phase.listening) { controller.finishDictation() }
                }
            }
        }
    }
}

private fun formatElapsed(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

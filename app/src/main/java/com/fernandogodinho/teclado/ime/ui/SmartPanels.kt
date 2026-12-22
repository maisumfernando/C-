package com.fernandogodinho.teclado.ime.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fernandogodinho.teclado.engine.ToolMode
import com.fernandogodinho.teclado.engine.WritingTool
import com.fernandogodinho.teclado.ime.KeyboardController
import com.fernandogodinho.teclado.ime.Panel
import com.fernandogodinho.teclado.ime.SmartChip
import com.fernandogodinho.teclado.ime.SmartKind
import com.fernandogodinho.teclado.tecladoApp
import com.fernandogodinho.teclado.ui.MainActivity
import com.fernandogodinho.teclado.ui.theme.Ic

/** Calculator results, conversions, saved replies, reminders and e-mail domains, one tap each. */
@Composable
fun SmartChipRow(chips: List<SmartChip>) {
    val scroll = rememberScrollState()
    Row(
        Modifier.fillMaxSize().fadingEdges(scroll).horizontalScroll(scroll).padding(start = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        chips.forEach { chip ->
            val icon = when {
                chip.label.startsWith("🔒") -> Ic.lock
                chip.kind == SmartKind.CALCULATOR -> Ic.calculator
                chip.kind == SmartKind.CONVERSION -> Ic.ruler
                chip.kind == SmartKind.REMINDER -> Ic.clock
                chip.kind == SmartKind.EMAIL_DOMAIN -> Ic.at
                else -> Ic.bookmark
            }
            OfferChip(chip.label.removePrefix("⏰ ").removePrefix("↳ ").removePrefix("🔒 "), icon, Modifier.widthIn(max = 280.dp)) { chip.action() }
        }
    }
}

/** Saved replies inside the keyboard; they are created and edited in the app. */
@Composable
fun SnippetsPanel(controller: KeyboardController) {
    val colors = LocalKeyboardColors.current
    val items by LocalContext.current.tecladoApp.snippets.items.collectAsState()
    var category by remember { mutableStateOf<String?>(null) }
    if (items.isEmpty()) {
        EmptyPanel("Guarde assinatura, endereço e respostas que você repete.\nDepois é só digitar / e o atalho em qualquer campo.") {
            PillKey("Criar a primeira", icon = Ic.plus, primary = true, height = 44.dp) { controller.openApp(MainActivity.ROUTE_SNIPPETS) }
        }
        return
    }
    val categories = items.map { it.category }.filter { it.isNotBlank() }.distinct()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (categories.isNotEmpty()) item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (listOf<String?>(null) + categories).forEach { c -> PillKey(c ?: "Todas", primary = c == category, height = 36.dp) { category = c } }
            }
        }
        items(items.filter { category == null || it.category == category }, key = { it.id }) { s ->
            Column(
                Modifier.fillMaxWidth().touchable(RoundedCornerShape(16.dp), colors.key) { controller.insertSnippetFromPanel(s) }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (s.sensitive) {
                        Icon(Ic.lock, "Protegido", tint = colors.accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(s.title, color = colors.text, style = KType.body, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (s.shortcut.isNotEmpty()) Text("/${s.shortcut}", color = colors.accent, style = KType.small)
                }
                Text(
                    if (s.sensitive) "Protegida. Toque duas vezes para inserir." else s.text.replace('\n', ' '),
                    color = colors.textMuted, style = KType.small, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The AI's text, written as it comes. Nothing changes in the field before a tap. */
@Composable
fun ToolPreviewPanel(controller: KeyboardController) {
    val colors = LocalKeyboardColors.current
    val r = controller.toolResult
    if (r == null) {
        // Nothing to show (e.g. the field changed): go back to the keys outside composition.
        LaunchedEffect(Unit) { controller.showPanel(Panel.KEYBOARD) }
        return
    }
    val original = controller.showingOriginal
    val scroll = rememberScrollState()
    if (r.writing) LaunchedEffect(r.output.length) { scroll.animateScrollTo(scroll.maxValue) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal = 18.dp, vertical = 8.dp)) {
            when {
                r.output.isBlank() -> WaitingLines()
                r.tool == WritingTool.SYNONYMS && !r.writing -> Synonyms(r.output, enabled = r.replaceSelection) { controller.replaceWith(it) }
                else -> Text(if (original) r.original else r.output, color = if (original) colors.textMuted else colors.text, style = KType.reading)
            }
        }
        Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (r.writing) {
                Spacer(Modifier.weight(1f))
                PillKey("Parar", icon = Ic.stop, height = 46.dp) { controller.cancelRevision() }
            } else {
                IconKey(Ic.trash, "Descartar", size = 46.dp, fill = colors.functionKey, tint = colors.text) { controller.closeToolResult() }
                IconKey(Ic.copy, "Copiar", size = 46.dp, fill = colors.functionKey, tint = colors.text) { controller.copyToolResult() }
                Spacer(Modifier.weight(1f))
                if (r.tool.mode == ToolMode.REWRITE) {
                    PillKey("Pôr abaixo", height = 46.dp) { controller.insertToolResult() }
                    PillKey("Substituir", icon = Ic.check, primary = true, height = 46.dp) { controller.applyToolResult() }
                } else if (r.tool.mode == ToolMode.NEW_TEXT) {
                    PillKey("Inserir", icon = Ic.check, primary = true, height = 46.dp) { controller.insertToolResult() }
                }
            }
        }
    }
}

/** Where the text will be, while the AI reads. */
@Composable
private fun WaitingLines() {
    val colors = LocalKeyboardColors.current
    val breath by rememberInfiniteTransition(label = "espera").animateFloat(0.35f, 1f, infiniteRepeatable(tween(820), RepeatMode.Reverse), label = "brilho")
    Column(Modifier.fillMaxWidth().padding(top = 7.dp).alpha(breath), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        listOf(0.92f, 0.78f, 0.5f).forEach { w -> Box(Modifier.fillMaxWidth(w).height(13.dp).background(colors.chip, RoundedCornerShape(50))) }
    }
}

@Composable
private fun Synonyms(output: String, enabled: Boolean, onPick: (String) -> Unit) {
    val colors = LocalKeyboardColors.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        output.lines().map { it.trim().removePrefix("-").trim() }.filter { it.isNotBlank() }.forEach { line ->
            val word = line.substringBefore(" (").trim()
            Row(
                Modifier.fillMaxWidth().touchable(RoundedCornerShape(14.dp), colors.key, enabled = enabled) { onPick(word) }.padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(word, color = colors.text, style = KType.body)
                val nuance = line.substringAfter(" (", "").removeSuffix(")")
                if (nuance.isNotBlank()) Text(nuance, color = colors.textMuted, style = KType.body)
            }
        }
    }
}

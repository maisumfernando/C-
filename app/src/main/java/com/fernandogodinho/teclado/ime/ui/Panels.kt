package com.fernandogodinho.teclado.ime.ui

import com.fernandogodinho.teclado.ui.theme.Ic
import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fernandogodinho.teclado.ime.KeyboardController
import com.fernandogodinho.teclado.ime.Panel
import com.fernandogodinho.teclado.engine.ToolMode
import com.fernandogodinho.teclado.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class EmojiCategory(val id: String, val name: String, val icon: ImageVector, val emojis: List<String>)

private object EmojiData {
    @Volatile
    var categories: List<Pair<String, List<String>>>? = null

    fun load(context: Context): List<Pair<String, List<String>>> {
        categories?.let { return it }
        val paint = Paint()
        val result = context.assets.open("emoji.txt").bufferedReader().readLines()
            .filter { !it.startsWith("#") && it.contains('\t') }
            .map { line ->
                val (id, list) = line.split('\t', limit = 2)
                // Only show emoji the system font can actually draw.
                id to list.split(' ').filter { it.isNotEmpty() && paint.hasGlyph(it) }
            }
        categories = result
        return result
    }
}

private object RecentEmoji {
    fun get(context: Context): List<String> =
        context.getSharedPreferences("emoji", Context.MODE_PRIVATE).getString("recent", "")!!
            .split(' ').filter { it.isNotEmpty() }

    fun add(context: Context, emoji: String) {
        val list = (listOf(emoji) + get(context).filter { it != emoji }).take(32)
        context.getSharedPreferences("emoji", Context.MODE_PRIVATE).edit().putString("recent", list.joinToString(" ")).apply()
    }
}

private val categoryNames = mapOf(
    "smileys" to "Carinhas", "people" to "Pessoas", "nature" to "Natureza", "food" to "Comida", "travel" to "Lugares e viagens",
    "activities" to "Atividades", "objects" to "Objetos", "symbols" to "Símbolos", "flags" to "Bandeiras",
)

private val categoryIcons = mapOf(
    "recent" to Ic.clock,
    "smileys" to Ic.smiley,
    "people" to Ic.person,
    "nature" to Ic.leaf,
    "food" to Ic.coffee,
    "travel" to Ic.car,
    "activities" to Ic.ball,
    "objects" to Ic.objects,
    "symbols" to Ic.symbols,
    "flags" to Ic.flag,
)

/**
 * The toolbar line while a panel is open: the way back to the letters, what this is, and the
 * actions that apply to it.
 */
@Composable
fun PanelBar(controller: KeyboardController) {
    val colors = LocalKeyboardColors.current
    val result = controller.toolResult
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconKey(Ic.keyboard, "Voltar às letras", tint = colors.text) {
            when {
                controller.panel != Panel.PREVIEW -> controller.showPanel(Panel.KEYBOARD)
                result?.writing == true -> controller.cancelRevision()
                else -> controller.closeToolResult()
            }
        }
        Spacer(Modifier.width(3.dp))
        val target = remember(controller.panel) { if (controller.panel == Panel.TOOLS) controller.toolTarget() else null }
        Column(Modifier.weight(1f)) {
            Text(
                when (controller.panel) {
                    Panel.EMOJI -> "Emojis"
                    Panel.CLIPBOARD -> "Área de transferência"
                    Panel.TOOLS -> "Ferramentas de IA"
                    Panel.SNIPPETS -> "Respostas salvas"
                    Panel.PREVIEW -> if (result?.writing == true) controller.revisingLabel.trimEnd('…', '.') else result?.tool?.label.orEmpty()
                    else -> ""
                },
                color = colors.text, style = KType.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (target != null) Text(target, color = colors.textMuted, style = KType.small, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when (controller.panel) {
            Panel.EMOJI -> RepeatKey(controller)
            Panel.CLIPBOARD -> if (controller.clipboard.items.any { !it.pinned }) IconKey(Ic.broom, "Limpar") { controller.clipboard.clear() }
            Panel.TOOLS -> PillKey("Pedir por voz", icon = Ic.micFill, primary = true, height = 36.dp) { controller.startVoiceInstruction() }
            Panel.SNIPPETS -> PillKey("Editar", icon = Ic.pencil, height = 36.dp) { controller.openApp(MainActivity.ROUTE_SNIPPETS) }
            Panel.PREVIEW -> if (result != null && !result.writing && result.tool.mode == ToolMode.REWRITE && result.original.isNotBlank()) {
                PillKey(if (controller.showingOriginal) "Ver novo" else "Ver original", height = 36.dp) { controller.toggleOriginal() }
            }
            else -> Unit
        }
    }
}

/** Backspace for panels: one tap erases once, holding keeps erasing. */
@Composable
private fun RepeatKey(controller: KeyboardController) {
    val colors = LocalKeyboardColors.current
    val scope = rememberCoroutineScope()
    var down by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(52.dp, 40.dp)
            .clip(RoundedCornerShape(50))
            .background(if (down) colors.functionKeyPressed else colors.functionKey)
            .semantics { role = Role.Button; contentDescription = "Apagar"; onClick { controller.onBackspace(false); true } }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    down = true
                    controller.onBackspace(repeat = false)
                    val job = scope.launch {
                        delay(380)
                        while (true) { controller.onBackspace(repeat = true); delay(55) }
                    }
                    tryAwaitRelease()
                    job.cancel()
                    down = false
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Ic.backspace, null, tint = colors.text, modifier = Modifier.size(22.dp))
    }
}

/** Every emoji in one continuous list; the tabs jump to a group and follow the scrolling. */
@Composable
fun EmojiPanel(controller: KeyboardController, modifier: Modifier = Modifier) {
    val colors = LocalKeyboardColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var categories by remember { mutableStateOf<List<EmojiCategory>>(emptyList()) }
    // Read once: the list must not move under the finger while the user picks several.
    val recents = remember { if (controller.privateField) emptyList() else RecentEmoji.get(context) }
    LaunchedEffect(Unit) {
        val data = withContext(Dispatchers.Default) { EmojiData.load(context) }
        categories = listOfNotNull(if (recents.isEmpty()) null else EmojiCategory("recent", "Recentes", Ic.clock, recents)) +
            data.map { (id, list) -> EmojiCategory(id, categoryNames[id] ?: id, categoryIcons[id] ?: Ic.smiley, list) }
    }
    val starts = remember(categories) { categories.runningFold(0) { at, c -> at + c.emojis.size + 1 } }
    val grid = rememberLazyGridState()
    val current by remember(starts) { derivedStateOf { starts.indexOfLast { it <= grid.firstVisibleItemIndex }.coerceIn(0, (categories.size - 1).coerceAtLeast(0)) } }

    Column(modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(44.dp),
            state = grid,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 4.dp),
        ) {
            categories.forEach { category ->
                item(key = category.id, span = { GridItemSpan(maxLineSpan) }, contentType = "nome") {
                    Text(category.name, color = colors.textMuted, style = KType.small, modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 3.dp))
                }
                items(category.emojis, key = { category.id + it }, contentType = { "emoji" }) { emoji ->
                    Box(
                        Modifier.aspectRatio(1f).touchable(RoundedCornerShape(12.dp), Color.Transparent) {
                            controller.commitText(emoji)
                            if (!controller.privateField) RecentEmoji.add(context, emoji)
                        },
                        contentAlignment = Alignment.Center,
                    ) { Text(emoji, fontSize = 27.sp) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            categories.forEachIndexed { i, category ->
                IconKey(category.icon, category.name, active = i == current, size = 36.dp) { scope.launch { grid.scrollToItem(starts[i]) } }
            }
        }
    }
}

@Composable
fun ClipboardPanel(controller: KeyboardController, modifier: Modifier = Modifier) {
    val colors = LocalKeyboardColors.current
    val items = controller.clipboard.items
    if (items.isEmpty()) {
        EmptyPanel(if (controller.privateField) "Em campos privados nada é guardado." else "O que você copiar aparece aqui e some depois de uma hora.\nPara guardar por mais tempo, fixe.")
        return
    }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(items, key = { it.time.toString() + it.text.hashCode() }) { item ->
            Row(
                Modifier
                    .animateItem()
                    .fillMaxWidth()
                    .touchable(RoundedCornerShape(16.dp), colors.key) { controller.commitText(item.text) }
                    .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(item.text.trim(), color = colors.text, style = KType.body, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconKey(if (item.pinned) Ic.pinFill else Ic.pin, if (item.pinned) "Desafixar" else "Fixar", size = 40.dp, tint = if (item.pinned) colors.accent else null) {
                    controller.clipboard.togglePin(item)
                }
                IconKey(Ic.x, "Remover", size = 40.dp) { controller.clipboard.remove(item) }
            }
        }
    }
}

@Composable
internal fun EmptyPanel(text: String, action: (@Composable () -> Unit)? = null) {
    val colors = LocalKeyboardColors.current
    Column(
        Modifier.fillMaxSize().padding(horizontal = 34.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, color = colors.textMuted, style = KType.body, textAlign = TextAlign.Center)
        action?.invoke()
    }
}

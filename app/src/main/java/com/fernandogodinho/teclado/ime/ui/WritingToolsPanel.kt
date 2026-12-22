package com.fernandogodinho.teclado.ime.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fernandogodinho.teclado.engine.WritingTool
import com.fernandogodinho.teclado.ime.KeyboardController
import com.fernandogodinho.teclado.ui.theme.Ic

private val toolIcons: Map<WritingTool, ImageVector> = mapOf(
    WritingTool.REVISE to Ic.sparkle,
    WritingTool.FIX to Ic.pencil,
    WritingTool.CLEARER to Ic.lightbulb,
    WritingTool.SIMPLER to Ic.textSize,
    WritingTool.FORMAL to Ic.briefcase,
    WritingTool.FRIENDLY to Ic.kind,
    WritingTool.CASUAL to Ic.wink,
    WritingTool.ASSERTIVE to Ic.speak,
    WritingTool.PROFESSIONAL to Ic.headset,
    WritingTool.SHORTER to Ic.shorter,
    WritingTool.EXPAND to Ic.longer,
    WritingTool.BULLETS to Ic.bullets,
    WritingTool.EMAIL to Ic.envelope,
    WritingTool.SUMMARY to Ic.article,
    WritingTool.REPLY to Ic.reply,
    WritingTool.PENDING to Ic.chats,
    WritingTool.AMBIGUITY to Ic.question,
    WritingTool.COHERENCE to Ic.checks,
    WritingTool.SYNONYMS to Ic.synonyms,
    WritingTool.TO_ENGLISH to Ic.translate,
    WritingTool.TO_SPANISH to Ic.translate,
    WritingTool.TO_PORTUGUESE to Ic.translate,
)

/** Tools grouped the way people think about them. */
private val toolGroups: List<Pair<String, List<WritingTool>>> = listOf(
    "Corrigir e reescrever" to listOf(WritingTool.REVISE, WritingTool.FIX, WritingTool.CLEARER, WritingTool.SIMPLER, WritingTool.SHORTER, WritingTool.EXPAND, WritingTool.BULLETS, WritingTool.EMAIL),
    "Tom" to listOf(WritingTool.FORMAL, WritingTool.FRIENDLY, WritingTool.CASUAL, WritingTool.ASSERTIVE, WritingTool.PROFESSIONAL),
    "Responder à mensagem copiada" to listOf(WritingTool.REPLY, WritingTool.PENDING),
    "Analisar" to listOf(WritingTool.SUMMARY, WritingTool.AMBIGUITY, WritingTool.COHERENCE, WritingTool.SYNONYMS),
    "Traduzir" to listOf(WritingTool.TO_ENGLISH, WritingTool.TO_SPANISH, WritingTool.TO_PORTUGUESE),
)

/** Rewrite, fix, change tone, summarise or translate, all on the phone. */
@Composable
fun WritingToolsPanel(controller: KeyboardController, modifier: Modifier = Modifier) {
    val colors = LocalKeyboardColors.current
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        toolGroups.forEachIndexed { i, (title, tools) ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(title, color = colors.textMuted, style = KType.small, modifier = Modifier.padding(start = 6.dp, top = if (i == 0) 2.dp else 10.dp, bottom = 1.dp))
            }
            items(tools) { tool ->
                Row(
                    Modifier.height(46.dp).touchable(RoundedCornerShape(15.dp), colors.key) { controller.runTool(tool) }.padding(horizontal = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(toolIcons[tool] ?: Ic.sparkle, null, tint = colors.accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(tool.label, color = colors.text, style = KType.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

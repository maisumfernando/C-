package com.fernandogodinho.teclado.ime.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fernandogodinho.teclado.ui.theme.Fonts
import com.fernandogodinho.teclado.ui.theme.mix

/** Text styles of the keyboard window. */
internal object KType {
    val title = TextStyle(fontFamily = Fonts.display, fontWeight = FontWeight(600), fontSize = 16.sp, lineHeight = 20.sp, letterSpacing = (-0.1).sp)
    val body = TextStyle(fontFamily = Fonts.text, fontWeight = FontWeight(500), fontSize = 15.sp, lineHeight = 20.sp)
    val small = TextStyle(fontFamily = Fonts.text, fontWeight = FontWeight(500), fontSize = 13.sp, lineHeight = 17.sp)
    val reading = TextStyle(fontFamily = Fonts.text, fontWeight = FontWeight(400), fontSize = 18.sp, lineHeight = 26.sp)
}

/** Background that darkens while the finger is on it, like the keys do. */
@Composable
internal fun Modifier.touchable(shape: androidx.compose.ui.graphics.Shape, fill: Color, enabled: Boolean = true, label: String? = null, onClick: () -> Unit): Modifier {
    val colors = LocalKeyboardColors.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val target = if (!pressed) fill else if (fill.alpha == 0f) colors.text.copy(alpha = 0.10f) else mix(fill, colors.text, 0.14f)
    val background by animateColorAsState(target, label = "toque")
    return clip(shape).background(background).clickable(source, indication = null, enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick)
}

/** Rows that scroll sideways fade at the edge that hides something. */
internal fun Modifier.fadingEdges(scroll: ScrollState, width: Dp = 22.dp): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val w = width.toPx()
    if (scroll.value > 0) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), endX = w), blendMode = BlendMode.DstIn, size = Size(w, size.height))
    if (scroll.canScrollForward) {
        drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - w), blendMode = BlendMode.DstIn, topLeft = Offset(size.width - w, 0f), size = Size(w, size.height))
    }
}

/** An icon alone. The touch area is always comfortable, whatever the size of the drawing. */
@Composable
internal fun IconKey(
    icon: ImageVector, description: String, modifier: Modifier = Modifier, active: Boolean = false, size: Dp = 42.dp, tint: Color? = null, fill: Color = Color.Transparent, onClick: () -> Unit,
) {
    val colors = LocalKeyboardColors.current
    Box(modifier.size(size).touchable(CircleShape, if (active) colors.chip else fill, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = tint ?: if (active) colors.accent else colors.textMuted, modifier = Modifier.size(22.dp))
    }
}

/** A button with text, as wide as the text needs. */
@Composable
internal fun PillKey(
    label: String, modifier: Modifier = Modifier, icon: ImageVector? = null, primary: Boolean = false, fill: Color? = null, ink: Color? = null, height: Dp = 40.dp, enabled: Boolean = true, onClick: () -> Unit,
) {
    val colors = LocalKeyboardColors.current
    val background = fill ?: if (primary) colors.accent else colors.functionKey
    val content = (ink ?: if (primary) colors.onAccent else colors.text).let { if (enabled) it else it.copy(alpha = 0.4f) }
    Row(
        modifier.height(height).touchable(RoundedCornerShape(50), if (enabled) background else background.copy(alpha = 0.5f), enabled, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = content, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, color = content, style = KType.body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** An offer in the toolbar: what will happen, one tap away. */
@Composable
internal fun OfferChip(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = LocalKeyboardColors.current
    Row(
        modifier.height(36.dp).touchable(RoundedCornerShape(50), colors.chip, onClick = onClick).padding(start = 12.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = colors.accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = colors.text, style = KType.body, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

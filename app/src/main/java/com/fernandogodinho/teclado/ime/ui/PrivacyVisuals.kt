package com.fernandogodinho.teclado.ime.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fernandogodinho.teclado.ui.theme.Ic

/** Faint incognito mark across the keys while private mode is on (it never intercepts touches). */
@Composable
fun PrivateWatermark(modifier: Modifier = Modifier) {
    val colors = LocalKeyboardColors.current
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Icon(Ic.incognitoOn, null, tint = colors.text.copy(alpha = if (colors.isDark) 0.09f else 0.07f), modifier = Modifier.size(170.dp))
    }
}

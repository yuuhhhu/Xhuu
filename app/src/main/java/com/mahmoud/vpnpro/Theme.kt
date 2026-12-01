package com.mahmoud.vpnpro

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Cyan = Color(0xFF22D3EE)
val Green = Color(0xFF34D399)
val Amber = Color(0xFFFBBF24)
val Muted = Color(0xFF7C8DA0)

private val Dark = darkColorScheme(primary = Cyan, onPrimary = Color(0xFF04121A), background = Color(0xFF05080F),
    surface = Color(0xFF0E1722), onSurface = Color(0xFFE6F1F5), surfaceVariant = Color(0xFF152231))
private val Light = lightColorScheme(primary = Color(0xFF0E7490))

@Composable fun AppTheme(dark: Boolean, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)

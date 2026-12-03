package com.mahmoud.vpnpro

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Gold = Color(0xFFFFD21F)
val Cyan = Gold
val PanelColor = Color(0xFF1B1745)
val Maroon = Color(0xFF6B1030)
val Green = Color(0xFF34D399)
val Amber = Color(0xFFFBBF24)
val Muted = Color(0xFF9A96C8)

private val Dark = darkColorScheme(primary = Gold, onPrimary = Color(0xFF1A1500), background = Color(0xFF110E2B),
    surface = Color(0xFF1B1745), onSurface = Color(0xFFEDEBFF), surfaceVariant = Color(0xFF241F55))
private val Light = lightColorScheme(primary = Color(0xFF0E7490))

@Composable fun AppTheme(dark: Boolean, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)

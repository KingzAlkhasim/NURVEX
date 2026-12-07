package com.nurvex.app
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Blue = Color(0xFF1E6FD9); val Teal = Color(0xFF0FA3A3); val SosRed = Color(0xFFD32F2F)
private val Light = lightColorScheme(primary = Blue, secondary = Teal, background = Color(0xFFF6FAFC), surface = Color.White, onPrimary = Color.White)
private val Dark = darkColorScheme(primary = Color(0xFF7AB3FF), secondary = Color(0xFF3FD0CB), background = Color(0xFF0E1621), surface = Color(0xFF16222F))

@Composable fun NurvexTheme(dark: Boolean, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)

package com.gesturetransfer.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Brand palette
val NeonBlue   = Color(0xFF0FF0FC)
val DeepNavy   = Color(0xFF0A0E1A)
val ElectricPurple = Color(0xFF7B2FFF)
val SoftWhite  = Color(0xFFF0F4FF)
val SuccessGreen = Color(0xFF00E676)
val WarnOrange = Color(0xFFFF6D00)
val ErrorRed   = Color(0xFFFF1744)

private val DarkColorScheme = darkColorScheme(
    primary          = NeonBlue,
    onPrimary        = DeepNavy,
    secondary        = ElectricPurple,
    onSecondary      = SoftWhite,
    background       = DeepNavy,
    onBackground     = SoftWhite,
    surface          = Color(0xFF111827),
    onSurface        = SoftWhite,
    error            = ErrorRed,
    onError          = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary          = ElectricPurple,
    onPrimary        = Color.White,
    secondary        = NeonBlue,
    onSecondary      = DeepNavy,
    background       = SoftWhite,
    onBackground     = DeepNavy,
    surface          = Color.White,
    onSurface        = DeepNavy,
    error            = ErrorRed,
    onError          = Color.White
)

@Composable
fun GestureTransferTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(),
        content = content
    )
}

package com.hadramout.mobile.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF075985), onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE), onPrimaryContainer = Color(0xFF102A43),
    secondary = Color(0xFF0F766E), onSecondary = Color.White,
    background = Color(0xFFF7FAFC), onBackground = Color(0xFF172B40),
    surface = Color(0xFFF7FAFC), onSurface = Color(0xFF172B40)
)
private val Dark = darkColorScheme(
    primary = Color(0xFF7DD3FC), onPrimary = Color(0xFF082F49),
    primaryContainer = Color(0xFF164E63), onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFF5EEAD4), onSecondary = Color(0xFF042F2E),
    background = Color(0xFF101923), onBackground = Color(0xFFE7EEF5),
    surface = Color(0xFF101923), onSurface = Color(0xFFE7EEF5)
)

@Composable
fun HadramoutTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}

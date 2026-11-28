package com.dx9901mk5.dxvoiceloghelper.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val HelperDarkColors = darkColorScheme(
    primary = Color(0xFFFF8A3D),
    onPrimary = Color(0xFF1A0D00),
    primaryContainer = Color(0xFF4A250B),
    onPrimaryContainer = Color(0xFFFFDCC4),
    secondary = Color(0xFF5AD6A0),
    onSecondary = Color(0xFF002114),
    secondaryContainer = Color(0xFF143A2A),
    onSecondaryContainer = Color(0xFFC5F7DF),
    tertiary = Color(0xFF7CC4FF),
    onTertiary = Color(0xFF001E30),
    background = Color(0xFF121419),
    onBackground = Color(0xFFECEEF4),
    surface = Color(0xFF181B22),
    onSurface = Color(0xFFECEEF4),
    surfaceVariant = Color(0xFF232833),
    onSurfaceVariant = Color(0xFFB7C0CF),
    outline = Color(0xFF3A4252),
    error = Color(0xFFFF7A7A),
    errorContainer = Color(0xFF4A1818),
    onErrorContainer = Color(0xFFFFD6D6)
)

@Composable
fun DxVoiceHelperTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = HelperDarkColors,
        content = content
    )
}

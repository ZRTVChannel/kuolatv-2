package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val KuolaDarkColorScheme = darkColorScheme(
    primary = KuolaCyan,
    onPrimary = KuolaBackground,
    secondary = KuolaPurple,
    tertiary = KuolaOrange,
    background = KuolaBackground,
    onBackground = KuolaTextPrimary,
    surface = KuolaCard,
    onSurface = KuolaTextPrimary,
    surfaceVariant = KuolaCardElevated,
    onSurfaceVariant = KuolaTextSecondary
)

@Composable
fun KuolaTvTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = KuolaDarkColorScheme,
        typography = Typography,
        content = content
    )
}

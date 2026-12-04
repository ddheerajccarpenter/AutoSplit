package com.autosplit.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable

@Composable
fun AutoSplitTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) {
        AutoSplitDarkColorScheme
    } else {
        AutoSplitLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AutoSplitTypography,
        shapes = AutoSplitShapes,
        content = content
    )
}

package com.autosplit.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import com.autosplit.app.core.motion.rememberReducedMotionEnabled

val LocalExpressiveMotionEnabled = staticCompositionLocalOf { true }

@Composable
fun AutoSplitTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val colorScheme = if (darkTheme) {
        AutoSplitDarkColorScheme
    } else {
        AutoSplitLightColorScheme
    }

    CompositionLocalProvider(LocalExpressiveMotionEnabled provides !reducedMotion) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AutoSplitTypography,
            shapes = AutoSplitShapes,
            content = content
        )
    }
}

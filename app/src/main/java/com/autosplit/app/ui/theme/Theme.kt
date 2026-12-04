package com.autosplit.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.autosplit.app.core.motion.LocalPressOwners
import androidx.compose.runtime.staticCompositionLocalOf
import com.autosplit.app.core.motion.rememberReducedMotionEnabled

val LocalExpressiveMotionEnabled = staticCompositionLocalOf { true }
val LocalAutoSplitDarkTheme = staticCompositionLocalOf { false }
val LocalAutoSplitExtendedColors = staticCompositionLocalOf { LightExtendedColors }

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
    val extendedColors = if (darkTheme) {
        DarkExtendedColors
    } else {
        LightExtendedColors
    }

    CompositionLocalProvider(
        LocalExpressiveMotionEnabled provides !reducedMotion,
        LocalPressOwners provides remember { mutableSetOf() },
        LocalAutoSplitDarkTheme provides darkTheme,
        LocalAutoSplitExtendedColors provides extendedColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AutoSplitTypography,
            shapes = AutoSplitShapes,
            content = content
        )
    }
}

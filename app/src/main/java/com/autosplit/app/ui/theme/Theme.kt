package com.autosplit.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.autosplit.app.core.motion.AutoSplitMotion
import com.autosplit.app.core.motion.LocalPressOwners
import com.autosplit.app.core.motion.rememberReducedMotionEnabled

val LocalExpressiveMotionEnabled = staticCompositionLocalOf { true }
val LocalAutoSplitDarkTheme = staticCompositionLocalOf { false }
val LocalThemeDarkProgress = staticCompositionLocalOf { 0f }
val LocalAutoSplitExtendedColors = staticCompositionLocalOf { LightExtendedColors }

@Composable
private fun animatedColor(
    target: Color,
    animated: Boolean,
    label: String
): Color {
    val value by animateColorAsState(
        targetValue = target,
        animationSpec = if (animated) AutoSplitMotion.themeColorSpec() else snap(),
        label = label
    )
    return value
}

@Composable
private fun rememberAnimatedColorScheme(
    target: ColorScheme,
    animated: Boolean
): ColorScheme {
    return target.copy(
        primary = animatedColor(target.primary, animated, "primary"),
        onPrimary = animatedColor(target.onPrimary, animated, "onPrimary"),
        primaryContainer = animatedColor(target.primaryContainer, animated, "primaryContainer"),
        onPrimaryContainer = animatedColor(target.onPrimaryContainer, animated, "onPrimaryContainer"),
        secondary = animatedColor(target.secondary, animated, "secondary"),
        onSecondary = animatedColor(target.onSecondary, animated, "onSecondary"),
        secondaryContainer = animatedColor(target.secondaryContainer, animated, "secondaryContainer"),
        onSecondaryContainer = animatedColor(target.onSecondaryContainer, animated, "onSecondaryContainer"),
        tertiary = animatedColor(target.tertiary, animated, "tertiary"),
        onTertiary = animatedColor(target.onTertiary, animated, "onTertiary"),
        tertiaryContainer = animatedColor(target.tertiaryContainer, animated, "tertiaryContainer"),
        onTertiaryContainer = animatedColor(target.onTertiaryContainer, animated, "onTertiaryContainer"),
        background = animatedColor(target.background, animated, "background"),
        onBackground = animatedColor(target.onBackground, animated, "onBackground"),
        surface = animatedColor(target.surface, animated, "surface"),
        onSurface = animatedColor(target.onSurface, animated, "onSurface"),
        surfaceVariant = animatedColor(target.surfaceVariant, animated, "surfaceVariant"),
        onSurfaceVariant = animatedColor(target.onSurfaceVariant, animated, "onSurfaceVariant"),
        surfaceContainerLowest = animatedColor(target.surfaceContainerLowest, animated, "surfaceContainerLowest"),
        surfaceContainerLow = animatedColor(target.surfaceContainerLow, animated, "surfaceContainerLow"),
        surfaceContainer = animatedColor(target.surfaceContainer, animated, "surfaceContainer"),
        surfaceContainerHigh = animatedColor(target.surfaceContainerHigh, animated, "surfaceContainerHigh"),
        surfaceContainerHighest = animatedColor(target.surfaceContainerHighest, animated, "surfaceContainerHighest"),
        outline = animatedColor(target.outline, animated, "outline"),
        outlineVariant = animatedColor(target.outlineVariant, animated, "outlineVariant"),
        error = animatedColor(target.error, animated, "error"),
        onError = animatedColor(target.onError, animated, "onError"),
        errorContainer = animatedColor(target.errorContainer, animated, "errorContainer"),
        onErrorContainer = animatedColor(target.onErrorContainer, animated, "onErrorContainer")
    )
}

@Composable
private fun rememberAnimatedExtendedColors(
    target: AutoSplitExtendedColors,
    animated: Boolean
): AutoSplitExtendedColors {
    return AutoSplitExtendedColors(
        heroSurface = animatedColor(target.heroSurface, animated, "heroSurface"),
        onHeroSurface = animatedColor(target.onHeroSurface, animated, "onHeroSurface"),
        onHeroSurfaceMuted = animatedColor(target.onHeroSurfaceMuted, animated, "onHeroSurfaceMuted"),
        heroBorder = animatedColor(target.heroBorder, animated, "heroBorder"),
        glassBarBase = animatedColor(target.glassBarBase, animated, "glassBarBase"),
        glassLensBase = animatedColor(target.glassLensBase, animated, "glassLensBase"),
        glassBottomEdge = animatedColor(target.glassBottomEdge, animated, "glassBottomEdge"),
        glassRimTopLeft = animatedColor(target.glassRimTopLeft, animated, "glassRimTopLeft")
    )
}

@Composable
fun AutoSplitTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val animateTheme = !reducedMotion
    val targetColorScheme = if (darkTheme) AutoSplitDarkColorScheme else AutoSplitLightColorScheme
    val targetExtendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors

    val colorScheme = rememberAnimatedColorScheme(targetColorScheme, animateTheme)
    val extendedColors = rememberAnimatedExtendedColors(targetExtendedColors, animateTheme)
    val darkProgress by animateFloatAsState(
        targetValue = if (darkTheme) 1f else 0f,
        animationSpec = if (animateTheme) {
            tween(durationMillis = AutoSplitMotion.THEME_COLOR_MS, easing = FastOutSlowInEasing)
        } else {
            snap()
        },
        label = "darkProgress"
    )

    CompositionLocalProvider(
        LocalExpressiveMotionEnabled provides !reducedMotion,
        LocalPressOwners provides remember { mutableSetOf() },
        LocalAutoSplitDarkTheme provides darkTheme,
        LocalThemeDarkProgress provides darkProgress,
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

package com.autosplit.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Warm off-white, charcoal, and muted sage palette aligned with wireframe
internal val WarmOffWhite = Color(0xFFFAF8F4)
internal val WarmSurfaceLow = Color(0xFFF1EEE8)
internal val WarmSurfaceContainer = Color(0xFFEAE6DE)
internal val WarmSurfaceHigh = Color(0xFFE1DDD4)
internal val WarmSurfaceHighest = Color(0xFFD7D2C8)
internal val SolidPaperWhite = Color(0xFFFFFFFF)

internal val CharcoalInk = Color(0xFF1A201D)
internal val CharcoalMuted = Color(0xFF555D58)

// Deep charcoal hero surface for Room spending & My share
val HeroCharcoalSurface = Color(0xFF262F2A)
val OnHeroCharcoal = Color(0xFFFFFFFF)
val OnHeroCharcoalMuted = Color(0xFFD0D6D2)

internal val MutedSage = Color(0xFF4C6752)
internal val SageContainer = Color(0xFFC5D5C6)
internal val OnSageContainer = Color(0xFF162419)

internal val WarmBronze = Color(0xFF6B5B45)
internal val WarmBronzeContainer = Color(0xFFEEE3D3)
internal val OnWarmBronzeContainer = Color(0xFF282016)

internal val WarmOutline = Color(0xFF818782)
internal val WarmOutlineVariant = Color(0xFFD8D0C4)

internal val ErrorInk = Color(0xFFB3261E)
internal val ErrorSurface = Color(0xFFF9DEDC)
internal val OnErrorSurface = Color(0xFF410E0B)

// Dark theme counterpart preserving hierarchy and accessible contrast
internal val DarkSurface = Color(0xFF151816)
internal val DarkSurfaceLow = Color(0xFF1C201D)
internal val DarkSurfaceContainer = Color(0xFF232824)
internal val DarkSurfaceHigh = Color(0xFF2B302C)
internal val DarkSurfaceHighest = Color(0xFF333935)
internal val DarkSolidInput = Color(0xFF1B1F1C)

internal val DarkInk = Color(0xFFEAE7E1)
internal val DarkMutedInk = Color(0xFFB4B9B3)

internal val DarkSage = Color(0xFFA6C8AC)
internal val OnDarkSage = Color(0xFF152A1A)
internal val DarkSageContainer = Color(0xFF324A37)
internal val OnDarkSageContainer = Color(0xFFD8E4D9)

internal val DarkOutline = Color(0xFF8A918B)
internal val DarkOutlineVariant = Color(0xFF3E453F)

internal val DarkError = Color(0xFFF2B8B5)
internal val OnDarkError = Color(0xFF601410)
internal val DarkErrorContainer = Color(0xFF8C1D18)
internal val OnDarkErrorContainer = Color(0xFFF9DEDC)

val AutoSplitLightColorScheme = lightColorScheme(
    primary = MutedSage,
    onPrimary = Color.White,
    primaryContainer = SageContainer,
    onPrimaryContainer = OnSageContainer,
    secondary = MutedSage,
    onSecondary = Color.White,
    secondaryContainer = SageContainer,
    onSecondaryContainer = OnSageContainer,
    tertiary = WarmBronze,
    onTertiary = Color.White,
    tertiaryContainer = WarmBronzeContainer,
    onTertiaryContainer = OnWarmBronzeContainer,
    background = WarmOffWhite,
    onBackground = CharcoalInk,
    surface = WarmOffWhite,
    onSurface = CharcoalInk,
    surfaceVariant = WarmSurfaceContainer,
    onSurfaceVariant = CharcoalMuted,
    surfaceContainerLowest = SolidPaperWhite,
    surfaceContainerLow = WarmSurfaceLow,
    surfaceContainer = WarmSurfaceContainer,
    surfaceContainerHigh = WarmSurfaceHigh,
    surfaceContainerHighest = WarmSurfaceHighest,
    outline = WarmOutline,
    outlineVariant = WarmOutlineVariant,
    error = ErrorInk,
    onError = Color.White,
    errorContainer = ErrorSurface,
    onErrorContainer = OnErrorSurface
)

val AutoSplitDarkColorScheme = darkColorScheme(
    primary = DarkSage,
    onPrimary = OnDarkSage,
    primaryContainer = DarkSageContainer,
    onPrimaryContainer = OnDarkSageContainer,
    secondary = DarkSage,
    onSecondary = OnDarkSage,
    secondaryContainer = DarkSageContainer,
    onSecondaryContainer = OnDarkSageContainer,
    tertiary = Color(0xFFD5C3AA),
    onTertiary = Color(0xFF33281A),
    tertiaryContainer = Color(0xFF4D3E2B),
    onTertiaryContainer = Color(0xFFEEE3D3),
    background = DarkSurface,
    onBackground = DarkInk,
    surface = DarkSurface,
    onSurface = DarkInk,
    surfaceVariant = DarkSurfaceContainer,
    onSurfaceVariant = DarkMutedInk,
    surfaceContainerLowest = DarkSolidInput,
    surfaceContainerLow = DarkSurfaceLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceHigh,
    surfaceContainerHighest = DarkSurfaceHighest,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = DarkError,
    onError = OnDarkError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = OnDarkErrorContainer
)

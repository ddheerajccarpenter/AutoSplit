package com.autosplit.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Light mode: warm ivory background, near-white surfaces, dark ink, and dark-blue (#173B6C) primary accent
internal val WarmIvory = Color(0xFFFAF8F0)
internal val NearWhitePaper = Color(0xFFFFFFFF)
internal val WarmSurfaceLow = Color(0xFFF3F0E6)
internal val WarmSurfaceContainer = Color(0xFFEAE6DA)
internal val WarmSurfaceHigh = Color(0xFFE1DCCE)
internal val WarmSurfaceHighest = Color(0xFFD7D1C1)

internal val InkDark = Color(0xFF111824)
internal val InkMuted = Color(0xFF475264)

internal val DeepBluePrimary = Color(0xFF173B6C)
internal val DeepBlueContainer = Color(0xFFD5E2F6)
internal val OnDeepBlueContainer = Color(0xFF0C2344)

internal val SlateBlueSecondary = Color(0xFF2A4E82)
internal val SlateBlueContainer = Color(0xFFE1EAF8)
internal val OnSlateBlueContainer = Color(0xFF12294A)

internal val WarmBronze = Color(0xFF7A5828)
internal val WarmBronzeContainer = Color(0xFFF3E6D1)
internal val OnWarmBronzeContainer = Color(0xFF2C1F0A)

internal val CoolOutline = Color(0xFF6B7587)
internal val CoolOutlineVariant = Color(0xFFCFD6E2)

internal val ErrorInk = Color(0xFFB3261E)
internal val ErrorSurface = Color(0xFFF9DEDC)
internal val OnErrorSurface = Color(0xFF410E0B)

// Dark mode: pure black #000000 main background, near-black elevated surfaces,
// dark-blue family (#173B6C) for filled/selected elements, and lighter blue/near-white for text & outlines
internal val PureBlack = Color(0xFF000000)
internal val DarkSurfaceLowest = Color(0xFF0B0E14)
internal val DarkSurfaceLow = Color(0xFF10151F)
internal val DarkSurfaceContainer = Color(0xFF161D2B)
internal val DarkSurfaceHigh = Color(0xFF1E2738)
internal val DarkSurfaceHighest = Color(0xFF263248)

internal val DarkInk = Color(0xFFF2F5FA)
internal val DarkMutedInk = Color(0xFFB8C3D6)

internal val LightBlueOnBlack = Color(0xFF85B2FA)
internal val OnLightBlue = Color(0xFF062045)
internal val DarkBlueFilledContainer = Color(0xFF173B6C)
internal val OnDarkBlueFilledContainer = Color(0xFFECF3FF)

internal val DarkOutline = Color(0xFF8498B8)
internal val DarkOutlineVariant = Color(0xFF2A364B)

internal val DarkError = Color(0xFFF2B8B5)
internal val OnDarkError = Color(0xFF601410)
internal val DarkErrorContainer = Color(0xFF8C1D18)
internal val OnDarkErrorContainer = Color(0xFFF9DEDC)

// Extended semantic tokens for hero overview cards and liquid glass chrome
data class AutoSplitExtendedColors(
    val heroSurface: Color,
    val onHeroSurface: Color,
    val onHeroSurfaceMuted: Color,
    val heroBorder: Color,
    val glassBarBase: Color,
    val glassLensBase: Color,
    val glassBottomEdge: Color,
    val glassRimTopLeft: Color
)

internal val LightExtendedColors = AutoSplitExtendedColors(
    heroSurface = Color(0xFF11223B),
    onHeroSurface = Color.White,
    onHeroSurfaceMuted = Color(0xFFC9D6E8),
    heroBorder = Color.Transparent,
    glassBarBase = NearWhitePaper.copy(alpha = 0.88f),
    glassLensBase = NearWhitePaper.copy(alpha = 0.78f),
    glassBottomEdge = Color(0xFFAEBDD4).copy(alpha = 0.72f),
    glassRimTopLeft = Color.White.copy(alpha = 0.96f)
)

internal val DarkExtendedColors = AutoSplitExtendedColors(
    heroSurface = Color(0xFF0E1A2E),
    onHeroSurface = Color.White,
    onHeroSurfaceMuted = Color(0xFFBFD0EA),
    heroBorder = Color(0xFF243B61),
    glassBarBase = DarkSurfaceLow.copy(alpha = 0.88f),
    glassLensBase = DarkBlueFilledContainer.copy(alpha = 0.80f),
    glassBottomEdge = Color(0xFF496B9E).copy(alpha = 0.56f),
    glassRimTopLeft = Color(0xFF9AC0FF).copy(alpha = 0.58f)
)

// Backwards-compatible aliases kept for any callers referencing theme constants
val HeroCharcoalSurface = Color(0xFF11223B)
val OnHeroCharcoal = Color.White
val OnHeroCharcoalMuted = Color(0xFFC9D6E8)

val AutoSplitLightColorScheme = lightColorScheme(
    primary = DeepBluePrimary,
    onPrimary = Color.White,
    primaryContainer = DeepBlueContainer,
    onPrimaryContainer = OnDeepBlueContainer,
    secondary = SlateBlueSecondary,
    onSecondary = Color.White,
    secondaryContainer = SlateBlueContainer,
    onSecondaryContainer = OnSlateBlueContainer,
    tertiary = WarmBronze,
    onTertiary = Color.White,
    tertiaryContainer = WarmBronzeContainer,
    onTertiaryContainer = OnWarmBronzeContainer,
    background = WarmIvory,
    onBackground = InkDark,
    surface = WarmIvory,
    onSurface = InkDark,
    surfaceVariant = WarmSurfaceContainer,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = NearWhitePaper,
    surfaceContainerLow = WarmSurfaceLow,
    surfaceContainer = WarmSurfaceContainer,
    surfaceContainerHigh = WarmSurfaceHigh,
    surfaceContainerHighest = WarmSurfaceHighest,
    outline = CoolOutline,
    outlineVariant = CoolOutlineVariant,
    error = ErrorInk,
    onError = Color.White,
    errorContainer = ErrorSurface,
    onErrorContainer = OnErrorSurface
)

val AutoSplitDarkColorScheme = darkColorScheme(
    primary = LightBlueOnBlack,
    onPrimary = OnLightBlue,
    primaryContainer = DarkBlueFilledContainer,
    onPrimaryContainer = OnDarkBlueFilledContainer,
    secondary = Color(0xFF99BEF9),
    onSecondary = Color(0xFF072146),
    secondaryContainer = Color(0xFF1B365D),
    onSecondaryContainer = Color(0xFFDFECFF),
    tertiary = Color(0xFFE5C390),
    onTertiary = Color(0xFF38260E),
    tertiaryContainer = Color(0xFF4C391E),
    onTertiaryContainer = Color(0xFFF7E8D2),
    background = PureBlack,
    onBackground = DarkInk,
    surface = PureBlack,
    onSurface = DarkInk,
    surfaceVariant = DarkSurfaceContainer,
    onSurfaceVariant = DarkMutedInk,
    surfaceContainerLowest = DarkSurfaceLowest,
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

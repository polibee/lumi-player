package dev.anilbeesetti.nextplayer.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Apple HIG Minimalist Light Palette (and matching Dark counterpart).
 *
 * Keeps 85%+ of surface area neutral (canvas #F2F2F7 + pure white #FFFFFF cards)
 * and reserves high-saturation accents for four core semantics:
 * primary interaction (blue), healthy/positive (green), danger/error (red), warning (orange).
 */
@Immutable
data class AppleColors(
    val bg: Color,
    val surface: Color,
    val surfaceMuted: Color,
    val label: Color,
    val secondaryLabel: Color,
    val tertiaryLabel: Color,
    val separator: Color,
    val blue: Color,
    val blueTint: Color,
    val green: Color,
    val greenBright: Color,
    val greenTint: Color,
    val red: Color,
    val redBright: Color,
    val redTint: Color,
    val orange: Color,
    val orangeBright: Color,
    val orangeTint: Color,
    val purple: Color,
    val purpleTint: Color,
    val teal: Color,
    val tealTint: Color,
    val segmentedTrack: Color,
)

val AppleLightColors = AppleColors(
    bg = Color(0xFFF2F2F7),
    surface = Color(0xFFFFFFFF),
    surfaceMuted = Color(0xFFE5E5EA),
    label = Color(0xFF000000),
    secondaryLabel = Color(0xA63C3C43),
    tertiaryLabel = Color(0xFF8E8E93),
    separator = Color(0x1F3C3C43),
    blue = Color(0xFF007AFF),
    blueTint = Color(0x1A007AFF),
    green = Color(0xFF248A3D),
    greenBright = Color(0xFF34C759),
    greenTint = Color(0x1F34C759),
    red = Color(0xFFD70015),
    redBright = Color(0xFFFF3B30),
    redTint = Color(0x1AFF3B30),
    orange = Color(0xFFC96A00),
    orangeBright = Color(0xFFFF9500),
    orangeTint = Color(0x1FFF9500),
    purple = Color(0xFF8944AB),
    purpleTint = Color(0x1FAF52DE),
    teal = Color(0xFF0A7E8C),
    tealTint = Color(0x1F30B0C7),
    segmentedTrack = Color(0x1F767680),
)

val AppleDarkColors = AppleColors(
    bg = Color(0xFF000000),
    surface = Color(0xFF1C1C1E),
    surfaceMuted = Color(0xFF2C2C2E),
    label = Color(0xFFFFFFFF),
    secondaryLabel = Color(0xA6EBEBF5),
    tertiaryLabel = Color(0xFF8E8E93),
    separator = Color(0x3D545458),
    blue = Color(0xFF0A84FF),
    blueTint = Color(0x260A84FF),
    green = Color(0xFF30D158),
    greenBright = Color(0xFF30D158),
    greenTint = Color(0x2630D158),
    red = Color(0xFFFF453A),
    redBright = Color(0xFFFF453A),
    redTint = Color(0x26FF453A),
    orange = Color(0xFFFF9F0A),
    orangeBright = Color(0xFFFF9F0A),
    orangeTint = Color(0x26FF9F0A),
    purple = Color(0xFFBF5AF2),
    purpleTint = Color(0x26BF5AF2),
    teal = Color(0xFF64D2FF),
    tealTint = Color(0x2664D2FF),
    segmentedTrack = Color(0x3D767680),
)

object AppleRadii {
    val Card = 18.dp
    val Sheet = 24.dp
    val Button = 13.dp
    val ButtonCompact = 10.dp
    val SegmentedOuter = 11.dp
    val SegmentedThumb = 8.5.dp
    val Thumbnail = 12.dp
    val MetricStrip = 12.dp
}

object AppleSpacing {
    val ScreenHorizontal = 16.dp
    val CardPadding = 16.dp
    val SectionGap = 16.dp
    val RowGap = 12.dp
}

val LocalAppleColors = staticCompositionLocalOf { AppleLightColors }

object AppleTheme {
    val colors: AppleColors
        @Composable
        @ReadOnlyComposable
        get() = LocalAppleColors.current
}

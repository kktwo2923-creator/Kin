package com.ktwo.cts.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.darkColorScheme as miuixDarkColors
import top.yukonga.miuix.kmp.theme.lightColorScheme as miuixLightColors

/** Opaque role colors; the wall and cards stay legible regardless of photo or accent. */
internal data class DesignColors(
    val background: Color,
    val surface: Color,
    val low: Color,
    val high: Color,
    val highest: Color,
    val text: Color,
    val muted: Color,
    val outline: Color,
    val divider: Color,
    val accent: Color,
    val onAccent: Color,
    val accentContainer: Color,
    val onAccentContainer: Color,
    val error: Color,
    val onError: Color,
    val errorContainer: Color,
    val onErrorContainer: Color,
) {
    fun material(base: ColorScheme): ColorScheme = base.copy(
        primary = accent, onPrimary = onAccent, primaryContainer = accentContainer,
        onPrimaryContainer = onAccentContainer, inversePrimary = accentContainer, surfaceTint = accent,
        secondary = accent, onSecondary = onAccent, secondaryContainer = accentContainer,
        onSecondaryContainer = onAccentContainer,
        tertiary = accent, onTertiary = onAccent, tertiaryContainer = accentContainer,
        onTertiaryContainer = onAccentContainer,
        background = background, onBackground = text, surface = surface, onSurface = text,
        surfaceVariant = low, onSurfaceVariant = muted,
        surfaceDim = background, surfaceBright = surface,
        surfaceContainerLowest = surface, surfaceContainerLow = low, surfaceContainer = surface,
        surfaceContainerHigh = high, surfaceContainerHighest = highest,
        outline = outline, outlineVariant = divider, inverseSurface = text, inverseOnSurface = surface,
        error = error, onError = onError, errorContainer = errorContainer, onErrorContainer = onErrorContainer,
    )

    fun nativeMiuix(dark: Boolean): Colors {
        val colors = if (dark) miuixDarkColors() else miuixLightColors()
        return colors.copy(
            primary = accent, onPrimary = onAccent, primaryVariant = accent, onPrimaryVariant = onAccent,
            primaryContainer = accentContainer, onPrimaryContainer = onAccentContainer,
            tertiaryContainer = accentContainer, onTertiaryContainer = onAccentContainer,
            background = background, onBackground = text, onBackgroundVariant = muted,
            surface = surface, onSurface = text, surfaceVariant = low,
            onSurfaceSecondary = muted, onSurfaceVariantSummary = muted, onSurfaceVariantActions = outline,
            surfaceContainer = surface, onSurfaceContainer = text, onSurfaceContainerVariant = muted,
            surfaceContainerHigh = high, onSurfaceContainerHigh = text,
            surfaceContainerHighest = highest, onSurfaceContainerHighest = text,
            outline = outline, dividerLine = divider,
            error = error, onError = onError, errorContainer = errorContainer, onErrorContainer = onErrorContainer,
        )
    }
}

private val MiuixLight = DesignColors(
    Color(0xFFF5F5F5), Color.White, Color(0xFFF0F1F3), Color(0xFFEAECEF), Color(0xFFE4E7EC),
    Color(0xFF17191D), Color(0xFF545D69), Color(0xFF738090), Color(0xFFDADFE6),
    Color(0xFF075DCF), Color.White, Color(0xFFE1EDFF), Color(0xFF123B74),
    Color(0xFFAA2D28), Color.White, Color(0xFFFCE9E7), Color(0xFF681B19),
)
private val MiuixDark = DesignColors(
    Color(0xFF111214), Color(0xFF1F2125), Color(0xFF23262C), Color(0xFF2A2E34), Color(0xFF303640),
    Color(0xFFF2F5FA), Color(0xFFB2BAC7), Color(0xFF8A95A5), Color(0xFF3B434F),
    Color(0xFF82B5FF), Color(0xFF081D39), Color(0xFF203D63), Color(0xFFD6E8FF),
    Color(0xFFFFAFA9), Color(0xFF511413), Color(0xFF472628), Color(0xFFFFD6D2),
)
private val CouiLight = DesignColors(
    Color(0xFFF2F5F4), Color(0xFFFCFEFD), Color(0xFFEAF1ED), Color(0xFFE4ECE8), Color(0xFFDEE8E3),
    Color(0xFF121D18), Color(0xFF455B50), Color(0xFF628175), Color(0xFFD4E1DA),
    Color(0xFF00674C), Color.White, Color(0xFFD5F1E3), Color(0xFF123F30),
    Color(0xFFA82C29), Color.White, Color(0xFFFDEBE8), Color(0xFF651D1A),
)
private val CouiDark = DesignColors(
    Color(0xFF111814), Color(0xFF1B2620), Color(0xFF202E27), Color(0xFF273830), Color(0xFF304138),
    Color(0xFFF0F7F2), Color(0xFFADCCBD), Color(0xFF89A99A), Color(0xFF3B5146),
    Color(0xFF83E3BC), Color(0xFF052C1E), Color(0xFF1C4938), Color(0xFFCEF3E1),
    Color(0xFFFFB3AC), Color(0xFF511818), Color(0xFF492826), Color(0xFFFFD8D3),
)

internal fun UiStyle.designColors(dark: Boolean, snow: Boolean): DesignColors? {
    val base = when (this) {
        UiStyle.MIUIX -> if (dark) MiuixDark else MiuixLight
        UiStyle.COUI -> if (dark) CouiDark else CouiLight
        else -> return null
    }
    // K2 娘 is orthogonal: it can tint the accent, not replace the layout or system style.
    return if (!snow) base else when (this) {
        UiStyle.MIUIX -> if (dark) base.copy(accent = Color(0xFF8ACFFF), accentContainer = Color(0xFF1D3F55))
        else base.copy(accent = Color(0xFF005DA9), accentContainer = Color(0xFFDEF1FD))
        else -> if (dark) base.copy(accent = Color(0xFF84E6CE), accentContainer = Color(0xFF1A4B3D))
        else base.copy(accent = Color(0xFF006A57), accentContainer = Color(0xFFD3F2E7))
    }
}

internal val UiStyle.panelCorner get() = if (this == UiStyle.COUI) 24.dp else 16.dp
internal val UiStyle.groupInset get() = if (this == UiStyle.COUI) 20.dp else 16.dp

private val StandardType = Typography()
private val StandardShapes = Shapes()
private val MiuixType = StandardType.copy(
    headlineLarge = StandardType.headlineLarge.copy(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
    titleLarge = StandardType.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = StandardType.titleMedium.copy(fontWeight = FontWeight.SemiBold),
)
private val CouiType = StandardType.copy(
    headlineLarge = StandardType.headlineLarge.copy(fontSize = 34.sp, lineHeight = 44.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = StandardType.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = StandardType.titleMedium.copy(fontWeight = FontWeight.Medium),
    bodyMedium = StandardType.bodyMedium.copy(lineHeight = 22.sp),
    bodySmall = StandardType.bodySmall.copy(lineHeight = 18.sp),
)
private val MiuixShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(22.dp),
)
private val CouiShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(30.dp),
)
internal val UiStyle.designTypography get() = when (this) {
    UiStyle.MIUIX -> MiuixType
    UiStyle.COUI -> CouiType
    else -> StandardType
}
internal val UiStyle.designShapes get() = when (this) {
    UiStyle.MIUIX -> MiuixShapes
    UiStyle.COUI -> CouiShapes
    else -> StandardShapes
}

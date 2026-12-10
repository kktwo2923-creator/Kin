package com.ktwo.cts.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.data.ThemePalette
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

internal val LocalKinAppearance = compositionLocalOf { KinAppearance() }

/** Monet 现在对四种风格都生效(原先只在 Miuix 中生效); 偏好键不变, 旧选择原样沿用。 */
@Suppress("UnusedReceiverParameter")
internal fun UiStyle.usesMonet(appearance: KinAppearance): Boolean = appearance.monet

internal fun ThemeMode.resolveDark(systemDark: Boolean): Boolean = when (this) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

internal fun ThemeMode.toMiuixMode(monet: Boolean): ColorSchemeMode = when (this) {
    ThemeMode.SYSTEM -> if (monet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
    ThemeMode.LIGHT -> if (monet) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
    ThemeMode.DARK -> if (monet) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
}

internal fun ThemePalette.toMiuixStyle(): ThemePaletteStyle = when (this) {
    ThemePalette.TONAL -> ThemePaletteStyle.TonalSpot
    ThemePalette.NEUTRAL -> ThemePaletteStyle.Neutral
    ThemePalette.VIBRANT -> ThemePaletteStyle.Vibrant
    ThemePalette.EXPRESSIVE -> ThemePaletteStyle.Expressive
}

@Composable
internal fun rememberMiuixController(
    mode: ThemeMode,
    dark: Boolean,
    monet: Boolean,
    appearance: KinAppearance,
    fallback: Colors,
): ThemeController {
    val schemeMode = mode.toMiuixMode(monet)
    val seed = appearance.seed.argb.takeIf { monet }
    val palette = if (monet && seed != null) appearance.palette.toMiuixStyle() else ThemePaletteStyle.TonalSpot
    // Null lets Miuix resolve Android's wallpaper palette and its system palette style.
    val nativeConfiguration = if (monet && seed == null) LocalConfiguration.current else null
    return remember(schemeMode, dark, seed, palette, fallback, nativeConfiguration) {
        ThemeController(
            colorSchemeMode = schemeMode,
            lightColors = fallback,
            darkColors = fallback, // The non-Monet fallback is already resolved to the effective mode.
            keyColor = seed?.let { Color(it) },
            colorSpec = ThemeColorSpec.Spec2025,
            paletteStyle = palette,
            isDark = dark,
        )
    }
}

internal fun Colors.toMaterialMonet(base: ColorScheme, dark: Boolean): ColorScheme {
    // Kin cards use Material's surface for their fill; Monet's surface often equals the window.
    val panel = surfaceContainer
    val panelLow = lerp(surface, panel, 0.5f)
    val inverse = onSurface
    val primaryAccent = primary.readableOn(panel)
    // Miuix's secondary is an outline token and its tertiary only has a container pair.
    val secondaryAccent = onSecondaryContainer.readableOn(panel)
    val tertiaryAccent = onTertiaryContainer.readableOn(panel)
    val errorAccent = error.readableOn(panel)
    return base.copy(
        primary = primaryAccent,
        onPrimary = onPrimary.readableOn(primaryAccent),
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer.readableOn(primaryContainer),
        inversePrimary = primaryVariant.readableOn(inverse),
        secondary = secondaryAccent,
        onSecondary = secondaryContainer.readableOn(secondaryAccent),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer.readableOn(secondaryContainer),
        tertiary = tertiaryAccent,
        onTertiary = tertiaryContainer.readableOn(tertiaryAccent),
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer.readableOn(tertiaryContainer),
        background = background,
        onBackground = onBackground.readableOn(background),
        surface = panel,
        onSurface = onSurface.readableOn(panel),
        surfaceTint = primary,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariantSummary.readableOn(surfaceVariant),
        surfaceDim = if (dark) background else surfaceContainerHighest,
        surfaceBright = if (dark) surfaceContainerHighest else surface,
        surfaceContainerLowest = surface,
        surfaceContainerLow = panelLow,
        surfaceContainer = panel,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        inverseSurface = inverse,
        inverseOnSurface = surface.readableOn(inverse),
        outline = outline,
        outlineVariant = dividerLine,
        error = errorAccent,
        onError = onError.readableOn(errorAccent),
        errorContainer = errorContainer,
        onErrorContainer = onErrorContainer.readableOn(errorContainer),
        primaryFixed = primaryVariant,
        onPrimaryFixed = onPrimaryVariant.readableOn(primaryVariant),
    )
}

/** Keep the library hue if a foreground role needs a small tonal correction for text contrast. */
private fun Color.readableOn(background: Color): Color {
    val bg = background.luminance()
    fun ratio(fg: Float): Float = (maxOf(fg, bg) + 0.05f) / (minOf(fg, bg) + 0.05f)
    if (ratio(luminance()) >= 4.5f) return this
    val target = if (ratio(0f) > ratio(1f)) Color.Black else Color.White
    var low = 0f
    var high = 1f
    repeat(8) {
        val middle = (low + high) / 2f
        if (ratio(lerp(this, target, middle).luminance()) >= 4.5f) high = middle else low = middle
    }
    return lerp(this, target, high)
}

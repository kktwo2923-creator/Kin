package com.ktwo.cts.ui.theme

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.dp
import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.data.ThemeNavigation

/** Layout and effects are separate: a glass dock never switches the active UI style. */
internal fun KinAppearance.navigationMode(style: UiStyle): ThemeNavigation = when (style) {
    UiStyle.GLASS -> glassNavigation ?: legacyNavigation()
    UiStyle.MIUIX -> miuixNavigation
    UiStyle.COUI -> couiNavigation
}

private fun KinAppearance.legacyNavigation(): ThemeNavigation = when {
    !floating -> ThemeNavigation.DOCKED
    glass -> ThemeNavigation.GLASS
    else -> ThemeNavigation.FLOATING
}

internal fun KinAppearance.glassCardsEnabled(style: UiStyle): Boolean = when (style) {
    UiStyle.GLASS -> glassStyleCards
    UiStyle.MIUIX -> miuixGlassCards
    UiStyle.COUI -> couiGlassCards
}

internal fun ThemeNavigation.capturesNavigationBackdrop(visible: Boolean, available: Boolean): Boolean =
    visible && available && this == ThemeNavigation.GLASS

/** Check the usable width after system side insets, not the phone's nominal width. */
internal fun ThemeNavigation.forBottomBarWidth(safeWidthDp: Int, style: UiStyle): ThemeNavigation {
    val minimum = if (style == UiStyle.MIUIX && this == ThemeNavigation.FLOATING) 248 else 220
    return if (this != ThemeNavigation.DOCKED && safeWidthDp < minimum) ThemeNavigation.DOCKED else this
}

// The same insets measurement that positions the overlay also keeps the final scroll item reachable.
internal val LocalBottomOverlaySpace = compositionLocalOf { 0.dp }

/** Choosing an image enables it on glass and COUI; only Miuix retains its explicit opt-in. */
internal fun KinAppearance.displayedWallpaper(style: UiStyle): String = when (style) {
    UiStyle.GLASS, UiStyle.COUI -> wallpaper
    UiStyle.MIUIX -> if (miuixWallpaper) wallpaper else ""
}

/** Keep text readable over extreme photos without hiding them or fading the controls. */
internal fun wallpaperScrimAlpha(dark: Boolean): Float = if (dark) 0.78f else 0.80f

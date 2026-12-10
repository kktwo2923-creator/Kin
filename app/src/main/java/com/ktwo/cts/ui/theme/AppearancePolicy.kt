package com.ktwo.cts.ui.theme

import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.data.ThemeNavigation

/** Pure presentation routing. Legacy floating/blur options must not leak into Miuix or COUI. */
internal enum class BarPresentation { LEGACY_DOCKED, LEGACY_FLOATING, MIUIX_DOCKED, MIUIX_FLOATING, MIUIX_GLASS, COUI }

internal fun KinAppearance.barPresentation(style: UiStyle): BarPresentation = when (style) {
    UiStyle.MIUIX -> when (miuixNavigation) {
        ThemeNavigation.DOCKED -> BarPresentation.MIUIX_DOCKED
        ThemeNavigation.FLOATING -> BarPresentation.MIUIX_FLOATING
        ThemeNavigation.GLASS -> BarPresentation.MIUIX_GLASS
    }
    UiStyle.COUI -> BarPresentation.COUI
    UiStyle.GLASS, UiStyle.METRIC -> if (floating) BarPresentation.LEGACY_FLOATING else BarPresentation.LEGACY_DOCKED
}

internal fun KinAppearance.capturesNavigationBackdrop(style: UiStyle): Boolean =
    style.needsNavigationBackdrop(floating, glass) || barPresentation(style) == BarPresentation.MIUIX_GLASS

internal fun KinAppearance.displayedWallpaper(style: UiStyle): String = when {
    style == UiStyle.MIUIX && miuixWallpaper -> wallpaper
    style.usesGlass && visual != "snow" -> wallpaper
    else -> ""
}

internal val KinAppearance.miuixWallpaperOverlayAlpha: Float get() = 0.73f

package com.ktwo.cts.ui.theme

import com.ktwo.cts.data.ThemeNavigation

internal enum class DockOptics { NONE, LEGACY_GLASS, COUI_KIT }

/** Only the visible glass dock may capture the page. COUI never runs the old optics behind it. */
internal fun dockOptics(
    style: UiStyle,
    navigation: ThemeNavigation,
    visible: Boolean,
    hardware: Boolean,
    sdk: Int,
    couiRendererReady: Boolean,
): DockOptics = when {
    !navigation.capturesNavigationBackdrop(visible, hardware) -> DockOptics.NONE
    style != UiStyle.COUI -> DockOptics.LEGACY_GLASS
    sdk >= 34 && couiRendererReady -> DockOptics.COUI_KIT
    else -> DockOptics.NONE
}

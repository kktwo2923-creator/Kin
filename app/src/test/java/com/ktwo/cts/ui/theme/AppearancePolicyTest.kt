package com.ktwo.cts.ui.theme

import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.data.ThemeNavigation
import org.junit.Assert.*
import org.junit.Test

class AppearancePolicyTest {
    @Test fun `each layout can take each dock mode independently`() {
        for (mode in ThemeNavigation.entries) {
            val choices = listOf(
                UiStyle.GLASS to KinAppearance(glassNavigation = mode),
                UiStyle.METRIC to KinAppearance(metricNavigation = mode),
                UiStyle.MIUIX to KinAppearance(miuixNavigation = mode),
                UiStyle.COUI to KinAppearance(couiNavigation = mode),
            )
            for ((style, state) in choices) {
                assertEquals("$style $mode", mode, state.navigationMode(style))
                val clean = KinAppearance()
                UiStyle.entries.filterNot { it == style }.forEach {
                    assertEquals(clean.navigationMode(it), state.navigationMode(it))
                }
            }
        }
    }

    @Test fun `legacy glass and metric controls are read when no override exists`() {
        for (floating in listOf(false, true)) for (blur in listOf(false, true)) {
            val a = KinAppearance(floating = floating, glass = blur)
            val expected = when {
                !floating -> ThemeNavigation.DOCKED
                blur -> ThemeNavigation.GLASS
                else -> ThemeNavigation.FLOATING
            }
            assertEquals(expected, a.navigationMode(UiStyle.GLASS))
            assertEquals(expected, a.navigationMode(UiStyle.METRIC))
            assertEquals(ThemeNavigation.DOCKED, a.navigationMode(UiStyle.MIUIX))
            assertEquals(ThemeNavigation.DOCKED, a.navigationMode(UiStyle.COUI))
        }
    }

    @Test fun `cards are optional and do not choose navigation`() {
        val a = KinAppearance()
        assertEquals(listOf(UiStyle.GLASS, UiStyle.METRIC), UiStyle.entries.filter(a::glassCardsEnabled))
        val b = a.copy(glassStyleCards = false, metricStyleCards = false, miuixGlassCards = true, couiGlassCards = true)
        assertEquals(listOf(UiStyle.MIUIX, UiStyle.COUI), UiStyle.entries.filter(b::glassCardsEnabled))
        for (style in UiStyle.entries) assertEquals(a.navigationMode(style), b.navigationMode(style))
    }

    @Test fun `only visible glass can capture and tiny host widths use fixed navigation`() {
        for (style in UiStyle.entries) for (nav in ThemeNavigation.entries) {
            val minimum = if (style == UiStyle.MIUIX && nav == ThemeNavigation.FLOATING) 248 else 220
            assertEquals(ThemeNavigation.DOCKED, nav.forBottomBarWidth(minimum - 1, style))
            assertEquals(nav, nav.forBottomBarWidth(minimum, style))
            for (visible in listOf(false, true)) for (available in listOf(false, true)) {
                val actual = nav.forBottomBarWidth(360, style)
                assertEquals(nav == ThemeNavigation.GLASS && visible && available,
                    actual.capturesNavigationBackdrop(visible, available))
            }
        }
    }

    @Test fun `wallpaper policy does not change with navigation and glass cards`() {
        val a = KinAppearance(wallpaper = "/private/kin-wallpaper.jpg")
        assertEquals("", a.displayedWallpaper(UiStyle.MIUIX))
        assertEquals("", a.displayedWallpaper(UiStyle.GLASS))
        assertEquals(a.wallpaper, a.copy(miuixWallpaper = true).displayedWallpaper(UiStyle.MIUIX))
        assertEquals(a.wallpaper, a.copy(visual = "default").displayedWallpaper(UiStyle.METRIC))
        assertEquals("", a.copy(miuixWallpaper = true, visual = "default", couiGlassCards = true,
            couiNavigation = ThemeNavigation.GLASS).displayedWallpaper(UiStyle.COUI))
    }
}

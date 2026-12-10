package com.ktwo.cts.ui.theme

import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.data.ThemeNavigation
import org.junit.Assert.*
import org.junit.Test

class AppearancePolicyTest {
    @Test fun `all layouts default to glass but keep explicit selections separate`() {
        val clean = KinAppearance()
        assertEquals(3, UiStyle.entries.size)
        assertEquals(listOf("glass", "miuix", "coui"), UiStyle.entries.map { it.key })
        for (style in UiStyle.entries) assertEquals(ThemeNavigation.GLASS, clean.navigationMode(style))
        for (mode in ThemeNavigation.entries) {
            val choices = mapOf(
                UiStyle.GLASS to KinAppearance(glassNavigation = mode),
                UiStyle.MIUIX to KinAppearance(miuixNavigation = mode),
                UiStyle.COUI to KinAppearance(couiNavigation = mode),
            )
            for ((style, state) in choices) {
                assertEquals("$style $mode", mode, state.navigationMode(style))
                UiStyle.entries.filterNot { it == style }.forEach {
                    assertEquals(ThemeNavigation.GLASS, state.navigationMode(it))
                }
            }
        }
    }

    @Test fun `legacy dock controls remain compatible and never alter the other styles`() {
        for (floating in listOf(false, true)) for (blur in listOf(false, true)) {
            val a = KinAppearance(floating = floating, glass = blur)
            val expected = when {
                !floating -> ThemeNavigation.DOCKED
                blur -> ThemeNavigation.GLASS
                else -> ThemeNavigation.FLOATING
            }
            assertEquals(expected, a.navigationMode(UiStyle.GLASS))
            assertEquals(ThemeNavigation.GLASS, a.navigationMode(UiStyle.MIUIX))
            assertEquals(ThemeNavigation.GLASS, a.navigationMode(UiStyle.COUI))
        }
    }

    @Test fun `card material does not select the navigation mode`() {
        val a = KinAppearance()
        assertTrue(UiStyle.entries.all(a::glassCardsEnabled))
        val b = a.copy(glassStyleCards = false, miuixGlassCards = false, couiGlassCards = false)
        assertFalse(UiStyle.entries.any(b::glassCardsEnabled))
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

    @Test fun `chosen wallpaper wins over glass and COUI palettes including K2`() {
        val path = "/private/kin-wallpaper.jpg"
        for (visual in listOf("default", "snow")) for (cards in listOf(true, false)) {
            val a = KinAppearance(wallpaper = path, visual = visual, glassStyleCards = cards, couiGlassCards = cards)
            assertEquals(path, a.displayedWallpaper(UiStyle.GLASS))
            assertEquals(path, a.displayedWallpaper(UiStyle.COUI))
            assertEquals("", a.displayedWallpaper(UiStyle.MIUIX))
            assertEquals(path, a.copy(miuixWallpaper = true).displayedWallpaper(UiStyle.MIUIX))
        }
        for (style in UiStyle.entries) assertEquals("", KinAppearance().displayedWallpaper(style))
    }
}

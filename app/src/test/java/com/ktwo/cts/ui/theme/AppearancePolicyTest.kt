package com.ktwo.cts.ui.theme

import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.data.ThemeNavigation
import org.junit.Assert.*
import org.junit.Test

class AppearancePolicyTest {
    @Test fun `Miuix takes the saved mode and only glass needs scene capture`() {
        for (floating in listOf(false, true)) for (blur in listOf(false, true)) {
            val a = KinAppearance(style = "miuix", floating = floating, glass = blur)
            assertEquals(BarPresentation.MIUIX_DOCKED, a.barPresentation(UiStyle.MIUIX))
            assertFalse(a.capturesNavigationBackdrop(UiStyle.MIUIX))
            val f = a.copy(miuixNavigation = ThemeNavigation.FLOATING)
            assertEquals(BarPresentation.MIUIX_FLOATING, f.barPresentation(UiStyle.MIUIX))
            assertFalse(f.capturesNavigationBackdrop(UiStyle.MIUIX))
            val g = a.copy(miuixNavigation = ThemeNavigation.GLASS)
            assertEquals(BarPresentation.MIUIX_GLASS, g.barPresentation(UiStyle.MIUIX))
            assertTrue(g.capturesNavigationBackdrop(UiStyle.MIUIX))
            assertFalse(g.capturesNavigationBackdrop(UiStyle.COUI))
        }
    }

    @Test fun `legacy controls and their truth table are unchanged`() {
        for (style in listOf(UiStyle.GLASS, UiStyle.METRIC)) {
            for (floating in listOf(false, true)) for (blur in listOf(false, true)) {
                val a = KinAppearance(floating = floating, glass = blur, miuixNavigation = ThemeNavigation.GLASS)
                assertEquals(if (floating) BarPresentation.LEGACY_FLOATING else BarPresentation.LEGACY_DOCKED,
                    a.barPresentation(style))
                assertEquals(floating && blur, a.capturesNavigationBackdrop(style))
            }
        }
    }

    @Test fun `wallpaper only loads where it is displayed`() {
        val a = KinAppearance(wallpaper = "/private/kin-wallpaper.jpg")
        assertEquals("", a.displayedWallpaper(UiStyle.MIUIX))
        assertEquals("", a.displayedWallpaper(UiStyle.GLASS))
        assertEquals(a.wallpaper, a.copy(miuixWallpaper = true).displayedWallpaper(UiStyle.MIUIX))
        assertEquals(a.wallpaper, a.copy(visual = "default").displayedWallpaper(UiStyle.METRIC))
        assertEquals("", a.copy(miuixWallpaper = true, visual = "default").displayedWallpaper(UiStyle.COUI))
    }
}

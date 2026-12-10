package com.ktwo.cts.ui

import com.ktwo.cts.data.ThemeNavigation
import com.ktwo.cts.ui.theme.DockOptics
import com.ktwo.cts.ui.theme.UiStyle
import com.ktwo.cts.ui.theme.dockOptics
import com.ktwo.cts.ui.theme.forBottomBarWidth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CouiOpticsPolicyTest {
    @Test fun exactlyOneEngineForVisibleHardwareGlass() {
        for (style in UiStyle.entries) for (mode in ThemeNavigation.entries) {
            for (visible in listOf(false, true)) for (hardware in listOf(false, true)) {
                for (sdk in listOf(33, 34, 37)) for (available in listOf(false, true)) {
                    val expected = when {
                        !visible || !hardware || mode != ThemeNavigation.GLASS -> DockOptics.NONE
                        style != UiStyle.COUI -> DockOptics.LEGACY_GLASS
                        sdk < 34 || !available -> DockOptics.NONE
                        else -> DockOptics.COUI_KIT
                    }
                    assertEquals("$style $mode $visible $hardware $sdk $available", expected,
                        dockOptics(style, mode, visible, hardware, sdk, available))
                }
            }
        }
    }

    @Test fun tinyWindowUsesDockedWithoutOpticsInsteadOfCompressingTargets() {
        val mode = ThemeNavigation.GLASS.forBottomBarWidth(219, UiStyle.COUI)
        assertEquals(ThemeNavigation.DOCKED, mode)
        assertEquals(DockOptics.NONE, dockOptics(UiStyle.COUI, mode, true, true, 37, true))
        val regular = ThemeNavigation.GLASS.forBottomBarWidth(360, UiStyle.COUI)
        assertEquals(ThemeNavigation.GLASS, regular)
        assertEquals(DockOptics.COUI_KIT, dockOptics(UiStyle.COUI, regular, true, true, 37, true))
    }

    @Test fun dragMapsVisualSlotsInBothDirectionsAndRejectsOutside() {
        for (i in 0..3) {
            assertEquals(i, couiDragIndex(40f + i * 80f, 320, 4, rtl = false))
            assertEquals(3 - i, couiDragIndex(40f + i * 80f, 320, 4, rtl = true))
        }
        assertEquals(0, couiDragIndex(0f, 320, 4, rtl = false))
        assertEquals(1, couiDragIndex(80f, 320, 4, rtl = false))
        assertEquals(3, couiDragIndex(319.9f, 320, 4, rtl = false))
        for (x in listOf(-0.1f, 320f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertNull(couiDragIndex(x, 320, 4, rtl = false))
        }
        assertNull(couiDragIndex(0f, 0, 4, rtl = false))
        assertNull(couiDragIndex(0f, 320, 0, rtl = false))
    }
}

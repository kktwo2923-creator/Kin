package com.ktwo.cts.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class UiStyleTest {
    @Test fun `legacy and new style keys round trip and unknown keys fall back`() {
        assertEquals(listOf("glass", "metric", "miuix", "coui"), UiStyle.entries.map { it.key })
        UiStyle.entries.forEach { assertSame(it, UiStyle.fromKey(it.key)) }
        listOf(null, "", "COUI", "other").forEach { assertSame(UiStyle.GLASS, UiStyle.fromKey(it)) }
    }

    @Test fun `legacy effects only attach when requested and solid styles never capture`() {
        UiStyle.entries.forEach { style ->
            assertEquals(style in listOf(UiStyle.GLASS, UiStyle.METRIC), style.usesGlass)
            for (floating in listOf(false, true)) for (blur in listOf(false, true)) {
                assertEquals(style.usesGlass && floating && blur, style.needsNavigationBackdrop(floating, blur))
            }
        }
    }

    @Test fun `Miuix and COUI remain distinct in both themes and language does not select style`() {
        for (dark in listOf(false, true)) {
            val miuix = requireNotNull(UiStyle.MIUIX.designColors(dark, false))
            val coui = requireNotNull(UiStyle.COUI.designColors(dark, false))
            assertNotEquals(miuix.accent, coui.accent)
            assertNotEquals(miuix.background, coui.background)
            assertNotEquals(UiStyle.MIUIX.panelCorner, UiStyle.COUI.panelCorner)
            assertNull(UiStyle.GLASS.designColors(dark, true))
            assertNull(UiStyle.METRIC.designColors(dark, false))
            for (style in listOf(UiStyle.MIUIX, UiStyle.COUI)) {
                val plain = requireNotNull(style.designColors(dark, false))
                val snow = requireNotNull(style.designColors(dark, true))
                assertEquals(plain.surface, snow.surface)
                assertEquals(plain.background, snow.background)
                assertNotEquals(plain.accent, snow.accent)
            }
        }
    }

    @Test fun `solid theme role colors pass 4 point 5 for normal text`() {
        for (style in listOf(UiStyle.MIUIX, UiStyle.COUI)) for (dark in listOf(false, true)) for (snow in listOf(false, true)) {
            val d = requireNotNull(style.designColors(dark, snow))
            val roles = d.material(if (dark) darkColorScheme() else lightColorScheme())
            val name = "${style.key} dark=$dark snow=$snow"
            for (surface in listOf(d.background, d.surface, d.low, d.high, d.highest)) {
                contrast(d.text, surface, name)
                contrast(d.muted, surface, name)
            }
            contrast(roles.onPrimary, roles.primary, name)
            contrast(roles.primary, roles.surface, name)
            contrast(roles.onPrimaryContainer, roles.primaryContainer, name)
            contrast(roles.onError, roles.error, name)
            contrast(roles.onErrorContainer, roles.errorContainer, name)
            if (style == UiStyle.MIUIX) {
                val native = d.nativeMiuix(dark)
                assertEquals(roles.surface, native.surface)
                assertEquals(roles.primary, native.primary)
                contrast(native.onSurfaceContainer, native.surfaceContainer, name)
                contrast(native.onSurfaceVariantSummary, native.surface, name)
            }
        }
    }

    private fun contrast(a: Color, b: Color, name: String) {
        assertEquals(1f, a.alpha, 0f); assertEquals(1f, b.alpha, 0f)
        val l1 = a.luminance(); val l2 = b.luminance()
        val ratio = (maxOf(l1, l2) + 0.05f) / (minOf(l1, l2) + 0.05f)
        assertTrue("$name $a on $b: $ratio", ratio >= 4.5f)
    }
}

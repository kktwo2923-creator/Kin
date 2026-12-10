package com.ktwo.cts.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.data.ThemePalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KinPaletteTest {
    private fun ratio(a: Color, b: Color): Double = contrastRatio(a, b).toDouble()

    private data class Case(val name: String, val dark: Boolean, val scheme: ColorScheme)

    private fun allSchemes(): List<Case> {
        val out = mutableListOf<Case>()
        for (p in ThemePresets) for (palette in ThemePalette.entries) for (dark in listOf(false, true)) {
            if (p.handTuned && palette != ThemePalette.VIBRANT) continue
            val accent = requireNotNull(KinAppearance(accent = p.key).resolveAccent(UiStyle.GLASS))
            out += Case("${p.key}/${palette.key}", dark, buildKinColorScheme(accent, palette, dark, false))
        }
        for (argb in listOf(0xFFE91E63, 0xFFFFEB3B, 0xFF00E5FF, 0xFF212121, 0xFFFFFFFF)) for (dark in listOf(false, true)) {
            val accent = requireNotNull(KinAppearance(accent = KinAppearance.ACCENT_CUSTOM, customColor = argb.toInt())
                .resolveAccent(UiStyle.COUI))
            out += Case("custom#%06X".format(argb and 0xFFFFFF), dark, buildKinColorScheme(accent, ThemePalette.VIBRANT, dark, false))
        }
        for (key in listOf(ACCENT_KIN, ACCENT_K2, "sakura")) {
            val accent = requireNotNull(KinAppearance(accent = key).resolveAccent(UiStyle.GLASS))
            out += Case("$key/amoled", true, buildKinColorScheme(accent, ThemePalette.VIBRANT, true, true))
        }
        return out
    }

    @Test fun `every accent keeps readable text and controls`() {
        val failures = mutableListOf<String>()
        for ((name, dark, s) in allSchemes()) {
            fun check(label: String, fg: Color, bg: Color, min: Double) {
                val r = ratio(fg, bg)
                if (r < min) failures += "$name dark=$dark $label=%.2f".format(r)
            }
            check("onSurface/surface", s.onSurface, s.surface, 7.0)
            check("onBackground/background", s.onBackground, s.background, 7.0)
            check("onSurfaceVariant/surface", s.onSurfaceVariant, s.surface, 4.5)
            check("onPrimary/primary", s.onPrimary, s.primary, 4.5)
            check("onPrimaryContainer/primaryContainer", s.onPrimaryContainer, s.primaryContainer, 4.5)
            check("onSecondaryContainer/secondaryContainer", s.onSecondaryContainer, s.secondaryContainer, 4.5)
            check("onTertiary/tertiary", s.onTertiary, s.tertiary, 4.5)
            check("onError/error", s.onError, s.error, 4.5)
            check("primary/background", s.primary, s.background, 3.0)
            // Miuix 组件(主题设置、关于页、底栏)读的是转换后的角色
            val m = s.toMiuixColors(dark)
            check("miuix onSurfaceContainer", m.onSurfaceContainer, m.surfaceContainer, 7.0)
            check("miuix summary", m.onSurfaceVariantSummary, m.surfaceContainer, 4.5)
            check("miuix onPrimary", m.onPrimary, m.primary, 4.5)
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun `light surfaces stay airy and amoled is true black`() {
        for ((name, dark, s) in allSchemes()) {
            if (!dark) {
                assertTrue("$name background too dim", s.background.luminance() > 0.85f)
                assertTrue("$name card surface too dim", s.surfaceContainerLowest.luminance() > 0.95f)
            }
            if (name.endsWith("/amoled")) assertEquals(Color.Black, s.background)
        }
    }

    @Test fun `style default keeps each layout's own palette`() {
        val plain = KinAppearance(visual = "default")
        val snow = KinAppearance(visual = "snow")
        assertEquals(ACCENT_KIN, plain.resolveAccent(UiStyle.GLASS)?.key)
        assertEquals(ACCENT_K2, snow.resolveAccent(UiStyle.GLASS)?.key)
        assertNull(snow.resolveAccent(UiStyle.MIUIX))
        assertEquals(ACCENT_KIN, plain.resolveAccent(UiStyle.COUI)?.key)
        assertEquals(ACCENT_KIN, snow.resolveAccent(UiStyle.COUI)?.key)
        assertEquals(ThemePresets.first().seed, snow.resolveAccent(UiStyle.COUI)?.seed)
        // 任一显式色板优先。
        for (style in UiStyle.entries) assertEquals("sakura", KinAppearance(accent = "sakura").resolveAccent(style)?.key)
        // 未知 key(未来版本写入)按跟随风格处理
        assertEquals(ACCENT_KIN, KinAppearance(accent = "future", visual = "default").resolveAccent(UiStyle.GLASS)?.key)
        assertNull(KinAppearance(accent = "future").resolveAccent(UiStyle.MIUIX))
    }

    @Test fun `card alpha and glow are independent per style`() {
        val a = KinAppearance(glassStyleCardAlpha = 35, couiCardAlpha = 90)
        assertEquals(35, a.cardAlphaPercent(UiStyle.GLASS))
        assertEquals(60, a.cardAlphaPercent(UiStyle.MIUIX))
        assertEquals(90, a.cardAlphaPercent(UiStyle.COUI))
        val d = KinAppearance()
        for (style in UiStyle.entries) {
            assertEquals(if (style == UiStyle.MIUIX) 60 else 20, d.cardAlphaPercent(style))
            assertTrue(d.showsAmbientGlow(style))
            assertTrue(!d.copy(ambientGlow = false).showsAmbientGlow(style))
        }
        assertEquals(20, d.copy(miuixCardAlpha = 20).cardAlphaPercent(UiStyle.MIUIX))
        assertEquals(82, d.copy(miuixCardAlpha = 82).cardAlphaPercent(UiStyle.MIUIX))
        assertEquals(20, d.copy(miuixCardAlpha = 82).cardAlphaPercent(UiStyle.COUI))
        assertTrue(!d.copy(miuixGlassCards = false).showsAmbientGlow(UiStyle.MIUIX))
        assertTrue(!d.copy(couiGlassCards = false).showsAmbientGlow(UiStyle.COUI))
    }

    /** 导出色值供设计复核: app/build/kin-palette-20218.tsv */
    @Test fun `dump palettes`() {
        val f = java.io.File("build/kin-palette-20218.tsv")
        f.parentFile?.mkdirs()
        fun hex(c: Color) = "#%06X".format(c.toArgb() and 0xFFFFFF)
        f.printWriter().use { w ->
            w.println("name\tdark\tprimary\tonPrimary\tprimaryContainer\tsecondaryContainer\ttertiary\tsecondary\tbackground\tsurface\tsurfaceContainer\tsurfaceContainerLowest\tonSurface\tonSurfaceVariant\toutlineVariant\tonSecondaryContainer")
            val extra = mutableListOf<Case>()
            // 风格原生配色(Miuix / COUI 跟随风格)
            for (style in listOf(UiStyle.MIUIX, UiStyle.COUI)) for (dark in listOf(false, true)) for (snow in listOf(false, true)) {
                val d = requireNotNull(style.designColors(dark, snow))
                val base = if (dark) androidx.compose.material3.darkColorScheme() else androidx.compose.material3.lightColorScheme()
                extra += Case("native-${style.key}${if (snow) "-snow" else ""}", dark, d.material(base))
            }
            for ((name, dark, s) in allSchemes() + extra) {
                w.println(listOf(name, dark.toString(), hex(s.primary), hex(s.onPrimary), hex(s.primaryContainer),
                    hex(s.secondaryContainer), hex(s.tertiary), hex(s.secondary), hex(s.background), hex(s.surface),
                    hex(s.surfaceContainer), hex(s.surfaceContainerLowest), hex(s.onSurface), hex(s.onSurfaceVariant),
                    hex(s.outlineVariant), hex(s.onSecondaryContainer)).joinToString("\t"))
            }
        }
    }
}

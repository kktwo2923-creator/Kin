package com.ktwo.cts.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.data.ThemePalette
import com.ktwo.cts.data.ThemeSeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle
import top.yukonga.miuix.kmp.theme.darkColorScheme as miuixDarkColors
import top.yukonga.miuix.kmp.theme.lightColorScheme as miuixLightColors

class MiuixPaletteTest {
    @Test fun `only miuix opts into monet and system respects the device mode`() {
        UiStyle.entries.forEach { style ->
            assertFalse(style.usesMonet(KinAppearance()))
            assertEquals(style == UiStyle.MIUIX, style.usesMonet(KinAppearance(monet = true)))
        }
        assertFalse(ThemeMode.LIGHT.resolveDark(true))
        assertTrue(ThemeMode.DARK.resolveDark(false))
        assertFalse(ThemeMode.SYSTEM.resolveDark(false))
        assertTrue(ThemeMode.SYSTEM.resolveDark(true))
        assertEquals(ColorSchemeMode.System, ThemeMode.SYSTEM.toMiuixMode(false))
        assertEquals(ColorSchemeMode.Light, ThemeMode.LIGHT.toMiuixMode(false))
        assertEquals(ColorSchemeMode.Dark, ThemeMode.DARK.toMiuixMode(false))
        assertEquals(ColorSchemeMode.MonetSystem, ThemeMode.SYSTEM.toMiuixMode(true))
        assertEquals(ColorSchemeMode.MonetLight, ThemeMode.LIGHT.toMiuixMode(true))
        assertEquals(ColorSchemeMode.MonetDark, ThemeMode.DARK.toMiuixMode(true))
    }

    @Test fun `explicit seed choices are unique and system seed stays native`() {
        assertNull(ThemeSeed.SYSTEM.argb)
        val explicit = ThemeSeed.entries.filterNot { it == ThemeSeed.SYSTEM }
        assertEquals(explicit.size, explicit.map { it.argb }.toSet().size)
        explicit.forEach { assertEquals(0xFF, requireNotNull(it.argb) ushr 24) }
        ThemeSeed.entries.forEach { assertEquals(it, ThemeSeed.fromKey(it.key)) }
        assertEquals(
            setOf(ThemePaletteStyle.TonalSpot, ThemePaletteStyle.Neutral, ThemePaletteStyle.Vibrant, ThemePaletteStyle.Expressive),
            ThemePalette.entries.map { it.toMiuixStyle() }.toSet(),
        )
    }

    @Test fun `bridge uses generated surface roles and keeps paired foregrounds readable`() {
        listOf(false, true).forEach { dark ->
            val library = if (dark) miuixDarkColors() else miuixLightColors()
            val base = if (dark) darkColorScheme() else lightColorScheme()
            val roles = library.copy(
                background = if (dark) Color(0xFF112019) else Color(0xFFF0FFF5),
                surfaceContainer = if (dark) Color(0xFF24372D) else Color(0xFFE3F8EA),
                primary = Color(0xFF708C78), onPrimary = Color(0xFF768B79),
                tertiaryContainer = Color(0xFF315241), onTertiaryContainer = Color(0xFFAAD8BC),
            )
            val scheme = roles.toMaterialMonet(base, dark)
            assertEquals(roles.background, scheme.background)
            assertEquals(roles.surfaceContainer, scheme.surface)
            assertEquals(roles.tertiaryContainer, scheme.tertiaryContainer)
            assertEquals(roles.surfaceContainerHigh, scheme.surfaceContainerHigh)
            assertContrast(scheme.onBackground, scheme.background)
            assertContrast(scheme.onSurface, scheme.surface)
            assertContrast(scheme.onPrimary, scheme.primary)
            assertContrast(scheme.primary, scheme.surface)
            assertContrast(scheme.onTertiary, scheme.tertiary)
            assertContrast(scheme.onTertiaryContainer, scheme.tertiaryContainer)
            assertContrast(scheme.onError, scheme.error)
        }
    }

    private fun assertContrast(foreground: Color, background: Color) {
        val a = foreground.luminance()
        val b = background.luminance()
        val ratio = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
        assertTrue("Expected text contrast ≥4.5:1, got $ratio ($foreground on $background)", ratio >= 4.5f)
    }
}

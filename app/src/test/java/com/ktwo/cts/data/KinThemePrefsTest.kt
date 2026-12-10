package com.ktwo.cts.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class KinThemePrefsTest {
    @get:Rule val directory = TemporaryFolder()

    private val style = stringPreferencesKey("ui_style")
    private val mode = stringPreferencesKey("theme_mode")
    private val visual = stringPreferencesKey("visual_theme")
    private val wallpaper = stringPreferencesKey("wallpaper_uri")
    private val floating = booleanPreferencesKey("enable_floating_bottom_bar")
    private val glass = booleanPreferencesKey("enable_floating_bottom_bar_blur")

    @Test fun `new styles have independent navigation and glass card defaults`() = runBlocking {
        withTimeout(8_000) {
            withStore(directory.root.resolve("fresh.preferences_pb")) { store ->
                val appearance = observe(store).first()
                assertEquals(null, appearance.glassNavigation)
                assertEquals(ThemeNavigation.GLASS, appearance.miuixNavigation)
                assertEquals(ThemeNavigation.GLASS, appearance.couiNavigation)
                assertEquals(true, appearance.glassStyleCards)
                assertEquals(true, appearance.miuixGlassCards)
                assertEquals(true, appearance.couiGlassCards)
                assertEquals(true, appearance.floating)
                assertEquals(true, appearance.glass)
            }
        }
    }

    @Test fun `navigation labels distinguish solid floating and liquid glass`() {
        assertEquals(listOf("固定", "实色悬浮", "液态玻璃"), ThemeNavigation.entries.map { it.label })
    }

    @Test fun `existing preferences and new appearance fields round trip on disk`() = runBlocking {
        withTimeout(8_000) {
            val file = directory.root.resolve("appearance.preferences_pb")
            val legacy = KinAppearance(
                style = "miuix", mode = "dark", visual = "default", wallpaper = "content://test/wallpaper",
                floating = false, glass = false,
            )
            val updated = legacy.copy(
                monet = true, seed = ThemeSeed.PURPLE, palette = ThemePalette.EXPRESSIVE,
                miuixNavigation = ThemeNavigation.GLASS, miuixWallpaper = true,
            )
            val unrelated = booleanPreferencesKey("notify_enabled")
            withStore(file) { store ->
                assertEquals(KinAppearance(), observe(store).first())
                // UNDISPATCHED: subscribe before the edit starts. A lazily dispatched collector could attach
                // while the write was in flight and then wait forever (flaky on slow hosts, also on b4a93d5).
                val next = async(start = CoroutineStart.UNDISPATCHED) { observe(store).first { it != KinAppearance() } }
                store.edit {
                    it[style] = legacy.style
                    it[mode] = legacy.mode
                    it[visual] = legacy.visual
                    it[wallpaper] = legacy.wallpaper
                    it[floating] = legacy.floating
                    it[glass] = legacy.glass
                    it[unrelated] = true
                }
                assertEquals(legacy, next.await())
                KinThemePrefs.setMonet(store, true)
                KinThemePrefs.setSeed(store, updated.seed)
                KinThemePrefs.setPalette(store, updated.palette)
                KinThemePrefs.setNavigation(store, updated.miuixNavigation)
                KinThemePrefs.setWallpaper(store, true)
                assertEquals(updated, observe(store).first())
            }
            withStore(file) { store ->
                assertEquals(updated, observe(store).first())
                assertEquals(true, store.data.first()[unrelated])
                KinThemePrefs.setMonet(store, false)
                assertEquals(updated.copy(monet = false), observe(store).first())
            }
        }
    }

    @Test fun `style overrides survive reopening without changing legacy or unrelated preferences`() = runBlocking {
        withTimeout(8_000) {
            val file = directory.root.resolve("styles.preferences_pb")
            val unrelated = booleanPreferencesKey("notify_enabled")
            val nav = stringPreferencesKey("metric_navigation")
            val cards = booleanPreferencesKey("metric_glass_cards")
            val alpha = androidx.datastore.preferences.core.intPreferencesKey("metric_card_alpha")
            val legacy = KinAppearance(style = "glass", mode = "dark", floating = true, glass = false,
                glassNavigation = ThemeNavigation.FLOATING, glassStyleCards = false, glassStyleCardAlpha = 35)
            var expected = legacy
            withStore(file) { store ->
                store.edit {
                    it[style] = "metric"
                    it[mode] = legacy.mode
                    it[floating] = legacy.floating
                    it[glass] = legacy.glass
                    it[unrelated] = true
                    it[nav] = "floating"
                    it[cards] = false
                    it[alpha] = 35
                }
                val original = store.data.first().asMap()
                assertEquals(legacy, observe(store).first())
                KinThemePrefs.setStyle(store, style, "glass")
                assertEquals(original, store.data.first().asMap())

                KinThemePrefs.setNavigation(store, "glass", ThemeNavigation.DOCKED)
                expected = expected.copy(glassNavigation = ThemeNavigation.DOCKED)
                assertEquals(expected, observe(store).first())
                KinThemePrefs.setGlassCards(store, "glass", false)
                KinThemePrefs.setCardAlpha(store, "glass", 30)
                expected = expected.copy(glassStyleCards = false, glassStyleCardAlpha = 30)
                assertEquals(expected, observe(store).first())

                KinThemePrefs.setNavigation(store, "metric", ThemeNavigation.GLASS)
                KinThemePrefs.setGlassCards(store, "metric", true)
                KinThemePrefs.setCardAlpha(store, "metric", 25)
                assertEquals(expected, observe(store).first())
                assertEquals("floating", store.data.first()[nav])
                assertEquals(false, store.data.first()[cards])

                KinThemePrefs.setNavigation(store, "miuix", ThemeNavigation.FLOATING)
                expected = expected.copy(miuixNavigation = ThemeNavigation.FLOATING)
                assertEquals(expected, observe(store).first())
                KinThemePrefs.setGlassCards(store, "miuix", true)
                expected = expected.copy(miuixGlassCards = true)
                assertEquals(expected, observe(store).first())

                KinThemePrefs.setNavigation(store, "coui", ThemeNavigation.GLASS)
                expected = expected.copy(couiNavigation = ThemeNavigation.GLASS)
                assertEquals(expected, observe(store).first())
                KinThemePrefs.setGlassCards(store, "coui", true)
                expected = expected.copy(couiGlassCards = true)
                assertEquals(expected, observe(store).first())

                KinThemePrefs.setNavigation(store, "future_style", ThemeNavigation.FLOATING)
                KinThemePrefs.setGlassCards(store, "future_style", true)
                assertEquals(
                    original + mapOf<Preferences.Key<*>, Any>(
                        Pair(stringPreferencesKey("glass_navigation"), "docked"),
                        Pair(stringPreferencesKey("miuix_navigation"), "floating"),
                        Pair(stringPreferencesKey("coui_navigation"), "glass"),
                        Pair(booleanPreferencesKey("glass_style_glass_cards"), false),
                        Pair(androidx.datastore.preferences.core.intPreferencesKey("glass_style_card_alpha"), 30),
                        Pair(booleanPreferencesKey("miuix_glass_cards"), true),
                        Pair(booleanPreferencesKey("coui_glass_cards"), true),
                    ),
                    store.data.first().asMap(),
                )
            }
            withStore(file) { store ->
                assertEquals(expected, observe(store).first())
                assertEquals(true, store.data.first()[unrelated])
                store.edit { it[style] = "coui" }
                assertEquals(expected.copy(style = "coui"), observe(store).first())
                store.edit {
                    it[floating] = false
                    it[glass] = true
                }
                assertEquals(expected.copy(style = "coui", floating = false, glass = true), observe(store).first())
            }
        }
    }

    @Test fun `future appearance keys fall back without resetting old selections`() = runBlocking {
        withTimeout(8_000) {
            withStore(directory.root.resolve("unknown.preferences_pb")) { store ->
                store.edit {
                    it[style] = "metric"
                    it[floating] = false
                    it[glass] = true
                    it[stringPreferencesKey("miuix_theme_seed")] = "future_seed"
                    it[stringPreferencesKey("miuix_theme_palette")] = "future_palette"
                    for (name in listOf("glass_navigation", "metric_navigation", "miuix_navigation", "coui_navigation")) {
                        it[stringPreferencesKey(name)] = "future_nav"
                    }
                }
                val original = store.data.first().asMap()
                assertEquals(KinAppearance(style = "glass", floating = false, glass = true), observe(store).first())
                assertEquals(original, store.data.first().asMap())
            }
        }
    }

    @Test fun `preferences with the wrong stored type fall back without dropping valid settings`() = runBlocking {
        withTimeout(8_000) {
            val file = directory.root.resolve("wrong-types.preferences_pb")
            withStore(file) { store ->
                store.edit {
                    it[style] = "coui"
                    it[mode] = "light"
                    it[floating] = false
                    it[stringPreferencesKey(glass.name)] = "not_a_boolean"
                    it[booleanPreferencesKey("miuix_theme_seed")] = true
                    it[booleanPreferencesKey("miuix_theme_palette")] = true
                    for (name in listOf("glass_navigation", "metric_navigation", "miuix_navigation", "coui_navigation")) {
                        it[booleanPreferencesKey(name)] = true
                    }
                    it[stringPreferencesKey("glass_style_glass_cards")] = "false"
                    it[stringPreferencesKey("metric_glass_cards")] = "false"
                    it[stringPreferencesKey("miuix_glass_cards")] = "true"
                    it[stringPreferencesKey("coui_glass_cards")] = "true"
                }
            }
            withStore(file) { store ->
                val original = store.data.first().asMap()
                assertEquals(KinAppearance(style = "coui", mode = "light", floating = false), observe(store).first())
                assertEquals(original, store.data.first().asMap())
                KinThemePrefs.setNavigation(store, "coui", ThemeNavigation.GLASS)
                KinThemePrefs.setGlassCards(store, "coui", true)
                assertEquals(
                    KinAppearance(style = "coui", mode = "light", floating = false,
                        couiNavigation = ThemeNavigation.GLASS, couiGlassCards = true),
                    observe(store).first(),
                )
            }
        }
    }

    @Test fun `color preferences round trip per style and reset keeps layout choices`() = runBlocking {
        withTimeout(8_000) {
            val file = directory.root.resolve("colors.preferences_pb")
            withStore(file) { store ->
                store.edit { it[style] = "coui"; it[mode] = "dark" }
                KinThemePrefs.setNavigation(store, "coui", ThemeNavigation.GLASS)
                KinThemePrefs.setGlassCards(store, "coui", true)
                KinThemePrefs.setAccent(store, "sakura")
                KinThemePrefs.setAmoled(store, true)
                KinThemePrefs.setAmbientGlow(store, false)
                KinThemePrefs.setCardAlpha(store, "coui", 5)       // 夹到下限 20
                KinThemePrefs.setCardAlpha(store, "glass", 44)
                KinThemePrefs.setCardAlpha(store, "future_style", 50)
                KinThemePrefs.setMonet(store, true)
                KinThemePrefs.setPalette(store, ThemePalette.TONAL)
            }
            withStore(file) { store ->
                val a = observe(store).first()
                assertEquals("sakura", a.accent)
                assertEquals(true, a.amoled)
                assertEquals(false, a.ambientGlow)
                assertEquals(20, a.couiCardAlpha)
                assertEquals(44, a.glassStyleCardAlpha)
                assertEquals(null, a.miuixCardAlpha)
                KinThemePrefs.setCustomColor(store, 0x00123456)    // 透明度被补成不透明
                val custom = observe(store).first()
                assertEquals(KinAppearance.ACCENT_CUSTOM, custom.accent)
                assertEquals(0xFF123456.toInt(), custom.customColor)
                KinThemePrefs.resetColors(store)
                val reset = observe(store).first()
                assertEquals(KinAppearance(style = "coui", mode = "dark", couiNavigation = ThemeNavigation.GLASS,
                    couiGlassCards = true, couiCardAlpha = 20, glassStyleCardAlpha = 44), reset)
            }
        }
    }

    private fun observe(store: DataStore<Preferences>) =
        KinThemePrefs.observe(store, style, mode, visual, wallpaper, floating, glass)

    private suspend fun withStore(file: File, block: suspend (DataStore<Preferences>) -> Unit) {
        val job = SupervisorJob()
        try {
            block(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file })
        } finally {
            job.cancelAndJoin()
        }
    }
}

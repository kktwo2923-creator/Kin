package com.ktwo.cts.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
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
                val next = async { observe(store).first { it != KinAppearance() } }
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

    @Test fun `future appearance keys fall back without resetting old selections`() = runBlocking {
        withTimeout(8_000) {
            withStore(directory.root.resolve("unknown.preferences_pb")) { store ->
                store.edit {
                    it[style] = "metric"
                    it[stringPreferencesKey("miuix_theme_seed")] = "future_seed"
                    it[stringPreferencesKey("miuix_theme_palette")] = "future_palette"
                    it[stringPreferencesKey("miuix_navigation")] = "future_nav"
                }
                assertEquals(KinAppearance(style = "metric"), observe(store).first())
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

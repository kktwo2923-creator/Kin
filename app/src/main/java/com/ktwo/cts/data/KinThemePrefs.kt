package com.ktwo.cts.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

data class KinAppearance(
    val style: String = "glass",
    val mode: String = "system",
    val visual: String = "snow",
    val wallpaper: String = "",
    val floating: Boolean = true,
    val glass: Boolean = true,
    val monet: Boolean = false,
    val seed: ThemeSeed = ThemeSeed.SYSTEM,
    val palette: ThemePalette = ThemePalette.TONAL,
    val miuixNavigation: ThemeNavigation = ThemeNavigation.DOCKED,
    val miuixWallpaper: Boolean = false,
)

enum class ThemeSeed(val key: String, val label: String, val argb: Int?) {
    SYSTEM("system", "系统壁纸", null),
    BLUE("blue", "湛蓝", 0xFF3482FF.toInt()),
    TEAL("teal", "青绿", 0xFF008577.toInt()),
    GREEN("green", "松绿", 0xFF4F8C55.toInt()),
    PURPLE("purple", "鸢尾紫", 0xFF7E57C2.toInt()),
    PINK("pink", "玫瑰粉", 0xFFC6477C.toInt()),
    ORANGE("orange", "暖橙", 0xFFB85D19.toInt());

    companion object {
        fun fromKey(key: String?): ThemeSeed = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

enum class ThemePalette(val key: String, val label: String) {
    TONAL("tonal", "柔和"),
    NEUTRAL("neutral", "中性"),
    VIBRANT("vibrant", "鲜明"),
    EXPRESSIVE("expressive", "缤纷");

    companion object {
        fun fromKey(key: String?): ThemePalette = entries.firstOrNull { it.key == key } ?: TONAL
    }
}

enum class ThemeNavigation(val key: String, val label: String) {
    DOCKED("docked", "固定"),
    FLOATING("floating", "悬浮"),
    GLASS("glass", "液态玻璃");

    companion object {
        fun fromKey(key: String?): ThemeNavigation = entries.firstOrNull { it.key == key } ?: DOCKED
    }
}

internal object KinThemePrefs {
    private val monetKey = booleanPreferencesKey("miuix_theme_monet")
    private val seedKey = stringPreferencesKey("miuix_theme_seed")
    private val paletteKey = stringPreferencesKey("miuix_theme_palette")
    private val navigationKey = stringPreferencesKey("miuix_navigation")
    private val miuixWallpaperKey = booleanPreferencesKey("miuix_wallpaper")
    private val defaults = KinAppearance()

    fun observe(
        store: DataStore<Preferences>,
        styleKey: Preferences.Key<String>,
        modeKey: Preferences.Key<String>,
        visualKey: Preferences.Key<String>,
        wallpaperKey: Preferences.Key<String>,
        floatingKey: Preferences.Key<Boolean>,
        glassKey: Preferences.Key<Boolean>,
    ): Flow<KinAppearance> = store.data.map { prefs ->
        KinAppearance(
            style = prefs[styleKey] ?: defaults.style,
            mode = prefs[modeKey] ?: defaults.mode,
            visual = prefs[visualKey] ?: defaults.visual,
            wallpaper = prefs[wallpaperKey] ?: defaults.wallpaper,
            floating = prefs[floatingKey] ?: defaults.floating,
            glass = prefs[glassKey] ?: defaults.glass,
            monet = prefs[monetKey] ?: defaults.monet,
            seed = ThemeSeed.fromKey(prefs[seedKey]),
            palette = ThemePalette.fromKey(prefs[paletteKey]),
            miuixNavigation = ThemeNavigation.fromKey(prefs[navigationKey]),
            miuixWallpaper = prefs[miuixWallpaperKey] ?: defaults.miuixWallpaper,
        )
    }.distinctUntilChanged()

    suspend fun setMonet(store: DataStore<Preferences>, enabled: Boolean) {
        store.edit { it[monetKey] = enabled }
    }

    suspend fun setSeed(store: DataStore<Preferences>, seed: ThemeSeed) {
        store.edit { it[seedKey] = seed.key }
    }

    suspend fun setPalette(store: DataStore<Preferences>, palette: ThemePalette) {
        store.edit { it[paletteKey] = palette.key }
    }

    suspend fun setNavigation(store: DataStore<Preferences>, navigation: ThemeNavigation) {
        store.edit { it[navigationKey] = navigation.key }
    }

    suspend fun setWallpaper(store: DataStore<Preferences>, enabled: Boolean) {
        store.edit { it[miuixWallpaperKey] = enabled }
    }
}

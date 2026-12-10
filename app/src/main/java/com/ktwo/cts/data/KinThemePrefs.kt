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
    // 未保存独立底栏时，保留旧版悬浮和模糊开关决定的外观。
    val glassNavigation: ThemeNavigation? = null,
    val metricNavigation: ThemeNavigation? = null,
    val couiNavigation: ThemeNavigation = ThemeNavigation.DOCKED,
    val glassStyleCards: Boolean = true,
    val metricStyleCards: Boolean = true,
    val miuixGlassCards: Boolean = false,
    val couiGlassCards: Boolean = false,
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
    FLOATING("floating", "实色悬浮"),
    GLASS("glass", "液态玻璃");

    companion object {
        fun fromKey(key: String?): ThemeNavigation = fromKeyOrNull(key) ?: DOCKED

        internal fun fromKeyOrNull(key: String?): ThemeNavigation? = entries.firstOrNull { it.key == key }
    }
}

internal object KinThemePrefs {
    private class StyleKeys(navigation: String, glassCards: String) {
        val navigation = stringPreferencesKey(navigation)
        val glassCards = booleanPreferencesKey(glassCards)
    }

    private val monetKey = booleanPreferencesKey("miuix_theme_monet")
    private val seedKey = stringPreferencesKey("miuix_theme_seed")
    private val paletteKey = stringPreferencesKey("miuix_theme_palette")
    private val miuixWallpaperKey = booleanPreferencesKey("miuix_wallpaper")
    private val glassStyle = StyleKeys("glass_navigation", "glass_style_glass_cards")
    private val metricStyle = StyleKeys("metric_navigation", "metric_glass_cards")
    private val miuixStyle = StyleKeys("miuix_navigation", "miuix_glass_cards")
    private val couiStyle = StyleKeys("coui_navigation", "coui_glass_cards")
    private val styleKeys = mapOf("glass" to glassStyle, "metric" to metricStyle, "miuix" to miuixStyle, "coui" to couiStyle)
    private val defaults = KinAppearance()

    // DataStore keys compare by name. A value stored with the wrong type should fall back, not break the flow.
    private inline fun <reified T> Map<Preferences.Key<*>, Any>.read(key: Preferences.Key<T>): T? = this[key] as? T

    fun observe(
        store: DataStore<Preferences>,
        styleKey: Preferences.Key<String>,
        modeKey: Preferences.Key<String>,
        visualKey: Preferences.Key<String>,
        wallpaperKey: Preferences.Key<String>,
        floatingKey: Preferences.Key<Boolean>,
        glassKey: Preferences.Key<Boolean>,
    ): Flow<KinAppearance> = store.data.map { prefs ->
        val stored = prefs.asMap()
        KinAppearance(
            style = stored.read(styleKey) ?: defaults.style,
            mode = stored.read(modeKey) ?: defaults.mode,
            visual = stored.read(visualKey) ?: defaults.visual,
            wallpaper = stored.read(wallpaperKey) ?: defaults.wallpaper,
            floating = stored.read(floatingKey) ?: defaults.floating,
            glass = stored.read(glassKey) ?: defaults.glass,
            monet = stored.read(monetKey) ?: defaults.monet,
            seed = ThemeSeed.fromKey(stored.read(seedKey)),
            palette = ThemePalette.fromKey(stored.read(paletteKey)),
            miuixNavigation = ThemeNavigation.fromKey(stored.read(miuixStyle.navigation)),
            miuixWallpaper = stored.read(miuixWallpaperKey) ?: defaults.miuixWallpaper,
            glassNavigation = ThemeNavigation.fromKeyOrNull(stored.read(glassStyle.navigation)),
            metricNavigation = ThemeNavigation.fromKeyOrNull(stored.read(metricStyle.navigation)),
            couiNavigation = ThemeNavigation.fromKey(stored.read(couiStyle.navigation)),
            glassStyleCards = stored.read(glassStyle.glassCards) ?: defaults.glassStyleCards,
            metricStyleCards = stored.read(metricStyle.glassCards) ?: defaults.metricStyleCards,
            miuixGlassCards = stored.read(miuixStyle.glassCards) ?: defaults.miuixGlassCards,
            couiGlassCards = stored.read(couiStyle.glassCards) ?: defaults.couiGlassCards,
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

    suspend fun setNavigation(store: DataStore<Preferences>, navigation: ThemeNavigation) =
        setNavigation(store, "miuix", navigation)

    suspend fun setNavigation(store: DataStore<Preferences>, styleKey: String, navigation: ThemeNavigation) {
        val key = styleKeys[styleKey]?.navigation ?: return
        store.edit { it[key] = navigation.key }
    }

    suspend fun setGlassCards(store: DataStore<Preferences>, styleKey: String, enabled: Boolean) {
        val key = styleKeys[styleKey]?.glassCards ?: return
        store.edit { it[key] = enabled }
    }

    suspend fun setWallpaper(store: DataStore<Preferences>, enabled: Boolean) {
        store.edit { it[miuixWallpaperKey] = enabled }
    }
}

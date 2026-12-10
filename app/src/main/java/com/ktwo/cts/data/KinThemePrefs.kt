package com.ktwo.cts.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ktwo.cts.ui.theme.UiStyle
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
    val palette: ThemePalette = ThemePalette.VIBRANT,
    val miuixNavigation: ThemeNavigation = ThemeNavigation.GLASS,
    val miuixWallpaper: Boolean = false,
    // 未保存独立底栏时，保留旧版悬浮和模糊开关决定的外观。
    val glassNavigation: ThemeNavigation? = null,
    val couiNavigation: ThemeNavigation = ThemeNavigation.GLASS,
    val glassStyleCards: Boolean = true,
    val miuixGlassCards: Boolean = true,
    val couiGlassCards: Boolean = true,
    // 配色(Monet 关闭时生效): "style" = 跟随风格默认; 其余见 ui/theme/KinPalette.kt 的预设 key 或 "custom"。
    val accent: String = ACCENT_STYLE,
    val customColor: Int = DEFAULT_CUSTOM_COLOR,
    /** 深色时背景用纯黑(OLED)。只在深色下生效, 不新增亮暗模式选项。 */
    val amoled: Boolean = false,
    /** 主题色柔光背景(玻璃材质透出的颜色来源)。 */
    val ambientGlow: Boolean = true,
    // 玻璃卡片填充不透明度（百分比）；null = 默认 20%，三种风格分别保存。
    val glassStyleCardAlpha: Int? = null,
    val miuixCardAlpha: Int? = null,
    val couiCardAlpha: Int? = null,
) {
    companion object {
        const val ACCENT_STYLE = "style"
        const val ACCENT_CUSTOM = "custom"
        const val DEFAULT_CUSTOM_COLOR = 0xFF2D7FF9.toInt()
        const val MIN_CARD_ALPHA = 20
        const val MAX_CARD_ALPHA = 100
        const val DEFAULT_CARD_ALPHA = 20
    }
}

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
        // 默认「鲜明」: 主色彩度足、表面仍由通透中性色兜底; 已保存的选择不受影响。
        fun fromKey(key: String?): ThemePalette = entries.firstOrNull { it.key == key } ?: VIBRANT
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
    private class StyleKeys(navigation: String, glassCards: String, cardAlpha: String) {
        val navigation = stringPreferencesKey(navigation)
        val glassCards = booleanPreferencesKey(glassCards)
        val cardAlpha = intPreferencesKey(cardAlpha)
    }

    private val monetKey = booleanPreferencesKey("miuix_theme_monet")
    private val seedKey = stringPreferencesKey("miuix_theme_seed")
    private val paletteKey = stringPreferencesKey("miuix_theme_palette")
    private val miuixWallpaperKey = booleanPreferencesKey("miuix_wallpaper")
    private val accentKey = stringPreferencesKey("theme_accent")
    private val customColorKey = intPreferencesKey("theme_custom_color")
    private val amoledKey = booleanPreferencesKey("theme_amoled")
    private val ambientGlowKey = booleanPreferencesKey("theme_ambient_glow")
    private val glassStyle = StyleKeys("glass_navigation", "glass_style_glass_cards", "glass_style_card_alpha")
    private val legacyMetricStyle = StyleKeys("metric_navigation", "metric_glass_cards", "metric_card_alpha")
    private val miuixStyle = StyleKeys("miuix_navigation", "miuix_glass_cards", "miuix_card_alpha")
    private val couiStyle = StyleKeys("coui_navigation", "coui_glass_cards", "coui_card_alpha")
    private val styleKeys = mapOf(
        UiStyle.GLASS.key to glassStyle,
        UiStyle.MIUIX.key to miuixStyle,
        UiStyle.COUI.key to couiStyle,
    )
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
        val rawStyle = stored.read(styleKey)
        // 仅旧 Metric 档案处于活动状态时回退，逐项优先读取已保存的液态玻璃值，不改写任何键。
        val metric = legacyMetricStyle.takeIf { rawStyle == UiStyle.LEGACY_METRIC_KEY }
        KinAppearance(
            style = UiStyle.fromKey(rawStyle).key,
            mode = stored.read(modeKey) ?: defaults.mode,
            visual = stored.read(visualKey) ?: defaults.visual,
            wallpaper = stored.read(wallpaperKey) ?: defaults.wallpaper,
            floating = stored.read(floatingKey) ?: defaults.floating,
            glass = stored.read(glassKey) ?: defaults.glass,
            monet = stored.read(monetKey) ?: defaults.monet,
            seed = ThemeSeed.fromKey(stored.read(seedKey)),
            palette = ThemePalette.fromKey(stored.read(paletteKey)),
            miuixNavigation = ThemeNavigation.fromKeyOrNull(stored.read(miuixStyle.navigation)) ?: defaults.miuixNavigation,
            miuixWallpaper = stored.read(miuixWallpaperKey) ?: defaults.miuixWallpaper,
            glassNavigation = ThemeNavigation.fromKeyOrNull(stored.read(glassStyle.navigation))
                ?: metric?.let { ThemeNavigation.fromKeyOrNull(stored.read(it.navigation)) },
            couiNavigation = ThemeNavigation.fromKeyOrNull(stored.read(couiStyle.navigation)) ?: defaults.couiNavigation,
            glassStyleCards = stored.read(glassStyle.glassCards)
                ?: metric?.let { stored.read(it.glassCards) }
                ?: defaults.glassStyleCards,
            miuixGlassCards = stored.read(miuixStyle.glassCards) ?: defaults.miuixGlassCards,
            couiGlassCards = stored.read(couiStyle.glassCards) ?: defaults.couiGlassCards,
            accent = stored.read(accentKey)?.takeIf { it.isNotBlank() } ?: defaults.accent,
            customColor = stored.read(customColorKey)?.let { it or (0xFF shl 24) } ?: defaults.customColor,
            amoled = stored.read(amoledKey) ?: defaults.amoled,
            ambientGlow = stored.read(ambientGlowKey) ?: defaults.ambientGlow,
            glassStyleCardAlpha = (stored.read(glassStyle.cardAlpha) ?: metric?.let { stored.read(it.cardAlpha) })
                ?.let(::clampAlpha),
            miuixCardAlpha = stored.read(miuixStyle.cardAlpha)?.let(::clampAlpha),
            couiCardAlpha = stored.read(couiStyle.cardAlpha)?.let(::clampAlpha),
        )
    }.distinctUntilChanged()

    suspend fun setStyle(store: DataStore<Preferences>, key: Preferences.Key<String>, style: String) {
        if (style !in styleKeys) return
        store.edit {
            // 重选同一有效风格不是迁移；尤其不要把活动的旧 Metric 标记改为 glass。
            if (UiStyle.fromKey(it.asMap().read(key)).key != style) it[key] = style
        }
    }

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

    private fun clampAlpha(v: Int) = v.coerceIn(KinAppearance.MIN_CARD_ALPHA, KinAppearance.MAX_CARD_ALPHA)

    suspend fun setAccent(store: DataStore<Preferences>, accent: String) {
        store.edit { it[accentKey] = accent }
    }

    /** 选自定义色即切到「自定义」, 一次写入避免中间态闪烁。 */
    suspend fun setCustomColor(store: DataStore<Preferences>, argb: Int) {
        store.edit {
            it[customColorKey] = argb or (0xFF shl 24)
            it[accentKey] = KinAppearance.ACCENT_CUSTOM
        }
    }

    suspend fun setAmoled(store: DataStore<Preferences>, enabled: Boolean) {
        store.edit { it[amoledKey] = enabled }
    }

    suspend fun setAmbientGlow(store: DataStore<Preferences>, enabled: Boolean) {
        store.edit { it[ambientGlowKey] = enabled }
    }

    suspend fun setCardAlpha(store: DataStore<Preferences>, styleKey: String, percent: Int) {
        val key = styleKeys[styleKey]?.cardAlpha ?: return
        store.edit { it[key] = clampAlpha(percent) }
    }

    /** 恢复默认配色: 只清配色相关键; 风格、亮暗、底栏、卡片材质与壁纸保持不变。 */
    suspend fun resetColors(store: DataStore<Preferences>) {
        store.edit {
            it.remove(accentKey)
            it.remove(customColorKey)
            it.remove(amoledKey)
            it.remove(ambientGlowKey)
            it.remove(monetKey)
            it.remove(seedKey)
            it.remove(paletteKey)
        }
    }

    suspend fun setWallpaper(store: DataStore<Preferences>, enabled: Boolean) {
        store.edit { it[miuixWallpaperKey] = enabled }
    }
}

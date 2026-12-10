package com.ktwo.cts.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf

/** Persisted app-only presentation setting. Never replace or re-key an existing value. */
enum class UiStyle(val key: String, val label: String, val usesGlass: Boolean) {
    GLASS("glass", "液态玻璃", true),
    METRIC("metric", "Metric 仪表盘", true),
    MIUIX("miuix", "Miuix", false),
    COUI("coui", "COUI", false);

    fun needsNavigationBackdrop(floating: Boolean, blur: Boolean): Boolean =
        usesGlass && floating && blur

    companion object {
        fun fromKey(k: String?): UiStyle = entries.firstOrNull { it.key == k } ?: GLASS
    }
}

val LocalUiStyle = staticCompositionLocalOf { UiStyle.GLASS }

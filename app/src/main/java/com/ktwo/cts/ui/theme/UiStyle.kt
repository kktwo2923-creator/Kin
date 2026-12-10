package com.ktwo.cts.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf

/** Persisted layout family. usesGlass marks the two legacy layouts, not a material capability. */
enum class UiStyle(val key: String, val label: String, val usesGlass: Boolean) {
    GLASS("glass", "液态玻璃", true),
    METRIC("metric", "Metric 仪表盘", true),
    MIUIX("miuix", "Miuix", false),
    COUI("coui", "COUI", false);

    companion object {
        fun fromKey(k: String?): UiStyle = entries.firstOrNull { it.key == k } ?: GLASS
    }
}

val LocalUiStyle = staticCompositionLocalOf { UiStyle.GLASS }

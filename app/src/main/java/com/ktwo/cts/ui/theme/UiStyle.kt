package com.ktwo.cts.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf

/** Persisted layout family. usesGlass marks the glass layout, not a material capability. */
enum class UiStyle(val key: String, val label: String, val usesGlass: Boolean) {
    GLASS("glass", "液态玻璃", true),
    MIUIX("miuix", "Miuix", false),
    COUI("coui", "COUI", false);

    companion object {
        internal const val LEGACY_METRIC_KEY = "metric"

        fun fromKey(k: String?): UiStyle = when (k) {
            LEGACY_METRIC_KEY -> GLASS
            else -> entries.firstOrNull { it.key == k } ?: GLASS
        }
    }
}

val LocalUiStyle = staticCompositionLocalOf { UiStyle.GLASS }

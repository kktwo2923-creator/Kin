package com.ktwo.cts.ui

import com.ktwo.cts.data.Mode

/**
 * 首页「当前模式 / 全局模式」只认 mode.txt（[com.ktwo.cts.root.RootShell.readModeFile]）。
 * 不读 /data/coreturbo_powermode，也不读 perapp 的 `*` 行。
 */
internal data class HomeModeLabels(
    val key: String?,
    val current: String,
    val global: String,
)

internal object HomeModeDisplay {
    fun fromModeFile(modeFile: String?): HomeModeLabels {
        val key = modeFile?.trim()?.takeIf { it.isNotEmpty() }
        val label = when (key) {
            null -> "—"
            else -> Mode.entries.firstOrNull { it.key == key }?.label ?: key
        }
        return HomeModeLabels(key = key, current = label, global = label)
    }
}

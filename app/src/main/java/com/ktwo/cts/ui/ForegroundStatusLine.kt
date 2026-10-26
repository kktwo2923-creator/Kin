package com.ktwo.cts.ui

import com.ktwo.cts.data.Mode

/**
 * mode≠auto 时状态卡上的前台行。
 * policy_reason=fengchi_takeover → 「前台：<标签> · 风驰游戏（系统接管）」
 * 否则画像名，没有画像或 follow → 「跟随全局」。
 * 包名空缺时标签用「—」，不抛异常。
 */
internal object ForegroundStatusLine {
    fun text(
        policyReason: String,
        profile: String,
        fgPkg: String,
        labelOf: (String) -> String = { it },
    ): String {
        val pkg = fgPkg.trim()
        val label = if (pkg.isEmpty()) {
            StatusText.MISSING
        } else {
            runCatching { labelOf(pkg) }.getOrDefault(pkg).ifBlank { pkg }
        }
        val suffix = if (policyReason.trim().equals("fengchi_takeover", ignoreCase = true)) {
            "风驰游戏（系统接管）"
        } else {
            profileName(profile)
        }
        return "前台：$label · $suffix"
    }

    fun profileName(profile: String): String {
        val key = profile.trim()
        if (key.isEmpty() || key.equals("follow", ignoreCase = true)) return "跟随全局"
        val known = Mode.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
        return known?.label ?: key
    }
}

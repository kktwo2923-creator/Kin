package com.ktwo.cts.ui

import com.ktwo.cts.data.Mode

/**
 * mode≠auto 时状态卡上的前台行。policy_reason 与守护手动帧一致：
 * fengchi_takeover / profile / global。
 * global，或 profile 为空 → 「跟随全局」；profile → 画像名。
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
        val reason = policyReason.trim()
        val prof = profile.trim()
        val suffix = when {
            reason.equals("fengchi_takeover", ignoreCase = true) -> "风驰游戏（系统接管）"
            reason.equals("global", ignoreCase = true) || prof.isEmpty() -> "跟随全局"
            else -> profileName(prof)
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

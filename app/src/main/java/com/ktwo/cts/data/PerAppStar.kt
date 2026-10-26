package com.ktwo.cts.data

/**
 * perapp_powermode.txt 的 `*` 行只表示全局四档，不是第二份 mode.txt。
 * `auto` 和画像名都不能写进 `*`：守护没有名为 auto 的模型，全局情景以 mode.txt 为准。
 */
internal object PerAppStar {
    const val DEFAULT = "balance"
    val FOUR = setOf("powersave", "balance", "performance", "fast")

    /** 四档 token；其它值（含 auto、画像名、空）返回 null。大小写不敏感，结果为小写。 */
    fun fourOrNull(raw: String?): String? {
        val t = raw?.trim()?.lowercase() ?: return null
        return t.takeIf { it in FOUR }
    }

    /**
     * 请求值是四档就用它；否则保留已有四档；两边都不是才用 balance。
     * 因此 `*` 永远不会落成 auto。
     */
    fun coerce(requested: String?, existing: String?): String =
        fourOrNull(requested) ?: fourOrNull(existing) ?: DEFAULT

    /** 画像文件正文。不包含 mode.txt，也不把 auto 写进 `*`。 */
    fun render(profiles: Map<String, String>, requestedStar: String?, existingStar: String?): String {
        val star = coerce(requestedStar, existingStar)
        val sb = StringBuilder()
        sb.append("# 应用画像: 包名 模式 (由 OnePlus V Pro App 管理)\n")
        sb.append("# 模式: powersave/balance/performance/fast/game_heavy/game_lite/video/social/reading/music\n")
        sb.append("* ").append(star).append("\n\n")
        for ((pkg, mode) in profiles) {
            if (pkg.isBlank() || mode.isBlank() || mode == "follow" || pkg == "*") continue
            sb.append(pkg.trim()).append(' ').append(mode.trim()).append('\n')
        }
        return sb.toString()
    }
}

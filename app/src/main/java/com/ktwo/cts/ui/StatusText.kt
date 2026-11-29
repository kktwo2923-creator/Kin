package com.ktwo.cts.ui

import java.util.Locale

/**
 * 实时 / 状态数值：负数（含 -1 这类哨兵）一律显示「—」，不把负号数字画出来。
 * 0 与正数原样输出。NaN 视作缺失。
 */
internal object StatusText {
    const val MISSING = "—"

    fun number(value: Int, suffix: String = ""): String =
        if (value < 0) MISSING else "$value$suffix"

    fun number(value: Long, suffix: String = ""): String =
        if (value < 0L) MISSING else "$value$suffix"

    // isFinite() 同时排除 NaN 与 ±Infinity: 两者都不能画成 「Infinity」/「NaN」。
    fun number(value: Float, pattern: String = "%.2f"): String =
        if (!value.isFinite() || value < 0f) MISSING else pattern.format(Locale.US, value)

    fun number(value: Double, pattern: String = "%.2f"): String =
        if (!value.isFinite() || value < 0.0) MISSING else pattern.format(Locale.US, value)
}

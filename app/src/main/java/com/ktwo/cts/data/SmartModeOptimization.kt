package com.ktwo.cts.data

import org.json.JSONObject

/**
 * 智能模式的安全调节项。只暴露守护已支持且可回读的参数，默认值与 Kin-Daemon 对齐。
 * 所有值最终仍由 daemon 做范围校验；App 只负责读改写 AutoMode，保留未知字段。
 */
data class SmartModeOptimization(
    val tickSec: Int = 2,
    val weightedLoad: Boolean = true,
    val warmupGraceSec: Int = 45,
    val warmupBypassTemp: Int = 60,
    val autoBatteryEnable: Boolean = true,
    val nightQuietEnable: Boolean = true,
    val powerBoostJankEnable: Boolean = true,
    val powerBoostJankPsi: Int = 20,
    val powerBoostJankBusyFloor: Int = 45,
    val rawJson: String = "",
) {
    companion object {
        val DEFAULT = SmartModeOptimization()

        private fun JSONObject.bool(key: String, fallback: Boolean): Boolean = when (val v = opt(key)) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> when (v.trim().lowercase()) {
                "true", "1", "yes", "on" -> true
                "false", "0", "no", "off" -> false
                else -> fallback
            }
            else -> fallback
        }

        private fun JSONObject.int(key: String, fallback: Int): Int = when (val v = opt(key)) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull() ?: fallback
            else -> fallback
        }

        fun parse(raw: String): SmartModeOptimization = runCatching {
            val a = JSONObject(raw).optJSONObject("Function")?.optJSONObject("AutoMode") ?: JSONObject()
            DEFAULT.copy(
                tickSec = a.int("tick_sec", DEFAULT.tickSec),
                weightedLoad = a.bool("fsm_weighted_load", DEFAULT.weightedLoad),
                warmupGraceSec = a.int("fsm_warmup_grace_s", DEFAULT.warmupGraceSec),
                warmupBypassTemp = a.int("fsm_warmup_bypass_temp", DEFAULT.warmupBypassTemp),
                autoBatteryEnable = a.bool("auto_battery_enable", DEFAULT.autoBatteryEnable),
                nightQuietEnable = a.bool("night_quiet_enable", DEFAULT.nightQuietEnable),
                powerBoostJankEnable = a.bool("power_boost_jank_enable", DEFAULT.powerBoostJankEnable),
                powerBoostJankPsi = a.int("power_boost_jank_psi", DEFAULT.powerBoostJankPsi),
                powerBoostJankBusyFloor = a.int("power_boost_jank_busy_floor", DEFAULT.powerBoostJankBusyFloor),
                rawJson = raw,
            )
        }.getOrDefault(DEFAULT.copy(rawJson = raw))
    }

    fun mergeInto(raw: String): String {
        val root = JSONObject(raw)
        val fn = root.optJSONObject("Function") ?: JSONObject().also { root.put("Function", it) }
        val a = fn.optJSONObject("AutoMode") ?: JSONObject().also { fn.put("AutoMode", it) }
        a.put("tick_sec", tickSec.coerceIn(2, 120).toString())
        a.put("fsm_weighted_load", weightedLoad.toString())
        a.put("fsm_warmup_grace_s", warmupGraceSec.coerceIn(0, 300).toString())
        a.put("fsm_warmup_bypass_temp", warmupBypassTemp.coerceIn(40, 95).toString())
        a.put("auto_battery_enable", autoBatteryEnable.toString())
        a.put("night_quiet_enable", nightQuietEnable.toString())
        a.put("power_boost_jank_enable", powerBoostJankEnable.toString())
        a.put("power_boost_jank_psi", powerBoostJankPsi.coerceIn(0, 100).toString())
        a.put("power_boost_jank_busy_floor", powerBoostJankBusyFloor.coerceIn(0, 100).toString())
        return root.toStableString()
    }
}

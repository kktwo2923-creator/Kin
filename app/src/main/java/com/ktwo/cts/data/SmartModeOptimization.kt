package com.ktwo.cts.data

import org.json.JSONObject

/** 与守护 Config::AutoMode 同源。缺省项保持继承，避免一次普通保存覆盖其他页面的新值。 */
data class SmartModeOptimization(
    val weightedLoad: Boolean = true,
    val warmupGraceSec: Int = 45,
    val warmupBypassTemp: Int = 60,
    val powerBoostJankEnable: Boolean = true,
    val powerBoostJankBusyFloor: Int = 45,
) {
    internal fun writeChanges(auto: JSONObject, before: SmartModeOptimization) {
        fun putIfChanged(name: String, old: Any, next: Any) {
            if (old != next) auto.put(name, next.toString())
        }
        putIfChanged("fsm_weighted_load", before.weightedLoad, weightedLoad)
        if (warmupGraceSec != before.warmupGraceSec)
            auto.put("fsm_warmup_grace_s", warmupGraceSec.coerceIn(0, 300).toString())
        if (warmupBypassTemp != before.warmupBypassTemp)
            auto.put("fsm_warmup_bypass_temp", warmupBypassTemp.coerceIn(40, 95).toString())
        putIfChanged("power_boost_jank_enable", before.powerBoostJankEnable, powerBoostJankEnable)
        if (powerBoostJankBusyFloor != before.powerBoostJankBusyFloor)
            auto.put("power_boost_jank_busy_floor", powerBoostJankBusyFloor.coerceIn(0, 100).toString())
    }

    companion object {
        val DEFAULT = SmartModeOptimization()
    }
}

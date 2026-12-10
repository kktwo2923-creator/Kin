package com.ktwo.cts.data

import org.json.JSONObject

internal data class SmartTuningValues(
    val batteryBias: Long = 0L,
    val learnProgress: Int = -1,
    val learnRate: Int = 80,
) {
    init { require(batteryBias >= 0 && learnProgress in -1..1000 && learnRate in 0..1000) }

    fun withBiasDelta(delta: Int): Long = when {
        delta > 0 && batteryBias > Long.MAX_VALUE - delta -> Long.MAX_VALUE
        delta < 0 && batteryBias < -delta.toLong() -> 0L
        else -> batteryBias + delta
    }

    fun toCloud(): JSONObject = JSONObject().put("battery_bias", batteryBias.toString())
        .put("learn_progress", learnProgress).put("learn_rate", learnRate)

    companion object {
        const val PROTOCOL = "smartTuningProtocol=2"
        val keys = setOf("battery_bias", "learn_progress", "learn_rate")
        private val decimal = Regex("(?:0|[1-9][0-9]{0,18})")
        private val signed = Regex("-?[0-9]{1,19}")

        fun biasFromText(s: String): Long? = s.takeIf(decimal::matches)?.toLongOrNull()
        fun integer(value: Any?): Long? = when (value) {
            is Int -> value.toLong()
            is Long -> value
            is String -> value.trim().takeIf(signed::matches)?.toLongOrNull()
            else -> null
        }

        fun from(auto: JSONObject?): SmartTuningValues {
            fun field(key: String, fallback: Long, range: LongRange): Long =
                integer(auto?.opt(key))?.takeIf { it in range } ?: fallback
            return SmartTuningValues(field("battery_bias", 0, 0L..Long.MAX_VALUE),
                field("learn_progress", -1, -1L..1000L).toInt(), field("learn_rate", 80, 0L..1000L).toInt())
        }

        fun fromConfig(raw: String): SmartTuningValues =
            from(JSONObject(raw).getJSONObject("Function").getJSONObject("AutoMode"))

        fun supported(prop: String?): Boolean = prop?.lineSequence()?.any { it.trim() == PROTOCOL } == true
    }
}

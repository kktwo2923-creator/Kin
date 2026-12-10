package com.ktwo.cts.data

import org.json.JSONObject
import java.util.Locale

/** Cloud output is advisory and can never name anything outside these three scalar keys. */
internal object KinAiPolicy {
    const val BIAS_DELTA = 500L
    data class Plan(val summary: String, val values: SmartTuningValues, val keys: Set<String>)

    fun parseRecommendation(response: JSONObject, current: SmartTuningValues): Plan? = runCatching {
        val rec = response.getJSONObject("recommendation")
        require(rec.keys().asSequence().toSet() == setOf("summary", "changes"))
        val summary = rec.get("summary") as String
        require(summary.isNotBlank() && summary.length <= 240 && summary == summary.trim() &&
            summary.none { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() })
        val values = rec.getJSONObject("changes")
        val keys = values.keys().asSequence().toSet()
        require(keys.isNotEmpty() && keys.all(SmartTuningValues.keys::contains))
        val bias = if ("battery_bias" in keys) {
            val n = SmartTuningValues.biasFromText(values.get("battery_bias") as String) ?: error("bias")
            val delta = if (n >= current.batteryBias) n - current.batteryBias else current.batteryBias - n
            require(delta in 1L..BIAS_DELTA)
            n
        } else current.batteryBias
        fun int(key: String, prior: Int, range: IntRange) = if (key in keys) {
            val n = values.get(key) as Int
            require(n in range && n != prior)
            n
        } else prior
        Plan(summary, SmartTuningValues(bias, int("learn_progress", current.learnProgress, -1..1000),
            int("learn_rate", current.learnRate, 0..1000)), keys)
    }.getOrNull()

    fun merge(base: SmartTuningValues, survey: SmartTuningValues, plan: Plan?): SmartTuningValues {
        if (plan == null) return survey
        // An explicit local questionnaire decision wins over the model for that field.
        val keys = plan.keys
        return SmartTuningValues(
            if (base.batteryBias == survey.batteryBias && "battery_bias" in keys) plan.values.batteryBias else survey.batteryBias,
            if (base.learnProgress == survey.learnProgress && "learn_progress" in keys) plan.values.learnProgress else survey.learnProgress,
            if (base.learnRate == survey.learnRate && "learn_rate" in keys) plan.values.learnRate else survey.learnRate,
        )
    }

    fun set(raw: String, values: SmartTuningValues): String {
        val doc = JSONObject(raw)
        val am = doc.getJSONObject("Function").getJSONObject("AutoMode")
        val now = SmartTuningValues.from(am)
        if (values.batteryBias != now.batteryBias) am.put("battery_bias", values.batteryBias.toString())
        if (values.learnProgress != now.learnProgress) am.put("learn_progress", values.learnProgress.toString())
        if (values.learnRate != now.learnRate) am.put("learn_rate", values.learnRate.toString())
        return doc.toStableString()
    }

    fun differences(from: SmartTuningValues, to: SmartTuningValues): List<SurveyChange> = buildList {
        fun change(label: String, a: String, b: String, kind: String) {
            if (a != b) add(SurveyChange(label, a, b, "", kind = kind))
        }
        fun weight(x: Int) = if (x < 0) "自动" else "$x / 1000"
        change("省电倾向偏移", from.batteryBias.toString(), to.batteryBias.toString(), "alpha")
        change("学习进度", weight(from.learnProgress), weight(to.learnProgress), "learning")
        change("学习速度", "${from.learnRate} / 1000", "${to.learnRate} / 1000", "learning")
    }
}

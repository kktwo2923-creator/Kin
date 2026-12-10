package com.ktwo.cts.data

import android.content.Context
import com.ktwo.cts.root.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A Kin plan combines a deterministic questionnaire with optional constrained cloud advice. */
internal object KinAiTuning {
    data class Snapshot(
        val raw: String, val values: SmartTuningValues, val runtime: String, val mode: String,
        val version: String?, val supported: Boolean, val fresh: Boolean, val ctx: SurveyContext,
    )
    data class Preview(
        val before: Snapshot, val answers: SurveyAnswers?, val final: String,
        val changes: List<SurveyChange>, val warnings: List<String>, val summary: String?,
        val hasNightSeed: Boolean,
    )
    data class ApplyResult(val ok: Boolean, val message: String)

    internal fun statusFields(raw: String) = raw.lineSequence().mapNotNull { row ->
        val i = row.indexOf('='); if (i < 1) null else row.substring(0,i).trim() to row.substring(i+1).trim()
    }.toMap()

    fun snapshot(raw: String, mode: String?, status: String, prop: String?, hwL: Long, hwB: Long,
                 now: Long = System.currentTimeMillis()/1000): Snapshot? = runCatching {
        val normalized = ModeFile.normalize(mode ?: return null)
        require(normalized in ModeFile.ALLOWED)
        val doc = JSONObject(raw).toStableString()
        val f = statusFields(status)
        val fresh = normalized == "auto" && KinAiFreshness.current(status, now)
        val protocol = SmartTuningValues.supported(prop) && f["smart_tuning_protocol"] == "2"
        val version = prop?.lineSequence()?.firstOrNull { it.startsWith("versionCode=") }?.substringAfter('=')
        Snapshot(doc, SmartTuningValues.fromConfig(doc), status, normalized, version, protocol, fresh,
            SurveyContext(if (fresh) f["alpha"]?.toIntOrNull() ?: 500 else 500, hwL, hwB))
    }.getOrNull()

    suspend fun readSnapshot(): Snapshot? = withContext(Dispatchers.IO) {
        val raw = KinSettings.merged()
        if (raw.isBlank()) return@withContext null
        val p = RootShell.readInstalledKinModuleProp()
        val hw = runCatching {
            val policy = PolicyMap.parse(JSONObject(raw))
            fun read(i: Int): Long {
                val n = policy.policyOf(i).takeIf { it in 0..255 } ?: return 0L
                return RootShell.exec("cat /sys/devices/system/cpu/cpufreq/policy$n/cpuinfo_max_freq 2>/dev/null")
                    .trim().toLongOrNull()?.takeIf { it in 1..8_000_000 } ?: 0L
            }
            read(0) to read(1)
        }.getOrDefault(0L to 0L)
        val live = RootShell.readAutoStatusSnapshot()
        snapshot(raw, live.mode ?: RootShell.readModeFile(), if (live.alive == true) live.raw else "", p, hw.first, hw.second)
    }

    fun makeRequest(s: Snapshot, preference: String, requestId: String, answers: SurveyAnswers?,
                    goal: String? = null): String {
        require(s.mode == "auto" && s.supported && s.fresh)
        require(preference in setOf("balanced", "battery", "smooth"))
        require(requestId.matches(Regex("[A-Za-z0-9_-]{8,64}")))
        val vals = statusFields(s.runtime)
        val telemetry = JSONObject().put("current", s.values.toCloud())
        for ((m, k, bounds) in listOf(
            Triple("cpu_busy", "cpuLoadPct", 0..100), Triple("gpu", "gpuLoadPct", 0..100),
            Triple("temp", "temperatureC", -10..125), Triple("batt", "batteryPct", 0..100),
        )) vals[m]?.toIntOrNull()?.takeIf { it in bounds }?.let { telemetry.put(k, it) }
        return JSONObject().put("requestId", requestId).put("preference", preference)
            .put("telemetry", telemetry).apply {
                goal?.let { put("goal", requireNotNull(KinAiPrompts.effective(it))) }
                answers?.let { a -> put("answers", JSONObject().put("powerPref", a.powerPref)
                    .put("dailyLag", a.dailyLag).put("heavyLag", a.heavyLag).put("heat", a.heat)) }
            }.toString().also { require(it.toByteArray(Charsets.UTF_8).size <= 4096) }
    }

    fun preview(s: Snapshot, answers: SurveyAnswers?, cloud: KinAiPolicy.Plan? = null): Preview {
        val cfg = AutoModeCfg.parse(s.raw)
        val fsmAnswers = cfg.fsmEnable
        val local = answers?.let { original ->
            // SMART (whole-profile mode) consumes the shared learning knobs, but not FSM caps.
            val a = if (fsmAnswers) original else original.copy(dailyLag = "keep", heavyLag = "keep", heat = "keep")
            SmartSurvey.plan(a, s.raw, s.ctx)
        }
        val starter = local?.json ?: s.raw
        val base = SmartTuningValues.fromConfig(starter)
        var target = KinAiPolicy.merge(s.values, base, cloud)
        if (answers?.learnProgress != null || (answers != null && answers.powerPref != "keep")) {
            // A deliberate answer still wins when its local result happens to equal the starting value.
            if (answers?.learnProgress != null) target = target.copy(learnProgress = base.learnProgress)
            if (answers?.powerPref != null && answers.powerPref != "keep") target = target.copy(batteryBias = base.batteryBias)
        }
        val final = KinAiPolicy.set(starter, target)
        val changes = local?.changes.orEmpty() + KinAiPolicy.differences(base, target)
        val warnings = buildList {
            addAll(local?.warnings.orEmpty())
            if (answers != null && !fsmAnswers && (answers.dailyLag != "keep" || answers.heavyLag != "keep" || answers.heat != "keep"))
                add("当前为智能整档：不写未运行的六状态限频与热档设置。")
            if (cloud != null && base == target && local != null)
                add("与问答冲突的 AI 设置未纳入；保留你的明确选择。")
        }
        return Preview(s, answers, final, changes, warnings, cloud?.summary,
            answers?.let { !it.nightOk && it.nightTouched } == true)
    }

    suspend fun apply(context: Context, plan: Preview, allowed: () -> Boolean): ApplyResult = withContext(Dispatchers.IO) {
        if (!allowed()) return@withContext ApplyResult(false, "请先激活智能版。")
        val before = plan.before
        if (plan.changes.isEmpty() && !plan.hasNightSeed)
            return@withContext ApplyResult(true, "没有需要修改的参数。")
        val fresh = readSnapshot()
        if (!before.supported || !before.fresh || before.mode != "auto" || fresh == null ||
            !fresh.supported || !fresh.fresh || fresh.mode != "auto" || fresh.version != before.version || fresh.raw != before.raw)
            return@withContext ApplyResult(false, "模块、活动模式或参数已变化，未写入。请重新生成预览。")
        val txn = KinSettings.applySmartPlan(context, before.raw, plan.final, allowed)
        if (txn != null) return@withContext ApplyResult(false, txn)
        val a = plan.answers
        if (plan.hasNightSeed && a != null && !RootShell.sendAutoControl("night_seed=${a.sleepStart * 60},${a.sleepEnd * 60}"))
            return@withContext ApplyResult(false, "配置已回读，但作息学习纠正未提交；没有重复叠加，请重新检查。")
        if (a != null) {
            Prefs.setSmartSurvey(context, a.toJson())
            Prefs.appendSmartSurveyHistory(context, a.toJson())
            Prefs.setSmartSurveySnooze(context, 0L)
            SmartSurveyStore.backup(context)
        }
        ApplyResult(true, "预览参数已保存并回读，等待守护热重载。")
    }
}

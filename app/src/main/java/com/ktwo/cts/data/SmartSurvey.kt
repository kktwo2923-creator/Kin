package com.ktwo.cts.data

import android.content.Context
import com.ktwo.cts.root.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 智能策略问答(5 题小问卷):先展示系统当前学到/生效的参数, 用户"确认或纠正"。
 * "正确/保持现状"不改任何东西(保留既有覆盖与学习);纠正在当前值基础上做相对调整。
 *
 * 题目 -> 参数映射(仅在纠正时生效):
 *  q1 睡眠时间   -> nightOk=true 不动学习/配置;纠正 -> night_start/end + night_quiet_enable=true,
 *                   并经 auto_control.txt 下发 night_seed 纠正 daemon 的夜间学习数据。
 *  q2 省电偏好   -> keep 不动;saver -> 先关 cool_lean, 否则 battery_bias +100（无 300 上限）;
 *                   perf -> 有 bias 先 -100, 否则 cool_lean="performance"(两者互为逆操作)。
 *  q3 日常卡不卡 -> light_idle / moderate 在当前生效上限上按「余量比例」加减
 *                   (明显卡顿 40%、偶尔卡 20%、想省电 30%), 不再用固定百分点。
 *  q4 重度卡不卡 -> heavy / sustained 同上; gaming 由风驰接管, 只提示不写覆盖。
 *  q5 发烫在意度 -> keep 不动;cooler/hotter -> fsm_sustained_enter 在当前值上 ∓4(46..64),
 *                   exit = enter - 6。
 *  附加开关      -> chargeSaver=true 写 charge_lean="saver"(充电时不把 alpha 压到 450)。
 */
data class SurveyAnswers(
    val sleepStart: Int = 23,          // 就寝(0-23 时)
    val sleepEnd: Int = 7,             // 起床(0-23 时)
    val nightOk: Boolean = false,      // true = 学到的作息准确, 不做任何纠正
    val nightTouched: Boolean = false, // true = 用户主动改过作息(点了"不太准"或动过滑条)
    val powerPref: String = "keep",    // keep / saver / perf
    val dailyLag: String = "keep",     // lag_bad / lag_some / keep / save_more
    val heavyLag: String = "keep",     // lag / keep / no_game
    val heat: String = "keep",         // keep / cooler / hotter
    val chargeSaver: Boolean = false,  // true = 充电时也按省电策略(daemon charge_lean=saver)
    val learnProgress: Int? = null,    // null 保持现状，-1 自动，0..1000 手动
    val ts: Long = 0L,                 // 回答时间(ms)
) {
    fun toJson(): String = JSONObject().apply {
        put("sleep_start", sleepStart)
        put("sleep_end", sleepEnd)
        put("night_ok", nightOk)
        put("night_touched", nightTouched)
        put("power_pref", powerPref)
        put("daily_lag", dailyLag)
        put("heavy_lag", heavyLag)
        put("heat", heat)
        put("charge_saver", chargeSaver)
        learnProgress?.let { put("learn_progress", it) }
        put("ts", ts)
    }.toString()

    companion object {
        /** 解析失败/空串返回 null(= 从未回答)。 */
        fun parse(raw: String): SurveyAnswers? {
            if (raw.isBlank()) return null
            return runCatching {
                val o = JSONObject(raw)
                SurveyAnswers(
                    sleepStart = o.optInt("sleep_start", 23).coerceIn(0, 23),
                    sleepEnd = o.optInt("sleep_end", 7).coerceIn(0, 23),
                    nightOk = o.optBoolean("night_ok", false),
                    nightTouched = o.optBoolean("night_touched", false),
                    powerPref = o.optString("power_pref", "keep"),
                    dailyLag = o.optString("daily_lag", "keep"),
                    heavyLag = o.optString("heavy_lag", "keep"),
                    heat = o.optString("heat", "keep"),
                    chargeSaver = o.optBoolean("charge_saver", false),
                    learnProgress = SmartTuningValues.integer(o.opt("learn_progress"))
                        ?.takeIf { it in -1L..1000L }?.toInt(),
                    ts = o.optLong("ts", 0L),
                )
            }.getOrNull()
        }
    }
}

/** 问卷应用时的现场上下文: 学习 alpha(未知给 500)+ 本机小/大簇最高频(kHz, 0=未知)。 */
data class SurveyContext(
    val alpha: Int,
    val hwMaxL: Long,
    val hwMaxB: Long,
)

/** 一处将要发生/已经发生的改动(应用前预览与结果卡共用)。 */
data class SurveyChange(
    val label: String,            // "轻度使用 · 小核"
    val from: String,             // "2173MHz (59%)"
    val to: String,               // "2758MHz (76%)"
    val delta: String,            // "+585MHz"
    val stateKey: String = "",    // 六状态 key; 非状态参数为空
    val kind: String = "",        // cpu_l / cpu_b / gpu / alpha / temp / charge / night / boost
    val capped: Boolean = false,  // 撞到 ±25pp 问答调优边界
)

/** 问卷应用计划: 写盘文本 + 改动清单 + 需要提醒用户的事项。 */
data class SurveyPlan(
    val json: String,
    val changes: List<SurveyChange> = emptyList(),
    val warnings: List<String> = emptyList(),
) {
    /** 供 rememberSaveable 持久化(转屏/进程重建不丢)。 */
    fun toBundle(): String = JSONObject().apply {
        put("json", json)
        put("changes", JSONArray(changes.map { c ->
            JSONObject().apply {
                put("label", c.label); put("from", c.from); put("to", c.to)
                put("delta", c.delta); put("stateKey", c.stateKey)
                put("kind", c.kind); put("capped", c.capped)
            }
        }))
        put("warnings", JSONArray(warnings))
    }.toString()

    companion object {
        fun fromBundle(s: String?): SurveyPlan? = runCatching {
            if (s.isNullOrBlank()) return null
            val o = JSONObject(s)
            val cs = o.optJSONArray("changes")
            val changes = ArrayList<SurveyChange>()
            if (cs != null) for (i in 0 until cs.length()) {
                val c = cs.getJSONObject(i)
                changes += SurveyChange(
                    label = c.optString("label"), from = c.optString("from"),
                    to = c.optString("to"), delta = c.optString("delta"),
                    stateKey = c.optString("stateKey"), kind = c.optString("kind"),
                    capped = c.optBoolean("capped"),
                )
            }
            val ws = o.optJSONArray("warnings")
            val warnings = if (ws == null) emptyList() else List(ws.length()) { ws.getString(it) }
            SurveyPlan(o.optString("json"), changes, warnings)
        }.getOrNull()
    }
}

object SmartSurvey {
    // 各题选项:key -> 中文标签(UI 单选 chip 用)。语义是"确认或纠正"。
    val POWER_PREF_OPTIONS = listOf(
        "keep" to "现在挺合适",
        "saver" to "想更省电",
        "perf" to "想更流畅",
    )
    val DAILY_LAG_OPTIONS = listOf(
        "lag_bad" to "明显卡顿",
        "lag_some" to "偶尔卡",
        "keep" to "不卡,保持现状",
        "save_more" to "不卡,想更省电",
    )
    val HEAVY_LAG_OPTIONS = listOf(
        "lag" to "会卡",
        "keep" to "还行,保持现状",
        "no_game" to "基本不玩游戏",
    )
    val HEAT_OPTIONS = listOf(
        "keep" to "现在合适",
        "cooler" to "太烫了,早点降温",
        "hotter" to "压得太早,性能优先",
    )

    /** 旧版本问卷的选项 key -> 标签, 只用于渲染历史记录(旧回答不再参与应用)。 */
    val LEGACY_LABELS: Map<String, String> = mapOf(
        "saver_strong" to "更省电",
        "balanced" to "均衡",
        "smooth" to "不卡,挺好",
        "ok" to "还行",
        "normal" to "一般",
        "care" to "很在意",
        "ignore" to "不在意,性能优先",
    )

    fun optionLabel(options: List<Pair<String, String>>, key: String): String =
        options.firstOrNull { it.first == key }?.second ?: LEGACY_LABELS[key] ?: key

    /** 问答调优的累计偏移上限(相对智能曲线, 单位百分点); 手动滑条不受此限。 */
    private const val OFFSET_LIMIT = 25

    /** 向上调整: 离 100% 越远步子越大, 但至少 minStep、最多 maxStep。 */
    private fun grow(cur: Int, frac: Double, minStep: Int, maxStep: Int): Int {
        val step = ((100 - cur) * frac).roundToInt().coerceIn(minStep, maxStep)
        return (cur + step).coerceAtMost(100)
    }

    /** 向下调整: 离 10% 地板越远步子越大。 */
    private fun shrink(cur: Int, frac: Double, minStep: Int, maxStep: Int): Int {
        val step = ((cur - 10) * frac).roundToInt().coerceIn(minStep, maxStep)
        return (cur - step).coerceAtLeast(10)
    }

    /**
     * 按回答生成"将要发生的改动"清单(纯函数, 不读盘):
     *  - 起点仍是现有 fsm_policy 的全部覆盖 —— 保留叠加语义, 不做基线重算;
     *  - CPU 步长改为按「离当前上限的余量」取比例, 避免同一句话在不同状态下力度差一倍;
     *  - 累计偏移超过 ±25pp 时只加到边界并标记 capped(手动滑条不受此限);
     *  - 只记录真正会变的项, "保持现状"不产生改动。
     */
    fun plan(answers: SurveyAnswers, raw: String, ctx: SurveyContext): SurveyPlan {
        val states = SmartPolicyCfg.parse(raw).states.toMutableMap()
        val changes = ArrayList<SurveyChange>()
        val warnings = ArrayList<String>()

        // 某状态当前生效的(小核%, 大核%, GPU%): 覆盖优先, 否则智能曲线/内置值。
        // CPU 基线在"无覆盖且读不到本机最高频"时为 null —— 曲线换算会恒 100,
        // 物化会把"想更省电"反向变成解除限制, 宁可留给 daemon 内置曲线。
        fun eff(stateKey: String, idx: Int): Triple<Int?, Int?, Int> {
            val ov = states[stateKey]
            val l = ov?.maxL?.takeIf { it in 10..100 }
                ?: FsmCurve.curvePct(idx, ctx.alpha, little = true, hwMaxKhz = ctx.hwMaxL)
                    .takeIf { ctx.hwMaxL > 0 }
            val b = ov?.maxB?.takeIf { it in 10..100 }
                ?: FsmCurve.curvePct(idx, ctx.alpha, little = false, hwMaxKhz = ctx.hwMaxB)
                    .takeIf { ctx.hwMaxB > 0 }
            val g = ov?.gpu?.takeIf { it in 1..100 } ?: FsmCurve.GPU_BUILTIN.getOrElse(idx) { 100 }
            return Triple(l, b, g)
        }

        fun cpuText(pct: Int?, hwKhz: Long): String = when {
            pct == null -> "—"
            hwKhz > 0 -> "${pct * hwKhz / 100 / 1000}MHz ($pct%)"
            else -> "$pct%"
        }

        fun deltaText(old: Int?, new: Int?, hwKhz: Long): String {
            if (old == null || new == null) return "—"
            return if (hwKhz > 0) {
                val d = (new - old) * hwKhz / 100 / 1000
                if (d >= 0) "+${d}MHz" else "${d}MHz"
            } else {
                val d = new - old
                if (d >= 0) "+${d}%" else "${d}%"
            }
        }

        fun adjust(stateKey: String, idx: Int, up: Boolean, frac: Double, minStep: Int, maxStep: Int) {
            val (l0, b0, g0) = eff(stateKey, idx)
            val oldOv = states[stateKey]
            var capped = false
            var gCapped = false

            fun next(cur: Int?, little: Boolean): Int? {
                if (cur == null) return null
                var v = if (up) grow(cur, frac, minStep, maxStep) else shrink(cur, frac, minStep, maxStep)
                val hw = if (little) ctx.hwMaxL else ctx.hwMaxB
                if (hw > 0) {
                    val curve = FsmCurve.curvePct(idx, ctx.alpha, little, hw)
                    val curOff = cur - curve
                    when {
                        // 已经越过护栏时保持原值, 绝不因为"更省电"反而把上限抬高。
                        v - curve > OFFSET_LIMIT -> {
                            capped = true
                            v = if (curOff > OFFSET_LIMIT) cur else curve + OFFSET_LIMIT
                        }
                        curve - v > OFFSET_LIMIT -> {
                            capped = true
                            v = if (curOff < -OFFSET_LIMIT) cur else curve - OFFSET_LIMIT
                        }
                    }
                    v = v.coerceIn(10, 100)
                }
                return v
            }

            val nl = next(l0, true)
            val nb = next(b0, false)
            val step = if (l0 != null && nl != null) abs(nl - l0) else 5

            // GPU 也受同一个 ±25pp 预算, 但以「内置 GPU%」为基线: 手工已越界时同向不再扩大,
            // 反向(往回收)仍然允许, 否则会出现"回答想省电反而把 GPU 抬高"的怪事。
            val gBase = FsmCurve.GPU_BUILTIN.getOrElse(idx) { 100 }
            val oldG = oldOv?.gpu?.takeIf { it in 1..100 } ?: gBase
            var ng = if (up) (g0 + step) else (g0 - step)
            val gOff = ng - gBase
            val oldGOff = oldG - gBase
            when {
                up && gOff > OFFSET_LIMIT -> {
                    gCapped = true
                    ng = if (oldGOff > OFFSET_LIMIT) oldG else gBase + OFFSET_LIMIT
                }
                !up && gOff < -OFFSET_LIMIT -> {
                    gCapped = true
                    ng = if (oldGOff < -OFFSET_LIMIT) oldG else gBase - OFFSET_LIMIT
                }
            }
            ng = ng.coerceIn(10, 100)

            // 只物化"真的变了"的那一簇; 原本未设置的项继续 UNSET(跟随智能曲线),
            // 否则一次"日常卡"会把六个维度里的等值项全钉成固定值, 以后 alpha 变化不再跟随。
            val outL = if (nl != null && nl != l0) nl
                       else (oldOv?.maxL?.takeIf { it in 10..100 } ?: SmartPolicyCfg.UNSET)
            val outB = if (nb != null && nb != b0) nb
                       else (oldOv?.maxB?.takeIf { it in 10..100 } ?: SmartPolicyCfg.UNSET)
            val outG = if (ng != g0) ng else (oldOv?.gpu?.takeIf { it in 1..100 } ?: 0)
            if (outL in 10..100 || outB in 10..100 || outG in 1..100) {
                states[stateKey] = FsmStateOverride(maxL = outL, maxB = outB, gpu = outG)
            } else {
                states.remove(stateKey)
            }

            val cn = SmartPolicyCfg.STATE_CN[stateKey] ?: stateKey
            if (nl != null && nl != l0) changes += SurveyChange(
                "$cn · 小核", cpuText(l0, ctx.hwMaxL), cpuText(nl, ctx.hwMaxL),
                deltaText(l0, nl, ctx.hwMaxL), stateKey, "cpu_l", capped,
            )
            if (nb != null && nb != b0) changes += SurveyChange(
                "$cn · 大核", cpuText(b0, ctx.hwMaxB), cpuText(nb, ctx.hwMaxB),
                deltaText(b0, nb, ctx.hwMaxB), stateKey, "cpu_b", capped,
            )
            if (ng != g0) changes += SurveyChange(
                "$cn · GPU", "$g0%", "$ng%",
                if (ng >= g0) "+${ng - g0}%" else "${ng - g0}%", stateKey, "gpu", gCapped,
            )
            if (capped) warnings += "「$cn」已到问答调优范围(±${OFFSET_LIMIT}%)，想更极端请直接拖下面的状态滑条。"
            if (gCapped) warnings += "「$cn」GPU 上限已到问答调优范围(±${OFFSET_LIMIT}%)。"
            // 向上但只挪了不到 6 个点、且不是撞护栏: 才是真的接近 100% 了。
            if (up && !capped && ((nl != null && l0 != null && nl - l0 in 1..5) ||
                    (nb != null && b0 != null && nb - b0 in 1..5))) {
                warnings += "「$cn」已接近硬件上限，本次只能小幅提高；想拉满请直接拖该状态的滑条。"
            }
        }

        fun autoChange(label: String, from: String, to: String, delta: String, kind: String) {
            changes += SurveyChange(label, from, to, delta, "", kind, false)
        }

        // ── q3 日常滑动/刷视频: 轻/中负载 ──
        when (answers.dailyLag) {
            "lag_bad" -> {
                adjust(SmartPolicyCfg.LIGHT_IDLE, 1, true, 0.40, 6, 20)
                adjust(SmartPolicyCfg.MODERATE, 2, true, 0.40, 6, 20)
            }
            "lag_some" -> {
                adjust(SmartPolicyCfg.LIGHT_IDLE, 1, true, 0.20, 3, 12)
                adjust(SmartPolicyCfg.MODERATE, 2, true, 0.20, 3, 12)
            }
            "save_more" -> {
                adjust(SmartPolicyCfg.LIGHT_IDLE, 1, false, 0.30, 4, 15)
                adjust(SmartPolicyCfg.MODERATE, 2, false, 0.30, 4, 15)
            }
            // "keep": 保持现状, 不动
        }

        // ── q4 游戏/重度: 只动 HEAVY/SUSTAINED; GAMING 由风驰接管, 不假装能改 ──
        when (answers.heavyLag) {
            "lag" -> {
                adjust(SmartPolicyCfg.HEAVY, 3, true, 0.35, 5, 18)
                adjust(SmartPolicyCfg.SUSTAINED, 4, true, 0.35, 5, 18)
                warnings += "游戏帧率由系统(风驰)接管, 本项只影响高负载/持续高载状态, 不会改变游戏频率上限。"
            }
            "no_game" -> {
                adjust(SmartPolicyCfg.HEAVY, 3, false, 0.25, 4, 15)
                adjust(SmartPolicyCfg.SUSTAINED, 4, false, 0.25, 4, 15)
            }
            // "keep": 保持现状, 不动
        }

        if (ctx.hwMaxL <= 0 && ctx.hwMaxB <= 0 && changes.none { it.kind == "cpu_l" || it.kind == "cpu_b" }) {
            warnings += "读不到本机 cpuinfo_max_freq, CPU 上限无法按百分比换算, 本次不会改 CPU 上限。"
        }

        // ── q3 的第二杠杆: 卡顿补救灵敏度(PSI 触发阈) ──
        // 只抬 cap 往往"没感觉"——上限只是天花板, 触发 boost 更早才会真的抬频(R1 结论 2)。
        // 该键 daemon 早已支持(power_boost_jank_psi, 0..100), 这里只做映射, 不加新参数。
        var auto = AutoModeCfg.parse(raw)
        val boostEnabled = runCatching {
            val am = JSONObject(raw).optJSONObject("Function")?.optJSONObject("AutoMode")
            (am?.optBoolean("power_enable", true) ?: true) &&
                (am?.optBoolean("power_boost_jank_enable", true) ?: true)
        }.getOrDefault(true)
        val oldPsi = auto.powerBoostJankPsi
        val newPsi = when (answers.dailyLag) {
            "lag_bad" -> maxOf(8, oldPsi - 8)
            "lag_some" -> maxOf(8, oldPsi - 4)
            "save_more" -> minOf(40, oldPsi + 4)
            else -> oldPsi
        }
        if (newPsi != oldPsi) {
            val d = newPsi - oldPsi
            autoChange("卡顿补救灵敏度", "PSI≥$oldPsi%", "PSI≥$newPsi%",
                if (d >= 0) "+$d%" else "$d%", "boost")
            auto = auto.copy(powerBoostJankPsi = newPsi)
            warnings += "卡顿补救仅在放电且功率采样可用时参与；充电时不会触发。"
            if (!boostEnabled) {
                warnings += "「卡顿补救」开关已关闭, 灵敏度改动不会生效(可在智能调度页打开)。"
            }
        }

        // ── q2 省电/流畅偏好 ──
        when (answers.powerPref) {
            // saver 与 perf 互为逆操作: perf 先泄 bias 再开低温性能; saver 先关低温性能再加 bias。
            // 否则答过一次 perf 后再答 saver 只会加 bias, cool_lean 永远关不掉, 越纠越偏。
            "saver" -> {
                if (auto.coolLeanPerf) {
                    auto = auto.copy(coolLeanPerf = false)
                    autoChange("低温性能", "开", "关", "关", "alpha")
                } else {
                    val nb = SmartTuningValues(batteryBias = auto.batteryBias).withBiasDelta(100)
                    if (nb != auto.batteryBias) {
                        autoChange("省电偏移", "${auto.batteryBias}", "$nb", "+${nb - auto.batteryBias}", "alpha")
                        auto = auto.copy(batteryBias = nb)
                    } else {
                        warnings += "已达到设备可存储的整数范围。"
                    }
                }
            }
            "perf" -> {
                if (auto.batteryBias > 0) {
                    val nb = SmartTuningValues(batteryBias = auto.batteryBias).withBiasDelta(-100)
                    autoChange("省电偏移", "${auto.batteryBias}", "$nb", "${nb - auto.batteryBias}", "alpha")
                    auto = auto.copy(batteryBias = nb)
                } else if (!auto.coolLeanPerf) {
                    auto = auto.copy(coolLeanPerf = true)
                    autoChange("低温性能", "关", "开", "开", "alpha")
                } else {
                    warnings += "已经是性能优先(低温性能已开)。"
                }
            }
        }

        answers.learnProgress?.takeIf { it in -1..1000 && it != auto.learnProgress }?.let { next ->
            fun weight(n: Int) = if (n < 0) "自动" else "$n / 1000"
            autoChange("学习进度", weight(auto.learnProgress), weight(next), "", "learning")
            auto = auto.copy(learnProgress = next)
        }

        // ── q5 发烫 ──
        when (answers.heat) {
            "cooler" -> {
                val enter = maxOf(46, auto.fsmSustainedEnter - 4)
                if (enter != auto.fsmSustainedEnter) {
                    autoChange("降温触发温度", "≥${auto.fsmSustainedEnter}℃", "≥${enter}℃",
                        "${enter - auto.fsmSustainedEnter}℃", "temp")
                    auto = auto.copy(fsmSustainedEnter = enter, fsmSustainedExit = enter - 6)
                } else {
                    warnings += "降温触发温度已到 46℃ 下限。"
                }
            }
            "hotter" -> {
                val enter = minOf(64, auto.fsmSustainedEnter + 4)
                if (enter != auto.fsmSustainedEnter) {
                    autoChange("降温触发温度", "≥${auto.fsmSustainedEnter}℃", "≥${enter}℃",
                        "+${enter - auto.fsmSustainedEnter}℃", "temp")
                    auto = auto.copy(fsmSustainedEnter = enter, fsmSustainedExit = enter - 6)
                } else {
                    warnings += "降温触发温度已到 64℃ 上限。"
                }
            }
        }

        // ── 充电偏好(新): 默认不变, 只有明确勾选才写 saver ──
        val wantCharge = if (answers.chargeSaver) "saver" else ""
        if (wantCharge != auto.chargeLean) {
            autoChange(
                "充电策略",
                if (auto.chargeLean == "saver") "充电也省电" else "默认(充电时更流畅)",
                if (answers.chargeSaver) "充电也省电" else "默认(充电时更流畅)",
                "", "charge",
            )
            auto = auto.copy(chargeLean = wantCharge)
        }

        // ── q1 作息: 只在主动纠正时写 ──
        if (!answers.nightOk && answers.nightTouched) {
            // 配置层 night_start/end 只对"未学到"阶段生效; 学习数据本身的纠正由调用方经
            // auto_control.txt 下发 night_seed(学习样本 >=3 后学习值覆盖配置, 必须直达)。
            val oldS = auto.nightStart
            val oldE = auto.nightEnd
            val newS = answers.sleepStart.coerceIn(0, 23)
            val newE = answers.sleepEnd.coerceIn(0, 23)
            if (newS != oldS || newE != oldE) {
                autoChange("夜间安静时段", "$oldS 点–$oldE 点", "$newS 点–$newE 点", "", "night")
            }
            // 纠正作息时会把夜间安静一并打开: 这是独立的一处变化, 必须进预览清单,
            // 否则用户会看到"只改了时间", 实际开关也被悄悄打开。
            if (!auto.nightQuietEnable) {
                autoChange("夜间安静", "关", "开", "", "night")
            }
            auto = auto.copy(nightQuietEnable = true, nightStart = newS, nightEnd = newE)
        }

        // Materialize only the fields represented in the preview. Do not copy an entire
        // settings screen's defaults (including unrelated thermal, network or profile keys).
        val out = JSONObject(raw)
        val fn = out.optJSONObject("Function") ?: JSONObject().also { out.put("Function", it) }
        val am = fn.optJSONObject("AutoMode") ?: JSONObject().also { fn.put("AutoMode", it) }
        val initial = AutoModeCfg.parse(raw)
        fun field(name: String, old: Any, next: Any) {
            if (old != next) am.put(name, next.toString())
        }
        field("cool_lean", if (initial.coolLeanPerf) "performance" else "", if (auto.coolLeanPerf) "performance" else "")
        field("battery_bias", initial.batteryBias, auto.batteryBias)
        field("learn_progress", initial.learnProgress, auto.learnProgress)
        field("power_boost_jank_psi", initial.powerBoostJankPsi, auto.powerBoostJankPsi)
        field("fsm_sustained_enter", initial.fsmSustainedEnter, auto.fsmSustainedEnter)
        field("fsm_sustained_exit", initial.fsmSustainedExit, auto.fsmSustainedExit)
        field("charge_lean", initial.chargeLean, auto.chargeLean)
        field("night_quiet_enable", initial.nightQuietEnable, auto.nightQuietEnable)
        field("night_start", initial.nightStart, auto.nightStart)
        field("night_end", initial.nightEnd, auto.nightEnd)
        for (change in changes.filter { it.stateKey.isNotBlank() }) {
            val fsm = am.optJSONObject("fsm_policy") ?: JSONObject().also { am.put("fsm_policy", it) }
            val state = fsm.optJSONObject(change.stateKey) ?: JSONObject().also { fsm.put(change.stateKey,it) }
            val v = checkNotNull(states[change.stateKey])
            when(change.kind) {
                "cpu_l" -> state.put("maxL",v.maxL.toString())
                "cpu_b" -> state.put("maxB",v.maxB.toString())
                "gpu" -> state.put("gpu",v.gpu.toString())
            }
        }
        return SurveyPlan(out.toStableString(), changes, warnings)
    }

    /** 只要最终文本(兼容旧调用点)。 */
    fun apply(answers: SurveyAnswers, raw: String, ctx: SurveyContext): String =
        plan(answers, raw, ctx).json

}

/**
 * 问卷记录的落盘副本: 存 /sdcard/Android/Kin/AI/survey.json(daemon 数据目录, 不在 App 私有目录),
 * 清除 App 数据/缓存、卸载重装都不会丢; App 启动时 DataStore 为空则自动从副本恢复。
 */
object SmartSurveyStore {

    /** 把当前最新回答 + 历史写到落盘副本(问卷应用成功后调用; 失败静默, 不影响主流程)。 */
    suspend fun backup(ctx: Context) = withContext(Dispatchers.IO) {
        runCatching {
            val latest = Prefs.smartSurveyFlow(ctx).first()
            val history = Prefs.smartSurveyHistoryFlow(ctx).first()
            if (latest.isBlank()) return@runCatching
            val o = JSONObject().apply {
                put("latest", JSONObject(latest))
                put("history", runCatching { JSONArray(history) }.getOrDefault(JSONArray()))
            }
            RootShell.writeSurveyStore(o.toString())
        }
    }

    /** DataStore 里没有回答(如清过 App 数据)而落盘副本存在 → 恢复; 返回是否恢复了。 */
    suspend fun restoreIfNeeded(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            if (Prefs.smartSurveyFlow(ctx).first().isNotBlank()) return@runCatching false
            val raw = RootShell.readSurveyStore()
            if (raw.isBlank()) return@runCatching false
            val o = JSONObject(raw)
            val latest = o.optJSONObject("latest")?.toString().orEmpty()
            if (latest.isBlank() || SurveyAnswers.parse(latest) == null) return@runCatching false
            Prefs.setSmartSurvey(ctx, latest)
            o.optJSONArray("history")?.let { Prefs.setSmartSurveyHistoryRaw(ctx, it.toString()) }
            true
        }.getOrDefault(false)
    }
}

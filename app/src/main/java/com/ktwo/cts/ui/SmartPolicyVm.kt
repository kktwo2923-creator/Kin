// 智能策略页 ViewModel: fsm_policy(六状态频率上限覆盖)读-改-写 + 问卷应用 + auto_status 轮询。
package com.ktwo.cts.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ktwo.cts.data.AppCatPolicyCfg
import com.ktwo.cts.data.AutoModeCfg
import com.ktwo.cts.data.CatOverride
import com.ktwo.cts.data.FsmStateOverride
import com.ktwo.cts.data.PolicyMap
import com.ktwo.cts.data.Prefs
import com.ktwo.cts.data.SmartPolicyCfg
import com.ktwo.cts.data.SmartSurvey
import com.ktwo.cts.data.SmartSurveyStore
import com.ktwo.cts.data.SurveyAnswers
import com.ktwo.cts.data.SurveyChange
import com.ktwo.cts.data.SurveyContext
import com.ktwo.cts.data.SurveyPlan
import com.ktwo.cts.root.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.ktwo.cts.data.toStableString
import org.json.JSONArray
import org.json.JSONObject

/**
 * auto_status.txt 的轻量视图(只取本页需要的字段)。
 * 解析约定与监控页(AutoMonitorScreen 的私有 AutoStatus)一致, 但独立实现, 不动监控页。
 * cpu_max_* 的单位见仓库 STATUS_PROTOCOL.md: 已是 MHz, 不是 kHz。本页不展示这两个数。
 */
data class SmartLiveStatus(
    val fsm: String = "",          // 当前 FSM 状态名(daemon 写大写, 比较时忽略大小写)
    val alpha: Int = -1,           // 省电倾向 0..1000(智能曲线参考用)
    val conf: Int = -1,
    val nightSamples: Int = 0,
    val nightSleep: Int = -1,      // 学到的就寝时刻(当日分钟数 0..1439), -1 = 未学到
    val nightWake: Int = -1,       // 学到的起床时刻(当日分钟数), -1 = 未学到
    val cpuMaxLittle: Int = 0,     // 当前生效频率上限, 单位 MHz(auto_status 已是 MHz, 不要再 /1000)
    val cpuMaxBig: Int = 0,        // 当前生效频率上限, 单位 MHz
    val screenOn: Boolean = true,  // false=息屏(守护刷新变慢, 频率校验要放宽)
    val charging: Boolean = false, // 充电中(充电策略只在插电时生效)
    val valid: Boolean = false,
    val learningWeight: Int? = null,
) {
    companion object {
        fun parse(raw: String): SmartLiveStatus {
            if (raw.isBlank()) return SmartLiveStatus()
            val m = HashMap<String, String>()
            raw.lineSequence().forEach {
                val i = it.indexOf('=')
                if (i > 0) m[it.substring(0, i).trim()] = it.substring(i + 1).trim()
            }
            fun gi(k: String, d: Int) = m[k]?.toIntOrNull() ?: d
            return SmartLiveStatus(
                fsm = m["fsm"] ?: "",
                alpha = gi("alpha", -1),
                conf = gi("conf", -1),
                nightSamples = gi("night_samples", 0),
                nightSleep = gi("night_sleep", -1),
                nightWake = gi("night_wake", -1),
                cpuMaxLittle = gi("cpu_max_little", 0),
                cpuMaxBig = gi("cpu_max_big", 0),
                screenOn = gi("screen", 1) != 0,
                charging = gi("charging", 0) != 0,
                // 只要能解析出任意 key=value 就算有效: 老模块字段集不同, 不能用 fsm 卡死。
                valid = m.isNotEmpty(),
                learningWeight = m["learning_weight"]?.toIntOrNull()?.takeIf { it in 0..1000 },
            )
        }
    }
}

/** 应用后校验的一项: status 0=OK 1=WARN 2=INFO。 */
data class SurveyCheck(val label: String, val status: Int, val detail: String) {
    fun toBundle(): String = JSONObject().apply {
        put("label", label); put("status", status); put("detail", detail)
    }.toString()
    companion object {
        fun fromBundle(s: String): SurveyCheck? = runCatching {
            val o = JSONObject(s)
            SurveyCheck(o.optString("label"), o.optInt("status"), o.optString("detail"))
        }.getOrNull()
    }
}

/** 问卷应用结果: ok 只表示"写盘成功"; 是否真的生效看 checks。 */
data class SurveyApplyResult(
    val ok: Boolean,
    val changes: List<SurveyChange> = emptyList(),
    val warnings: List<String> = emptyList(),
    val checks: List<SurveyCheck> = emptyList(),
    /** 非空时优先于"已按回答调整智能调度"/"写入失败"显示。 */
    val message: String = "",
) {
    /** 供 rememberSaveable 持久化(转屏时结果卡不丢)。 */
    fun toBundle(): String = JSONObject().apply {
        put("ok", ok); put("message", message)
        put("changes", JSONArray(changes.map { c ->
            JSONObject().apply {
                put("label", c.label); put("from", c.from); put("to", c.to)
                put("delta", c.delta); put("stateKey", c.stateKey)
                put("kind", c.kind); put("capped", c.capped)
            }
        }))
        put("warnings", JSONArray(warnings))
        put("checks", JSONArray(checks.map { JSONObject(it.toBundle()) }))
    }.toString()

    companion object {
        fun fromBundle(s: String?): SurveyApplyResult? = runCatching {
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
            val ks = o.optJSONArray("checks")
            val checks = ArrayList<SurveyCheck>()
            if (ks != null) for (i in 0 until ks.length()) {
                SurveyCheck.fromBundle(ks.getJSONObject(i).toString())?.let { checks += it }
            }
            SurveyApplyResult(o.optBoolean("ok"), changes, warnings, checks, o.optString("message"))
        }.getOrNull()
    }
}

/**
 * 与 AutoModeVm 同一套结构: editing 是内存编辑副本, 点「保存」才读-改-写回 config.json;
 * 写成功后备份到私有目录(config_backup.json)供开机恢复。另外轮询 auto_status 做实时高亮。
 */
class SmartPolicyVm(app: Application) : AndroidViewModel(app) {

    private val _cfg = MutableStateFlow(SmartPolicyCfg())

    /** 编辑副本: 六个状态都有 key(未覆盖的为默认 FsmStateOverride)。 */
    private val _editing = MutableStateFlow(normalize(emptyMap()))
    val editing: StateFlow<Map<String, FsmStateOverride>> = _editing.asStateFlow()

    /** 当前 AutoMode 配置(夜间/温控等), 问卷结果展示参考。 */
    private val _autoCfg = MutableStateFlow(AutoModeCfg.EMPTY)
    val autoCfg: StateFlow<AutoModeCfg> = _autoCfg.asStateFlow()

    /** 应用分类封顶策略(app_policy): 落盘副本与编辑副本(rawJson 置空便于相等比较判 dirty)。 */
    private val _catCfg = MutableStateFlow(AppCatPolicyCfg())
    private val _catEditing = MutableStateFlow(AppCatPolicyCfg())
    val catEditing: StateFlow<AppCatPolicyCfg> = _catEditing.asStateFlow()

    // 游戏调度 UI 已移除(系统接管): 本页不再暴露 gaming_gov / fas_enable;
    // save / 问卷路径强制规范化为 gaming_gov=""、fas_enable=false。

    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _dirty = MutableStateFlow(false)
    val dirty: StateFlow<Boolean> = _dirty.asStateFlow()

    /**
     * 上次 reload 是否真的读到了配置。false 时 editing 只是默认基线,
     * 此时写回会把六个状态/分类策略里用户没动过的键全部写成默认值。
     */
    @Volatile private var loaded = false

    /** 最近一次成功读到并合并后的配置文本(reload 缓存), 供问卷"应用前预览"同步计算。 */
    @Volatile private var baseRaw: String = ""

    private val _saveResult = MutableStateFlow<Boolean?>(null)
    val saveResult: StateFlow<Boolean?> = _saveResult.asStateFlow()

    /** 问卷「完成并应用」的结果(与手动保存分开, 提示语不同); 含改动清单与回读校验。 */
    private val _surveyResult = MutableStateFlow<SurveyApplyResult?>(null)
    val surveyResult: StateFlow<SurveyApplyResult?> = _surveyResult.asStateFlow()

    /** 是否正在写盘+回读。确认框要等回读结束才关, 没有门闩就可能重复叠加同一次回答。 */
    private val _applying = MutableStateFlow(false)
    val applying: StateFlow<Boolean> = _applying.asStateFlow()

    // 1.5s 轮询 auto_status(当前状态高亮 + alpha); WhileSubscribed: 页面不在前台收集时
    // 自动停止, 不让 root cat 在后台一直空转。
    // 读失败(root 会话被 FPS 录制等长命令占用/会话死)时保留上一份有效状态: 否则一次读空就会
    // 把「当前状态高亮」和「学到的 alpha」清掉, 页面忽闪成未学到。
    val live: StateFlow<SmartLiveStatus> = flow {
        var last = SmartLiveStatus()
        while (true) {
            val parsed = SmartLiveStatus.parse(
                runCatching { RootShell.readAutoStatus() }.getOrDefault("")
            )
            if (parsed.valid) last = parsed
            emit(last)
            delay(1500)
        }
    }.flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SmartLiveStatus())

    /** 小/大簇硬件最高频(kHz); 0 = 未知(智能曲线只能展示参考机型数值)。 */
    private val _hwMaxL = MutableStateFlow(0L)
    val hwMaxL: StateFlow<Long> = _hwMaxL.asStateFlow()
    private val _hwMaxB = MutableStateFlow(0L)
    val hwMaxB: StateFlow<Long> = _hwMaxB.asStateFlow()

    init {
        reload()
    }

    private fun normalize(m: Map<String, FsmStateOverride>): Map<String, FsmStateOverride> =
        SmartPolicyCfg.STATE_ORDER.associateWith { m[it] ?: FsmStateOverride() }

    fun reload() {
        viewModelScope.launch {
            _loading.value = true
            try {
                // 读合并视图(config 出厂 ⊕ settings 覆盖): 展示的即守护实际生效值。
                val raw = withContext(Dispatchers.IO) { com.ktwo.cts.data.KinSettings.merged() }
                // 空串 = 没读到(无 root / 模块未装), 不是"配置为空"。parse("") 会安静返回默认基线,
                // 把它当成功会让保存/问卷拿默认值覆盖覆盖层。
                if (raw.isBlank()) { loaded = false; return@launch }
                baseRaw = raw
                val parsed = SmartPolicyCfg.parse(raw)
                _cfg.value = parsed
                _editing.value = normalize(parsed.states)
                _autoCfg.value = AutoModeCfg.parse(raw)
                // 分类策略: rawJson 置空存两份, 编辑副本与落盘副本可直接相等比较。
                val cat = AppCatPolicyCfg.parse(raw).copy(rawJson = "")
                _catCfg.value = cat
                _catEditing.value = cat
                _dirty.value = false
                // Policy 映射(c0=小核簇, c1=大核簇)-> 本机 cpuinfo_max_freq。
                withContext(Dispatchers.IO) {
                    val pm = runCatching { PolicyMap.parse(JSONObject(raw)) }.getOrDefault(PolicyMap())
                    _hwMaxL.value = readHwMaxKhz(pm.policyOf(0))
                    _hwMaxB.value = readHwMaxKhz(pm.policyOf(1))
                }
                loaded = true
            } catch (_: Throwable) {
                // 读盘失败: 保留上次成功读到的值(首次加载则仍是默认基线), 只标记「未加载」,
                // save()/applySurvey() 会据此拒绝写回, 避免拿默认值覆盖真实配置。
                loaded = false
            } finally {
                _loading.value = false
            }
        }
    }

    /** 读某 policy 的 cpuinfo_max_freq(kHz); 免 root 直读优先, 失败再 root cat。 */
    private fun readHwMaxKhz(policy: Int): Long {
        if (policy < 0) return 0L
        val path = "/sys/devices/system/cpu/cpufreq/policy$policy/cpuinfo_max_freq"
        runCatching {
            val f = java.io.File(path)
            if (f.canRead()) f.readText().trim().toLongOrNull()?.let { if (it > 0) return it }
        }
        return runCatching { RootShell.exec("cat '$path' 2>/dev/null").trim().toLongOrNull() ?: 0L }
            .getOrDefault(0L)
    }

    private fun recomputeDirty() {
        _dirty.value = _editing.value != normalize(_cfg.value.states) ||
            _catEditing.value != _catCfg.value
    }

    /**
     * 系统接管规范化: 智能策略保存/问卷落盘时强制
     * Function.AutoMode.gaming_gov=""、fas_enable=false，清除旧盘开值幽灵。
     * 只动这两键，其余原样。
     */
    private fun forceGamingSystemTakeover(raw: String): String = runCatching {
        val o = JSONObject(raw)
        val f = o.optJSONObject("Function") ?: JSONObject().also { o.put("Function", it) }
        val a = f.optJSONObject("AutoMode") ?: JSONObject().also { f.put("AutoMode", it) }
        a.put("gaming_gov", "")
        a.put("fas_enable", "false")
        o.toStableString()
    }.getOrDefault(raw)

    /** 修改某个状态的覆盖(仅改内存副本, 标记 dirty)。 */
    fun update(state: String, ov: FsmStateOverride) {
        _editing.value = _editing.value.toMutableMap().also { it[state] = ov }
        recomputeDirty()
    }

    /** 修改某个应用分类的封顶(仅改内存副本)。 */
    fun updateCat(cat: String, ov: CatOverride) {
        _catEditing.value = _catEditing.value.let {
            it.copy(cats = it.cats.toMutableMap().also { m -> m[cat] = ov })
        }
        recomputeDirty()
    }

    fun setCatEnable(on: Boolean) {
        _catEditing.value = _catEditing.value.copy(enable = on)
        recomputeDirty()
    }

    fun setCatCoreEnable(on: Boolean) {
        _catEditing.value = _catEditing.value.copy(coreEnable = on)
        recomputeDirty()
    }

    /** 保存 fsm_policy + app_policy(读-改-写, 其余节点保留); 结果经 saveResult 发布。 */
    fun save() {
        viewModelScope.launch {
            if (!loaded) {           // 基线不是真实配置时禁止写回, 否则会写进一堆默认值
                _saveResult.value = false
                return@launch
            }
            val ok = runCatching {
                // 本页是 app_policy 家族的编辑器 → includeAppPolicy=true, 用户的分类策略编辑进覆盖层;
                // 读改写整体在 updateOverlay 锁内完成, config.json 不动。
                val written = com.ktwo.cts.data.KinSettings.updateOverlay(
                    getApplication(), includeAppPolicy = true,
                ) { raw ->
                    forceGamingSystemTakeover(
                        _catEditing.value.mergeInto(
                            SmartPolicyCfg(states = _editing.value).mergeInto(raw)
                        )
                    )
                }
                if (written) reload()
                written
            }.getOrDefault(false)
            _saveResult.value = ok
        }
    }

    /** 应用前预览(纯函数, 不写盘): 未加载到真实配置时返回 null。 */
    fun previewSurvey(answers: SurveyAnswers): SurveyPlan? {
        if (!loaded || baseRaw.isBlank()) return null
        val ctx = SurveyContext(
            alpha = if (live.value.valid) live.value.alpha else 500,
            hwMaxL = hwMaxL.value,
            hwMaxB = hwMaxB.value,
        )
        return runCatching {
            val base = forceGamingSystemTakeover(
                _catEditing.value.mergeInto(
                    SmartPolicyCfg(states = _editing.value).mergeInto(baseRaw)
                )
            )
            SmartSurvey.plan(answers, base, ctx)
        }.getOrNull()
    }

    /**
     * 完成问卷(确认-或-纠正): 在当前生效值基础上按回答做相对调整, 落盘;
     * 纠正了睡眠时间时再经 auto_control.txt 下发 night_seed 纠正 daemon 的夜间学习
     * (学习样本 >=3 后会覆盖配置里的 night_start/end, 只改配置不够)。
     * expected: 应用前确认页里用户看到的那个计划。写盘前会重算一次, 若基线(合并配置)或
     *           alpha 已变化导致计划不同, 直接取消写入并要求重新回答 —— 不能静默把另一个计划写进去。
     * 写盘成功后回读 mode/auto_status, 生成「是否真的生效」的校验项。
     */
    fun applySurvey(answers: SurveyAnswers, expected: SurveyPlan? = null) {
        viewModelScope.launch {
            if (!loaded) {           // 问卷是"相对调整", 基线不对会写坏真实配置
                _surveyResult.value = SurveyApplyResult(ok = false, message = "配置尚未加载，无法写入。")
                return@launch
            }
            if (_applying.value) return@launch    // 防止确认框未关时重复叠加同一次回答
            _applying.value = true
            var applied: SurveyPlan? = null
            var drift = false
            var written = false
            val ok = runCatching {
                // 顺序: 先纠正学习数据(幂等, 重试无副作用), 再写配置。反过来的话
                // 配置写成功而 night_seed 失败, 用户重试会在已抬高的基线上再叠一层相对调整。
                val needSeed = !answers.nightOk && answers.nightTouched
                val seeded = if (needSeed) withContext(Dispatchers.IO) {
                    RootShell.sendAutoControl(
                        "night_seed=" + (answers.sleepStart * 60) + "," + (answers.sleepEnd * 60)
                    )
                } else true
                if (!seeded) return@runCatching false

                val ctx = SurveyContext(
                    // alpha 不设界后负值也是合法学习值, 用 valid(是否读到状态)判"未知", 不能用符号判。
                    alpha = if (live.value.valid) live.value.alpha else 500,
                    hwMaxL = hwMaxL.value,
                    hwMaxB = hwMaxB.value,
                )
                // 问卷结果同样只落覆盖层 settings.json(本页编辑 app_policy → includeAppPolicy=true)
                written = com.ktwo.cts.data.KinSettings.updateOverlay(
                    getApplication(), includeAppPolicy = true,
                ) { raw ->
                    // 以界面所见为基线: 未保存的手动编辑(状态覆盖+分类策略)先并入,
                    // 相对加减与问卷里展示的"当前上限"一致(顺带把脏编辑一起落盘, 不丢用户改动)。
                    val base = forceGamingSystemTakeover(
                        _catEditing.value.mergeInto(
                            SmartPolicyCfg(states = _editing.value).mergeInto(raw)
                        )
                    )
                    val plan = SmartSurvey.plan(answers, base, ctx)
                    if (expected != null && plan.json != expected.json) {
                        // 合并配置/alpha 在确认期间变了: 不能替用户写另一个计划。
                        drift = true
                        return@updateOverlay raw
                    }
                    applied = plan
                    plan.json
                }
                written
            }.getOrDefault(false)

            if (!ok || !written) {
                _applying.value = false
                _surveyResult.value = SurveyApplyResult(ok = false, message = "写入失败,请检查 Root 权限。")
                return@launch
            }
            if (drift) {
                _applying.value = false
                _surveyResult.value = SurveyApplyResult(
                    ok = false,
                    message = "配置在你确认后发生了变化，已取消写入，请重新回答。",
                    checks = listOf(SurveyCheck("配置变化", 1, "当前生效配置与你刚确认的不一致。")),
                )
                return@launch
            }
            val ctxApp = getApplication<Application>()
            Prefs.setSmartSurvey(ctxApp, answers.toJson())
            Prefs.appendSmartSurveyHistory(ctxApp, answers.toJson())
            Prefs.setSmartSurveySnooze(ctxApp, 0L)
            // 落盘副本(存 /sdcard/Android/Kin/AI): 清 App 数据也不丢, 失败静默。
            SmartSurveyStore.backup(ctxApp)
            reload()
            // 给配置热重载与一个 FSM tick 留时间(亮屏最慢 4s), 再回读实际写入值。
            delay(4500)
            val mode = withContext(Dispatchers.IO) {
                runCatching { RootShell.currentMode() }.getOrDefault("")
            }
            val st = SmartLiveStatus.parse(withContext(Dispatchers.IO) {
                runCatching { RootShell.readAutoStatus() }.getOrDefault("")
            })
            _applying.value = false
            _surveyResult.value = SurveyApplyResult(
                ok = true,
                changes = applied?.changes.orEmpty(),
                warnings = applied?.warnings.orEmpty(),
                checks = buildSurveyChecks(applied, mode, st),
            )
        }
    }

    /** 没有参数变化时只记录回答(不写配置), 让历史与「稍后再说」正确更新。 */
    fun recordSurvey(answers: SurveyAnswers, warnings: List<String> = emptyList()) {
        viewModelScope.launch {
            val ctxApp = getApplication<Application>()
            Prefs.setSmartSurvey(ctxApp, answers.toJson())
            Prefs.appendSmartSurveyHistory(ctxApp, answers.toJson())
            Prefs.setSmartSurveySnooze(ctxApp, 0L)
            SmartSurveyStore.backup(ctxApp)
            _surveyResult.value = SurveyApplyResult(
                ok = true,
                warnings = warnings,
                checks = listOf(SurveyCheck("结果", 2, "现有参数已符合选择，本次没有改动。")),
            )
        }
    }

    /** 把「写盘成功」翻译成「是否真的生效」: 模式前提 → 状态时机 → 实际写入值。 */
    private fun buildSurveyChecks(plan: SurveyPlan?, mode: String, st: SmartLiveStatus): List<SurveyCheck> {
        val out = ArrayList<SurveyCheck>()
        // 前提不满足时仍然写盘成功, 但绝不能再输出"频率一致"之类的成功结论。
        var fsmUsable = true
        val m = mode.trim().lowercase()
        if (m.isBlank()) {
            out += SurveyCheck("生效前提", 1, "没读到 mode.txt，无法确认当前模式。")
            fsmUsable = false
        } else if (m != "auto") {
            out += SurveyCheck("生效前提", 1, "当前是「$mode」档：六状态上限只在智能模式(auto)下生效。")
            fsmUsable = false
        } else if (!_autoCfg.value.enable) {
            out += SurveyCheck("生效前提", 1, "智能总开关已关闭：守护会把 auto 回退成均衡档，六状态上限不生效。")
            fsmUsable = false
        } else if (!_autoCfg.value.fsmEnable) {
            out += SurveyCheck("生效前提", 1, "「主动调频」已关闭：守护只按学习结果整档切换，六状态上限暂不生效。")
            fsmUsable = false
        }
        if (!st.valid) {
            out += SurveyCheck("守护状态", 2, "没读到 auto_status，稍后可在监控页确认。")
            return out
        }
        out += SurveyCheck("守护状态", 2, "当前 FSM=${st.fsm.ifBlank { "—" }}，学习 alpha=${if (st.alpha >= 0) st.alpha else "—"}。")
        if (st.fsm.equals("gaming", true)) {
            out += SurveyCheck("游戏态", 2, "当前是游戏态，频率由系统(风驰)接管，gaming 覆盖不会生效。")
            fsmUsable = false
        }
        if (plan?.changes?.any { it.kind == "charge" } == true) {
            // 事实性表述: 只说明差异在哪一个分支生效, 不把"正在充电"当"已生效"。
            out += SurveyCheck(
                "充电策略", 2,
                if (st.charging) "配置已写入；差异在充电且亮屏、电池不烫、无夜间/低电覆盖时体现。"
                else "充电相关改动会在插电后生效。",
            )
        }

        val cpuChanges = plan?.changes?.filter { it.kind == "cpu_l" || it.kind == "cpu_b" }.orEmpty()
        if (cpuChanges.isEmpty()) {
            out += SurveyCheck("实际写入", 2, "本次没有 CPU 上限改动，无需核对频率。")
            return out
        }
        val keys = cpuChanges.map { it.stateKey }.distinct()
        val cnList = keys.joinToString("、") { SmartPolicyCfg.STATE_CN[it] ?: it }
        if (!fsmUsable) {
            out += SurveyCheck("实际写入", 1, "已跳过频率核对：上面的前提解决后这些上限才会生效。")
            return out
        }
        if (!st.screenOn) {
            out += SurveyCheck("实际写入", 2, "当前息屏: 守护会放慢刷新(最长 120s)，亮屏后可在监控页确认实际写入值。")
            return out
        }
        val currentKey = keys.firstOrNull { it.equals(st.fsm, true) }
        if (currentKey == null) {
            out += SurveyCheck("生效时机", 2, "改动针对「$cnList」，当前处于「${st.fsm.ifBlank { "—" }}」，命中后生效。")
            return out
        }
        val key = currentKey
        val cn = SmartPolicyCfg.STATE_CN[key] ?: key
        val ov = plan?.let { SmartPolicyCfg.parse(it.json).states[key] }
        val expL = ov?.maxL?.takeIf { it in 10..100 }
            ?.let { (it * _hwMaxL.value / 100 / 1000).toInt() } ?: -1
        val expB = ov?.maxB?.takeIf { it in 10..100 }
            ?.let { (it * _hwMaxB.value / 100 / 1000).toInt() } ?: -1
        if (expL <= 0 && expB <= 0) {
            out += SurveyCheck("实际写入", 2, "读不到本机 cpuinfo_max_freq，无法换算 MHz；百分比已写入。")
            return out
        }
        var mismatch = false
        var compared = 0
        var missing = 0
        if (expL > 0) {
            if (st.cpuMaxLittle > 0) {
                compared++
                val tol = maxOf(30, expL * 3 / 100)
                if (kotlin.math.abs(st.cpuMaxLittle - expL) > tol) {
                    mismatch = true
                    out += SurveyCheck("实际写入", 1,
                        "小核守护上报 ${st.cpuMaxLittle}MHz，预期 ${expL}MHz：可能被分类封顶/热控再压。")
                }
            } else missing++
        }
        if (expB > 0) {
            if (st.cpuMaxBig > 0) {
                compared++
                val tol = maxOf(30, expB * 3 / 100)
                if (kotlin.math.abs(st.cpuMaxBig - expB) > tol) {
                    mismatch = true
                    out += SurveyCheck("实际写入", 1,
                        "大核守护上报 ${st.cpuMaxBig}MHz，预期 ${expB}MHz：可能被分类封顶/热控再压。")
                }
            } else missing++
        }
        if (compared == 0) {
            out += SurveyCheck("实际写入", 1, "守护没上报 cpu_max_*（旧模块或状态未刷新），无法确认实际写入。")
            return out
        }
        if (missing > 0) {
            out += SurveyCheck("实际写入", 2, "有 $missing 个簇没上报读数，只核对了能读到的部分。")
        }
        if (!mismatch) {
            // 只列真正核对过的簇, 避免把未上报的 0 说成"与预期一致"。
            val seen = buildList {
                if (expL > 0 && st.cpuMaxLittle > 0) add("小核 ${st.cpuMaxLittle}MHz")
                if (expB > 0 && st.cpuMaxBig > 0) add("大核 ${st.cpuMaxBig}MHz")
            }
            out += SurveyCheck("实际写入", 0, "「$cn」守护已上报 ${seen.joinToString("/")}，与预期一致。")
        }
        return out
    }

    fun clearSaveResult() { _saveResult.value = null }
    fun clearSurveyResult() { _surveyResult.value = null }
}

// 智能调度监控面板:读 daemon 的 auto_status.txt, 展示 FSM、AI 学习与实时指标。
// cpu_max_little / cpu_max_big 单位是 MHz(守护写入前已从 kHz 换算), 展示时不要再 /1000。
// 电量/电流/温度/频率上限只在 mode.txt=auto 且 fsm 非空、不是 INACTIVE 时出数字;
// timestamp 年龄 ageS>10 时这些数字灰显并标「已过期」。
// mode=auto 且 fsm 空/INACTIVE 持续约 5s，主文案改为故障态「智能档未接管」，
// 并提示检查 AutoMode.enable 与守护；短于 5s 显示「正在接管…」，不用静默的「智能调度未激活」。
// 健壮性约定: root 读取失败时保留上一份数据并标注"Ns 前", 不清空面板; 状态、存活与模式一次往返取回。
package com.ktwo.cts.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ktwo.cts.data.Mode
import com.ktwo.cts.root.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal data class AutoStatus(
    val resolved: String = "",
    val fsm: String = "",
    /** 本帧模式。手动帧里 mode 与 resolved 是同一个 token。 */
    val mode: String = "",
    /** 前台包名。非 auto 帧只有 fg_pkg，不用 auto 帧的 foreground_package。 */
    val fgPkg: String = "",
    val profile: String = "",
    val policyReason: String = "",
    /** oiface=0/1。缺字段或非数字为 null，不当 0。 */
    val oiface: Int? = null,
    val bucket: Int = -1,
    val daypart: Int = -1,
    val alpha: Int = -1,
    val conf: Int = -1,
    val temp: Int = -1,
    val batt: Int = -1,
    val gpu: Int = -1,
    val load1: Float = -1f,
    val cpuBusy: Int = -1,
    val curMa: Int = -1,
    val nightSleep: Int = -1,
    val nightWake: Int = -1,
    val nightSamples: Int = 0,
    val cpuMaxLittle: Int = 0, // MHz。daemon writeFsmStatus 写入前已 /1000, 这里不要再换算
    val cpuMaxBig: Int = 0,    // MHz
    val charging: Boolean = false,
    val screen: Int = 1,
    val lowbat: Boolean = false,
    val ts: Long = 0,          // daemon 写入时刻(epoch 秒), 用于算数据年龄
    val valid: Boolean = false,
) {
    companion object {
        fun parse(raw: String): AutoStatus {
            if (raw.isBlank()) return AutoStatus()
            val m = HashMap<String, String>()
            raw.lineSequence().forEach {
                val i = it.indexOf('=')
                if (i > 0) m[it.substring(0, i).trim()] = it.substring(i + 1).trim()
            }
            fun gi(k: String, d: Int = -1) = m[k]?.toIntOrNull() ?: d
            fun gf(k: String, d: Float = -1f) = m[k]?.toFloatOrNull() ?: d
            fun opt(k: String) = m[k]?.trim().orEmpty()
            val resolved = opt("resolved")
            val fsm = opt("fsm")
            // 缺字段留空/null，不因某一键缺失整帧失败。
            // 手动帧 resolved 与 mode 相同。auto 实时帧的 resolved=fsm，不当成情景模式。
            val modeField = opt("mode")
            val mode = modeField.ifEmpty {
                if (resolved.equals("fsm", ignoreCase = true)) "" else resolved
            }
            val fgPkg = opt("fg_pkg")
            val oifaceRaw = m["oiface"]?.trim()
            return AutoStatus(
                resolved = resolved,
                fsm = fsm,
                mode = mode,
                fgPkg = fgPkg,
                profile = opt("profile"),
                policyReason = opt("policy_reason"),
                oiface = oifaceRaw?.toIntOrNull(),
                bucket = gi("bucket"), daypart = gi("daypart"),
                alpha = gi("alpha"), conf = gi("conf"), temp = gi("temp"), batt = gi("batt"),
                gpu = gi("gpu"), load1 = gf("load1"), cpuBusy = gi("cpu_busy"), curMa = gi("cur_ma"),
                nightSleep = gi("night_sleep"), nightWake = gi("night_wake"), nightSamples = gi("night_samples", 0),
                cpuMaxLittle = gi("cpu_max_little", 0), cpuMaxBig = gi("cpu_max_big", 0),
                charging = gi("charging", 0) == 1, screen = gi("screen", 1),
                lowbat = gi("lowbat", 0) == 1,
                ts = m["timestamp"]?.toLongOrNull() ?: 0L,
                // 只要能解析出任意 key=value 就算有数据: 老模块(2026-08 之前)的状态文件字段集
                // 与新版不同, 卡死要求 fsm/resolved 会让这些用户永远显示"读取失败"。
                // 空内容/读失败时 m 为空 → valid=false, 调用方保留上一份数据。
                valid = m.isNotEmpty(),
            )
        }
    }
}

internal val FSM_STATES = listOf(
    "DEEP_IDLE" to "空闲",
    "LIGHT_IDLE" to "低负载",
    "MODERATE" to "中负载",
    "HEAVY" to "重负载",
    "SUSTAINED" to "持续高负载",
    "GAMING" to "游戏",
)

@Composable
fun AutoMonitorScreen() {
    var st by remember { mutableStateOf(AutoStatus()) }
    var alive by remember { mutableStateOf<Boolean?>(null) }   // null = 本轮未取到(shell 整体失败), 保留上次判定
    var readFail by remember { mutableStateOf(0) }             // 连续读取失败次数(用于退避 + 提示)
    var fail by remember { mutableStateOf<RootShell.AutoStatusRead.Fail?>(null) }   // 失败原因
    var nowS by remember { mutableStateOf(0L) }                // 当前时刻(秒), 驱动数据年龄刷新
    var mode by remember { mutableStateOf<String?>(null) }     // mode.txt; null = 还没读到, 不拿来否决
    // mode=auto 且 fsm 空/INACTIVE 的起始时刻。0 = 当前不在这段故障观察里。
    var inactiveSinceMs by remember { mutableLongStateOf(0L) }
    var inactiveForMs by remember { mutableLongStateOf(0L) }
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        while (true) {
            // 一次 root 往返取「状态 + 存活 + 模式」, 失败时保留上一份数据, 绝不清空面板。
            val read = withContext(Dispatchers.IO) { RootShell.readAutoStatusSnapshot() }
            val parsed = AutoStatus.parse(read.raw)
            if (parsed.valid) {
                st = parsed
                readFail = 0
                fail = null
            } else {
                readFail++
                fail = read.fail
            }
            read.alive?.let { alive = it }
            read.mode?.let { mode = it }
            val shownMode = read.mode ?: mode
            val shownFsm = if (parsed.valid) parsed.fsm else st.fsm
            if (AutoMonitorMetrics.shouldTrackTakeover(shownMode, shownFsm)) {
                if (inactiveSinceMs == 0L) inactiveSinceMs = System.currentTimeMillis()
            } else {
                inactiveSinceMs = 0L
            }
            nowS = System.currentTimeMillis() / 1000
            // 读失败时退避: 不再继续每分钟 40 次去挤那个正被长命令占用的 su 会话。
            delay(if (readFail == 0) 1500 else 3000)
        }
    }
    // 状态轮询是 1.5s 一次。故障阈值按墙钟走，避免要再等一轮才翻文案。
    LaunchedEffect(inactiveSinceMs) {
        val since = inactiveSinceMs
        if (since == 0L) {
            inactiveForMs = 0L
            return@LaunchedEffect
        }
        while (true) {
            inactiveForMs = (System.currentTimeMillis() - since).coerceAtLeast(0L)
            delay(250)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)   // 标题下移, 不再压系统状态栏
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        SectionTitle("智能调度监控")

        val modeNow = mode
        val fsmLive = AutoMonitorMetrics.fsmLive(st.fsm)
        val modeIsAuto = modeNow?.equals("auto", ignoreCase = true) == true
        // 数据年龄按 daemon 写入时刻算: 读失败时它自然变大, 守护息屏慢 tick 时也能正确体现。
        val ageS = if (st.ts > 0 && nowS >= st.ts) (nowS - st.ts).toInt() else -1
        // 数字门闩: mode.txt 已读到且不是 auto, 或 fsm 空/INACTIVE, 或守护不在 → 不出实时数字。
        // mode 还没读到(null)时不凭空否决, 避免首轮或 mode 分隔符缺失把正在跑的 auto 误藏。
        val numbersOk = AutoMonitorMetrics.showNumbers(modeNow, st.fsm, alive)
        val showNumbers = st.valid && numbersOk
        val expired = showNumbers && AutoMonitorMetrics.expired(ageS)
        val metricsSuppressed = st.valid && !numbersOk
        val noRoot = fail == RootShell.AutoStatusRead.Fail.NO_ROOT
        val noFile = fail == RootShell.AutoStatusRead.Fail.NO_FILE
        val fault = AutoMonitorMetrics.takeoverFault(modeNow, st.fsm, inactiveForMs, alive)
        val stateLabel = AutoMonitorMetrics.headline(
            daemonAlive = alive,
            mode = modeNow,
            fsm = st.fsm,
            inactiveForMs = inactiveForMs,
            resolved = st.resolved,
            valid = st.valid,
            readFail = readFail,
            noRoot = noRoot,
            noFile = noFile,
        )
        val suppressReason = AutoMonitorMetrics.suppressHint(alive, modeNow, st.fsm, inactiveForMs)
        val fgLine = if (modeNow != null && !modeIsAuto) {
            ForegroundStatusLine.text(st.policyReason, st.profile, st.fgPkg) { pkg ->
                runCatching {
                    val pm = ctx.packageManager
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                }.getOrDefault(pkg)
            }
        } else {
            null
        }
        // 顶部状态主卡
        TonalCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (numbersOk && fsmLive) "实时状态(主动调频)" else "当前",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stateLabel,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        alive == false || fault != null -> MaterialTheme.colorScheme.error
                        expired -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        else -> MaterialTheme.colorScheme.primary
                    },
                )
                if (fgLine != null) {
                    Text(
                        fgLine,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                // 频率上限已是 MHz。离开 auto / FSM 未激活时不展示, 避免把停更的封顶当成实时值。
                if (showNumbers && (st.cpuMaxBig > 0 || st.cpuMaxLittle > 0)) {
                    Text(
                        AutoMonitorMetrics.capLabel(st.cpuMaxLittle, st.cpuMaxBig),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                            alpha = if (expired) 0.38f else 1f,
                        ),
                    )
                }
                // 数据新鲜度 / 失败原因: 直接告诉用户是 ROOT、还是智能调度没开, 不笼统说"读取失败"。
                val hint = when {
                    !st.valid && noRoot -> "面板需要 ROOT 才能读守护的状态文件, 请到 Root 管理器授权"
                    !st.valid && noFile && readFail >= 2 -> "守护只在「智能调度」模式写状态文件, 开启后约 2 秒出数据"
                    !st.valid && readFail > 0 -> "读不到守护状态文件, 正在重试…"
                    metricsSuppressed -> suppressReason
                    st.valid && readFail > 0 -> "读取中断, 正在重试 · 数据${if (ageS >= 0) " $ageS 秒前" else "为上次读数"}"
                    expired -> "已过期 · 上次更新 $ageS 秒前"
                    st.valid && ageS >= 5 -> "上次更新 $ageS 秒前"
                    else -> null
                }
                if (hint != null) {
                    Text(
                        hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (st.valid && readFail == 0 && fault == null)
                            MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        // FSM 六状态。模式已离开 auto, 或 fsm 空/INACTIVE 时不把陈旧状态画成「当前」。
        // ageS>10 仍展示上次状态, 但整卡灰掉, 避免把过期快照看成正在调频。
        if (numbersOk && fsmLive) {
            SectionTitle(if (expired) "状态 · 已过期" else "状态")
            TonalCard(modifier = Modifier.fillMaxWidth().alpha(if (expired) 0.38f else 1f)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FSM_STATES.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { (key, label) ->
                                val active = key == st.fsm
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (active) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        label,
                                        Modifier.padding(vertical = 10.dp),
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                        color = if (active) MaterialTheme.colorScheme.onPrimary
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // AI 学习状态
        SectionTitle("AI 学习")
        TonalCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (st.daypart in 0..5) {
                    val weekend = st.bucket >= 0 && (st.bucket % 2 == 1)
                    MonRow("学习时段", "${periodName(st.daypart)} · ${if (weekend) "周末" else "工作日"}")
                }
                // 负数(含 -1)显示「—」。学习条只在值 ≥ 0 时画出进度。
                MonBar("省电倾向", st.alpha, 1000, "越高越省电")
                MonBar("学习程度", st.conf, 1000, "学得越久越准 · 当前时段")
                MonRow("睡眠时段", when {
                    st.nightSleep >= 0 && st.nightWake >= 0 && st.nightSamples >= 3 ->
                        "${hhmm(st.nightSleep)}–${hhmm(st.nightWake)} · 已自学"
                    st.nightSamples in 1..2 -> "学习中 (${st.nightSamples}/3 晚)"
                    else -> "学习中 · 暂用固定时段"
                })
            }
        }

        // 实时指标。离开 auto / FSM 未激活时仍隐藏 FSM 数值(频率上限、六状态、GPU/CPU/负载/屏幕)。
        // 电量、电流、温度保留，只用当前帧：未过期且 ≥0 出数值，<0（含 -1）或已过期显示「—」。
        // 仍在 auto 且快照 ageS>10 时数字保留, 但整卡灰显, 标题标「已过期」。
        SectionTitle(if (expired) "实时指标 · 已过期" else "实时指标")
        if (metricsSuppressed) {
            val telemetryFresh = AutoMonitorMetrics.telemetryFresh(st.valid, ageS)
            TonalCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        suppressReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    MonRow("温度", AutoMonitorMetrics.tempText(st.temp, telemetryFresh))
                    MonRow("电量", AutoMonitorMetrics.battText(st.batt, st.charging, telemetryFresh))
                    MonRow("电流", AutoMonitorMetrics.currentText(st.curMa, st.charging, telemetryFresh))
                }
            }
        } else {
            TonalCard(modifier = Modifier.fillMaxWidth().alpha(if (expired) 0.38f else 1f)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MonRow("温度", AutoMonitorMetrics.tempText(st.temp, showNumbers))
                    MonRow("电量", AutoMonitorMetrics.battText(st.batt, st.charging, showNumbers))
                    MonRow("GPU 占用", if (showNumbers) StatusText.number(st.gpu, "%") else StatusText.MISSING)
                    MonRow("CPU 占用", if (showNumbers) StatusText.number(st.cpuBusy, "%") else StatusText.MISSING)
                    MonRow("系统负载", if (showNumbers) StatusText.number(st.load1) else StatusText.MISSING)
                    MonRow("电流", AutoMonitorMetrics.currentText(st.curMa, st.charging, showNumbers))
                    MonRow("屏幕", if (!showNumbers) StatusText.MISSING else if (st.screen == 0) "息屏" else "亮屏")
                    if (showNumbers && st.lowbat) MonRow("低电省电", "已触发")
                }
            }
        }
        Spacer(Modifier.height(96.dp))
    }
}

@Composable
private fun MonBar(
    title: String, value: Int, max: Int, desc: String,
    hasValue: Boolean = value >= 0,   // 默认按符号判缺失; alpha 这类可负指标由调用方显式给
) {
    val v = value.coerceIn(0, max)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium)
                Text(
                    desc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                if (hasValue && value >= 0) "$value / $max" else StatusText.MISSING,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        LinearProgressIndicator(
            progress = { if (hasValue) v.toFloat() / max else 0f },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// 学习时段(原 bucket 的 daypart):一天分 6 段,配合工作日/周末构成学习分组。
private fun hhmm(min: Int): String =
    if (min in 0..1439) "%02d:%02d".format(min / 60, min % 60) else "—"

internal data class TakeoverFault(val label: String, val hint: String)

/**
 * 监控页实时数字的门闩, 与界面分开以便对照 AC。
 * - [showNumbers]: mode.txt 已读到且不是 auto, 或 fsm 为空/INACTIVE, 或守护确认未运行 → false。
 *   mode==null 表示这一轮没读到模式, 不据此藏数字。
 * - [takeoverFault]: mode=auto 且 fsm 空/INACTIVE 持续达到约 5s 的故障态，文案不同于「智能调度未激活」。
 * - [expired]: ageS>10(等于 10 仍算未过期)。ageS<0 表示没有 timestamp。
 * - [telemetryFresh]: 当前帧有效且未过期。非 auto 的电量/电流/温度只在此时出 ≥0 的数值。
 * - [capLabel]: cpu_max_* 已是 MHz, 原样拼进文案, 不再 /1000。
 */
internal object AutoMonitorMetrics {
    /** mode=auto 且 fsm 仍空/INACTIVE 达到这个墙钟时间后，改展示故障态。 */
    const val TAKEOVER_FAULT_AFTER_MS = 5_000L
    const val TAKEOVER_FAULT_LABEL = "智能档未接管"
    const val TAKEOVER_FAULT_HINT = "检查 AutoMode.enable 与守护进程"
    const val TAKEOVER_PENDING_LABEL = "正在接管…"

    fun fsmLive(fsm: String): Boolean =
        fsm.isNotBlank() && !fsm.equals("INACTIVE", ignoreCase = true)

    /** mode.txt 已是 auto，但这帧 fsm 还没进六态。用墙钟累计，不用 status 文件的 ageS。 */
    fun shouldTrackTakeover(mode: String?, fsm: String): Boolean =
        mode?.equals("auto", ignoreCase = true) == true && !fsmLive(fsm)

    /**
     * 故障态。短于 [TAKEOVER_FAULT_AFTER_MS] 返回 null（界面用「正在接管…」）。
     * 守护确认没在跑时返回 null，界面另用「守护未运行」，不和这条故障文案混在一起。
     */
    fun takeoverFault(
        mode: String?,
        fsm: String,
        inactiveForMs: Long,
        daemonAlive: Boolean?,
    ): TakeoverFault? {
        if (daemonAlive == false) return null
        if (!shouldTrackTakeover(mode, fsm)) return null
        if (inactiveForMs < TAKEOVER_FAULT_AFTER_MS) return null
        return TakeoverFault(TAKEOVER_FAULT_LABEL, TAKEOVER_FAULT_HINT)
    }

    fun headline(
        daemonAlive: Boolean?,
        mode: String?,
        fsm: String,
        inactiveForMs: Long,
        resolved: String,
        valid: Boolean,
        readFail: Int,
        noRoot: Boolean,
        noFile: Boolean,
    ): String {
        val live = fsmLive(fsm)
        val modeIsAuto = mode?.equals("auto", ignoreCase = true) == true
        val numbersOk = showNumbers(mode, fsm, daemonAlive)
        return when {
            daemonAlive == false -> "守护未运行"
            numbersOk && live -> FSM_STATES.firstOrNull { it.first == fsm }?.second ?: fsm
            takeoverFault(mode, fsm, inactiveForMs, daemonAlive) != null -> TAKEOVER_FAULT_LABEL
            modeIsAuto && !live -> TAKEOVER_PENDING_LABEL
            mode != null && !modeIsAuto -> {
                val known = Mode.entries.firstOrNull { it.key.equals(mode, ignoreCase = true) }
                "整档 · " + (known?.label ?: mode)
            }
            valid && !live -> "智能调度未激活"
            resolved.isNotBlank() && !resolved.equals("fsm", ignoreCase = true) ->
                "整档 · " + Mode.fromKey(resolved).label
            noRoot -> "读取失败 · 未获得 ROOT"
            noFile -> if (readFail >= 2) "无实时数据 · 智能调度未开启" else "正在读取…"
            readFail > 0 -> "读取失败 · 重试中"
            else -> "正在读取…"
        }
    }

    fun suppressHint(daemonAlive: Boolean?, mode: String?, fsm: String, inactiveForMs: Long): String {
        if (daemonAlive == false) return "守护未运行，不展示调频数值"
        if (mode != null && !mode.equals("auto", ignoreCase = true)) return "当前不是智能调度，不展示调频数值"
        takeoverFault(mode, fsm, inactiveForMs, daemonAlive)?.let { return it.hint }
        if (mode?.equals("auto", ignoreCase = true) == true && !fsmLive(fsm)) {
            return "正在接管智能档，暂不展示调频数值"
        }
        return "FSM 未激活，不展示调频数值"
    }

    fun showNumbers(mode: String?, fsm: String, daemonAlive: Boolean?): Boolean {
        if (daemonAlive == false) return false
        if (fsm.isBlank() || fsm.equals("INACTIVE", ignoreCase = true)) return false
        if (mode != null && !mode.equals("auto", ignoreCase = true)) return false
        return true
    }

    fun expired(ageS: Int): Boolean = ageS > 10

    /** 当前这一帧还能当实时读数。过期帧（ageS>10）不用，避免把离开 auto 后留下的旧正数画出来。 */
    fun telemetryFresh(valid: Boolean, ageS: Int): Boolean = valid && !expired(ageS)

    fun capLabel(littleMhz: Int, bigMhz: Int): String =
        "频率上限 小核 ${mhz(littleMhz)} · 大核 ${mhz(bigMhz)}"

    /**
     * [live] 表示读数来自当前未过期帧，不是「模式是否为 auto」。
     * 值 < 0（含 -1）或帧已过期时显示「—」。
     */
    fun tempText(temp: Int, live: Boolean): String =
        if (!live || temp < 0) StatusText.MISSING else "${temp}℃"

    fun battText(batt: Int, charging: Boolean, live: Boolean): String {
        if (!live || batt < 0) return StatusText.MISSING
        return "${batt}%${if (charging) " (充电)" else ""}"
    }

    fun currentText(curMa: Int, charging: Boolean, live: Boolean): String {
        if (!live || curMa < 0) return StatusText.MISSING
        return if (charging) "充电 ${curMa} mA" else "放电 ${curMa} mA"
    }

    private fun mhz(v: Int): String = if (v < 0) StatusText.MISSING else "${v}MHz"
}

private fun periodName(daypart: Int): String = when (daypart) {
    0 -> "凌晨"   // 0–5 点
    1 -> "清晨"   // 6–8 点
    2 -> "上午"   // 9–11 点
    3 -> "下午"   // 12–16 点
    4 -> "傍晚"   // 17–20 点
    5 -> "夜间"   // 21–23 点
    else -> "—"
}

@Composable
private fun MonRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}

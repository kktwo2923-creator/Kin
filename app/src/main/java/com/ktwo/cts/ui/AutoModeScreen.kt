// 智能档(自动模式)设置页:把 daemon 的 Function.AutoMode 旋钮做成开关/滑块,写回 config.json 热重载。
// 总开关切换全局模式 auto<->balance;其余旋钮改内存副本,点"保存"才落盘。
package com.ktwo.cts.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoModeScreen(
    onBack: () -> Unit,
    proUnlocked: Boolean = true,
    onNeedPro: () -> Unit = {},
    vm: AutoModeVm = viewModel(),
) {
    val cfg by vm.editing.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val smartEnabled by vm.smartEnabled.collectAsStateWithLifecycle()
    val dirty by vm.dirty.collectAsStateWithLifecycle()
    val tuningSupported by produceState(false, loading) {
        if (!loading) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.ktwo.cts.data.SmartTuningValues.supported(com.ktwo.cts.root.RootShell.readInstalledKinModuleProp())
        }
    }

    var showAdvanced by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    // 从返回栈回到本页时重新读 config: 期间智能策略页/问卷可能已改过 AutoMode 参数,
    // 不刷新会拿着过期的编辑副本, 下次保存把人家的修改又写回旧值。有未保存修改时不打扰。
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                // 外部改过 mode.txt 时，回到本页把开关拨回去。未保存的旋钮编辑不因此被覆盖。
                vm.refreshSmartFromModeFile()
                if (!vm.dirty.value) vm.reload()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(Unit) {
        vm.saveResult.collect { r ->
            if (r != null) {
                vm.clearSaveResult()
                snackbar.showSnackbar(
                    if (r) "已写入 config.json,daemon 将热重载"
                    else "写入失败,请检查 Root 权限"
                )
            }
        }
    }
    LaunchedEffect(Unit) {
        vm.switchMessage.collect { msg ->
            if (msg != null) {
                vm.clearSwitchMessage()
                snackbar.showSnackbar(msg)
            }
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("智能调度") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            AnimatedVisibility(visible = dirty) {
                ExtendedFloatingActionButton(
                    onClick = { vm.save() },
                    text = { Text("保存") },
                    icon = { Icon(Icons.Filled.Check, contentDescription = null) },
                )
            }
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
    ) { inner ->
        if (loading) {
            Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // ── 总开关(未解锁则引导去付费页) ──
            TonalCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("智能模式", fontWeight = FontWeight.Bold)
                                if (!proUnlocked) {
                                    Spacer(Modifier.width(6.dp))
                                    Icon(
                                        Icons.Outlined.Lock, contentDescription = "需解锁",
                                        modifier = Modifier.size(15.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            Text(
                                when {
                                    !proUnlocked -> "智能版功能 · 点开关前往解锁"
                                    smartEnabled -> "已启用 · 全局切到智能档,按温度/电量/负载自动调度"
                                    else -> "关闭 · 全局回到均衡档"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = smartEnabled && proUnlocked,
                            onCheckedChange = { want ->
                                if (want && !proUnlocked) onNeedPro()
                                else vm.setSmartEnabled(want)
                            },
                        )
                    }
                    Text(
                        kinText(
                            "开启后,守护进程会自学习你的使用习惯,在省电/均衡/性能之间自动切换;下面的开关用来微调它的脾气。",
                            "开启后会学你的使用习惯，在省电/均衡/性能间自动切档。想微调？看看下面的开关～",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // ── 智能/自适应 ──
            AmSection("智能 / 自适应") {
                AmToggle(
                    "主动调频", "实时按负载/GPU/温度调 CPU 频率上下限(更跟手);关掉则只在省电/均衡/性能间整档切换",
                    cfg.fsmEnable,
                ) { vm.update { c -> c.copy(fsmEnable = it) } }
                HorizontalDivider()
                AmToggle(
                    "低温性能", "智能档默认最高只到均衡档(更省电);开启后,机身凉爽或充电时允许冲到性能档——更流畅但更耗电、更热",
                    cfg.coolLeanPerf,
                ) { vm.update { c -> c.copy(coolLeanPerf = it) } }
                HorizontalDivider()
                AmToggle(
                    "充电时也省电", "默认充电+亮屏+机身凉爽时会把省电策略收一收(更流畅);开启后充电也保持学习到的省电倾向",
                    cfg.chargeLean == "saver",
                ) { vm.update { c -> c.copy(chargeLean = if (it) "saver" else "") } }
                HorizontalDivider()
                if (tuningSupported) {
                    AmSlider(
                        "学习速度", "越大适应越快；调到 0 暂停新的学习，不清除已有数据",
                        cfg.learnRate, 0, 1000, unit = "", step = 5,
                    ) { vm.update { c -> c.copy(learnRate = it) } }
                    HorizontalDivider()
                    LearnProgressControl(cfg.learnProgress, null) { vm.update { c -> c.copy(learnProgress = it) } }
                    HorizontalDivider()
                    BatteryBiasControl(cfg.batteryBias) { vm.update { c -> c.copy(batteryBias = it) } }
                } else {
                    Text("学习进度和无上限偏移需要配套新版模块。当前模块按旧规则运行。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AmSlider("学习速度", "学习越快，对偶发变化也更敏感", cfg.learnRate.coerceAtLeast(10), 10, 1000,
                        unit = "", step = 5) { vm.update { c -> c.copy(learnRate = it) } }
                    AmSlider("省电倾向偏移（旧模块）", "当前模块仅支持 0–300。", cfg.batteryBias.coerceIn(0L,300L).toInt(), 0, 300,
                        unit = "", step = 10) { vm.update { c -> c.copy(batteryBias = it.toLong()) } }
                }
            }

            // ── 智能模式优化 ──
            AmSection("智能模式优化") {
                val opt = cfg.smartOptimization
                AmSlider("决策周期", "亮屏智能决策间隔，过短会增加唤醒；默认 2 秒", opt.tickSec, 2, 120, unit = "s") {
                    vm.update { c -> c.copy(tickSec = it, smartOptimization = c.smartOptimization.copy(tickSec = it)) }
                }
                HorizontalDivider()
                AmToggle("能效加权负载", "按大小核能力加权判断负载，避免单纯平均值误判", opt.weightedLoad) {
                    vm.update { c -> c.copy(smartOptimization = c.smartOptimization.copy(weightedLoad = it)) }
                }
                HorizontalDivider()
                AmSlider("启动预热宽限", "亮屏/打开应用初期暂缓热降档；极热旁路仍立即保护", opt.warmupGraceSec, 0, 300, unit = "s", step = 5) {
                    vm.update { c -> c.copy(smartOptimization = c.smartOptimization.copy(warmupGraceSec = it)) }
                }
                HorizontalDivider()
                AmSlider("预热热安全旁路", "宽限期达到此温度仍允许进入热保护档", opt.warmupBypassTemp, 40, 95, unit = "℃") {
                    vm.update { c -> c.copy(smartOptimization = c.smartOptimization.copy(warmupBypassTemp = it)) }
                }
                HorizontalDivider()
                AmToggle("卡顿补救", "只在检测到卡顿时短暂提频；高功耗状态优先降频，不盲目 boost", opt.powerBoostJankEnable) {
                    vm.update { c -> c.copy(smartOptimization = c.smartOptimization.copy(powerBoostJankEnable = it)) }
                }
                AnimatedVisibility(visible = opt.powerBoostJankEnable) {
                    Column {
                        HorizontalDivider()
                        AmSlider("PSI 卡顿阈值", "CPU PSI some avg10 达到此值判定卡顿", opt.powerBoostJankPsi, 0, 100, unit = "%") {
                            vm.update { c -> c.copy(powerBoostJankPsi = it, smartOptimization = c.smartOptimization.copy(powerBoostJankPsi = it)) }
                        }
                        HorizontalDivider()
                        AmSlider("绝对负载确认", "PSI 触发后还需达到此负载，避免轻载误 boost", opt.powerBoostJankBusyFloor, 0, 100, unit = "%") {
                            vm.update { c -> c.copy(smartOptimization = c.smartOptimization.copy(powerBoostJankBusyFloor = it)) }
                        }
                    }
                }
            }

            // ── 自动省电 / 夜间安静 ──
            AmSection("自动省电 / 夜间安静") {
                AmToggle(
                    "低电自动省电", "电量低于阈值时自动偏省电(充电时不触发)",
                    cfg.autoBatteryEnable,
                ) { vm.update { c -> c.copy(autoBatteryEnable = it) } }
                AnimatedVisibility(visible = cfg.autoBatteryEnable) {
                    Column {
                        HorizontalDivider()
                        AmSlider(
                            "低电触发电量", "电量 ≤ 此值开始省电",
                            cfg.lowBatt, 5, 39, unit = "%",
                        ) { vm.update { c -> c.copy(lowBatt = it) } }
                    }
                }
                HorizontalDivider()
                AmToggle(
                    "夜间安静", "夜间时段熄屏时强制省电,睡觉少耗电",
                    cfg.nightQuietEnable,
                ) { vm.update { c -> c.copy(nightQuietEnable = it) } }
                AnimatedVisibility(visible = cfg.nightQuietEnable) {
                    Column {
                        HorizontalDivider()
                        AmSlider(
                            "夜间开始", "几点进入夜间(24 小时制)",
                            cfg.nightStart, 0, 23, unit = "时",
                        ) { vm.update { c -> c.copy(nightStart = it) } }
                        HorizontalDivider()
                        AmSlider(
                            "夜间结束", "几点退出夜间(可跨零点,如 23→6)",
                            cfg.nightEnd, 0, 23, unit = "时",
                        ) { vm.update { c -> c.copy(nightEnd = it) } }
                    }
                }
            }

            // ── 温度控制 ──
            AmSection("温度控制") {
                AmSlider(
                    "开始降温温度", "超过此温度开始逐步偏省电压频(℃)",
                    cfg.warmTemp, 40, 94, unit = "℃",
                ) { vm.update { c -> c.copy(warmTemp = it) } }
                HorizontalDivider()
                AmSlider(
                    "热保护温度", "达到此温度强制大幅省电护机(℃)",
                    cfg.vetoTemp, 40, 100, unit = "℃",
                ) { vm.update { c -> c.copy(vetoTemp = it) } }
                HorizontalDivider()
                AmSlider(
                    "压频起始温度", "主动调频:多热开始压到散热档(℃,需 > 松手温度)",
                    cfg.fsmSustainedEnter, 40, 95, unit = "℃",
                ) { vm.update { c -> c.copy(fsmSustainedEnter = it) } }
                HorizontalDivider()
                AmSlider(
                    "松手温度", "降到此温度以下才退出散热档(℃)",
                    cfg.fsmSustainedExit, 35, 94, unit = "℃",
                ) { vm.update { c -> c.copy(fsmSustainedExit = it) } }
            }

            // ── 系统优化 (WiFi/网络/内存,所有模式生效;智能版功能) ──
            if (!proUnlocked) {
                AmSection("系统优化 (WiFi / 网络 / 内存)") {
                    ProLockedNotice(onNeedPro)
                }
            } else
            AmSection("系统优化 (WiFi / 网络 / 内存)") {
                AmToggle(
                    "WiFi / 网络 / 内存调优",
                    "按当前档位调 WiFi 省电、网络发送队列、TCP 缓冲与内存回收倾向(低风险,建议开)",
                    cfg.sysTuneEnable,
                ) { vm.update { c -> c.copy(sysTuneEnable = it) } }
                HorizontalDivider()
                AmToggle(
                    "开机精简",
                    "开机停用 4 个调试/遥测服务并关闭 WiFi 后台扫描省电(系统级,卸载模块前持久生效)",
                    cfg.bootTrimEnable,
                ) { vm.update { c -> c.copy(bootTrimEnable = it) } }
                HorizontalDivider()
                AmToggle(
                    "后台内存回收",
                    "周期性回收常驻后台的重应用内存(只回收不杀进程,绝不动前台)",
                    cfg.bgTrimEnable,
                ) { vm.update { c -> c.copy(bgTrimEnable = it) } }
                AnimatedVisibility(visible = cfg.bgTrimEnable) {
                    Column {
                        HorizontalDivider()
                        AmSlider(
                            "回收周期", "多久回收一次后台内存(秒)",
                            cfg.bgTrimIntervalS, 30, 600, unit = "s",
                        ) { vm.update { c -> c.copy(bgTrimIntervalS = it) } }
                    }
                }
            }

            // ── 触控加速 ──
            AmSection("触控加速") {
                AmToggle(
                    "触控加速", "触摸/滑动时由内核 input boost 瞬间拉高频率更跟手(关闭则交互也省电)",
                    cfg.touchBoostEnable,
                ) { vm.update { c -> c.copy(touchBoostEnable = it) } }
                AnimatedVisibility(visible = cfg.touchBoostEnable) {
                    Column {
                        HorizontalDivider()
                        AmSlider(
                            "提频强度", "触摸时各簇提到最高频的百分比(越高越跟手、越耗电)",
                            cfg.touchBoostLevelPct, 20, 100, unit = "%", step = 5,
                        ) { vm.update { c -> c.copy(touchBoostLevelPct = it) } }
                        HorizontalDivider()
                        AmSlider(
                            "保持时长", "每次触摸后维持提频多久(毫秒)",
                            cfg.touchBoostDurationMs, 300, 3000, unit = "ms", step = 100,
                        ) { vm.update { c -> c.copy(touchBoostDurationMs = it) } }
                    }
                }
            }

            // ── 高级(默认折叠) ──
            TonalCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("高级阈值", fontWeight = FontWeight.Medium)
                            Text(
                                "学习/热信号细节,一般不用动",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = showAdvanced, onCheckedChange = { showAdvanced = it })
                    }
                    AnimatedVisibility(visible = showAdvanced) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Spacer(Modifier.height(4.dp))
                            HorizontalDivider()
                            AmSlider(
                                "极低电量", "电量 ≤ 此值更激进省电(℃→%)",
                                cfg.critBatt, 3, 20, unit = "%",
                            ) { vm.update { c -> c.copy(critBatt = it) } }
                            HorizontalDivider()
                            AmSlider(
                                "凉爽阈值", "会话峰温低于此值算凉爽,学习偏均衡(℃)",
                                cfg.coolTemp, 40, 70, unit = "℃",
                            ) { vm.update { c -> c.copy(coolTemp = it) } }
                            HorizontalDivider()
                            AmSlider(
                                "热信号温度", "会话峰温 ≥ 此值,学习更偏省电(℃)",
                                cfg.hotTemp, 55, 95, unit = "℃",
                            ) { vm.update { c -> c.copy(hotTemp = it) } }
                            HorizontalDivider()
                            AmSlider(
                                "极热信号温度", "会话峰温 ≥ 此值,学习强烈偏省电(℃)",
                                cfg.vhotTemp, 65, 110, unit = "℃",
                            ) { vm.update { c -> c.copy(vhotTemp = it) } }
                            HorizontalDivider()
                            AmSlider(
                                "高耗电判定", "亮屏掉电率 ≥ 此值算高耗电(%/小时)",
                                cfg.drainHigh, 5, 40, unit = "%/h",
                            ) { vm.update { c -> c.copy(drainHigh = it) } }
                        }
                    }
                }
            }

            Spacer(Modifier.height(96.dp))
        }
    }
}

@Composable
private fun ProLockedNotice(onNeedPro: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Outlined.Lock, contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("智能版功能", fontWeight = FontWeight.Medium)
            Text(
                "WiFi/网络/内存调优、开机精简、后台内存回收 —— 解锁智能版后可用",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        FilledTonalButton(onClick = onNeedPro) { Text("解锁") }
    }
}

@Composable
private fun AmSection(title: String, content: @Composable () -> Unit) {
    SectionTitle(title)
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) { content() }
    }
}

@Composable
private fun AmToggle(
    title: String, desc: String,
    checked: Boolean, onCheckedChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun AmSlider(
    title: String, desc: String,
    value: Int, min: Int, max: Int, unit: String,
    step: Int = 1,
    onChange: (Int) -> Unit,
) {
    // 通篇检测 #13: 显示值必须等于实际生效值 —— 超出 UI 范围的历史配置不再被 coerce 成范围内的假值。
    val shown = value
    val v = shown.coerceIn(min, max)
    val outOfRange = shown != v
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium)
                Text(
                    desc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (outOfRange) {
                    Text(
                        "注意: 当前 $shown$unit 超出建议范围($min–$max$unit)，守护会钳位或回退默认",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            // 紧凑步进胶囊 [ − 值 + ]:小巧、贴合液态玻璃语言,精调 ±step。
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StepGlyph("−", v > min) { onChange((v - step).coerceIn(min, max)) }
                    Text(
                        "$shown$unit",
                        Modifier.widthIn(min = 32.dp),
                        textAlign = TextAlign.Center,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    StepGlyph("+", v < max) { onChange((v + step).coerceIn(min, max)) }
                }
            }
        }
        Slider(
            value = v.toFloat(),
            onValueChange = { onChange(it.roundToInt().coerceIn(min, max)) },
            valueRange = min.toFloat()..max.toFloat(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// 小号 −/+ 字形,28dp 触点,用 App 自带 pressClickable(液态高亮),不喧宾夺主。
@Composable
private fun StepGlyph(glyph: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(28.dp)
            .then(if (enabled) Modifier.pressClickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            glyph,
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
        )
    }
}

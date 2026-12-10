// 游戏线程分配由支持协议的 Kin 守护执行；独立的旧线程规则工具不参与游戏开关/游戏库下发。
package com.ktwo.cts.ui.threadalloc

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.ktwo.cts.data.GameAffinityConfig
import com.ktwo.cts.data.ThreadAllocDaemonCfg
import com.ktwo.cts.data.ThreadAllocRuleStore
import com.ktwo.cts.ui.SectionTitle
import com.ktwo.cts.ui.TonalCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 游戏库绿色名字用的"有预设配置"绿(深浅主题下都够对比)。 */
private val PresetGreen = Color(0xFF34A853)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ThreadAllocScreen(
    onBack: () -> Unit,
    onOpenRules: () -> Unit = {},
    proUnlocked: Boolean = true,
    onNeedPro: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val ruleMap by ThreadAllocRuleStore.flow(ctx).collectAsState(initial = emptyMap())
    var result by remember { mutableStateOf<ThreadAllocDaemonCfg.Result?>(null) }
    var saving by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    val ready = result as? ThreadAllocDaemonCfg.Result.Ready
    val gamePkgs = ready?.state?.gamePkgs.orEmpty()
    val blacklistPkgs = ready?.state?.blacklistPkgs.orEmpty()
    val canEdit = ready != null && !saving

    var presetPkgs by remember { mutableStateOf<Set<String>>(emptySet()) }
    var conflicts by remember { mutableStateOf<List<TaConflict>>(emptyList()) }
    var showGamePicker by remember { mutableStateOf(false) }
    var showBlacklistPicker by remember { mutableStateOf(false) }
    var showInfo by rememberSaveable { mutableStateOf(false) }
    var gameLibExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(proUnlocked, revision) {
        result = if (proUnlocked) ThreadAllocDaemonCfg.load(ctx) else null
    }
    fun save(edit: GameAffinityConfig.Edit) {
        if (!proUnlocked || saving || result !is ThreadAllocDaemonCfg.Result.Ready) return
        saving = true
        scope.launch {
            try {
                result = ThreadAllocDaemonCfg.save(ctx, edit)
            } finally {
                saving = false
            }
        }
    }

    LaunchedEffect(Unit) {
        presetPkgs = withContext(Dispatchers.IO) {
            runCatching { ThreadAllocRuleStore.bundledPresetPkgs(ctx) }.getOrDefault(emptySet())
        }
        conflicts = runCatching { TaConflictDetect.detect() }.getOrDefault(emptyList())
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("线程分配") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { showInfo = true }) {
                        Icon(Icons.Outlined.Info, contentDescription = "线程分配说明")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // ── 冲突检测横幅(Metric 式): 红 = 冲突, 黄 = 提醒; 可修复的给「修复」按钮 ──
            conflicts.forEach { c ->
                TaConflictCard(
                    conflict = c,
                    onFix = {
                        scope.launch {
                            val ok = TaConflictDetect.kill(c.killProc!!)
                            conflicts = runCatching { TaConflictDetect.detect() }.getOrDefault(emptyList())
                            snackbar.showSnackbar(if (ok) "已结束 ${c.killProc}" else "修复失败, 请稍后重试")
                        }
                    },
                )
            }

            // ── 未解锁: 智能版提示 ──
            if (!proUnlocked) {
                TonalCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Outlined.Lock, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("智能版功能", fontWeight = FontWeight.Medium)
                            Text(
                                "游戏线程分配属于智能版；解锁后需使用支持游戏亲和的 Kin 模块",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(onClick = onNeedPro) { Text("解锁") }
                    }
                }
            }

            SectionTitle("游戏线程分配")
            TonalCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    TaSwitchRow(
                        "启用线程分配",
                        "需要启用 Kin 无障碍。只调整游戏库中已确认在亮屏前台的渲染与引擎线程。",
                        checked = proUnlocked && ready?.state?.enabled == true,
                        proUnlocked = proUnlocked, onNeedPro = onNeedPro,
                        enabled = !proUnlocked || canEdit,
                    ) { save(GameAffinityConfig.Edit.Enable(it)) }

                    val status = if (!proUnlocked) null else when (val r = result) {
                        null -> "正在读取 Kin 模块与游戏设置…"
                        ThreadAllocDaemonCfg.Result.Unsupported -> "当前模块未启用或不支持游戏线程分配。请更新并启用 Kin 模块后重试。"
                        is ThreadAllocDaemonCfg.Result.Error -> r.message
                        is ThreadAllocDaemonCfg.Result.Ready -> if (saving) "正在保存…" else r.warning
                    }
                    if (status != null) {
                        Text(status, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (proUnlocked && !saving && result != null) {
                            TextButton(onClick = { result = null; revision++ }) { Text("重新读取") }
                        }
                    }
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.SportsEsports, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("游戏库", fontWeight = FontWeight.Medium)
                            Text(
                                when {
                                    !canEdit && ready == null -> "模块设置可用后即可编辑"
                                    gamePkgs.isEmpty() -> "还没有添加游戏"
                                    else -> "已选 ${gamePkgs.size} 款 · 绿色名字 = 有独立规则或预设"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalButton(
                            enabled = !proUnlocked || canEdit,
                            onClick = { if (!proUnlocked) onNeedPro() else showGamePicker = true },
                        ) { Text("编辑游戏库") }
                    }
                    if (proUnlocked && gamePkgs.isNotEmpty()) {
                        GameLibraryFlow(
                            pkgs = gamePkgs,
                            presetPkgs = remember(presetPkgs, ruleMap) {
                                presetPkgs + ruleMap.keys.map { it.substringBefore(':') }
                            },
                            expanded = gameLibExpanded,
                            onToggleExpand = { gameLibExpanded = !gameLibExpanded },
                        )
                    }
                    HorizontalDivider()
                    TaNavRow(
                        icon = Icons.Outlined.Block,
                        title = "应用黑名单",
                        desc = if (blacklistPkgs.isEmpty()) "即使在游戏库中，黑名单应用也不会执行游戏亲和"
                               else "已选 ${blacklistPkgs.size} 个应用 · 此列表优先于游戏库",
                        enabled = !proUnlocked || canEdit,
                    ) { if (!proUnlocked) onNeedPro() else showBlacklistPicker = true }
                }
            }

            // ── 线程规则管理(绑核规则/实时优先级/实时线程 全部收在这一个页面里) ──
            SectionTitle("线程规则")
            TonalCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    TaNavRow(
                        icon = Icons.AutoMirrored.Outlined.ListAlt,
                        title = "线程规则管理",
                        desc = "按应用管理绑核规则/实时优先级/实时线程, 支持预设与导入导出 · 需要 Root",
                    ) { if (!proUnlocked) onNeedPro() else onOpenRules() }
                }
            }

            Text(
                "普通 App 线程分配、实时调度、迁移和 CPU 权重不属于此游戏亲和功能。旧偏好保留，不参与这个开关。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(96.dp))
        }
    }

    // ── 线程分配说明(Metric 式 ⓘ 弹窗) ──
    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text("线程分配说明") },
            text = {
                Text(
                    "游戏线程分配默认关闭。支持协议的 Kin 守护仅在确认游戏处于前台时，调整识别出的渲染或引擎线程的 CPU 亲和性。\n\n" +
                        "先从游戏库选择需要的游戏。应用黑名单优先于游戏库。旧的通用、实时调度和权重偏好不会被改动，也不会由该开关启用。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = { showInfo = false }) { Text("知道了") }
            },
        )
    }

    // ── 选 App 弹层(草稿式, 底部「确认选择 (N)」才落盘) ──
    if (showGamePicker && proUnlocked && canEdit) {
        AppPickerSheet(
            title = "编辑游戏库",
            initial = gamePkgs,
            onConfirm = { picked ->
                showGamePicker = false
                save(GameAffinityConfig.Edit.Games(picked))
            },
            onDismiss = { showGamePicker = false },
        )
    }
    if (showBlacklistPicker && proUnlocked && canEdit) {
        AppPickerSheet(
            title = "应用黑名单",
            initial = blacklistPkgs,
            onConfirm = { picked ->
                showBlacklistPicker = false
                save(GameAffinityConfig.Edit.Blacklist(picked))
            },
            onDismiss = { showBlacklistPicker = false },
        )
    }
}

/** 冲突横幅: 红 = 错误级冲突, 黄 = 提醒级; killProc 非空时给「修复」按钮。 */
@Composable
private fun TaConflictCard(conflict: TaConflict, onFix: () -> Unit) {
    val container = if (conflict.isError) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.tertiaryContainer
    val content = if (conflict.isError) MaterialTheme.colorScheme.onErrorContainer
                  else MaterialTheme.colorScheme.onTertiaryContainer
    Surface(
        color = container,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (conflict.isError) Icons.Outlined.ErrorOutline else Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = content,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                conflict.msg,
                style = MaterialTheme.typography.bodyMedium,
                color = content,
                modifier = Modifier.weight(1f),
            )
            if (conflict.killProc != null) {
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onFix) { Text("修复", color = content, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

/** 游戏库平铺(Metric 式): 图标 + 名字, 绿色名字 = 有预设/规则配置; 超过 8 款折叠。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GameLibraryFlow(
    pkgs: Set<String>,
    presetPkgs: Set<String>,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
) {
    val ctx = LocalContext.current
    var entries by remember { mutableStateOf<List<PickEntry>>(emptyList()) }
    LaunchedEffect(pkgs) {
        entries = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            pkgs.sorted().map { pkg ->
                runCatching {
                    val ai = pm.getApplicationInfo(pkg, 0)
                    PickEntry(pkg, pm.getApplicationLabel(ai).toString(),
                        runCatching { pm.getApplicationIcon(ai) }.getOrNull(), false)
                }.getOrElse { PickEntry(pkg, pkg.substringAfterLast('.'), null, false) }
            }
        }
    }
    val visible = if (expanded) entries else entries.take(8)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            visible.forEach { e ->
                Row(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val bmp = remember(e.pkg) {
                        runCatching { e.icon?.toBitmap(48, 48) }.getOrNull()
                    }
                    if (bmp != null) {
                        Image(
                            painter = BitmapPainter(bmp.asImageBitmap()),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        e.label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (e.pkg in presetPkgs) PresetGreen
                                else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        if (entries.size > 8) {
            TextButton(onClick = onToggleExpand) {
                Icon(
                    if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    contentDescription = null,
                )
                Spacer(Modifier.width(4.dp))
                Text(if (expanded) "收起游戏库" else "展开游戏库(共 ${entries.size} 款)")
            }
        }
    }
}

/** 带锁图标的开关行: 未解锁时点开关引导去付费页; enabled=false 时整行淡显且不可点。 */
@Composable
private fun TaSwitchRow(
    title: String,
    desc: String,
    checked: Boolean,
    proUnlocked: Boolean,
    onNeedPro: () -> Unit,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    val alpha = if (enabled) 1f else 0.45f
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title, fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                )
                if (!proUnlocked) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Outlined.Lock, contentDescription = "需解锁",
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = { want ->
                if (!proUnlocked) onNeedPro() else onChange(want)
            },
        )
    }
}

/** 导航行: 图标 + 标题/说明 + 右箭头。 */
@Composable
private fun TaNavRow(
    icon: ImageVector,
    title: String,
    desc: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private data class PickEntry(
    val pkg: String,
    val label: String,
    val icon: android.graphics.drawable.Drawable?,
    val isSystem: Boolean,
)

/**
 * 选 App 弹层(Metric 式草稿多选): 搜索 + 复选列表 + 底部「确认选择 (N)」。
 * 勾选只改草稿, 点确认才回调落盘; 下滑/点外关闭 = 放弃修改。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppPickerSheet(
    title: String,
    initial: Set<String>,
    onConfirm: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<PickEntry>>(emptyList()) }
    var query by remember { mutableStateOf(TextFieldValue("")) }
    val draft = remember { mutableStateOf(initial) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            runCatching {
                val pm = ctx.packageManager
                pm.getInstalledApplications(PackageManager.GET_META_DATA).map {
                    PickEntry(
                        pkg = it.packageName,
                        label = pm.getApplicationLabel(it).toString(),
                        icon = runCatching { pm.getApplicationIcon(it) }.getOrNull(),
                        isSystem = (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    )
                }.sortedBy { it.label.lowercase() }
            }.getOrDefault(emptyList())
        }
    }

    // draft 参与筛选(已勾选的系统应用要留在列表里), 所以也必须进 remember 的 key,
    // 否则勾/取消系统应用后列表不会重建, 出现"勾了看不见 / 取消勾选却还在"的陈旧列表。
    val draftPkgs = draft.value
    val filtered = remember(apps, query.text, draftPkgs) {
        apps.filter {
            // 默认只列用户应用; 已勾选的(哪怕是系统应用)始终保留在列表里
            (!it.isSystem || it.pkg in draftPkgs) &&
                (query.text.isEmpty() ||
                    it.label.contains(query.text, ignoreCase = true) ||
                    it.pkg.contains(query.text, ignoreCase = true))
        }.sortedWith(
            compareByDescending<PickEntry> { it.pkg in initial }
                .thenBy { it.label.lowercase() }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "已选 ${draft.value.size} 个",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("搜索 App") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            if (apps.isNotEmpty() && filtered.isEmpty()) {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "未找到 App",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 440.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                items(filtered, key = { it.pkg }) { app ->
                    val checked = app.pkg in draft.value
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                draft.value = if (checked) draft.value - app.pkg else draft.value + app.pkg
                            }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val bmp = remember(app.pkg) {
                            runCatching { app.icon?.toBitmap(72, 72) }.getOrNull()
                        }
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surface),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (bmp != null) {
                                Image(
                                    painter = BitmapPainter(bmp.asImageBitmap()),
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Text(
                                    app.label.firstOrNull()?.toString() ?: "?",
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.label, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                app.pkg,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Checkbox(
                            checked = checked,
                            onCheckedChange = {
                                draft.value = if (checked) draft.value - app.pkg else draft.value + app.pkg
                            },
                        )
                    }
                }
            }
            Button(
                onClick = { onConfirm(draft.value) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            ) { Text("确认选择 (${draft.value.size})") }
            Spacer(Modifier.height(16.dp))
        }
    }
}

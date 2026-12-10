package com.ktwo.cts.ui

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import com.ktwo.cts.data.Mode
import com.ktwo.cts.data.PerAppPolicyFile
import com.ktwo.cts.data.PerAppPolicySave
import com.ktwo.cts.data.PrefsExt
import com.ktwo.cts.root.RootShell
import java.text.Collator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AppEntry(val pkg: String, val label: String, val system: Boolean)

private fun loadApps(pm: PackageManager): List<AppEntry> {
    val collator = Collator.getInstance()
    return pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L)).map {
        AppEntry(
            pkg = it.packageName,
            label = runCatching { pm.getApplicationLabel(it).toString() }.getOrDefault(it.packageName),
            system = (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
        )
    }.sortedWith { a, b -> collator.compare(a.label, b.label).takeIf { it != 0 } ?: a.pkg.compareTo(b.pkg) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val pm = context.packageManager
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val icons = remember { LruCache<String, ImageBitmap>(48) }
    val snackbar = remember { SnackbarHostState() }
    val blacklist by remember(context) { PrefsExt.blacklistFlow(context) }.collectAsState(initial = emptySet())
    var apps by remember { mutableStateOf<List<AppEntry>?>(null) }
    var profiles by remember { mutableStateOf<Map<String, String>?>(null) }
    var appLoadFailed by remember { mutableStateOf(false) }
    var profileLoadFailed by remember { mutableStateOf(false) }
    var appReload by remember { mutableIntStateOf(0) }
    var profileReload by remember { mutableIntStateOf(0) }

    var query by rememberSaveable { mutableStateOf("") }
    var includeSystem by rememberSaveable { mutableStateOf(false) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var onlySelected by rememberSaveable { mutableStateOf(false) }
    var checked by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val selected = remember(checked) { checked.toSet() }
    var singleTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var batchPicker by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var dialogError by remember { mutableStateOf<String?>(null) }

    fun finishSelecting() {
        selecting = false
        onlySelected = false
        checked = arrayListOf()
    }

    fun dismissPicker() {
        singleTarget = null
        batchPicker = false
        dialogError = null
    }

    LaunchedEffect(pm, appReload) {
        val result = withContext(Dispatchers.IO) { runCatching { loadApps(pm) } }
        apps = result.getOrNull()
        appLoadFailed = result.isFailure
        apps?.let { list ->
            val installed = list.mapTo(HashSet()) { it.pkg }
            checked = ArrayList(checked.filter { it in installed })
            if (singleTarget !in installed) singleTarget = null
            if (checked.isEmpty()) batchPicker = false
        }
    }
    LaunchedEffect(profileReload) {
        profiles = withContext(Dispatchers.IO) {
            runCatching { RootShell.readPerAppProfiles() }.getOrNull()
        }
        profileLoadFailed = profiles == null
    }

    val filtered = remember(apps, query, includeSystem, onlySelected, selected) {
        val term = query.trim()
        apps.orEmpty().filter { app ->
            if (onlySelected) app.pkg in selected
            else (includeSystem || !app.system) &&
                (app.label.contains(term, ignoreCase = true) || app.pkg.contains(term, ignoreCase = true))
        }
    }
    val canChoose = profiles != null && apps != null && !saving
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    fun goBack() {
        if (saving) return
        when {
            batchPicker || singleTarget != null -> dismissPicker()
            selecting -> finishSelecting()
            else -> onBack()
        }
    }
    BackHandler(enabled = selecting || batchPicker || singleTarget != null) { goBack() }

    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
        topBar = {
            TopAppBar(
                title = {
                    val title = when {
                        selecting && keyboardVisible -> "已选 ${selected.size} 个应用"
                        selecting -> kinText("选择应用", "挑选应用")
                        else -> kinText("应用策略", "应用策略册")
                    }
                    Text(
                        title,
                        Modifier.semantics {
                            heading()
                            if (selecting && keyboardVisible) liveRegion = LiveRegionMode.Polite
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = ::goBack, enabled = !saving) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, if (selecting) "退出多选" else "返回")
                    }
                },
                actions = {
                    val actionColors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)
                    if (selecting) {
                        TextButton(
                            onClick = { checked = arrayListOf() },
                            enabled = selected.isNotEmpty() && !saving,
                            colors = actionColors,
                        ) { Text("清空") }
                    } else {
                        TextButton(
                            onClick = { selecting = true },
                            enabled = canChoose && !apps.isNullOrEmpty(),
                            colors = actionColors,
                        ) { Text("多选") }
                    }
                },
            )
        },
        bottomBar = {
            // 搜索时让出列表高度，选中计数留在顶栏；收起键盘后恢复操作栏。
            if (selecting && !keyboardVisible) {
                SelectionBar(selected.size, canChoose) {
                    keyboard?.hide()
                    dialogError = null
                    batchPicker = true
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { insets ->
        Box(
            Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it; onlySelected = false },
                            label = { Text("搜索应用") },
                            placeholder = { Text("应用名称或包名") },
                            leadingIcon = { Icon(Icons.Outlined.Search, null) },
                            trailingIcon = if (query.isNotEmpty()) {
                                {
                                    IconButton(onClick = { query = ""; onlySelected = false }) {
                                        Icon(Icons.Outlined.Close, "清空搜索")
                                    }
                                }
                            } else null,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (!keyboardVisible) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = includeSystem,
                                    onClick = { includeSystem = !includeSystem; onlySelected = false },
                                    label = { Text("包含系统应用") },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                )
                                if (selecting) {
                                    FilterChip(
                                        selected = onlySelected,
                                        onClick = { onlySelected = !onlySelected },
                                        label = { Text("仅看已选") },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    )
                                }
                            }
                            Text(
                                if (selecting && onlySelected) "此处显示全部已选应用"
                                else if (selecting) "切换搜索或筛选不会清空勾选"
                                else kinText(
                                    "点应用单独设置，或点「多选」批量设置",
                                    "来给应用挑个场景～点单个应用，或用「多选」批量设置。",
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                when {
                    appLoadFailed || profileLoadFailed -> item(key = "load_error") {
                        PolicyMessage(
                            title = if (appLoadFailed) "无法读取应用列表" else "无法读取场景配置",
                            message = if (appLoadFailed) "请重试。" else "请检查 Root 权限，再重新读取。",
                            onRetry = {
                                if (appLoadFailed) { appLoadFailed = false; appReload++ }
                                if (profileLoadFailed) { profileLoadFailed = false; profileReload++ }
                            },
                        )
                    }
                    apps == null || profiles == null -> item(key = "loading") {
                        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text(kinText("正在读取应用和场景…", "稍等哦，正在读取应用和场景…"), Modifier.padding(top = 12.dp))
                        }
                    }
                    filtered.isEmpty() -> item(key = "no_results") {
                        PolicyMessage(
                            if (onlySelected) "还没有选中应用" else "没有符合条件的应用",
                            if (onlySelected) "关闭「仅看已选」即可继续勾选。"
                            else "试试其他关键词，或打开「包含系统应用」。",
                        )
                    }
                    else -> items(filtered, key = { it.pkg }) { app ->
                        val key = profiles?.get(app.pkg)
                        PolicyAppRow(
                            app = app,
                            pm = pm,
                            cache = icons,
                            scene = key?.let { value ->
                                Mode.entries.firstOrNull { it.key == value }?.label ?: value
                            } ?: "默认匹配",
                            blacklisted = app.pkg in blacklist,
                            selecting = selecting,
                            checked = app.pkg in selected,
                            enabled = canChoose,
                            onTap = {
                                if (selecting) {
                                    checked = ArrayList(if (app.pkg in selected) selected - app.pkg else selected + app.pkg)
                                } else {
                                    keyboard?.hide()
                                    dialogError = null
                                    singleTarget = app.pkg
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    val singleApp = if (batchPicker) null else apps?.firstOrNull { it.pkg == singleTarget }
    val targets = if (batchPicker) selected else singleApp?.let { setOf(it.pkg) }.orEmpty()
    val current = profiles
    if (targets.isNotEmpty() && current != null) {
        val modeKeys = targets.map { current[it] ?: Mode.FOLLOW.key }.distinct()
        val initialScene = Mode.PROFILES.firstOrNull { it.key == modeKeys.singleOrNull() }
        val blockedCount = targets.count { it in blacklist }
        key(batchPicker, singleTarget) {
            ScenePicker(
                title = singleApp?.label ?: "为 ${targets.size} 个应用选择场景",
                detail = singleApp?.pkg ?: "仅修改已选应用的设置，其他场景不变。",
                initialScene = initialScene,
                blockedCount = blockedCount,
                busy = saving,
                error = dialogError,
                onDismiss = ::dismissPicker,
                onSelect = { dialogError = null },
                onApply = { scene ->
                    if (!saving) {
                        val completedBatch = batchPicker
                        saving = true
                        dialogError = null
                        scope.launch {
                            try {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching { RootShell.setPerAppPolicies(targets, scene) }
                                        .getOrDefault(PerAppPolicySave.WriteFailed)
                                }
                                when (result) {
                                    is PerAppPolicySave.Saved -> {
                                        profiles = result.profiles
                                        dismissPicker()
                                        if (completedBatch) finishSelecting()
                                        val message = if (scene == Mode.FOLLOW) "已移除 ${targets.size} 个应用的单独设置"
                                            else "已将 ${targets.size} 个应用设为「${scene.label}」"
                                        launch { snackbar.showSnackbar(message) }
                                    }
                                    PerAppPolicySave.ReadFailed -> dialogError = "读取场景配置失败。请检查 Root 权限后重试。"
                                    PerAppPolicySave.WriteFailed -> dialogError = "未能保存。请检查 Root 权限和共享存储后重试。"
                                    PerAppPolicySave.InvalidSelection -> dialogError = "选择中有无效的应用。请返回列表重新选择。"
                                    PerAppPolicySave.LimitReached -> dialogError =
                                        "场景规则最多 ${PerAppPolicyFile.MAX_RULES} 条。移除不需要的单独设置后重试。"
                                }
                            } finally {
                                saving = false
                            }
                        }
                    }
                },
                onToggleBlacklist = singleApp?.let { app ->
                    {
                        if (!saving) {
                            saving = true
                            dialogError = null
                            scope.launch {
                                try {
                                    PrefsExt.toggleBlacklist(context, app.pkg)
                                } catch (_: java.io.IOException) {
                                    dialogError = "无法保存黑名单设置，请重试。"
                                } finally {
                                    saving = false
                                }
                            }
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun SelectionBar(count: Int, enabled: Boolean, onChoose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainer, tonalElevation = 2.dp, shadowElevation = 2.dp) {
        Box(
            Modifier.fillMaxWidth().windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
            ),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (count > 0) "已选 $count 个应用" else "请选择应用",
                    Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleSmall,
                )
                Button(
                    onClick = onChoose,
                    enabled = enabled && count > 0,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                    ),
                ) { Text("选择场景") }
            }
        }
    }
}

@Composable
private fun PolicyMessage(title: String, message: String, onRetry: (() -> Unit)? = null) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (onRetry != null) TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("重新读取")
            }
        }
    }
}

@Composable
private fun PolicyAppRow(
    app: AppEntry,
    pm: PackageManager,
    cache: LruCache<String, ImageBitmap>,
    scene: String,
    blacklisted: Boolean,
    selecting: Boolean,
    checked: Boolean,
    enabled: Boolean,
    onTap: () -> Unit,
) {
    val selected = selecting && checked
    val colors = MaterialTheme.colorScheme
    val tapTarget = if (selecting) {
        Modifier.toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onTap() })
    } else {
        Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onTap)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (selected) colors.secondaryContainer else colors.surfaceContainerHigh,
        contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface,
    ) {
        Row(
            modifier = tapTarget.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PolicyAppIcon(app.pkg, pm, cache, selected)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(app.label, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    app.pkg,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "场景：$scene" + if (blacklisted) " · 本地黑名单" else "",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            if (selecting) {
                Checkbox(
                    checked = checked, onCheckedChange = null, enabled = enabled,
                    colors = CheckboxDefaults.colors(
                        checkedColor = colors.onSecondaryContainer,
                        checkmarkColor = colors.secondaryContainer,
                    ),
                )
            } else {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PolicyAppIcon(pkg: String, pm: PackageManager, cache: LruCache<String, ImageBitmap>, selected: Boolean) {
    val bitmap by produceState<ImageBitmap?>(cache.get(pkg), pkg, pm) {
        value = cache.get(pkg) ?: withContext(Dispatchers.IO) {
            runCatching { pm.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull()
        }?.also { cache.put(pkg, it) }
    }
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.size(40.dp),
        color = if (selected) colors.surface else colors.surfaceContainerHighest,
        shape = RoundedCornerShape(10.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            bitmap?.let { Image(it, null, Modifier.fillMaxSize()) }
                ?: Icon(Icons.Outlined.Apps, null, tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun ScenePicker(
    title: String,
    detail: String,
    initialScene: Mode?,
    blockedCount: Int,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSelect: () -> Unit,
    onApply: (Mode) -> Unit,
    onToggleBlacklist: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    var modeKey by rememberSaveable { mutableStateOf(initialScene?.key) }
    val mode = Mode.PROFILES.firstOrNull { it.key == modeKey }
    val scroll = rememberScrollState()
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(dismissOnBackPress = !busy, dismissOnClickOutside = !busy),
        title = { Text(title, Modifier.semantics { heading() }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                if (blockedCount > 0) {
                    Text(
                        if (onToggleBlacklist != null) "此应用在 App 本地黑名单中。"
                        else "已选应用中有 $blockedCount 个在 App 本地黑名单中。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Column(
                    Modifier.fillMaxWidth().selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("常用档位", Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge)
                        SceneOptions(listOf(Mode.FOLLOW) + Mode.DOWNSTREAM, mode, busy) {
                            modeKey = it.key
                            onSelect()
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("应用场景", Modifier.semantics { heading() }, style = MaterialTheme.typography.labelLarge)
                        SceneOptions(Mode.PROFILES.filter { it != Mode.FOLLOW && it !in Mode.DOWNSTREAM }, mode, busy) {
                            modeKey = it.key
                            onSelect()
                        }
                    }
                }
                if (mode == Mode.FOLLOW) {
                    Text("移除单独设置，回到默认匹配规则。", style = MaterialTheme.typography.bodySmall)
                }
                if (onToggleBlacklist != null) {
                    HorizontalDivider()
                    TextButton(
                        onClick = onToggleBlacklist, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurface),
                    ) { Text(if (blockedCount > 0) "移出本地黑名单" else "加入本地黑名单") }
                }
                if (error != null) {
                    Surface(shape = MaterialTheme.shapes.small, color = colors.surfaceContainerHighest) {
                        Text(
                            error, Modifier.fillMaxWidth().padding(12.dp).semantics { liveRegion = LiveRegionMode.Assertive },
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurface,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { mode?.let(onApply) }, enabled = mode != null && !busy,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer,
                ),
            ) { Text(if (busy) "保存中…" else "应用场景") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurface),
            ) { Text("取消") }
        },
    )
    LaunchedEffect(error) { if (error != null) scroll.scrollTo(scroll.maxValue) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SceneOptions(options: List<Mode>, chosen: Mode?, busy: Boolean, choose: (Mode) -> Unit) {
    val colors = MaterialTheme.colorScheme
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { mode ->
            val selected = mode == chosen
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
                contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
            ) {
                Row(
                    Modifier.selectable(selected, !busy, Role.RadioButton, onClick = { choose(mode) })
                        .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(CtsIcons.forMode(mode.key), null, Modifier.size(18.dp))
                    Text(mode.label, style = MaterialTheme.typography.labelLarge)
                    if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp))
                    else Spacer(Modifier.size(18.dp))
                }
            }
        }
    }
}

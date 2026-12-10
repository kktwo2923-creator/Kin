package com.ktwo.cts.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ktwo.cts.data.Mode
import com.ktwo.cts.data.Prefs
import com.ktwo.cts.root.RootShell
import com.ktwo.cts.ui.theme.LocalBottomOverlaySpace
import com.ktwo.cts.service.ScheduleService
import com.ktwo.cts.ui.theme.LocalUiStyle
import kotlinx.coroutines.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KinHomeHeader(
    insets: WindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
) {
    // Home shares its backdrop with the status bar and title in every layout. The solid
    // page headers used elsewhere would cover that backdrop and introduce a visible seam.
    TopAppBar(
        title = { Text("OnePlus V Pro", fontWeight = FontWeight.Bold) },
        expandedHeight = 64.dp,
        windowInsets = insets,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
        ),
    )
}

@Composable
fun HomeScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val enabled by Prefs.enabledFlow(ctx).collectAsState(initial = true)
    var globalMode by remember { mutableStateOf("balance") }
    var moduleInstalled by remember { mutableStateOf(true) }
    var isRoot by remember { mutableStateOf(true) }
    var currentMode by remember { mutableStateOf("") }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        val boot = withContext(Dispatchers.IO) {
            val root = RootShell.isRooted()
            HomeBoot(
                root = root,
                module = root && RootShell.moduleInstalled(),
                global = RootShell.readGlobalMode(),
                current = RootShell.currentMode(),
            )
        }
        isRoot = boot.root
        moduleInstalled = boot.module
        globalMode = boot.global
        currentMode = boot.current
        // 息屏/离开前台时暂停 root 轮询(通篇检测 #21), 回到 STARTED 自动继续。
        lifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (isActive) {
                delay(2500)
                val m = withContext(Dispatchers.IO) { RootShell.currentMode() }
                if (m != currentMode) currentMode = m
            }
        }
    }

    val working = isRoot && moduleInstalled && enabled
    val style = LocalUiStyle.current

    Scaffold(
        containerColor = Color.Transparent,
        topBar = { KinHomeHeader() },
        contentWindowInsets = WindowInsets.safeDrawing
            .only(WindowInsetsSides.Horizontal),
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val greeting = kinText("", "K2娘：今天也一起加油吧～")
            if (greeting.isNotEmpty()) {
                Text(
                    greeting,
                    modifier = Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 读不到当前模式时回退显示全局模式
            val shownMode = Mode.fromKey(currentMode.ifEmpty { globalMode })
            StatusHeroCard(
                showMascot = com.ktwo.cts.ui.theme.LocalSnowTheme.current,
                working = working,
                icon = if (working) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                title = if (working) "接管中" else "未接管",
                subtitle = if (working)
                    "当前 ${shownMode.label} · 自动切换"
                else if (!isRoot)
                    "未授予 Root · 无法接管"
                else if (!moduleInstalled)
                    "未检测到调度模块"
                else
                    kinText("服务已停止 · 打开开关启用接管", "接管开关关着呢 · 要启用就打开它吧"),
                badges = buildList {
                    if (enabled) add("运行中" to true) else add("已停止" to false)
                },
                trailing = {
                    KinToggle(
                        checked = enabled,
                        label = if (style.usesGlass) null else "调度接管",
                        onCheckedChange = { on ->
                            scope.launch {
                                Prefs.setEnabled(ctx, on)
                                if (on) {
                                    val alive = withContext(Dispatchers.IO) { RootShell.daemonAlive() }
                                    if (!alive) ScheduleService.start(ctx)
                                } else ScheduleService.stop(ctx)
                            }
                        }
                    )
                }
            )

            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StatCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Outlined.Security,
                    value = if (isRoot) "已授权" else "未授权",
                    label = "Root 权限",
                    tint = if (isRoot) MaterialTheme.colorScheme.primary
                           else MaterialTheme.colorScheme.error,
                )
                StatCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Outlined.Extension,
                    value = if (moduleInstalled) "已安装" else "未安装",
                    label = "调度模块",
                    tint = if (moduleInstalled) MaterialTheme.colorScheme.primary
                           else MaterialTheme.colorScheme.error,
                )
            }

            InfoCard(
                title = "调度状态",
                rows = listOf(
                    "全局模式" to Mode.fromKey(globalMode).label,
                    "后台服务" to if (enabled) "运行中" else "已停止",
                    "接管入口" to "/data/powercfg.sh <mode>",
                )
            )

            Spacer(Modifier.height(12.dp + LocalBottomOverlaySpace.current))
        }
    }
}

@Composable
fun ModeGrid(selectedKey: String, enabled: Boolean = true, onSelect: (Mode) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        Mode.DOWNSTREAM.forEach { m ->
            ModeButton(m, m.key == selectedKey, enabled, Modifier.weight(1f)) { onSelect(m) }
        }
    }
}

@Composable
private fun ModeButton(
    mode: Mode, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    val accent = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
        selected -> MaterialTheme.colorScheme.primary
        else     -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    GlassSurface(
        // 智能档开启时禁用:去掉点击 + 降透明度提示不可用
        modifier = modifier
            .height(72.dp)
            .then(if (enabled) Modifier.pressClickable(onClick = onClick) else Modifier.alpha(0.5f)),
        shape = RoundedCornerShape(18.dp),
        tint = if (selected && enabled) MaterialTheme.colorScheme.primaryContainer
               else MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            Modifier.fillMaxSize().padding(8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                CtsIcons.forMode(mode.key),
                contentDescription = mode.label,
                tint = accent,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                mode.label,
                color = accent,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}

private data class HomeBoot(
    val root: Boolean,
    val module: Boolean,
    val global: String,
    val current: String,
)

package com.ktwo.cts.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.ktwo.cts.license.KinActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val ENTRY_REFRESH_AGE_MS = 15_000L
private const val STALE_AFTER_MS = 120_000L
private val beijingZone = ZoneId.of("Asia/Shanghai")
private val beijingTime = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss", Locale.CHINA).withZone(beijingZone)

private data class RefreshFailure(val previous: KinActivity.Stats?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivityScreen(onBack: () -> Unit) {
    val snapshot by KinActivity.stats.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<RefreshFailure?>(null) }
    var clockTick by remember { mutableLongStateOf(System.currentTimeMillis()) }

    suspend fun refreshIfIdle() {
        if (refreshing) return
        val previous = KinActivity.stats.value
        refreshing = true
        failure = null
        try {
            // 只读刷新；前台在线上报由 MainActivity 负责，不从这里重复登记。
            if (!KinActivity.refresh()) failure = RefreshFailure(previous)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failure = RefreshFailure(previous)
        } finally {
            refreshing = false
        }
    }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            clockTick = System.currentTimeMillis()
            launch {
                val last = KinActivity.stats.value?.fetchedAtMs
                if (last == null || System.currentTimeMillis() - last !in 0L until ENTRY_REFRESH_AGE_MS) {
                    refreshIfIdle()
                }
            }
            while (true) {
                delay(15_000)
                clockTick = System.currentTimeMillis()
            }
        }
    }

    val stats = snapshot
    // 新快照先直接读取当前时间，避免把两次本地时钟更新之间的新快照误判为过时。
    val nowMs = remember(stats, clockTick) { System.currentTimeMillis() }
    // 心跳若带回更新的快照，之前的只读刷新错误自动消失。
    val failed = failure?.let { it.previous == stats } == true
    val stale = stats != null && (
        nowMs - stats.fetchedAtMs !in 0L until STALE_AFTER_MS ||
            stats.day != Instant.ofEpochMilli(nowMs).atZone(beijingZone).toLocalDate().toString()
        )
    val status = when {
        refreshing && stats == null -> "正在获取在线统计…"
        refreshing -> "正在刷新，暂显示上次获取的数据。"
        failed && stats == null -> "暂时无法获取在线统计，请检查网络后重试。"
        failed -> "刷新失败，显示上次获取的数据。"
        stale -> "这份数据可能已过时，请刷新。"
        stats == null -> "正在获取在线统计…"
        else -> "在线统计已更新。"
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("活动", Modifier.semantics { heading() }) },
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
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    ) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TonalCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "统计日期（北京时间）：${stats?.day ?: "—"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ActivityMetric("今日在线", stats?.todayOnline, "今天至少在线一次的设备")
                    HorizontalDivider()
                    ActivityMetric("近 5 分钟在线", stats?.onlineNow, "最近 5 分钟内在线的设备")
                }
            }

            TonalCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val updatedAt = stats?.fetchedAtMs?.takeIf { it > 0L }
                        ?.let { beijingTime.format(Instant.ofEpochMilli(it)) }
                    Text(
                        if (updatedAt == null) "最近更新：暂无数据" else "最近更新：$updatedAt（北京时间）",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        status,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                    OutlinedButton(
                        onClick = { scope.launch { refreshIfIdle() } },
                        enabled = !refreshing,
                        modifier = Modifier.align(Alignment.Start).heightIn(min = 48.dp),
                    ) {
                        if (refreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp).clearAndSetSemantics {},
                                color = LocalContentColor.current,
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (refreshing) "刷新中…" else if (failed) "重试" else "刷新统计")
                    }
                }
            }

            TonalCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("统计与隐私", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "按 App 安装实例计数，不代表真实人数。App 只在前台上报在线状态，不发送硬件信息。查看不需要激活或 Root。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ActivityMetric(label: String, count: Int?, description: String) {
    val formatted = remember(count) { count?.let { NumberFormat.getIntegerInstance(Locale.CHINA).format(it) } }
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (formatted == null) {
            Text(
                "—",
                modifier = Modifier.clearAndSetSemantics { contentDescription = "暂无数据" },
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                buildAnnotatedString {
                    append(formatted)
                    withStyle(MaterialTheme.typography.bodyMedium.toSpanStyle().merge(SpanStyle(fontWeight = FontWeight.Normal))) {
                        append(" 台设备")
                    }
                },
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

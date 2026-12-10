package com.ktwo.cts.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ktwo.cts.data.Prefs
import com.ktwo.cts.license.KinActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProUnlockScreen(
    onBack: () -> Unit,
    onOpenActivity: () -> Unit,
) {
    val ctx = LocalContext.current
    val unlockFlow = remember(ctx) { Prefs.proUnlockedFlow(ctx) }
    val unlocked by unlockFlow.collectAsStateWithLifecycle(initialValue = null as Boolean?)
    var justActivated by remember { mutableStateOf(false) }
    val showUnlocked = justActivated || unlocked == true

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("智能版 · Pro", Modifier.semantics { heading() }) },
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
            Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            TonalCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ) {
                            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    if (showUnlocked) Icons.Outlined.CheckCircle else Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                )
                            }
                        }
                        Text(
                            if (showUnlocked) "智能版已解锁" else "解锁智能版",
                            modifier = Modifier.weight(1f).semantics {
                                heading()
                                liveRegion = LiveRegionMode.Polite
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    when {
                        showUnlocked -> Text(
                            if (justActivated) "激活成功，智能版功能已可用。" else "本安装已解锁，无需再次激活。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        unlocked == null -> Text(
                            "正在检查激活状态…",
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        else -> {
                            Text(
                                "联网后点一下，服务器会为本安装签发激活凭证。激活不发送硬件信息，也不需要 Root。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            KinActivationAction(onActivated = { justActivated = true })
                        }
                    }
                }
            }

            TonalCard(Modifier.fillMaxWidth()) {
                PrefNavRow(
                    title = "查看活动",
                    desc = "查看在线设备统计，无需 Root",
                    onClick = onOpenActivity,
                )
            }

            SectionTitle("智能版功能", Modifier.semantics { heading() })
            TonalCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ProFeature(Icons.Outlined.Speed, "智能调度", "在省电、均衡和性能之间自动调度。")
                    HorizontalDivider()
                    ProFeature(Icons.Outlined.Memory, "高级调节与系统优化", "调整温控、夜间策略，并使用网络与内存优化。")
                    HorizontalDivider()
                    ProFeature(Icons.Outlined.AccountTree, "线程分配", "为游戏设置渲染与引擎线程亲和。")
                }
            }
        }
    }
}

/** 只与新签发流程交互；由调用页决定如何展示签发成功。 */
@Composable
internal fun KinActivationAction(onActivated: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val activatedCallback by rememberUpdatedState(onActivated)
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = {
                if (!busy) {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            val result = KinActivity.activate(ctx)
                            if (result.ok) activatedCallback()
                            else error = result.message.ifBlank { "暂时无法激活，请检查网络后重试。" }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            error = "暂时无法激活，请检查网络后重试。"
                        } finally {
                            busy = false
                        }
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp).clearAndSetSemantics {},
                    color = LocalContentColor.current,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(if (busy) "正在激活…" else "一键激活")
        }
        error?.let { message ->
            Text(
                message,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun ProFeature(icon: ImageVector, title: String, desc: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

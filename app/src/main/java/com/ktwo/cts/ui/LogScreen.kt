package com.ktwo.cts.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ktwo.cts.data.Mode
import com.ktwo.cts.data.Prefs
import com.ktwo.cts.root.RootShell
import com.ktwo.cts.ui.theme.LocalBottomOverlaySpace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 日志页默认显示的常用文件;其余靠「设置 → 更多日志」开启后展示。
private val DEFAULT_LOG_FILES = setOf("log.txt")  // mode/topapp 是功能文件, 已被 RootShell 屏蔽

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LogScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var files by remember { mutableStateOf<List<String>>(emptyList()) }
    var selected by remember { mutableStateOf<String?>(null) }
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    var globalMode by remember { mutableStateOf("balance") }
    var smartOn by remember { mutableStateOf(false) }
    // 默认只显示这三个常用日志;「设置 → 更多日志」开启后才显示全部。
    val moreLogs by Prefs.moreLogsFlow(ctx).collectAsState(initial = false)
    suspend fun refreshMode() {
        val snap = withContext(Dispatchers.IO) {
            val file = RootShell.readModeFile()
            val perapp = RootShell.readGlobalMode()
            file to perapp
        }
        val (file, perapp) = snap
        // 智能开关只认 mode.txt。读不到就保持上次，不用 perapp 的 * 行顶上。
        if (file != null) smartOn = file == "auto"
        val manual = when {
            file != null && file != "auto" && Mode.DOWNSTREAM.any { it.key == file } -> file
            Mode.DOWNSTREAM.any { it.key == perapp } -> perapp
            else -> null
        }
        if (manual != null) globalMode = manual
    }
    LaunchedEffect(Unit) { refreshMode() }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) scope.launch { refreshMode() }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    suspend fun loadFiles() {
        val fs = withContext(Dispatchers.IO) { RootShell.listLogFiles() }
        files = if (moreLogs) fs
                else fs.filter { it.substringAfterLast('/') in DEFAULT_LOG_FILES }
        if (selected == null || selected !in files) selected = files.firstOrNull()
    }

    suspend fun loadLines() {
        val path = selected ?: run { lines = emptyList(); loading = false; return }
        loading = true
        try {
            lines = withContext(Dispatchers.IO) { RootShell.readLogTail(path) }
        } finally {
            // 协程被取消(快速切换文件/离开页面)时也必须复位, 否则界面永远停在加载圈。
            loading = false
        }
    }

    LaunchedEffect(Unit) { loadFiles() }
    LaunchedEffect(moreLogs) { loadFiles() }   // 切换「更多日志」后刷新文件列表
    LaunchedEffect(selected) { loadLines() }
    LaunchedEffect(selected) {
        lifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
        while (true) {
            kotlinx.coroutines.delay(2000)
            val path = selected
            if (path != null) {
                val newLines = withContext(Dispatchers.IO) { RootShell.readLogTail(path) }
                if (newLines != lines) lines = newLines
            } else {
                loadFiles()
            }
        }
        }
    }
    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) listState.scrollToItem(lines.size - 1)
    }


    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(kinText("调度", "调度日志")) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
            .only(WindowInsetsSides.Horizontal),
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionTitle(if (smartOn) "全局模式 · 智能调度中" else kinText("全局模式", "全局模式选档"))
                ModeGrid(selectedKey = globalMode, enabled = !smartOn) { sel ->
                    val prev = globalMode
                    globalMode = sel.key
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            val wrote = RootShell.setGlobalMode(sel.key)
                            val applied = RootShell.applyMode(sel.key)
                            if (!applied && wrote) RootShell.setGlobalMode(prev)
                            applied
                        }
                        if (!ok) {
                            globalMode = prev
                            android.widget.Toast.makeText(
                                ctx, "模式切换失败，已恢复", android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
                if (smartOn) {
                    Text(
                        "智能调度已开启,自动选档中。如需手动切档,请到 设置 → 智能调度 关闭智能模式。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(kinText("日志", "日志簿"), modifier = Modifier.weight(1f))
                    IconButton(onClick = { scope.launch { loadFiles(); loadLines() } }) {
                        Icon(Icons.Outlined.Refresh, "刷新")
                    }
                    IconButton(onClick = {
                        val path = selected ?: return@IconButton
                        scope.launch {
                            withContext(Dispatchers.IO) { RootShell.clearLog(path) }
                            loadLines()
                        }
                    }) { Icon(Icons.Outlined.DeleteOutline, "清空") }
                }
                if (files.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        files.forEach { f ->
                            val name = f.substringAfterLast('/')
                            FilterChip(
                                selected = f == selected,
                                onClick = { selected = f },
                                label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                shape = RoundedCornerShape(10.dp),
                            )
                        }
                    }
                }
                when {
                    loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    files.isEmpty() -> EmptyHint(
                        "未找到日志文件\n目录: ${RootShell.CTS_DIR}\n(需 Root 读取,模块运行后会生成日志)"
                    )
                    lines.isEmpty() -> EmptyHint(kinText("该文件为空", "这份日志还是空的呢"))
                    else -> TonalCard(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            // Log lines may repeat; content hashes are not unique keys.
                            items(count = lines.size) { index ->
                                val line = lines[index]
                                Text(
                                    text = line.ifEmpty { " " },
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    color = colorForLine(line),
                                    softWrap = false,
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(LocalBottomOverlaySpace.current))
        }
    }
}

@Composable
private fun colorForLine(line: String): Color {
    val l = line.lowercase()
    return when {
        "error" in l || "fail" in l || " e " in l || "异常" in l -> MaterialTheme.colorScheme.error
        "warn" in l || " w " in l -> Color(0xFFE08A00)
        else -> MaterialTheme.colorScheme.onSurface
    }
}

@Composable
private fun EmptyHint(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

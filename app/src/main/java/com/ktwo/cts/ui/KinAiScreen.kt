package com.ktwo.cts.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ktwo.cts.data.KinAiCloud
import com.ktwo.cts.data.KinAiCurrentConfig
import com.ktwo.cts.data.KinAiPrompts
import com.ktwo.cts.data.KinAiGuestProtocol
import com.ktwo.cts.data.KinAiTuning
import com.ktwo.cts.data.KinAiPolicy
import com.ktwo.cts.data.AutoModeCfg
import com.ktwo.cts.data.SmartPolicyCfg
import com.ktwo.cts.data.SurveyAnswers
import com.ktwo.cts.data.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private data class PendingAdvice(val request: String, val key: KinAiGuestProtocol.RetryKey)

/** Cloud recommendations never write the daemon. The only write is the explicit confirmed adapter call. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KinAiScreen(onBack: () -> Unit, onNeedPro: () -> Unit = {}, openSurvey: Boolean = false) {
    val context = LocalContext.current
    val language = LocalKinLanguage.current
    val scope = rememberCoroutineScope()
    var quota by remember { mutableStateOf<KinAiGuestProtocol.Quota?>(null) }
    var now by remember { mutableStateOf(Instant.now()) }
    val visibleQuota = quota?.takeIf { it.isCurrent(now) }
    // Refresh only the local clock at the day boundary; no network or identifier creation on entry.
    LaunchedEffect(quota?.resetAt) {
        val reset = quota?.resetAt?.toInstant() ?: return@LaunchedEffect
        now = Instant.now()
        val left = reset.toEpochMilli() - now.toEpochMilli()
        if (left > 0) { delay(left); now = Instant.now() }
    }
    var loading by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var prompt by rememberSaveable { mutableStateOf("") }
    var currentConfig by remember { mutableStateOf<KinAiCurrentConfig.Reading?>(null) }
    var configRefreshing by remember { mutableStateOf(true) }
    var refreshRevision by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Initial read and foreground refresh only; neither config nor preset operations use the network.
    LaunchedEffect(lifecycle, refreshRevision, loading) {
        if (loading) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                // Keep the visible mode current if an external switch happens while the page stays open.
                while (true) {
                    currentConfig = try { KinAiCurrentConfig.read() }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { KinAiCurrentConfig.resolve("", null, "", null, null, 0) }
                    configRefreshing = false
                    delay(5_000)
                }
            } finally { configRefreshing = false }
        }
    }
    var preview by remember { mutableStateOf<KinAiTuning.Preview?>(null) }
    var pending by remember { mutableStateOf<PendingAdvice?>(null) }
    var surveyJson by rememberSaveable { mutableStateOf<String?>(null) }
    val survey = remember(surveyJson) { surveyJson?.let { SurveyAnswers.parse(it) } }
    var surveyBase by remember { mutableStateOf<KinAiTuning.Snapshot?>(null) }
    val unlocked by Prefs.proUnlockedFlow(context).collectAsState(initial = false)
    var confirmApply by remember { mutableStateOf(false) }

    fun notice(text: String, isError: Boolean = false) { message = text; error = isError }
    fun explain(result: KinAiCloud.Result.Error) {
        result.quota?.let { quota = it; now = Instant.now() }
        val hint = when (result.code) {
            "CLOUD_NOT_CONFIGURED" -> "当前版本未配置云建议接口；本地问答仍可使用。"
            "NETWORK_ERROR", "SERVICE_UNAVAILABLE" -> "云服务暂不可达；你仍可在本地预览问答。参数未更改。"
            "NOT_FOUND", "GUEST_UNAVAILABLE" -> "免登录云建议暂未开放；现在可使用本地问答。"
            "QUOTA_EXHAUSTED" -> "本次安装的今日额度已用完，北京时间 00:00 重置。"
            "QUOTA_RESERVED", "REQUEST_IN_PROGRESS" -> "有建议正在生成，请稍后重试。"
            "RESERVATION_EXPIRED" -> "上次请求已过期，可重新生成建议。参数未修改。"
            "AI_UNAVAILABLE", "AI_BUSY", "AI_UPSTREAM_FAILED", "AI_INVALID_RESPONSE", "AI_PROVIDER_BILLING", "SERVER_BUSY" ->
                "云端暂未返回可用建议；本地参数未更改。"
            "AI_DAILY_BUDGET" -> "今日共享额度已满，北京时间 00:00 重置。"
            "AI_RATE_LIMITED", "GUEST_RATE_LIMITED" -> "请求过于频繁，请稍后再试。"
            "GUEST_NETWORK_QUOTA", "NETWORK_QUOTA_EXHAUSTED" -> "当前网络的今日建议额度已用完。"
            "INSTALLATION_STORAGE" -> "无法保存本机匿名标识，未发起云建议。"
            "INVALID_TUNING_GOAL" -> "提示词格式不受支持，请修正后再试。参数未修改。"
            "BAD_RESPONSE" -> "云端响应未通过校验，参数未修改。"
            else -> "未能生成建议，可改用本地问答。参数未修改。"
        }
        val wait = result.retryAfterSeconds?.takeIf { it < 300 }
        notice(hint + (wait?.let { " 可在 ${it} 秒后重试。" } ?: ""), true)
    }

    fun validate(snapshot: KinAiTuning.Snapshot?): Boolean {
        val text = when {
            snapshot == null -> "无法读取配置，请检查 Root 与 Kin 模块。"
            snapshot.mode != "auto" -> "请先开启智能调度。未改当前档位。"
            !snapshot.supported -> "请先启用配套新版 Kin 模块；旧模块不支持学习进度与扩展偏移。"
            !snapshot.fresh -> "守护没有新鲜的亮屏智能状态；等状态恢复再试。"
            else -> return true
        }
        notice(text, true)
        return false
    }

    fun startSurvey() {
        if (loading) return
        if (!unlocked) { onNeedPro(); return }
        scope.launch {
            loading = true; action = language.pick("正在读取当前配置", "等一下，我在读当前配置…")
            try {
                val s = KinAiTuning.readSnapshot()
                if (validate(s)) surveyBase = s
            } finally { loading = false; action = "" }
        }
    }

    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openSurvey, loading, unlocked) {
        if (openSurvey && !opened && !loading && unlocked) { opened = true; startSurvey() }
    }

    fun generate(useCloud: Boolean) {
        if (useCloud && !KinAiCloud.isConfigured) {
            explain(KinAiCloud.Result.Error("CLOUD_NOT_CONFIGURED")); return
        }
        if (loading || (useCloud && quota?.takeIf { it.isCurrent() }?.remaining == 0 && pending == null)) return
        if (!unlocked) { onNeedPro(); return }
        val goal = if (useCloud) KinAiPrompts.effective(prompt) else null
        if (useCloud && goal == null) { notice("提示词超长或含不支持的字符。", true); return }
        val preference = if (useCloud) KinAiPrompts.preference(prompt) else "balanced"
        scope.launch {
            loading = true; action = language.pick("正在读取设备状态", "我在读设备状态呢…"); preview = null; notice("")
            try {
                val snapshot = KinAiTuning.readSnapshot()
                if (!validate(snapshot) || snapshot == null) return@launch
                if (!useCloud) {
                    if (survey == null) return@launch
                    preview = KinAiTuning.preview(snapshot, survey)
                    notice(language.pick("问答预览已生成，尚未写入。", "问答预览好啦，还没写入。"))
                    return@launch
                }
                if (!KinAiCurrentConfig.matchesLoaded(snapshot.values, snapshot.runtime)) {
                    notice("守护尚未确认加载当前参数，未发送请求。刷新后重试。", true)
                    return@launch
                }
                val key = KinAiGuestProtocol.retryKey(snapshot.raw, snapshot.mode, snapshot.version, preference, surveyJson, goal)
                val cached = pending?.takeIf { it.key == key }
                // If the quota is exhausted, only a retry of the exact previous request is useful.
                if (cached == null && quota?.takeIf { it.isCurrent() }?.remaining == 0) {
                    pending = null
                    notice("本次安装的今日额度已用完，北京时间 00:00 重置。", true)
                    return@launch
                }
                val request = cached?.request ?: KinAiTuning.makeRequest(snapshot, preference, UUID.randomUUID().toString(), survey, goal)
                pending = PendingAdvice(request, key)
                action = language.pick("正在请求云端建议", "等一下，云端建议正在请求中…")
                when (val result = KinAiCloud.tune(context, request, snapshot.values)) {
                    is KinAiCloud.Result.Ok -> {
                        quota = result.value.quota; now = Instant.now()
                        val advice = KinAiPolicy.parseRecommendation(result.value.response, snapshot.values)
                        pending = null
                        if (advice == null) notice("建议未通过 Kin 参数校验，未修改。", true)
                        else {
                            preview = KinAiTuning.preview(snapshot, survey, advice)
                            notice(language.pick("已合并建议，先预览再确认；尚未改动参数。",
                                "建议合好啦。先看预览再确认，参数还没动。"))
                        }
                    }
                    is KinAiCloud.Result.Error -> {
                        explain(result)
                        if (result.code !in setOf("NETWORK_ERROR", "REQUEST_IN_PROGRESS", "BAD_RESPONSE",
                                "SERVICE_UNAVAILABLE", "QUOTA_RESERVED", "AI_BUSY", "SERVER_BUSY")) pending = null
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { notice("本机读取或解析失败，参数未更改。", true) }
            finally { loading = false; action = "" }
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(kinText("AI 调节", "K2娘的 AI 调节"), Modifier.semantics { heading() }) },
                navigationIcon = { IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回功能页")
                } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent,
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
            KinAiCurrentConfigCard(currentConfig, configRefreshing, !loading && !configRefreshing) {
                configRefreshing = true
                refreshRevision++
            }
            TonalCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    KinAiPromptEditor(prompt, { draft ->
                        // Only content that changes the normalized request invalidates a retry.
                        if (KinAiPrompts.effective(draft) != KinAiPrompts.effective(prompt)) {
                            pending = null
                            preview = null
                            notice("")
                        }
                        prompt = draft
                    }, enabled = !loading)
                    visibleQuota?.let { q ->
                        Text("今日剩余 ${q.remaining} / ${q.limit} 次 · 免登录",
                            style = MaterialTheme.typography.bodySmall)
                        if (q.remaining == 0) Text("${formatReset(q.resetAt)}（北京时间）重置。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Button(onClick = { generate(true) }, enabled = KinAiCloud.isConfigured && !loading && KinAiPrompts.effective(prompt) != null &&
                        (visibleQuota?.remaining != 0 || pending != null),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("AI 调节") }
                    Text(if (!KinAiCloud.isConfigured) "当前版本未配置云建议接口；本地问答仍可使用。"
                         else if (pending == null) kinText(
                            "免登录 · 点按钮才发送提示词和必要的设备读数。建议先预览，确认才修改。",
                            "不用登录。点了才发提示词和必要的设备读数。先预览，确认了才改哦。",
                        ) else "再次点「AI 调节」会重试同一请求，不重复扣有效次数。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (loading) Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(action, style = MaterialTheme.typography.bodySmall)
                    }
                    if (message.isNotBlank()) Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                }
            }
            preview?.let { shown ->
                TonalCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("统一预览 · 未应用", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                        shown.summary?.let { Text(it) }
                        shown.changes.forEach { c -> Text("${c.label}：${c.from} → ${c.to}",
                            style = MaterialTheme.typography.bodyMedium) }
                        if (shown.hasNightSeed) Text("同时提交你确认的作息纠正。")
                        shown.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (shown.changes.isNotEmpty() || shown.hasNightSeed)
                            Button(onClick = { confirmApply = true }, enabled = !loading,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("检查并应用") }
                        else Text("没有需要写入的参数。")
                    }
                }
            }
            TonalCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("问答调优", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    Text(if (survey == null) "可独立预览本地问答，不扣云端额度。"
                         else "已完成问答。可只预览问答，也可结合本次 AI 建议。")
                    OutlinedButton(onClick = ::startSurvey, enabled = !loading,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(if (survey == null) "开始问答" else "重新回答")
                    }
                    if (survey != null) OutlinedButton(onClick = { generate(false) }, enabled = !loading,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("仅预览问答") }
                }
            }
        }
    }
    surveyBase?.let { base ->
        val live = SmartLiveStatus.parse(base.runtime)
        val cfg = AutoModeCfg.parse(base.raw)
        SurveySheet(live = live, autoCfg = cfg, editing = SmartPolicyCfg.parse(base.raw).states,
            hwMaxL = base.ctx.hwMaxL, hwMaxB = base.ctx.hwMaxB, applying = loading,
            supportsLearningProgress = base.supported,
            onDismiss = { surveyBase = null }, onDone = { answer ->
                surveyJson = answer.toJson(); preview = null; pending = null; surveyBase = null
                notice("问答草稿已就绪。请选择本地预览或 AI 联合预览。")
            })
    }
    val selected = preview
    if (confirmApply && selected != null) AlertDialog(
        onDismissRequest = { if (!loading) confirmApply = false },
        title = { Text("确认应用参数？") },
        text = { Text("仅应用已预览的变更；若配置、模块或智能档已变化，将拒绝写入。") },
        confirmButton = {
            TextButton(enabled = !loading, onClick = {
                confirmApply = false
                scope.launch {
                    loading = true; action = "正在核对并保存"; notice("")
                    try {
                        val result = KinAiTuning.apply(context, selected) { unlocked }
                        notice(result.message, !result.ok)
                        preview = null
                        pending = null
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { notice("保存未确认，请手动核对设置；不要重复应用旧建议。", true); preview = null }
                    finally { loading = false; action = "" }
                }
            }) { Text("确认应用") }
        },
        dismissButton = { TextButton(enabled = !loading, onClick = { confirmApply = false }) { Text("取消") } },
    )
}


private fun formatReset(resetAt: OffsetDateTime): String = runCatching {
    resetAt.format(DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.CHINA))
}.getOrDefault("以服务端为准")

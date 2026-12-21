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
import com.ktwo.cts.data.KinAiOpenAi
import com.ktwo.cts.data.KinAiProviderConfig
import com.ktwo.cts.data.KinAiCurrentConfig
import com.ktwo.cts.data.KinAiPrompts
import com.ktwo.cts.data.KinAiGuestProtocol
import com.ktwo.cts.data.KinAiTuning
import com.ktwo.cts.data.KinAiPolicy
import com.ktwo.cts.data.KinAiStrategy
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
    var providerSaved by remember { mutableStateOf(KinAiProviderConfig.load(context)) }
    var customSelected by rememberSaveable { mutableStateOf(providerSaved.useCustom) }
    var editProvider by remember { mutableStateOf(false) }
    val customConfigured = providerSaved.isConfigured && KinAiOpenAi.isConfigured(context)
    val activeCloudConfigured = if (customSelected) customConfigured else KinAiCloud.isConfigured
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
    var targetId by rememberSaveable { mutableStateOf("") }
    val target = KinAiStrategy.targets.firstOrNull { "${it.kind}/${it.id}" == targetId }
    var undo by remember { mutableStateOf<KinAiTuning.Undo?>(null) }
    var confirmUndo by remember { mutableStateOf(false) }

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
            "INVALID_TUNE_REQUEST", "INVALID_STRATEGY" -> if (target != null)
                "云端暂不支持此策略或请求未通过校验。可用本地预览；未自动重试。" else "建议请求未被接受，参数未修改。"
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

    fun generate(useCloud: Boolean, direction: Int = 0) {
        if (useCloud && !activeCloudConfigured) {
            if (customSelected) notice("请先完成自定义 API 配置。", true)
            else explain(KinAiCloud.Result.Error("CLOUD_NOT_CONFIGURED"))
            return
        }
        if (loading || (useCloud && !customSelected && quota?.takeIf { it.isCurrent() }?.remaining == 0 && pending == null)) return
        if (!unlocked) { onNeedPro(); return }
        val goal = if (useCloud) KinAiPrompts.effective(prompt) else null
        if (useCloud && goal == null) { notice("提示词超长或含不支持的字符。", true); return }
        val preference = if (useCloud) KinAiPrompts.preference(prompt) else "balanced"
        scope.launch {
            loading = true; action = language.pick("正在读取设备状态", "我在读设备状态呢…"); preview = null; notice("")
            try {
                val snapshot = KinAiTuning.readSnapshot()
                if (!validate(snapshot) || snapshot == null) return@launch
                val input = if (target == null) null else try {
                    KinAiTuning.strategyInput(snapshot, target)
                } catch (e: IllegalArgumentException) {
                    notice(e.message ?: "暂时无法读取所选目标。", true); return@launch
                }
                if (!useCloud && input != null) {
                    preview = KinAiTuning.localPreview(snapshot, input, direction)
                    notice("本地预览已生成。未请求云端，也未应用。")
                    return@launch
                }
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
                val key = KinAiGuestProtocol.retryKey(snapshot.raw, snapshot.mode, snapshot.version, preference,
                    surveyJson.takeIf { input == null }, goal, input?.wire)
                val cached = pending?.takeIf { it.key == key }
                if (cached == null && pending != null) {
                    pending = null
                    notice("配置或目标已变，旧请求不能重用。请确认后再发起新请求。", true)
                    return@launch
                }
                // If the quota is exhausted, only a retry of the exact previous request is useful.
                if (cached == null && quota?.takeIf { it.isCurrent() }?.remaining == 0) {
                    pending = null
                    notice("本次安装的今日额度已用完，北京时间 00:00 重置。", true)
                    return@launch
                }
                val request = cached?.request ?: KinAiTuning.makeRequest(snapshot, preference, UUID.randomUUID().toString(),
                    survey.takeIf { input == null }, goal, input)
                pending = PendingAdvice(request, key)
                action = if (customSelected) "正在请求自定义 AI 后端" else language.pick("正在请求云端建议", "等一下，云端建议正在请求中…")
                if (customSelected) {
                    when (val result = KinAiOpenAi.tune(context, request, snapshot.values, input)) {
                        is KinAiOpenAi.Result.Ok -> {
                            pending = null
                            val response = result.value.response
                            if (input != null) {
                                val advice = KinAiStrategy.parse(response, input)
                                if (advice == null) notice("自定义后端的上限建议未通过校验，未修改。", true)
                                else { preview = KinAiTuning.strategyPreview(snapshot, input, advice); notice("已核对本机频点，请检查下方预览。尚未应用。") }
                            } else {
                                val advice = KinAiPolicy.parseRecommendation(response, snapshot.values)
                                if (advice == null) notice("自定义后端建议未通过 Kin 参数校验，未修改。", true)
                                else { preview = KinAiTuning.preview(snapshot, survey, advice); notice("已合并自定义后端建议，先预览再确认；尚未改动参数。") }
                            }
                        }
                        is KinAiOpenAi.Result.Error -> {
                            val text = when (result.code) {
                                "CUSTOM_UNAUTHORIZED" -> "自定义 API Key 无效或无权限。"
                                "CUSTOM_RATE_LIMITED" -> "自定义后端限流，请稍后重试。"
                                "CUSTOM_NETWORK_ERROR", "CUSTOM_SERVICE_UNAVAILABLE" -> "自定义 AI 后端暂不可达，参数未更改。"
                                else -> "自定义后端响应未通过校验，参数未更改。"
                            }
                            notice(text, true)
                            if (result.code !in setOf("CUSTOM_NETWORK_ERROR", "CUSTOM_SERVICE_UNAVAILABLE")) pending = null
                        }
                    }
                } else when (val result = KinAiCloud.tune(context, request, snapshot.values, input)) {
                    is KinAiCloud.Result.Ok -> {
                        quota = result.value.quota; now = Instant.now(); pending = null
                        if (input != null) {
                            val response = KinAiStrategy.parse(result.value.response, input)
                            if (response == null) notice("上限建议未通过校验，未修改。", true)
                            else { preview = KinAiTuning.strategyPreview(snapshot, input, response); notice("已核对本机频点，请检查下方预览。尚未应用。") }
                            return@launch
                        }
                        val advice = KinAiPolicy.parseRecommendation(result.value.response, snapshot.values)
                        if (advice == null) notice("建议未通过 Kin 参数校验，未修改。", true)
                        else { preview = KinAiTuning.preview(snapshot, survey, advice); notice(language.pick("已合并建议，先预览再确认；尚未改动参数。", "建议合好啦。先看预览再确认，参数还没动。")) }
                    }
                    is KinAiCloud.Result.Error -> {
                        explain(result)
                        if (result.code !in setOf("NETWORK_ERROR", "REQUEST_IN_PROGRESS", "BAD_RESPONSE", "SERVICE_UNAVAILABLE", "QUOTA_RESERVED", "AI_BUSY", "SERVER_BUSY")) pending = null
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
            KinAiProviderCard(
                customSelected = customSelected,
                saved = providerSaved,
                enabled = !loading,
                onSelected = { selected ->
                    if (selected != customSelected) {
                        customSelected = selected
                        KinAiProviderConfig.setUseCustom(context, selected)
                        providerSaved = KinAiProviderConfig.load(context)
                        pending = null; preview = null; quota = null; notice("")
                    }
                },
                onEdit = { editProvider = true },
            )
            TonalCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    KinAiTargetPicker(target, !loading) { picked ->
                        targetId = picked?.let { "${it.kind}/${it.id}" }.orEmpty()
                        pending = null; preview = null; confirmApply = false; notice("")
                    }
                    HorizontalDivider()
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
                    Button(onClick = { generate(true) }, enabled = activeCloudConfigured && !loading && KinAiPrompts.effective(prompt) != null &&
                        (customSelected || visibleQuota?.remaining != 0 || pending != null),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("AI 调节") }
                    Text(if (!activeCloudConfigured) if (customSelected) "请先配置自定义 OpenAI 兼容接口；仍可使用本地预览。" else "当前版本未配置云建议接口；仍可使用本地预览。"
                         else if (target != null && pending == null)
                             "点 AI 调节才发送提示词、匿名安装标识、必要读数和所选上限。不带应用列表；确认前不写入。"
                         else if (pending == null) kinText(
                            "免登录 · 点按钮才发送提示词和必要的设备读数。建议先预览，确认才修改。",
                            "不用登录。点了才发提示词和必要的设备读数。先预览，确认了才改哦。",
                        ) else "再次点「AI 调节」会重试同一请求，不重复扣有效次数。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (target != null) {
                        Text("本地预览 · 不联网，不使用提示词和问答", style = MaterialTheme.typography.labelMedium)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for ((step, title) in listOf(-1 to "更省电", 1 to "更流畅")) {
                                OutlinedButton(enabled = !loading, onClick = { generate(false, step) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(title) }
                            }
                        }
                    }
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
            undo?.let {
                OutlinedButton(onClick = { confirmUndo = true }, enabled = !loading,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("撤销上次策略修改 · 仅本页") }
            }
            preview?.let { shown ->
                TonalCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("统一预览 · 未应用", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                        shown.strategy?.let { input ->
                            Text("${aiSections.getValue(input.target.kind)} · ${input.target.label}",
                                style = MaterialTheme.typography.titleSmall)
                        }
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
            if (target == null) TonalCard(Modifier.fillMaxWidth()) {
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
    if (editProvider) KinAiProviderSettingsDialog(
        context = context,
        initial = providerSaved,
        onDismiss = { editProvider = false },
        onSaved = { saved ->
            providerSaved = saved
            customSelected = saved.isConfigured
            KinAiProviderConfig.setUseCustom(context, customSelected)
            providerSaved = KinAiProviderConfig.load(context)
            pending = null
            preview = null
            quota = null
            notice(if (saved.isConfigured) "自定义 AI 后端已保存。API Key 仅保存在本机 Keystore。" else "自定义 AI 后端配置未完成。", !saved.isConfigured)
        },
    )
    val rollback = undo
    if (confirmUndo && rollback != null) AlertDialog(
        onDismissRequest = { confirmUndo = false },
        title = { Text("撤销上次策略修改？") },
        text = { Text("恢复上次写入前的配置。配置或设备状态不再匹配时将拒绝撤销，不覆盖后续修改。学习记录不回退。") },
        confirmButton = {
            TextButton(enabled = !loading, onClick = {
                confirmUndo = false
                scope.launch {
                    loading = true; action = "正在核对并恢复"; preview = null; pending = null
                    try {
                        val result = KinAiTuning.undo(context, rollback) { unlocked }
                        notice(result.message, !result.ok)
                        if (result.ok) undo = null
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { notice("恢复未确认，请重新核对配置。", true) }
                    finally { loading = false; action = "" }
                }
            }) { Text("确认撤销") }
        },
        dismissButton = { TextButton(onClick = { confirmUndo = false }) { Text("取消") } },
    )
    val selected = preview
    if (confirmApply && selected != null) AlertDialog(
        onDismissRequest = { if (!loading) confirmApply = false },
        title = { Text("确认应用参数？") },
        text = {
            val input = selected.strategy
            Text(if (input == null) "仅应用已预览的变更；若配置、模块或智能档已变化，将拒绝写入。"
                else "仅保存${aiSections.getValue(input.target.kind)} · ${input.target.label}的 ${selected.changes.size} 项上限。" +
                    "不会切换运行档。下一次修改或离开本页后无法在这里撤销。")
        },
        confirmButton = {
            TextButton(enabled = !loading, onClick = {
                confirmApply = false
                scope.launch {
                    loading = true; action = "正在核对并保存"; notice("")
                    try {
                        val result = KinAiTuning.apply(context, selected) { unlocked }
                        if (result.ok) undo = result.undo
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

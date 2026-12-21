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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ktwo.cts.data.KinAiOpenAi
import com.ktwo.cts.data.KinAiProviderConfig
import com.ktwo.cts.data.KinAiCurrentConfig
import com.ktwo.cts.data.KinAiPrompts
import com.ktwo.cts.data.KinAiTuning
import com.ktwo.cts.data.KinAiStrategy
import com.ktwo.cts.data.AutoModeCfg
import com.ktwo.cts.data.SmartPolicyCfg
import com.ktwo.cts.data.SurveyAnswers
import com.ktwo.cts.data.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.util.UUID

/** Cloud recommendations never write the daemon. The only write is the explicit confirmed adapter call. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KinAiScreen(onBack: () -> Unit, onNeedPro: () -> Unit = {}, openSurvey: Boolean = false) {
    val context = LocalContext.current
    val language = LocalKinLanguage.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf("") }
    var providerSaved by remember { mutableStateOf<KinAiProviderConfig.Saved?>(null) }
    var editProvider by remember { mutableStateOf(false) }
    var readFailed by remember { mutableStateOf(false) }
    LaunchedEffect(context) {
        providerSaved = try { KinAiProviderConfig.load(context) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { readFailed = true; KinAiProviderConfig.Saved() }
    }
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
    var surveyJson by rememberSaveable { mutableStateOf<String?>(null) }
    val survey = remember(surveyJson) { surveyJson?.let { SurveyAnswers.parse(it) } }
    var surveyBase by remember { mutableStateOf<KinAiTuning.Snapshot?>(null) }
    val unlocked by Prefs.proUnlockedFlow(context).collectAsState(initial = false)
    var confirmApply by remember { mutableStateOf(false) }
    var targetId by rememberSaveable { mutableStateOf("") }
    val target = KinAiStrategy.targets.firstOrNull { "${it.kind}/${it.id}" == targetId }
    var undo by remember { mutableStateOf<KinAiTuning.Undo?>(null) }
    var confirmUndo by remember { mutableStateOf(false) }

    var providerStatus by remember { mutableStateOf("") }
    fun notice(text: String, isError: Boolean = false) {
        providerStatus = ""; message = text; error = isError
    }
    fun testProvider() {
        val saved = providerSaved?.takeIf { it.isConfigured } ?: return
        if (loading) return
        loading = true; preview = null; confirmApply = false
        action = "正在测试连接"; notice(""); providerStatus = action
        scope.launch {
            try {
                when (val result = KinAiOpenAi.test(context.applicationContext, saved)) {
                    is KinAiOpenAi.Result.Error -> { providerStatus = result.hint; error = true }
                    else -> providerStatus = "连接成功，模型返回了有效建议。未应用任何参数。"
                }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { providerStatus = "连接测试失败，请检查配置。"; error = true }
              finally { loading = false; action = "" }
        }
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
        if (loading) return
        val provider = providerSaved
        if (useCloud && provider?.isConfigured != true) {
            notice("请先配置 AI 后端。", true); return
        }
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
                val request = KinAiTuning.makeRequest(snapshot, preference, UUID.randomUUID().toString(),
                    survey.takeIf { input == null }, goal, input)
                if (!unlocked) { notice("请先激活智能版。", true); return@launch }
                action = "正在请求自定义 AI 后端"
                when (val result = KinAiOpenAi.tune(context.applicationContext, requireNotNull(provider),
                        request, snapshot.values, input)) {
                    is KinAiOpenAi.Result.Learning -> {
                        preview = KinAiTuning.preview(snapshot, survey, result.plan)
                        notice("建议已生成，请核对下方预览。尚未应用。")
                    }
                    is KinAiOpenAi.Result.Strategy -> {
                        preview = KinAiTuning.strategyPreview(snapshot, requireNotNull(input), result.advice)
                        notice("已核对本机频点，请检查下方预览。尚未应用。")
                    }
                    is KinAiOpenAi.Result.Error -> notice(result.hint + " 参数未更改。", true)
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
            KinAiProviderCard(providerSaved, !loading, onEdit = { editProvider = true }, onTest = ::testProvider)
            if (providerStatus.isNotEmpty()) Text(providerStatus,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            if (readFailed) Text("无法读取原配置，请在配置页清除后重新填写。", color = MaterialTheme.colorScheme.error)
            TonalCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    KinAiTargetPicker(target, !loading) { picked ->
                        targetId = picked?.let { "${it.kind}/${it.id}" }.orEmpty()
                        preview = null; confirmApply = false; notice("")
                    }
                    HorizontalDivider()
                    KinAiPromptEditor(prompt, { draft ->
                        // Whitespace-only edits do not invalidate a matching preview.
                        if (KinAiPrompts.effective(draft) != KinAiPrompts.effective(prompt)) {
                            preview = null
                            notice("")
                        }
                        prompt = draft
                    }, enabled = !loading)
                    Button(onClick = { generate(true) }, enabled = providerSaved?.isConfigured == true &&
                        !loading && KinAiPrompts.effective(prompt) != null,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("AI 调节") }
                    Text("点击后向所填服务商发送提示词、必要的负载和温电读数、当前参数及所选上限或问答摘要。" +
                        "不发送应用列表和安装标识。每次请求可能计费，确认前不写入。",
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
                    Text(if (survey == null) "可独立预览本地问答，不联网。"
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
                surveyJson = answer.toJson(); preview = null; surveyBase = null
                notice("问答草稿已就绪。请选择本地预览或 AI 联合预览。")
            })
    }
    if (editProvider) providerSaved?.let { saved ->
        KinAiProviderSettingsDialog(saved, readFailed, onDismiss = { editProvider = false }) { next ->
            editProvider = false; readFailed = false; providerSaved = next
            preview = null; confirmApply = false
            notice(if (next.isConfigured) "配置已保存，可测试连接。" else "自定义 API 配置已清除。")
        }
    }
    val rollback = undo
    if (confirmUndo && rollback != null) AlertDialog(
        onDismissRequest = { confirmUndo = false },
        title = { Text("撤销上次策略修改？") },
        text = { Text("恢复上次写入前的配置。配置或设备状态不再匹配时将拒绝撤销，不覆盖后续修改。学习记录不回退。") },
        confirmButton = {
            TextButton(enabled = !loading, onClick = {
                confirmUndo = false
                scope.launch {
                    loading = true; action = "正在核对并恢复"; preview = null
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
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { notice("保存未确认，请手动核对设置；不要重复应用旧建议。", true); preview = null }
                    finally { loading = false; action = "" }
                }
            }) { Text("确认应用") }
        },
        dismissButton = { TextButton(enabled = !loading, onClick = { confirmApply = false }) { Text("取消") } },
    )
}

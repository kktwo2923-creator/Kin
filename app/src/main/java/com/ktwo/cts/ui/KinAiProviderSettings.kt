package com.ktwo.cts.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.ktwo.cts.data.KinAiProviderConfig
import com.ktwo.cts.data.KinAiOpenAi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun KinAiProviderCard(
    saved: KinAiProviderConfig.Saved?, enabled: Boolean, onEdit: () -> Unit, onTest: () -> Unit,
) {
    TonalCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("AI 后端", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onEdit, enabled = enabled && saved != null) {
                    Text(if (saved?.isConfigured == true) "修改配置" else "配置 API")
                }
            }
            when {
                saved == null -> Text("正在读取本机配置…")
                !saved.isConfigured -> Text("填写 OpenAI 兼容的 HTTP/HTTPS API 地址；模型可从接口自动刷新。未配置时仍可本地预览。",
                    style = MaterialTheme.typography.bodyMedium)
                else -> {
                    Text(saved.model, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(saved.endpoint?.authority.orEmpty() + " · Key 已加密保存", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = onTest, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                        Text("测试连接")
                    }
                    Text("测试仅发送一份模拟参数，不读取调节目标，不应用设置。服务商可能计费。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KinAiProviderSettingsDialog(initial: KinAiProviderConfig.Saved, readFailed: Boolean, onDismiss: () -> Unit,
                                         onSaved: (KinAiProviderConfig.Saved) -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(initial.baseUrl) }
    var model by remember { mutableStateOf(initial.model) }
    var apiKey by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    val endpoint = KinAiProviderConfig.chatEndpoint(url.trim())?.toExternalForm()
    val reusable = initial.isConfigured && endpoint == initial.endpoint?.toExternalForm()
    fun submit(clear: Boolean) {
        if (busy) return
        val base = url.trim()
        val id = model.trim()
        val key = apiKey.trim(' ')
        if (!clear) KinAiProviderConfig.problem(initial, base, id, key)?.let { error = it; return }
        busy = true
        scope.launch {
            try {
                val saved = if (clear) KinAiProviderConfig.clear(context)
                    else KinAiProviderConfig.save(context, initial, base, id, key)
                apiKey = ""
                onSaved(saved)
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (_: Exception) {
                error = if (clear) "未能确认清除，请重新打开页面检查。"
                    else "保存失败，请重新输入 Key 或清除后再试。"
            } finally { busy = false }
        }
    }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (clearing) "清除 AI 后端？" else "配置 AI 后端") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (clearing) Text("将移除本机的地址、模型和 API Key。不会撤销已应用的调节。")
                else {
                    Text("OpenAI 兼容 · Chat Completions", style = MaterialTheme.typography.labelLarge)
                    var models by remember { mutableStateOf<List<String>>(emptyList()) }
                    var modelStatus by remember { mutableStateOf("") }
                    var search by remember { mutableStateOf("") }
                    OutlinedTextField(url, { next ->
                        if (KinAiProviderConfig.chatEndpoint(next.trim())?.toExternalForm() != endpoint) {
                            apiKey = ""; model = ""; models = emptyList(); modelStatus = ""; search = ""
                        }
                        url = next; error = ""
                    }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("API 地址") }, placeholder = { Text("http://192.168.1.2:8080/v1 或 https://api.example.com/v1") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    Text(endpoint?.let { "请求地址：$it" } ?: "可填 HTTP 或 HTTPS 基础地址或完整接口地址。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (endpoint?.startsWith("http://") == true) Text(
                        "HTTP 不加密，API Key、提示词和调节数据可能被截获。仅在可信网络使用。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                        OutlinedTextField(apiKey, {
                            apiKey = it; error = ""; models = emptyList(); search = ""; modelStatus = ""
                        }, Modifier.fillMaxWidth(), enabled = !busy,
                            label = { Text(if (reusable) "API Key（留空保留）" else "API Key") },
                            singleLine = true, visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    }
                    Text("本机加密保存，更换地址需重填。刷新时只向该服务商请求模型列表，不发送设备参数。",
                        style = MaterialTheme.typography.bodySmall)
                    fun refreshModels() {
                        if (busy) return
                        val base = url.trim()
                        val key = apiKey.trim(' ')
                        if (KinAiProviderConfig.chatEndpoint(base) == null) {
                            modelStatus = "先填写有效的 HTTP/HTTPS 地址。"; return
                        }
                        if (key.isEmpty() && !reusable) {
                            modelStatus = "先填写 API Key，再刷新模型列表。"; return
                        }
                        busy = true; modelStatus = "正在读取模型列表…"
                        scope.launch {
                            try {
                                val provisional = KinAiProviderConfig.Saved(base, model, initial.revision)
                                val result = if (key.isNotEmpty()) {
                                    // 未保存的 Key 不能直接交给 keyFor；临时接口仅用于列表请求。
                                    KinAiOpenAi.listModelsWithKey(provisional, key)
                                } else KinAiOpenAi.listModels(context, initial)
                                models = result.ids; search = ""; error = ""
                                if (model.isBlank() && models.isNotEmpty()) model = models.first()
                                modelStatus = result.warning ?: if (model !in models)
                                    "现用模型不在列表中，暂未替换。请从下方重新选择。"
                                else "已刷新 ${models.size} 个模型，点击即可选择。"
                            } catch (cancelled: CancellationException) { throw cancelled }
                              catch (_: Exception) { modelStatus = "模型列表刷新失败。" }
                            finally { busy = false }
                        }
                    }
                    FilledTonalButton(enabled = !busy, onClick = ::refreshModels,
                        modifier = Modifier.fillMaxWidth()) { Text("刷新模型列表") }
                    if (modelStatus.isNotBlank()) Text(modelStatus, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(model, { model = it; error = "" }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("当前模型") }, placeholder = { Text("刷新后点选，也可手动填写") }, singleLine = true)
                    if (models.isNotEmpty()) {
                        if (models.size > 8) OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(),
                            enabled = !busy, singleLine = true, label = { Text("搜索模型") })
                        val matches = remember(models, search) { models.filter { it.contains(search.trim(), ignoreCase = true) } }
                        if (matches.isEmpty()) Text("没有匹配的模型")
                        if (matches.size > 64) Text("共 ${matches.size} 项，显示前 64 项。搜索可查找其余模型。",
                            style = MaterialTheme.typography.bodySmall)
                        matches.take(64).forEach { id ->
                            OutlinedButton(enabled = !busy, onClick = { model = id; error = "" },
                                modifier = Modifier.fillMaxWidth()) {
                                Text(if (model == id) "✓ $id" else id, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (initial.isConfigured || readFailed) TextButton(enabled = !busy, onClick = { clearing = true; error = "" }) {
                        Text("清除配置", color = MaterialTheme.colorScheme.error)
                    }
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = { submit(clearing) }) {
                Text(if (busy) "处理中…" else if (clearing) "确认清除" else "保存")
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = {
                if (clearing) { clearing = false; error = "" } else onDismiss()
            }) { Text("取消") }
        },
    )
}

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
                    OutlinedTextField(url, { url = it; error = "" }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("API 地址") }, placeholder = { Text("http://192.168.1.2:8080/v1 或 https://api.example.com/v1") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    Text(endpoint?.let { "请求地址：$it" } ?: "可填 HTTP 或 HTTPS 基础地址或完整接口地址。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    var models by remember { mutableStateOf<List<String>>(emptyList()) }
                    var modelStatus by remember { mutableStateOf("") }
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
                                models = result.ids
                                modelStatus = result.warning ?: "已刷新 ${result.ids.size} 个模型。"
                                if (result.ids.isNotEmpty() && model !in result.ids) model = result.ids.first()
                            } catch (cancelled: CancellationException) { throw cancelled }
                              catch (_: Exception) { modelStatus = "模型列表刷新失败。" }
                            finally { busy = false }
                        }
                    }
                    OutlinedTextField(model, { model = it; error = "" }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("模型 ID") }, placeholder = { Text("先刷新模型列表，或手动填写") }, singleLine = true)
                    if (models.isNotEmpty()) {
                        Text("已发现模型：", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        models.forEach { id ->
                            OutlinedButton(enabled = !busy, onClick = { model = id; error = "" },
                                modifier = Modifier.fillMaxWidth()) { Text(id, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    TextButton(enabled = !busy, onClick = ::refreshModels) { Text("刷新模型列表") }
                    if (modelStatus.isNotBlank()) Text(modelStatus, style = MaterialTheme.typography.bodySmall,
                        color = if (modelStatus.contains("失败") || modelStatus.contains("先")) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant)
                    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                        OutlinedTextField(apiKey, { apiKey = it; error = "" }, Modifier.fillMaxWidth(), enabled = !busy,
                            label = { Text(if (reusable) "API Key（留空保留）" else "API Key") },
                            singleLine = true, visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    }
                    Text("Key 由 Android Keystore 加密保存在本机。更换请求地址需重填。保存不联网；测试或调节时，Key 仅发送到上方服务商。",
                        style = MaterialTheme.typography.bodySmall)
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

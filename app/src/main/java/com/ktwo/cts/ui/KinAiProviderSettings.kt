package com.ktwo.cts.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ktwo.cts.data.KinAiProviderConfig

@Composable
internal fun KinAiProviderCard(
    customSelected: Boolean,
    saved: KinAiProviderConfig.Saved,
    enabled: Boolean,
    onSelected: (Boolean) -> Unit,
    onEdit: () -> Unit,
) {
    TonalCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("AI 后端", style = MaterialTheme.typography.titleMedium)
            Text(
                if (customSelected) {
                    if (saved.isConfigured) "使用自定义 OpenAI 兼容接口 · Key 已安全保存"
                    else "使用自定义 OpenAI 兼容接口 · 尚未完成配置"
                } else if (com.ktwo.cts.data.KinAiCloud.isConfigured) {
                    "使用 Kin 云建议接口 · 免登录"
                } else {
                    "使用 Kin 云建议接口 · 当前构建未配置"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !customSelected,
                    onClick = { if (enabled) onSelected(false) },
                    label = { Text("Kin 云端") },
                    enabled = enabled,
                )
                FilterChip(
                    selected = customSelected,
                    onClick = { if (enabled) onSelected(true) },
                    label = { Text("自定义 API") },
                    enabled = enabled,
                )
            }
            if (customSelected) {
                Text(
                    if (saved.isConfigured) "地址：${saved.baseUrl}\n模型：${saved.model}\nAPI Key：已保存（仅存本机 Keystore）"
                    else "需要填写 HTTPS 地址、模型名称和 API Key。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onEdit, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                    Text("配置自定义 API")
                }
            }
        }
    }
}

@Composable
internal fun KinAiProviderSettingsDialog(
    context: Context,
    initial: KinAiProviderConfig.Saved,
    onDismiss: () -> Unit,
    onSaved: (KinAiProviderConfig.Saved) -> Unit,
) {
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var model by remember { mutableStateOf(initial.model) }
    var apiKey by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义 AI 后端") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "仅支持 HTTPS 的 OpenAI 兼容 /chat/completions 接口。API Key 使用 Android Keystore 加密，留空表示保留已保存的 Key。",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it; error = "" },
                    label = { Text("API 地址") },
                    placeholder = { Text("https://api.example.com/v1") },
                    singleLine = true,
                    enabled = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it; error = "" },
                    label = { Text("模型名称") },
                    placeholder = { Text("gpt-4o-mini") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it; error = "" },
                    label = { Text(if (initial.hasApiKey) "API Key（留空保留）" else "API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(onClick = {
                runCatching {
                    KinAiProviderConfig.save(context, baseUrl, model, apiKey)
                    onSaved(KinAiProviderConfig.load(context))
                    onDismiss()
                }.onFailure { error = it.message ?: "保存失败" }
            }) { Text("保存") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (initial.hasApiKey) TextButton(onClick = {
                    KinAiProviderConfig.clear(context)
                    onSaved(KinAiProviderConfig.load(context))
                    onDismiss()
                }) { Text("清除") }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )
}

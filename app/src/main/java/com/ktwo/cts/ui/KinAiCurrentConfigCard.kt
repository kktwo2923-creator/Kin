package com.ktwo.cts.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ktwo.cts.data.KinAiCurrentConfig
import com.ktwo.cts.data.SmartTuningValues

@Composable
internal fun KinAiCurrentConfigCard(
    reading: KinAiCurrentConfig.Reading?, refreshing: Boolean, canRefresh: Boolean, onRefresh: () -> Unit,
) {
    TonalCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(kinText("当前配置参数", "来看看当前配置"), Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onRefresh, enabled = canRefresh, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("刷新")
                }
            }
            val modeLabel = reading?.modeLabel ?: if (refreshing) {
                kinText("读取本机状态中…", "我还在读本机状态…")
            } else "未确认"
            Text("运行模式：$modeLabel", style = MaterialTheme.typography.bodyLarge)
            reading?.let { data ->
                Text(data.modeNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val shown = data.applied ?: data.configured
                if (shown == null) Text(kinText("暂未读到可调参数。", "唔，暂时没读到可调参数。"),
                    style = MaterialTheme.typography.bodyMedium)
                else {
                    HorizontalDivider()
                    Text(if (data.applied != null) "守护已加载" else "已保存配置 · 尚未确认生效",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Values(shown, data.weight.takeIf { data.applied != null })
                    if (data.configured != null && data.applied != null && data.configured != data.applied) {
                        Text("待生效配置", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Values(data.configured, null)
                    }
                    if (shown.batteryBias > 500L) Text("省电偏移偏高，可能让亮屏上限过低。建议先检查学习参数和充电偏好。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Text(if (data.ready) kinText("选择下方调节范围。每次只改已确认的目标，不切换运行档。",
                             "选好这次想调的目标，先看预览，确认后才改哦。")
                         else "只有在配套模块的亮屏智能档中才能应用 AI 建议。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Values(v: SmartTuningValues, weight: Int?) {
    Text("省电倾向偏移：${v.batteryBias}", style = MaterialTheme.typography.bodyMedium)
    val progress = if (v.learnProgress < 0) weight?.let { "自动（$it / 1000）" } ?: "自动"
                   else "${v.learnProgress} / 1000"
    Text("学习进度：$progress", style = MaterialTheme.typography.bodyMedium)
    val rate = if (v.learnRate == 0) "0（暂停新会话学习）" else "${v.learnRate} / 1000"
    Text("学习速度：$rate", style = MaterialTheme.typography.bodyMedium)
}

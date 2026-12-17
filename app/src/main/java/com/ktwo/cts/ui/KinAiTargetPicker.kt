package com.ktwo.cts.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ktwo.cts.data.KinAiStrategy

internal val aiSections = linkedMapOf("learn" to "学习参数", "state" to "智能策略", "category" to "应用分类", "profile" to "性能配置")

@Composable
internal fun KinAiTargetPicker(target: KinAiStrategy.Target?, enabled: Boolean,
                               onPick: (KinAiStrategy.Target?) -> Unit) {
    val kind = target?.kind ?: "learn"
    var expanded by remember { mutableStateOf(false) }
    val choices = KinAiStrategy.targets.filter { it.kind == kind }
    Text("调节范围", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        aiSections.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (id,label) ->
                    FilterChip(selected = id == kind, onClick = {
                        expanded = false
                        if (id != kind) onPick(KinAiStrategy.targets.firstOrNull { it.kind == id })
                    }, enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 48.dp), label = { Text(label) })
                }
            }
        }
    }
    if (target != null) Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("当前目标：${target.label}", Modifier.weight(1f))
            Text("更换")
        }
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            choices.forEach { option ->
                DropdownMenuItem(text = { Text(if (option == target) "${option.label}（当前）" else option.label) },
                    onClick = { expanded = false; if (option != target) onPick(option) })
            }
        }
    }
    Text(when (kind) {
        "state" -> "只改一个状态的 CPU / GPU 上限，每次最多 5 个百分点。持续高载不提频，游戏由系统接管。"
        "category" -> "只改一个分类的封顶比例，不改变应用归类或关核开关。分类上限无法突破智能策略。"
        "profile" -> "只改一个性能画像的 CPU / GPU 上限，每项最多移动一个可用频点。不切换当前档位。"
        else -> "云端建议调节省电偏移、学习速度和进度。可搭配下方问答，明确回答优先。"
    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

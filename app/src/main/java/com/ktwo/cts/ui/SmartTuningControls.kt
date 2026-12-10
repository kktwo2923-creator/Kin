package com.ktwo.cts.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ktwo.cts.data.SmartTuningValues
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LearnProgressControl(value: Int, effective: Int?, onChange: (Int) -> Unit) {
    val manual = value >= 0
    val suggested = effective?.coerceIn(0, 1000) ?: 500
    Text("学习进度", style = MaterialTheme.typography.titleSmall)
    Text("调高或调低已有学习对策略的影响，不删样本。0 不使用已学差异，1000 使用完整差异。",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !manual, onClick = { onChange(-1) }, label = { Text("跟随自动") })
        FilterChip(selected = manual, onClick = { if (!manual) onChange(suggested) }, label = { Text("手动调整") })
    }
    if (!manual) Text(effective?.let { "自动 · 实际权重 $it / 1000" } ?: "自动 · 由学习状态决定",
        style = MaterialTheme.typography.bodySmall)
    else {
        Text("$value / 1000", style = MaterialTheme.typography.bodyMedium)
        Slider(value = value.toFloat(), onValueChange = { onChange((it / 10f).roundToInt() * 10) }, valueRange = 0f..1000f)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onChange((value-50).coerceAtLeast(0)) }, enabled = value>0,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("降低 50") }
            OutlinedButton(onClick = { onChange((value+50).coerceAtMost(1000)) }, enabled = value<1000,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("升高 50") }
        }
    }
}

@Composable
internal fun BatteryBiasControl(value: Long, onChange: (Long) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("省电倾向偏移", style = MaterialTheme.typography.titleSmall)
        Text("0 为不偏移；越大越偏省电，不设 300 上限。实际频率仍受硬件和温控约束。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = { input = value.toString(); editing = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("$value · 输入数值") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val knob = SmartTuningValues(batteryBias = value)
            TextButton(onClick = { onChange(knob.withBiasDelta(-100)) }, enabled = value>0,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("−100") }
            TextButton(onClick = { onChange(knob.withBiasDelta(100)) }, enabled = value<Long.MAX_VALUE,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("+100") }
        }
    }
    if (editing) {
        val parsed = SmartTuningValues.biasFromText(input)
        AlertDialog(onDismissRequest = { editing=false }, title = { Text("输入省电倾向偏移") }, text = {
            OutlinedTextField(input, { s -> if (s.length<=19 && s.all { it in '0'..'9' }) input=s },
                label = { Text("非负整数") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                isError = input.isNotEmpty() && parsed == null, keyboardOptions = KeyboardOptions(keyboardType=KeyboardType.Number))
        }, confirmButton = {
            TextButton(enabled=parsed!=null, onClick={ parsed?.let(onChange);editing=false }) { Text("确定") }
        }, dismissButton={ TextButton(onClick={editing=false}) { Text("取消") } })
    }
}

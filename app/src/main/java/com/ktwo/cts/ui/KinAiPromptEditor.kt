package com.ktwo.cts.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ktwo.cts.data.KinAiPrompts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

private const val NEW_PRESET = ""
private const val TEXT_LIMIT = "最多 ${KinAiPrompts.MAX_TEXT} 个字符（UTF-8 ${KinAiPrompts.MAX_UTF8} 字节）"
private const val TEXT_ERROR = "$TEXT_LIMIT，不可包含控制字符或不可见格式字符。"

/** Owns only local preset management. The current draft and submission belong to the caller. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KinAiPromptEditor(text: String, onTextChange: (String) -> Unit, enabled: Boolean) {
    val context = LocalContext.current.applicationContext
    val language = LocalKinLanguage.current
    val scope = rememberCoroutineScope()
    var library by remember { mutableStateOf<KinAiPrompts.Library?>(null) }
    var reload by remember { mutableStateOf(0) }
    var loadFailed by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var noticeError by remember { mutableStateOf(false) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var formId by rememberSaveable { mutableStateOf<String?>(null) }
    var formTitle by rememberSaveable { mutableStateOf("") }
    var formText by rememberSaveable { mutableStateOf("") }
    var showFormErrors by rememberSaveable { mutableStateOf(false) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(context, reload) {
        loadFailed = false
        try {
            KinAiPrompts.libraryFlow(context).collect { library = it }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            loadFailed = true
        }
    }

    val activeLibrary = library
    val presets = activeLibrary?.presets.orEmpty()
    val canChange = enabled && !working && !loadFailed && activeLibrary?.readOnly == false
    val normalized = remember(text) { KinAiPrompts.normalize(text) }

    fun closeForm() {
        formId = null
        formTitle = ""
        formText = ""
        showFormErrors = false
    }

    fun editPreset(preset: KinAiPrompts.SavedPreset?) {
        notice = ""
        showFormErrors = false
        formTitle = preset?.title.orEmpty()
        formText = preset?.text ?: text
        formId = preset?.id ?: NEW_PRESET
    }

    fun change(edit: KinAiPrompts.Edit) {
        if (!canChange || working) return
        working = true
        notice = ""
        scope.launch {
            try {
                when (val result = KinAiPrompts.change(context, edit)) {
                    is KinAiPrompts.Result.Updated -> {
                        notice = if (edit is KinAiPrompts.Edit.Delete) {
                            language.pick("已删除本机提示词。", "本机提示词删掉了。")
                        } else {
                            language.pick("已保存到本机。", "存好啦，只存本机。")
                        }
                        noticeError = false
                        if (edit is KinAiPrompts.Edit.Delete) deleteId = null else closeForm()
                    }
                    is KinAiPrompts.Result.Rejected -> {
                        noticeError = true
                        notice = when (result) {
                            KinAiPrompts.Result.Rejected.TITLE -> "请填写有效的标题。"
                            KinAiPrompts.Result.Rejected.TEXT -> "请填写有效的提示词内容。"
                            KinAiPrompts.Result.Rejected.FULL -> "已保存 ${KinAiPrompts.MAX_PRESETS} 条，请先删除一条。"
                            KinAiPrompts.Result.Rejected.MISSING -> "该提示词已不存在。"
                            KinAiPrompts.Result.Rejected.UNREADABLE -> "当前无法修改本机提示词。"
                        }
                        if (result == KinAiPrompts.Result.Rejected.MISSING) {
                            if (edit is KinAiPrompts.Edit.Delete) deleteId = null else closeForm()
                        }
                        reload++
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice = if (edit is KinAiPrompts.Edit.Delete) "删除失败，请重试。" else "保存失败，请重试。"
                noticeError = true
            } finally {
                working = false
            }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PromptHeading(kinText("推荐提示词", "要不要试试这些提示词？"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            KinAiPrompts.builtIns.forEach { preset ->
                PromptAction(preset.title, enabled, { onTextChange(preset.text) })
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            label = { Text("调优提示词") },
            placeholder = { Text(KinAiPrompts.default.title) },
            minLines = 3,
            maxLines = 5,
            isError = normalized == null,
            supportingText = {
                Text(if (normalized == null) TEXT_ERROR else kinText("留空使用日常均衡。点击预设仅填入内容。",
                    "留空就用日常均衡。点预设只填提示词哦。"))
            },
        )

        PromptHeading(kinText("本机提示词", "本机提示词小本本"))
        when {
            loadFailed -> PromptFeedback("读取本机提示词失败。", error = true)
            activeLibrary == null -> PromptFeedback(kinText("正在读取本机提示词…", "等一下，我在翻本机提示词…"))
            activeLibrary.readOnly -> PromptFeedback("本机提示词格式损坏或不受支持，原数据未改动。", error = true)
            else -> {
                PromptFeedback(if (presets.isEmpty()) kinText("还没有本机提示词，可保存当前内容。",
                        "小本本还空着。可以存下当前提示词哦。")
                    else "已保存 ${presets.size} / ${KinAiPrompts.MAX_PRESETS} 条，仅存于本机。")
                if (activeLibrary.skippedRecords) PromptFeedback("已跳过无效或超出上限的记录。", error = true)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (loadFailed) PromptAction("重新读取", enabled && !working, { reload++ })
            PromptAction("新增提示词", canChange && presets.size < KinAiPrompts.MAX_PRESETS && formId == null,
                { editPreset(null) })
            if (presets.isNotEmpty()) {
                PromptAction(if (managing) "完成管理" else "管理预设", enabled && !working && formId == null,
                    { managing = !managing })
            }
        }
        if (presets.size == KinAiPrompts.MAX_PRESETS) PromptFeedback("已达上限，删除一条后可新增。")
        if (working) PromptFeedback("正在更新本机提示词…")
        if (notice.isNotEmpty()) PromptFeedback(notice, noticeError)

        formId?.let { id ->
            val titleError = showFormErrors && KinAiPrompts.normalizeTitle(formTitle) == null
            val bodyError = showFormErrors && KinAiPrompts.normalize(formText).isNullOrEmpty()
            val formPosition = remember { BringIntoViewRequester() }
            LaunchedEffect(id) { formPosition.bringIntoView() }
            PromptHeading(if (id == NEW_PRESET) "新增提示词" else "编辑提示词",
                Modifier.bringIntoViewRequester(formPosition))
            OutlinedTextField(
                value = formTitle,
                onValueChange = { formTitle = it },
                modifier = Modifier.fillMaxWidth(),
                enabled = canChange,
                label = { Text("标题") },
                singleLine = true,
                isError = titleError,
                supportingText = { Text(if (titleError) "请输入单行标题，不超过 ${KinAiPrompts.MAX_TITLE} 个字符，不含控制或格式字符。"
                    else "最多 ${KinAiPrompts.MAX_TITLE} 个字符") },
            )
            OutlinedTextField(
                value = formText,
                onValueChange = { formText = it },
                modifier = Modifier.fillMaxWidth(),
                enabled = canChange,
                label = { Text("提示词内容") },
                minLines = 3,
                maxLines = 5,
                isError = bodyError,
                supportingText = { Text(if (bodyError) "内容不可为空。$TEXT_ERROR" else TEXT_LIMIT) },
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PromptAction("保存到本机", canChange, {
                    showFormErrors = true
                    if (KinAiPrompts.normalizeTitle(formTitle) != null && !KinAiPrompts.normalize(formText).isNullOrEmpty()) {
                        change(KinAiPrompts.Edit.Save(id.takeUnless { it == NEW_PRESET }, formTitle, formText))
                    }
                })
                PromptAction("取消", !working, ::closeForm)
            }
        }

        if (!managing) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                presets.forEach { preset ->
                    key(preset.id) { PromptAction(preset.title, enabled, { onTextChange(preset.text) }) }
                }
            }
        } else {
            presets.forEach { preset ->
                key(preset.id) {
                    Text(preset.title, style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        PromptAction("填入", enabled, { onTextChange(preset.text) }, "填入「${preset.title}」")
                        PromptAction("编辑", canChange && formId == null, { editPreset(preset) }, "编辑「${preset.title}」")
                        PromptAction("删除", canChange && formId == null, { deleteId = preset.id; notice = "" }, "删除「${preset.title}」")
                    }
                }
            }
        }
    }

    val pendingDelete = presets.firstOrNull { it.id == deleteId }
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { if (!working) deleteId = null },
            title = { PromptHeading("删除本机提示词？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("将删除「${pendingDelete.title}」。已经填入的内容不会改变。")
                    if (working) PromptFeedback("正在删除…")
                    if (notice.isNotEmpty() && noticeError) PromptFeedback(notice, error = true)
                }
            },
            confirmButton = {
                TextButton(onClick = { change(KinAiPrompts.Edit.Delete(pendingDelete.id)) }, enabled = canChange,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteId = null }, enabled = !working,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) { Text("取消") }
            },
        )
    }
}

@Composable
private fun PromptHeading(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun PromptFeedback(message: String, error: Boolean = false) {
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun PromptAction(label: String, enabled: Boolean, onClick: () -> Unit, accessibleLabel: String? = null) {
    val target = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = target,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        if (accessibleLabel == null) Text(label)
        else Box(Modifier.clearAndSetSemantics { contentDescription = accessibleLabel }) { Text(label) }
    }
}

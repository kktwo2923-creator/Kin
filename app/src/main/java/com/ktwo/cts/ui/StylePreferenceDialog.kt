package com.ktwo.cts.ui

import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.ktwo.cts.data.Prefs
import com.ktwo.cts.ui.theme.LocalDarkMode
import com.ktwo.cts.ui.theme.LocalSnowTheme
import com.ktwo.cts.ui.theme.UiStyle
import com.ktwo.cts.ui.theme.designColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun StylePreferenceDialog(currentStyle: UiStyle?, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var pendingStyle by remember { mutableStateOf<UiStyle?>(null) }
    var failed by remember { mutableStateOf(false) }
    val saving = pendingStyle != null
    val status = when {
        saving -> "正在保存 ${pendingStyle?.label}…"
        failed -> "当前风格未更改。请重新点选；若仍保存失败，请检查可用存储空间。"
        currentStyle == null -> "正在读取当前风格…"
        else -> null
    }

    AlertDialog(
        onDismissRequest = { if (pendingStyle == null) onDismiss() },
        properties = DialogProperties(dismissOnBackPress = !saving, dismissOnClickOutside = !saving),
        title = { Text("界面风格", Modifier.semantics { heading() }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (status != null) {
                    Text(
                        text = status,
                        modifier = Modifier
                            .background(if (failed) colors.errorContainer else Color.Transparent, MaterialTheme.shapes.small)
                            .padding(if (failed) 8.dp else 0.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (failed) colors.onErrorContainer else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "缩略图为示意，点选后即保存并应用。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                    StyleChoices(currentStyle = currentStyle, enabled = currentStyle != null && !saving) { style ->
                        if (pendingStyle == null && currentStyle != null && style != currentStyle) {
                            pendingStyle = style
                            failed = false
                            scope.launch {
                                try {
                                    Prefs.setUiStyle(context, style.key)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Log.w("KinUiStyle", "Unable to save interface style", e)
                                    failed = true
                                } finally {
                                    pendingStyle = null
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !saving, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("完成")
            }
        },
    )
}

@Composable
private fun StyleChoices(currentStyle: UiStyle?, enabled: Boolean, onSelect: (UiStyle) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 大字体时自动给选项整行宽度，说明不设行数上限。
        val columns = if (maxWidth >= 248.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 2 else 1
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            UiStyle.entries.chunked(columns).forEach { styles ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    styles.forEach { style ->
                        StyleOption(
                            style = style,
                            selected = style == currentStyle,
                            enabled = enabled,
                            onClick = { onSelect(style) },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StyleOption(style: UiStyle, selected: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Column(
        modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (selected) colors.surfaceContainerHighest else colors.surfaceContainerLow)
            .border(1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        StyleThumbnail(style)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            RadioButton(selected = selected, onClick = null, enabled = enabled)
            Text(style.label, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
        }
        Text(
            text = when (style) {
                UiStyle.GLASS -> "经典主页，支持液态玻璃悬浮底栏。"
                UiStyle.METRIC -> "指标仪表盘，支持液态玻璃悬浮底栏。"
                UiStyle.MIUIX -> "大标题、圆角分组，使用贴底导航。"
                UiStyle.COUI -> "清晰列表、实色卡片，使用贴底导航。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

/** 示意首页布局和底栏位置；只画矢量几何，不建立真实页面或模糊图层。 */
@Composable
private fun StyleThumbnail(style: UiStyle) {
    val colors = MaterialTheme.colorScheme
    val design = style.designColors(LocalDarkMode.current, LocalSnowTheme.current)
    val accent = design?.accent ?: colors.primary
    val panel = design?.surface ?: colors.surface.copy(alpha = 0.72f)
    val muted = (design?.muted ?: colors.onSurfaceVariant).copy(alpha = 0.42f)
    Canvas(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(8.dp))) {
        fun block(x: Float, y: Float, w: Float, h: Float, color: Color, radius: Int = 3) {
            drawRoundRect(
                color = color,
                topLeft = Offset(x * size.width, y * size.height),
                size = Size(w * size.width, h * size.height),
                cornerRadius = CornerRadius(radius.dp.toPx()),
            )
        }

        if (style.usesGlass) drawRect(Brush.linearGradient(listOf(colors.primaryContainer, colors.secondaryContainer)))
        else drawRect(design?.background ?: colors.background)

        val bigTitle = style == UiStyle.MIUIX
        block(.08f, .12f, if (bigTitle) .45f else .30f, if (bigTitle) .11f else .07f, design?.text ?: colors.onSurface)
        when (style) {
            UiStyle.GLASS -> {
                block(.08f, .29f, .84f, .18f, panel, 5)
                block(.08f, .51f, .84f, .18f, panel, 5)
                block(.15f, .36f, .27f, .04f, accent)
                block(.15f, .58f, .40f, .04f, muted)
            }
            UiStyle.METRIC -> {
                block(.08f, .28f, .40f, .41f, panel, 5)
                block(.52f, .28f, .40f, .41f, panel, 5)
                drawCircle(muted, radius = 7.dp.toPx(), center = Offset(.28f * size.width, .49f * size.height))
                drawCircle(panel.copy(alpha = 1f), radius = 4.dp.toPx(), center = Offset(.28f * size.width, .49f * size.height))
                repeat(3) { i ->
                    val h = .10f + i * .06f
                    block(.60f + i * .09f, .61f - h, .05f, h, accent)
                }
            }
            UiStyle.MIUIX -> {
                block(.08f, .29f, .84f, .21f, panel, 6)
                block(.08f, .54f, .84f, .16f, panel, 6)
                block(.15f, .37f, .27f, .05f, muted)
                block(.73f, .35f, .12f, .09f, accent)
                block(.15f, .60f, .34f, .04f, muted)
            }
            UiStyle.COUI -> {
                block(.08f, .26f, .84f, .44f, panel, 3)
                repeat(3) { i ->
                    val y = .32f + i * .13f
                    block(.14f, y, .05f, .05f, if (i == 0) accent else muted)
                    block(.23f, y, .36f, .04f, muted)
                    if (i < 2) block(.23f, y + .09f, .63f, .015f, colors.outlineVariant, 0)
                }
            }
        }

        if (style.usesGlass) {
            block(.15f, .76f, .70f, .18f, panel, 8)
        } else {
            block(0f, .76f, 1f, .24f, panel, 0)
            block(0f, .76f, 1f, .015f, colors.outlineVariant, 0)
        }
        repeat(4) { i ->
            val x = if (style.usesGlass) .22f + i * .15f else .11f + i * .24f
            block(x, .83f, .06f, .05f, if (i == 0) accent else muted)
        }
    }
}

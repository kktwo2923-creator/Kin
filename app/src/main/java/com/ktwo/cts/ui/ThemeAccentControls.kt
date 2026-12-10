package com.ktwo.cts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.ui.theme.ThemePresets
import com.ktwo.cts.ui.theme.UiStyle
import com.ktwo.cts.ui.theme.designColors
import com.ktwo.cts.ui.theme.resolveAccent
import top.yukonga.miuix.kmp.basic.HsvHueSlider
import top.yukonga.miuix.kmp.basic.HsvSaturationSlider
import top.yukonga.miuix.kmp.basic.HsvValueSlider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import kotlin.math.roundToInt

private val RainbowSweep = Brush.sweepGradient(
    listOf(Color(0xFFFF5F6D), Color(0xFFFFC371), Color(0xFF7CDB8A), Color(0xFF3FC5F0), Color(0xFF8B5CF6), Color(0xFFFF5F6D)),
)

/** 预设色板保留附件的主题色及选中标记。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemeAccentPicker(
    state: KinAppearance,
    style: UiStyle,
    dark: Boolean,
    enabled: Boolean,
    onAccent: (String) -> Unit,
    onCustom: () -> Unit,
) {
    val c = MiuixTheme.colorScheme
    val selectedKey = state.accent.takeIf { key ->
        key == KinAppearance.ACCENT_CUSTOM || ThemePresets.any { it.key == key }
    } ?: KinAppearance.ACCENT_STYLE
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val defaultColor = state.copy(accent = KinAppearance.ACCENT_STYLE).resolveAccent(style)?.seed
            ?: style.designColors(dark, state.visual == "snow")?.accent ?: c.primary
        Text("主题色", color = c.onSurfaceContainer, fontWeight = FontWeight.SemiBold)
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Swatch("跟随风格", defaultColor, selectedKey == KinAppearance.ACCENT_STYLE, enabled) {
                onAccent(KinAppearance.ACCENT_STYLE)
            }
            ThemePresets.forEach { preset ->
                Swatch(preset.label, preset.seed, selectedKey == preset.key, enabled) { onAccent(preset.key) }
            }
            val isCustom = selectedKey == KinAppearance.ACCENT_CUSTOM
            Swatch("自定义", Color(state.customColor).takeIf { isCustom }, isCustom, enabled,
                pickIcon = true, onClick = onCustom)
        }
    }
}

@Composable
private fun Swatch(
    label: String,
    fill: Color?,
    selected: Boolean,
    enabled: Boolean,
    pickIcon: Boolean = false,
    onClick: () -> Unit,
) {
    val c = MiuixTheme.colorScheme
    val mark = if (fill != null && fill.luminance() >= 0.18f) Color.Black else Color.White
    Column(
        Modifier.width(54.dp * LocalDensity.current.fontScale.coerceIn(1f, 2f))
            .heightIn(min = 64.dp).clip(RoundedCornerShape(12.dp))
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.size(38.dp)
                .border(2.dp, if (selected) c.primary else Color.Transparent, CircleShape)
                .padding(4.dp).clip(CircleShape)
                .then(if (fill != null) Modifier.background(fill) else Modifier.background(RainbowSweep))
                .border(1.dp, c.dividerLine, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            when {
                selected -> Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = mark)
                pickIcon -> Icon(Icons.Outlined.Colorize, null, Modifier.size(15.dp), tint = Color.White)
            }
        }
        Text(label, fontSize = 12.sp, textAlign = TextAlign.Center,
            color = c.onSurfaceContainer,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}


private fun hexColor(argb: Int): String = "#%06X".format(argb and 0xFFFFFF)

@Composable
internal fun CustomAccentDialog(show: Boolean, initial: Int, onDismiss: () -> Unit, onApply: (Int) -> Unit) {
    val c = MiuixTheme.colorScheme
    var hex by rememberSaveable(show, initial) { mutableStateOf(hexColor(initial)) }
    var pickedArgb by rememberSaveable(show, initial) { mutableStateOf(initial or 0xFF000000.toInt()) }
    var invalid by rememberSaveable(show, initial) { mutableStateOf(false) }
    val picked = Color(pickedArgb)
    val hsv = remember(pickedArgb) { FloatArray(3).also { android.graphics.Color.colorToHSV(pickedArgb, it) } }
    var hue by remember(show, initial) { mutableFloatStateOf(hsv[0]) }
    var saturation by remember(show, initial) { mutableFloatStateOf(hsv[1]) }
    var brightness by remember(show, initial) { mutableFloatStateOf(hsv[2]) }

    fun pick() {
        pickedArgb = Color.hsv(hue, saturation, brightness).toArgb()
        hex = hexColor(pickedArgb)
        invalid = false
    }
    WindowDialog(show = show, title = "自定义主题色", onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("用取色滑块或输入十六进制色值，应用后用它生成配色。", color = c.onSurfaceVariantSummary)
            Text("色相", fontSize = 13.sp, color = c.onSurfaceVariantSummary)
            HsvHueSlider(currentHue = hue, onHueChanged = { hue = it * 360f; pick() })
            Text("饱和度", fontSize = 13.sp, color = c.onSurfaceVariantSummary)
            HsvSaturationSlider(currentHue = hue, currentSaturation = saturation,
                onSaturationChanged = { saturation = it; pick() })
            Text("明度", fontSize = 13.sp, color = c.onSurfaceVariantSummary)
            HsvValueSlider(currentHue = hue, currentSaturation = saturation, currentValue = brightness,
                onValueChanged = { brightness = it; pick() })
            Box(Modifier.fillMaxWidth().heightIn(min = 28.dp).clip(CircleShape).background(picked)
                .border(1.dp, c.dividerLine, CircleShape))
            val errorMessage = "请输入 6 位十六进制色值，例如 #1F6BFF。"
            TextField(
                value = hex,
                onValueChange = { text ->
                    hex = text
                    invalid = false
                    parseHexColor(text)?.let {
                        pickedArgb = it
                        val edited = FloatArray(3)
                        android.graphics.Color.colorToHSV(it, edited)
                        hue = edited[0]
                        saturation = edited[1]
                        brightness = edited[2]
                    }
                },
                label = "十六进制色值",
                singleLine = true,
                modifier = Modifier.fillMaxWidth().semantics { if (invalid) error(errorMessage) },
            )
            if (invalid) Text(errorMessage, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = c.error)
            ThemeDialogActions("应用", onDismiss) {
                val argb = parseHexColor(hex)
                if (argb != null) onApply(argb) else invalid = true
            }
        }
    }
}

private val RgbHex = Regex("[0-9a-fA-F]{6}")

private fun parseHexColor(text: String): Int? = text.trim().removePrefix("#")
    .takeIf(RgbHex::matches)?.toInt(16)?.or(0xFF000000.toInt())

@Composable
internal fun ThemeDialogActions(action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 190.dp || LocalDensity.current.fontScale > 1.35f) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(text = action, onClick = onConfirm, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp))
                TextButton(text = "取消", onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp))
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(text = "取消", onClick = onDismiss, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                TextButton(text = action, onClick = onConfirm, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
            }
        }
    }
}

private const val CardAlphaTitle = "卡片底色不透明度"

/** Keep the thumb local during a drag; save the current style only when a selection is committed. */
@Composable
internal fun CardAlphaSlider(percent: Int, enabled: Boolean, onCommit: (Int) -> Unit) {
    val c = MiuixTheme.colorScheme
    val min = KinAppearance.MIN_CARD_ALPHA
    val max = KinAppearance.MAX_CARD_ALPHA
    val range = min.toFloat()..max.toFloat()
    var value by remember(percent) { mutableFloatStateOf(percent.toFloat()) }
    var focused by remember { mutableStateOf(false) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    LaunchedEffect(enabled, percent) { if (enabled) value = percent.toFloat() }

    fun commit(target: Float) {
        val rounded = target.roundToInt().coerceIn(min, max)
        if (!enabled) return
        value = rounded.toFloat()
        if (rounded != percent) onCommit(rounded)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(CardAlphaTitle, Modifier.weight(1f), color = c.onSurfaceContainer, fontWeight = FontWeight.SemiBold)
            Text("${value.roundToInt()}%", color = c.onSurfaceContainer, fontWeight = FontWeight.SemiBold)
        }
        Text("只调节液态玻璃卡片的底色，不影响文字和图标。各风格分别保存。", fontSize = 12.sp, color = c.onSurfaceVariantSummary)
        Slider(
            value = value,
            onValueChange = { if (enabled) value = it },
            enabled = enabled,
            valueRange = range,
            onValueChangeFinished = { commit(value) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .onFocusChanged { focused = it.isFocused }
                .onKeyEvent { event ->
                    val step = when (event.key) {
                        Key.DirectionLeft -> if (rtl) 1 else -1
                        Key.DirectionRight -> if (rtl) -1 else 1
                        else -> 0
                    }
                    if (enabled && step != 0 && event.type == KeyEventType.KeyDown) {
                        commit(value + step)
                        true
                    } else false
                }
                .focusable(enabled)
                .then(if (focused) Modifier.border(2.dp, c.primary, RoundedCornerShape(12.dp)) else Modifier)
                .semantics {
                    contentDescription = CardAlphaTitle
                    stateDescription = "${value.roundToInt()}%"
                    progressBarRangeInfo = ProgressBarRangeInfo(value, range)
                    // Miuix 0.9.2's native SetProgress does not call onValueChangeFinished.
                    setProgress { target ->
                        if (enabled) { commit(target); true } else false
                    }
                },
        )
    }
}

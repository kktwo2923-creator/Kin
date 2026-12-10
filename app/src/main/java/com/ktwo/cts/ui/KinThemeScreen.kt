package com.ktwo.cts.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FormatColorFill
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.data.Prefs
import com.ktwo.cts.data.ThemeNavigation
import com.ktwo.cts.data.ThemePalette
import com.ktwo.cts.data.ThemeSeed
import com.ktwo.cts.ui.theme.LocalDarkMode
import com.ktwo.cts.ui.theme.LocalKinAppearance
import com.ktwo.cts.ui.theme.ThemeMode
import com.ktwo.cts.ui.theme.UiStyle
import com.ktwo.cts.ui.theme.cardAlphaPercent
import com.ktwo.cts.ui.theme.displayedWallpaper
import com.ktwo.cts.ui.theme.glassCardsEnabled
import com.ktwo.cts.ui.theme.navigationMode
import com.ktwo.cts.ui.theme.resolveAccent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.RadioButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

private enum class ThemeSection(val text: String, val icon: ImageVector) {
    COLORS("配色", Icons.Outlined.Palette),
    WALLPAPER("背景", Icons.Outlined.Wallpaper),
    CHROME("底栏与材质", Icons.Outlined.Settings),
}

@Composable
internal fun KinThemeScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val state = LocalKinAppearance.current
    val activeStyle = UiStyle.fromKey(state.style)
    val activeMode = ThemeMode.fromKey(state.mode)
    val colors = MiuixTheme.colorScheme
    val dark = LocalDarkMode.current
    var section by rememberSaveable { mutableStateOf(ThemeSection.COLORS) }
    var saving by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }
    var fullPreview by rememberSaveable { mutableStateOf(false) }
    var clearWallpaper by rememberSaveable { mutableStateOf(false) }
    var customColor by rememberSaveable { mutableStateOf(false) }
    var resetColors by rememberSaveable { mutableStateOf(false) }

    fun save(problem: String = "设置未保存，请重试。", block: suspend () -> Unit) {
        if (saving) return
        error = ""
        saving = true
        scope.launch {
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = problem }
            finally { saving = false }
        }
    }
    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) save("无法读取或保存这张图片，请换一张重试。") { importThemeWallpaper(ctx, uri) }
    }
    val displayedWallpaper = state.displayedWallpaper(activeStyle)
    val image = rememberThemeWallpaper(displayedWallpaper, 520)
    val modeLabel = if (activeMode == ThemeMode.SYSTEM) "跟随系统 · ${if (dark) "深色" else "浅色"}" else activeMode.label
    val compact = LocalConfiguration.current.screenHeightDp < 530 || LocalDensity.current.fontScale > 1.35f
    val scrollBehavior = MiuixScrollBehavior()
    val backButton: @Composable () -> Unit = {
        IconButton(onClick = onBack, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", tint = colors.onSurface)
        }
    }
    Scaffold(
        modifier = if (compact) Modifier else Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = colors.background,
        topBar = {
            if (compact) SmallTopAppBar(title = "主题设置", color = colors.background, navigationIcon = backButton)
            else TopAppBar(title = "主题设置", color = colors.background, navigationIcon = backButton, scrollBehavior = scrollBehavior)
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().weight(1f)
                .verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CompactThemePreview(state, modeLabel, image) { fullPreview = true }
                ThemeSectionPicker(section) { section = it }
                if (error.isNotEmpty() || saving) {
                    val msg = if (saving) "正在保存…" else error
                    Text(msg, Modifier.fillMaxWidth()
                        .background(if (saving) colors.surfaceContainer else colors.errorContainer, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (saving) colors.onSurfaceContainer else colors.onErrorContainer, fontSize = 13.sp)
                }
                when (section) {
                    ThemeSection.COLORS -> ThemeColorsCard(state, activeStyle, activeMode, dark, !saving,
                        onStyle = { save { Prefs.setUiStyle(ctx, it.key) } },
                        onMode = { save { Prefs.setThemeMode(ctx, it.key) } },
                        onAmoled = { save { Prefs.setThemeAmoled(ctx, it) } },
                        onVisual = { save { Prefs.setVisualTheme(ctx, it) } },
                        onMonet = { save { Prefs.setThemeMonet(ctx, it) } },
                        onSeed = { save { Prefs.setThemeSeed(ctx, it) } },
                        onAccent = { save { Prefs.setThemeAccent(ctx, it) } },
                        onCustom = { customColor = true },
                        onPalette = { save { Prefs.setThemePalette(ctx, it) } },
                        onReset = { resetColors = true })
                    ThemeSection.WALLPAPER -> ThemeBackgroundCard(
                        state, activeStyle, displayedWallpaper.isNotBlank(), image != null, !saving,
                        onPick = {
                            try {
                                wallpaperPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            } catch (_: android.content.ActivityNotFoundException) {
                                error = "没有可用的图片选择器。"
                            }
                        },
                        onClear = { clearWallpaper = true },
                        onEnableMiuix = { save { Prefs.setMiuixWallpaper(ctx, it) } },
                        onGlow = { save { Prefs.setThemeAmbientGlow(ctx, it) } })
                    ThemeSection.CHROME -> ThemeChromeCard(state, activeStyle, !saving,
                        onNavigation = { save { Prefs.setThemeNavigation(ctx, activeStyle.key, it) } },
                        onGlassCards = { save { Prefs.setThemeGlassCards(ctx, activeStyle.key, it) } },
                        onCardAlpha = { save { Prefs.setThemeCardAlpha(ctx, activeStyle.key, it) } })
                }
            }
        }
    }
    WindowDialog(show = fullPreview, title = "主题预览", onDismissRequest = { fullPreview = false }) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ThemeSample(state, image, Modifier.fillMaxWidth())
            Text("${activeStyle.label} · $modeLabel", color = colors.onSurfaceVariantSummary, fontSize = 13.sp)
            Text(themePresentationSummary(state, activeStyle), color = colors.onSurfaceVariantSummary, fontSize = 13.sp)
            Text("布局与材质示意，不模拟实际折射。", color = colors.onSurfaceVariantSummary, fontSize = 12.sp)
            TextButton(text = "完成", onClick = { fullPreview = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp))
        }
    }
    CustomAccentDialog(show = customColor, initial = state.customColor, onDismiss = { customColor = false },
        onApply = { argb -> customColor = false; save { Prefs.setThemeCustomColor(ctx, argb) } })
    ThemeConfirmDialog(
        show = resetColors, title = "恢复默认配色？", action = "恢复",
        summary = "主题色、Monet、配色风格、纯黑和背景柔光恢复默认；界面风格、亮暗、底栏、卡片和壁纸不变。",
        onDismiss = { resetColors = false },
        onConfirm = { resetColors = false; save { Prefs.resetThemeColors(ctx) } },
    )
    ThemeConfirmDialog(
        show = clearWallpaper, title = "移除自定义壁纸？", action = "移除",
        summary = "只清除 Kin 的壁纸设置，不影响原始图片。",
        onDismiss = { clearWallpaper = false },
        onConfirm = { clearWallpaper = false; save { Prefs.setWallpaperUri(ctx, "") } },
    )
}

@Composable
private fun ThemeConfirmDialog(
    show: Boolean,
    title: String,
    action: String,
    summary: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    WindowDialog(show = show, title = title, onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(summary, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            ThemeDialogActions(action, onDismiss, onConfirm)
        }
    }
}

@Composable
private fun ThemeSectionPicker(selected: ThemeSection, change: (ThemeSection) -> Unit) {
    val colors = MiuixTheme.colorScheme
    Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(8.dp)) {
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ThemeSection.entries.forEach { section ->
                val active = selected == section
                val tint = if (active) colors.onPrimary else colors.onSurfaceContainerHighest
                val shape = RoundedCornerShape(12.dp)
                Column(Modifier.weight(1f).heightIn(min = 55.dp).clip(shape)
                    .background(if (active) colors.primary else colors.surfaceContainerHighest)
                    .selectable(active, role = Role.Tab, onClick = { change(section) })
                    .padding(horizontal = 4.dp, vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                    Icon(section.icon, null, Modifier.size(17.dp), tint = tint)
                    Text(section.text, color = tint, fontSize = 12.sp, textAlign = TextAlign.Center,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable
private fun ThemeColorsCard(
    state: KinAppearance,
    style: UiStyle,
    mode: ThemeMode,
    dark: Boolean,
    enabled: Boolean,
    onStyle: (UiStyle) -> Unit,
    onMode: (ThemeMode) -> Unit,
    onAmoled: (Boolean) -> Unit,
    onVisual: (String) -> Unit,
    onMonet: (Boolean) -> Unit,
    onSeed: (ThemeSeed) -> Unit,
    onAccent: (String) -> Unit,
    onCustom: () -> Unit,
    onPalette: (ThemePalette) -> Unit,
    onReset: () -> Unit,
) {
    val c = MiuixTheme.colorScheme
    Card(Modifier.fillMaxWidth()) {
        ThemeGroupTitle("颜色与界面", "选择样式和亮暗；预览随设置更新。", Icons.Outlined.Palette)
        WindowDropdownPreference(UiStyle.entries.map { it.label }, style.ordinal, "界面风格",
            modifier = Modifier.heightIn(min = 48.dp), enabled = enabled,
            onSelectedIndexChange = { index -> UiStyle.entries.getOrNull(index)?.let(onStyle) })
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            if (maxWidth >= 260.dp && LocalDensity.current.fontScale <= 1.25f && enabled) {
                TabRowWithContour(ThemeMode.entries.map { it.label }, mode.ordinal,
                    onTabSelected = { index -> ThemeMode.entries.getOrNull(index)?.let(onMode) },
                    height = 54.dp, minWidth = 80.dp, maxWidth = 190.dp,
                    colors = TabRowDefaults.tabRowColors(backgroundColor = c.surfaceContainerHighest,
                        selectedBackgroundColor = c.surfaceContainer))
            } else {
                WindowDropdownPreference(ThemeMode.entries.map { it.label }, mode.ordinal, "亮暗模式",
                    modifier = Modifier.heightIn(min = 48.dp), enabled = enabled,
                    onSelectedIndexChange = { index -> ThemeMode.entries.getOrNull(index)?.let(onMode) })
            }
        }
        SwitchPreference(checked = state.amoled, onCheckedChange = onAmoled, title = "纯黑深色",
            modifier = Modifier.heightIn(min = 48.dp), enabled = enabled,
            summary = if (dark) "将深色底色设为纯黑，壁纸和柔光仍可显示。" else "偏好会保留；深色时生效。")
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        WindowDropdownPreference(listOf("默认", "K2 娘"), if (state.visual == "snow") 1 else 0, "视觉主题",
            summary = "保留原主题与 K2 娘元素；不改变界面语言。", modifier = Modifier.heightIn(min = 48.dp), enabled = enabled,
            onSelectedIndexChange = { onVisual(if (it == 1) "snow" else "default") })
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SwitchPreference(checked = state.monet, onCheckedChange = onMonet, title = "Monet 动态取色",
            modifier = Modifier.heightIn(min = 48.dp), enabled = enabled,
            summary = "从系统壁纸取色，或使用指定主色。关闭后使用下方主题色。")
        if (!state.monet) {
            ThemeAccentPicker(state, style, dark, enabled, onAccent, onCustom)
            val generated = state.resolveAccent(style)?.handTuned == false
            WindowDropdownPreference(ThemePalette.entries.map { it.label }, state.palette.ordinal, "配色风格",
                modifier = Modifier.heightIn(min = 48.dp), enabled = enabled && generated,
                summary = if (generated) "用同一主题色生成不同风格的配色。" else "此选项仅用于生成式配色；当前使用固定配色。",
                onSelectedIndexChange = { index -> ThemePalette.entries.getOrNull(index)?.let(onPalette) })
        }
        if (state.monet) {
            WindowDropdownPreference(ThemeSeed.entries.map { it.label }, state.seed.ordinal, "主题主色",
                modifier = Modifier.heightIn(min = 48.dp), enabled = enabled,
                onSelectedIndexChange = { index -> ThemeSeed.entries.getOrNull(index)?.let(onSeed) })
            WindowDropdownPreference(ThemePalette.entries.map { it.label }, state.palette.ordinal, "配色风格",
                modifier = Modifier.heightIn(min = 48.dp), enabled = enabled && state.seed != ThemeSeed.SYSTEM,
                summary = if (state.seed == ThemeSeed.SYSTEM) "选择指定主色后，可以调整生成风格。" else "使用同一主色生成不同配色。",
                onSelectedIndexChange = { index -> ThemePalette.entries.getOrNull(index)?.let(onPalette) })
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        ArrowPreference(title = "恢复默认配色", summary = "重置主题色、纯黑与柔光；不改界面风格、材质或壁纸。", onClick = onReset,
            enabled = enabled, modifier = Modifier.heightIn(min = 48.dp))
    }
}

@Composable
private fun ThemeBackgroundCard(
    state: KinAppearance,
    style: UiStyle,
    wallpaperAllowed: Boolean,
    wallpaperDecoded: Boolean,
    enabled: Boolean,
    onPick: () -> Unit,
    onClear: () -> Unit,
    onEnableMiuix: (Boolean) -> Unit,
    onGlow: (Boolean) -> Unit,
) {
    val selected = state.wallpaper.isNotBlank()
    val status = when {
        !selected -> "未选择图片"
        !wallpaperAllowed -> "已选图片，但未启用 Miuix 壁纸"
        !wallpaperDecoded -> "预览暂用默认背景；若图片仍未显示，请重新选择。"
        else -> "当前已使用自定义壁纸"
    }
    Card(Modifier.fillMaxWidth()) {
        ThemeGroupTitle(
            "背景",
            "所选壁纸适用于 COUI 和液态玻璃，也适用于 K2 娘。Miuix 需单独开启。照片仅保存在 Kin 内。",
            Icons.Outlined.Wallpaper,
        )
        Text(status, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
            fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        ArrowPreference(title = "选择自定义壁纸", onClick = onPick, enabled = enabled,
            modifier = Modifier.heightIn(min = 48.dp))
        if (selected) {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            ArrowPreference(title = "移除自定义壁纸", onClick = onClear, enabled = enabled,
                modifier = Modifier.heightIn(min = 48.dp))
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SwitchPreference(checked = state.miuixWallpaper, onCheckedChange = onEnableMiuix,
            modifier = Modifier.heightIn(min = 48.dp), enabled = enabled,
            title = "在 Miuix 中显示壁纸", summary = if (style == UiStyle.MIUIX)
                "选图后生效，设置与功能卡片仍保持清晰。" else "偏好独立保存；仅在 Miuix 中生效。")
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SwitchPreference(checked = state.ambientGlow, onCheckedChange = onGlow,
            modifier = Modifier.heightIn(min = 48.dp), enabled = enabled,
            title = "主题色柔光", summary = when {
                !style.usesGlass && !state.glassCardsEnabled(style) -> "在 ${style.label} 开启液态玻璃卡片后生效。"
                wallpaperDecoded -> "壁纸优先；不显示壁纸时才会使用主题色柔光。"
                else -> "不显示壁纸时，在背景加入主题色柔光。"
            })
    }
}

@Composable
private fun ThemeChromeCard(
    state: KinAppearance,
    style: UiStyle,
    enabled: Boolean,
    onNavigation: (ThemeNavigation) -> Unit,
    onGlassCards: (Boolean) -> Unit,
    onCardAlpha: (Int) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        ThemeGroupTitle("底栏与材质", "当前风格：${style.label}。各风格分别保存，切换风格时恢复各自设置。", Icons.Outlined.Settings)
        if (style == UiStyle.COUI) {
            Text("液态玻璃使用 COUI-Kit 跟手光和实时材质。Android 14 起支持；不可用时保留实色导航。",
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
        }
        DockStyleOptions(state.navigationMode(style), enabled, onNavigation)
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SwitchPreference(
            checked = state.glassCardsEnabled(style), onCheckedChange = onGlassCards,
            title = "液态玻璃卡片", summary = "只改变页面内适用的卡片材质，不影响底栏。",
            modifier = Modifier.heightIn(min = 48.dp), enabled = enabled,
        )
        if (state.glassCardsEnabled(style)) {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            key(style) {
                CardAlphaSlider(state.cardAlphaPercent(style), enabled, onCardAlpha)
            }
        }
    }
}

@Composable
private fun DockStyleOptions(selected: ThemeNavigation, enabled: Boolean, onSelect: (ThemeNavigation) -> Unit) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("底栏样式", Modifier.semantics { heading() }, color = colors.onSurfaceContainer, fontWeight = FontWeight.SemiBold)
        ThemeNavigation.entries.forEach { mode ->
            val active = selected == mode
            val shape = RoundedCornerShape(12.dp)
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape)
                .background(if (active) colors.secondaryContainerVariant else colors.surfaceContainer)
                .selectable(active, enabled = enabled, role = Role.RadioButton, onClick = { if (!active) onSelect(mode) })
                .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(mode.label, Modifier.weight(1f), color = colors.onSurfaceContainer,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                RadioButton(selected = active, onClick = null, modifier = Modifier.clearAndSetSemantics {}, enabled = enabled)
            }
        }
    }
}

@Composable
private fun ThemeGroupTitle(title: String, summary: String, icon: ImageVector) {
    val c = MiuixTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(34.dp).background(c.primaryContainer, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(18.dp), tint = c.onPrimaryContainer)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, Modifier.semantics { heading() }, fontWeight = FontWeight.SemiBold, color = c.onSurfaceContainer)
            Text(summary, fontSize = 12.sp, color = c.onSurfaceVariantSummary)
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
}

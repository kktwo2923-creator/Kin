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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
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
    CHROME("底栏", Icons.Outlined.Settings),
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
    val createWallpaper = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) save("无法读取或保存这张图片，请换一张重试。") { importThemeWallpaper(ctx, uri) }
    }
    val visibleWallpaper = if ((activeStyle == UiStyle.MIUIX && state.miuixWallpaper) ||
        (activeStyle.usesGlass && state.visual != "snow")) state.wallpaper else ""
    val image = rememberThemeWallpaper(visibleWallpaper, 520)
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
                    ThemeSection.COLORS -> ThemeColorsCard(state, activeStyle, activeMode, !saving,
                        onStyle = { save { Prefs.setUiStyle(ctx, it.key) } },
                        onMode = { save { Prefs.setThemeMode(ctx, it.key) } },
                        onVisual = { save { Prefs.setVisualTheme(ctx, it) } },
                        onMonet = { save { Prefs.setThemeMonet(ctx, it) } },
                        onSeed = { save { Prefs.setThemeSeed(ctx, it) } },
                        onPalette = { save { Prefs.setThemePalette(ctx, it) } })
                    ThemeSection.WALLPAPER -> ThemeBackgroundCard(state, activeStyle, !saving,
                        onPick = { createWallpaper.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        onClear = { clearWallpaper = true },
                        onEnableMiuix = { save { Prefs.setMiuixWallpaper(ctx, it) } })
                    ThemeSection.CHROME -> ThemeChromeCard(state, activeStyle, !saving,
                        onFloating = { save { Prefs.setEnableFloatingBottomBar(ctx, it) } },
                        onGlass = { save { Prefs.setEnableFloatingBottomBarBlur(ctx, it) } },
                        onNavigation = { save { Prefs.setMiuixNavigation(ctx, it) } })
                }
            }
        }
    }
    WindowDialog(show = fullPreview, title = "主题预览", onDismissRequest = { fullPreview = false }) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ThemeSample(state, image, Modifier.fillMaxWidth())
            Text("${activeStyle.label} · $modeLabel", color = colors.onSurfaceVariantSummary, fontSize = 13.sp)
            TextButton(text = "完成", onClick = { fullPreview = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp))
        }
    }
    WindowDialog(show = clearWallpaper, title = "移除自定义壁纸？", summary = "只清除 Kin 的壁纸设置，不影响原始图片。",
        onDismissRequest = { clearWallpaper = false }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(text = "取消", onClick = { clearWallpaper = false }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
            TextButton(text = "移除", onClick = { clearWallpaper = false; save { Prefs.setWallpaperUri(ctx, "") } },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp))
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
    enabled: Boolean,
    onStyle: (UiStyle) -> Unit,
    onMode: (ThemeMode) -> Unit,
    onVisual: (String) -> Unit,
    onMonet: (Boolean) -> Unit,
    onSeed: (ThemeSeed) -> Unit,
    onPalette: (ThemePalette) -> Unit,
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
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        WindowDropdownPreference(listOf("默认", "K2 娘"), if (state.visual == "snow") 1 else 0, "视觉主题",
            summary = "保留原主题与 K2 娘元素；不改变界面语言。", modifier = Modifier.heightIn(min = 48.dp), enabled = enabled,
            onSelectedIndexChange = { onVisual(if (it == 1) "snow" else "default") })
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SwitchPreference(checked = state.monet, onCheckedChange = onMonet, title = "Monet 动态取色",
            modifier = Modifier.heightIn(min = 48.dp), enabled = enabled,
            summary = if (style == UiStyle.MIUIX) "让 Miuix 使用系统壁纸配色或指定主题色。" else "偏好会保留；切到 Miuix 时生效。")
        if (state.monet) {
            WindowDropdownPreference(ThemeSeed.entries.map { it.label }, state.seed.ordinal, "主题主色",
                modifier = Modifier.heightIn(min = 48.dp), enabled = enabled,
                onSelectedIndexChange = { index -> ThemeSeed.entries.getOrNull(index)?.let(onSeed) })
            WindowDropdownPreference(ThemePalette.entries.map { it.label }, state.palette.ordinal, "配色风格",
                modifier = Modifier.heightIn(min = 48.dp), enabled = enabled && state.seed != ThemeSeed.SYSTEM,
                summary = if (state.seed == ThemeSeed.SYSTEM) "选择指定主色后，可以调整生成风格。" else "使用同一主色生成不同配色。",
                onSelectedIndexChange = { index -> ThemePalette.entries.getOrNull(index)?.let(onPalette) })
        }
    }
}

@Composable
private fun ThemeBackgroundCard(
    state: KinAppearance,
    style: UiStyle,
    enabled: Boolean,
    onPick: () -> Unit,
    onClear: () -> Unit,
    onEnableMiuix: (Boolean) -> Unit,
) {
    val selected = state.wallpaper.isNotBlank()
    val status = when {
        !selected -> "未选择图片"
        style == UiStyle.COUI -> "图片已保存 · COUI 使用实色背景"
        style == UiStyle.MIUIX && !state.miuixWallpaper -> "图片已保存 · Miuix 背景未启用"
        style.usesGlass && state.visual == "snow" -> "图片已保存 · K2 娘使用自己的背景"
        else -> "已选择自定义图片"
    }
    Card(Modifier.fillMaxWidth()) {
        ThemeGroupTitle("背景", "照片仅保存在 Kin 内。", Icons.Outlined.Wallpaper)
        ArrowPreference(title = "选择自定义壁纸", summary = status, onClick = onPick, enabled = enabled,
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
    }
}

@Composable
private fun ThemeChromeCard(
    state: KinAppearance,
    style: UiStyle,
    enabled: Boolean,
    onFloating: (Boolean) -> Unit,
    onGlass: (Boolean) -> Unit,
    onNavigation: (ThemeNavigation) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        ThemeGroupTitle("导航底栏", "各风格的偏好独立保留。", Icons.Outlined.Settings)
        when {
            style == UiStyle.MIUIX -> WindowDropdownPreference(
                ThemeNavigation.entries.map { it.label }, state.miuixNavigation.ordinal, "Miuix 底栏",
                modifier = Modifier.heightIn(min = 48.dp), enabled = enabled,
                summary = "贴底、实色悬浮或液态玻璃悬浮。",
                onSelectedIndexChange = { index -> ThemeNavigation.entries.getOrNull(index)?.let(onNavigation) },
            )
            style.usesGlass -> {
                SwitchPreference(checked = state.floating, onCheckedChange = onFloating,
                    title = "悬浮底栏", summary = "适用于液态玻璃和 Metric。",
                    modifier = Modifier.heightIn(min = 48.dp), enabled = enabled)
                if (state.floating) {
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SwitchPreference(checked = state.glass, onCheckedChange = onGlass,
                        title = "液态玻璃效果", summary = "为悬浮底栏开启背景折射。",
                        modifier = Modifier.heightIn(min = 48.dp), enabled = enabled)
                }
            }
            else -> Text("COUI 使用实色贴底导航。切回其他风格时恢复该风格已保存的底栏设置。",
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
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

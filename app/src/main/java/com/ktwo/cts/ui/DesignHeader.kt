package com.ktwo.cts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ktwo.cts.ui.theme.LocalUiStyle
import com.ktwo.cts.ui.theme.UiStyle
import com.ktwo.cts.ui.theme.groupInset
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.ScrollBehavior as MiuixScroll
import top.yukonga.miuix.kmp.basic.SmallTopAppBar as MiuixSmallBar
import top.yukonga.miuix.kmp.basic.TopAppBar as MiuixLargeBar

@Composable
private fun useExpandedHeader(requested: Boolean): Boolean =
    requested && LocalConfiguration.current.screenHeightDp >= 480

@Composable
internal fun rememberMiuixHeaderScroll(expanded: Boolean = true): MiuixScroll? =
    if (LocalUiStyle.current == UiStyle.MIUIX && useExpandedHeader(expanded) && LocalDensity.current.fontScale <= 1.3f)
        MiuixScrollBehavior() else null

internal fun Modifier.styleHeaderScroll(miuix: MiuixScroll?, legacy: NestedScrollConnection?, style: UiStyle): Modifier = when {
    miuix != null -> nestedScroll(miuix.nestedScrollConnection)
    style.usesGlass && legacy != null -> nestedScroll(legacy)
    else -> this
}

@Composable
internal fun DesignHeader(
    title: String,
    expanded: Boolean = false,
    onBack: (() -> Unit)? = null,
    backLabel: String = "返回",
    miuixScroll: MiuixScroll? = null,
    compactHeight: Dp? = null,
    legacy: @Composable () -> Unit,
) {
    val style = LocalUiStyle.current
    if (style.usesGlass) {
        legacy()
        return
    }
    val big = useExpandedHeader(expanded)
    val colors = MaterialTheme.colorScheme
    val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    val back: @Composable () -> Unit = {
        if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = backLabel, tint = colors.onSurface)
        }
    }
    if (style == UiStyle.MIUIX && LocalDensity.current.fontScale <= 1.3f) {
        val modifier = Modifier.fillMaxWidth().background(colors.background).windowInsetsPadding(insets)
        if (big) {
            MiuixLargeBar(title = title, color = colors.background, titleColor = colors.onSurface,
                largeTitleColor = colors.onSurface, modifier = modifier, navigationIcon = back,
                scrollBehavior = miuixScroll, defaultWindowInsetsPadding = false)
        } else if (compactHeight != null) {
            Box(modifier.heightIn(min = compactHeight), contentAlignment = Alignment.Center) {
                MiuixSmallBar(title = title, color = colors.background, titleColor = colors.onSurface,
                    modifier = Modifier.fillMaxWidth(), navigationIcon = back, defaultWindowInsetsPadding = false)
            }
        } else {
            MiuixSmallBar(title = title, color = colors.background, titleColor = colors.onSurface,
                modifier = modifier, navigationIcon = back, defaultWindowInsetsPadding = false)
        }
        return
    }
    // COUI's inset hierarchy, also a wrapping fallback for Miuix's fixed-height small title.
    Box(Modifier.fillMaxWidth().background(colors.background).windowInsetsPadding(insets)) {
        Column(Modifier.fillMaxWidth()) {
            if (big) {
                if (onBack != null) back()
                Text(title, Modifier.fillMaxWidth().padding(horizontal = style.groupInset, vertical = 16.dp)
                    .semantics { heading() }, style = MaterialTheme.typography.headlineLarge, color = colors.onSurface)
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = compactHeight ?: 56.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (onBack != null) back() else Spacer(Modifier.width(12.dp))
                    Text(title, Modifier.weight(1f).padding(vertical = 8.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                        textAlign = if (onBack != null && style == UiStyle.COUI) TextAlign.Center else TextAlign.Start,
                        color = colors.onSurface)
                    Spacer(Modifier.width(if (onBack != null && style == UiStyle.COUI) 48.dp else 12.dp))
                }
            }
            if (style == UiStyle.COUI && compactHeight == null) HorizontalDivider(color = colors.outlineVariant)
        }
        if (style == UiStyle.COUI && compactHeight != null) {
            HorizontalDivider(modifier = Modifier.align(Alignment.BottomCenter), color = colors.outlineVariant)
        }
    }
}

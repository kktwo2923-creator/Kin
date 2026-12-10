package com.ktwo.cts.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ktwo.cts.data.ThemeNavigation
import com.ktwo.cts.ui.theme.LocalUiStyle
import com.ktwo.cts.ui.theme.UiStyle
import com.ktwo.cts.ui.theme.forBottomBarWidth
import top.yukonga.miuix.kmp.blur.Backdrop

@Composable
internal fun BottomBar(
    backdrop: Backdrop?,
    navigation: ThemeNavigation,
    items: List<Pair<String, ImageVector>>,
    selectedIndex: Int,
    couiOptics: CouiNavigationOptics? = null,
    onSelect: (Int) -> Unit,
) {
    val style = LocalUiStyle.current
    when (navigation) {
        ThemeNavigation.DOCKED -> DockedBottomBar(style, items, selectedIndex, onSelect)
        ThemeNavigation.FLOATING -> SolidFloatingBottomBar(style, items, selectedIndex, onSelect)
        ThemeNavigation.GLASS -> {
            when {
                style == UiStyle.COUI && Build.VERSION.SDK_INT >= 34 && couiOptics?.available == true ->
                    CouiOpticalBottomBar(couiOptics, items, selectedIndex, onSelect)
                style != UiStyle.COUI && backdrop != null -> GlassBottomBar(backdrop, items, selectedIndex, onSelect)
                else -> SolidFloatingBottomBar(style, items, selectedIndex, onSelect)
            }
        }
    }
}

@Composable
private fun DockedBottomBar(style: UiStyle, items: List<Pair<String, ImageVector>>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    when (style) {
        UiStyle.MIUIX -> MiuixBottomBar(items, selectedIndex, onSelect)
        UiStyle.COUI -> CouiBottomBar(items, selectedIndex, onSelect)
        UiStyle.GLASS -> NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
            items.forEachIndexed { index, (label, icon) ->
                NavigationBarItem(
                    icon = { Icon(icon, contentDescription = null) }, label = { Text(label) },
                    selected = selectedIndex == index, onClick = { onSelect(index) },
                )
            }
        }
    }
}

@Composable
private fun SolidFloatingBottomBar(style: UiStyle, items: List<Pair<String, ImageVector>>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    if (style == UiStyle.MIUIX) MiuixFloatingBar(items, selectedIndex, onSelect)
    else RoundedSolidFloatingBar(items, selectedIndex, onSelect)
}

@Composable
private fun GlassBottomBar(
    backdrop: Backdrop, items: List<Pair<String, ImageVector>>, selectedIndex: Int, onSelect: (Int) -> Unit,
) {
    val selected by rememberUpdatedState(selectedIndex)
    val select by rememberUpdatedState(onSelect)
    val style = LocalUiStyle.current
    BoxWithConstraints(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (ThemeNavigation.GLASS.forBottomBarWidth(maxWidth.value.toInt(), style) == ThemeNavigation.DOCKED) {
            DockedBottomBar(style, items, selectedIndex, onSelect)
        } else {
            val width = (maxWidth - 20.dp).coerceAtMost(336.dp)
            val font = LocalDensity.current.fontScale
            val iconSize = if (font > 1.5f) 20.dp else 24.dp
            val dockHeight = if (font > 1.3f) 76.dp else 64.dp
            Column(Modifier.width(width).padding(bottom = 12.dp), verticalArrangement = Arrangement.Center) {
                FloatingBottomBar(
                    modifier = Modifier.fillMaxWidth(),
                    selectedIndex = { selected },
                    onSelected = { select(it) },
                    backdrop = backdrop,
                    tabsCount = items.size,
                    height = dockHeight,
                ) {
                    items.forEachIndexed { index, (label, icon) ->
                        val active = selectedIndex == index
                        val tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        FloatingBottomBarItem(selected = active, onClick = { select(index) }) {
                            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize))
                            Text(text = label, color = tint, fontSize = 11.sp, lineHeight = 14.sp,
                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

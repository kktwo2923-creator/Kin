// Mirrored from SukiSU-Ultra ui/component/bottombar/BottomBarMiuix.kt — Miuix 组件换成 Material3。

package com.ktwo.cts.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ktwo.cts.ui.theme.BarPresentation
import com.ktwo.cts.ui.theme.LocalEnableFloatingBottomBarBlur
import com.ktwo.cts.ui.theme.LocalKinAppearance
import com.ktwo.cts.ui.theme.LocalUiStyle
import com.ktwo.cts.ui.theme.barPresentation
import top.yukonga.miuix.kmp.blur.Backdrop

@Composable
fun BottomBar(
    backdrop: Backdrop?,
    items: List<Pair<String, ImageVector>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val bar = LocalKinAppearance.current.barPresentation(LocalUiStyle.current)
    when (bar) {
        BarPresentation.MIUIX_DOCKED -> {
            MiuixBottomBar(items, selectedIndex, onSelect)
            return
        }
        BarPresentation.MIUIX_FLOATING -> {
            MiuixFloatingBar(items, selectedIndex, onSelect)
            return
        }
        BarPresentation.COUI -> {
            CouiBottomBar(items, selectedIndex, onSelect)
            return
        }
        else -> Unit
    }

    val enableFloatingBottomBar = bar != BarPresentation.LEGACY_DOCKED
    val enableFloatingBottomBarBlur = bar == BarPresentation.MIUIX_GLASS || LocalEnableFloatingBottomBarBlur.current
    val selected by rememberUpdatedState(selectedIndex)

    if (!enableFloatingBottomBar) {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
            items.forEachIndexed { index, (label, icon) ->
                NavigationBarItem(
                    icon = { Icon(icon, contentDescription = label) },
                    label = { Text(label) },
                    selected = selectedIndex == index,
                    onClick = { onSelect(index) },
                )
            }
        }
    } else {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            FloatingBottomBar(
                modifier = Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(
                        bottom = 12.dp +
                            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    ),
                selectedIndex = { selected },
                onSelected = onSelect,
                backdrop = requireNotNull(backdrop),
                tabsCount = items.size,
                isBlurEnabled = enableFloatingBottomBarBlur,
            ) {
                items.forEachIndexed { index, (label, icon) ->
                    FloatingBottomBarItem(
                        onClick = { onSelect(index) },
                        // 源码为 76.dp(4 个页签); CTS 有 5 个页签, 收窄防小屏溢出
                        modifier = Modifier.defaultMinSize(minWidth = 64.dp),
                    ) {
                        val nativeGlass = bar == BarPresentation.MIUIX_GLASS
                        val tint = if (nativeGlass && selectedIndex == index) MaterialTheme.colorScheme.primary
                                   else MaterialTheme.colorScheme.onSurface
                        Icon(
                            imageVector = icon,
                            contentDescription = if (nativeGlass) null else label,
                            tint = tint,
                            modifier = Modifier.size(24.dp),
                        )
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            color = tint,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Visible,
                        )
                    }
                }
            }
        }
    }
}

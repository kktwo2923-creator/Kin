package com.ktwo.cts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar as MiuixFloatingNavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBar as MiuixNavigationBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val BottomBarSafeSides = WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
private val MinTabTarget = 48.dp
private val CouiTabShape = RoundedCornerShape(14.dp)
@Composable
internal fun MiuixBottomBar(
    items: List<Pair<String, ImageVector>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val surface = colors.surface.copy(alpha = 1f)
    val selectedColor = colors.primary
    val idleColor = colors.onSurfaceVariantSummary.compositeOver(surface)

    // Keep the edge-to-edge area solid while the official bar's content avoids system UI.
    Box(
        Modifier
            .fillMaxWidth()
            .background(surface)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(BottomBarSafeSides)),
    ) {
        MiuixNavigationBar(
            modifier = Modifier.height(IntrinsicSize.Min),
            color = surface,
            showDivider = true,
            defaultWindowInsetsPadding = false,
        ) {
            // Official items use a fixed 64dp height; keep the native shell but let tabs grow.
            items.forEachIndexed { index, (label, icon) ->
                val selected = selectedIndex == index
                SolidNavigationTab(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    label = label,
                    icon = icon,
                    selected = selected,
                    contentColor = if (selected) selectedColor else idleColor,
                    containerColor = Color.Transparent,
                    shape = RectangleShape,
                    labelStyle = MaterialTheme.typography.labelMedium.copy(
                        letterSpacing = 0.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    ),
                    iconSize = 26.dp,
                    minHeight = 64.dp,
                    verticalPadding = 8.dp,
                    onClick = { onSelect(index) },
                )
            }
        }
    }
}

@Composable
internal fun MiuixFloatingBar(
    items: List<Pair<String, ImageVector>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        if (maxWidth < 248.dp) {
            // Give up decorative gutters before reducing the four 48dp targets.
            MiuixBottomBar(items, selectedIndex, onSelect)
        } else {
            val width = minOf(maxWidth - 24.dp, 368.dp)
            MiuixFloatingNavigationBar(
                color = colors.surfaceContainer, showDivider = true,
                shadowElevation = 6.dp, defaultWindowInsetsPadding = false,
            ) {
                Row(
                    Modifier.sizeIn(maxWidth = width - 24.dp).fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items.forEachIndexed { index, (label, icon) ->
                        val selected = index == selectedIndex
                        SolidNavigationTab(
                            modifier = Modifier.weight(1f).fillMaxHeight(), label = label, icon = icon,
                            selected = selected, contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariantSummary,
                            containerColor = if (selected) colors.primaryContainer else Color.Transparent,
                            shape = RoundedCornerShape(14.dp),
                            labelStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                            iconSize = 22.dp, minHeight = 56.dp, verticalPadding = 6.dp,
                            onClick = { onSelect(index) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RoundedSolidFloatingBar(
    items: List<Pair<String, ImageVector>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    BoxWithConstraints(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(BottomBarSafeSides)),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val width = (maxWidth - 20.dp).coerceAtMost(336.dp).coerceAtLeast(0.dp)
        androidx.compose.material3.Surface(
            modifier = Modifier.sizeIn(maxWidth = width).fillMaxWidth().padding(bottom = 12.dp),
            shape = shape, color = colors.surfaceContainer, shadowElevation = 6.dp,
            border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant),
        ) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(4.dp).selectableGroup()) {
                items.forEachIndexed { index, (label, vector) ->
                    val selected = selectedIndex == index
                    SolidNavigationTab(
                        modifier = Modifier.weight(1f).fillMaxHeight(), label = label, icon = vector,
                        selected = selected, contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                        containerColor = if (selected) colors.primaryContainer else Color.Transparent,
                        shape = RoundedCornerShape(16.dp), labelStyle = MaterialTheme.typography.labelMedium,
                        iconSize = 24.dp, minHeight = 56.dp, verticalPadding = 6.dp,
                        onClick = { onSelect(index) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun CouiBottomBar(
    items: List<Pair<String, ImageVector>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.surfaceContainer.copy(alpha = 1f))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(BottomBarSafeSides)),
    ) {
        HorizontalDivider(color = colors.outlineVariant)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // On narrow windows spend space on target width before giving it to the gutters.
            val compact = maxWidth < MinTabTarget * items.size + 42.dp
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (compact) 0.dp else 12.dp, vertical = 4.dp)
                    .height(IntrinsicSize.Min)
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 6.dp),
            ) {
                items.forEachIndexed { index, (label, icon) ->
                    val selected = selectedIndex == index
                    SolidNavigationTab(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        label = label,
                        icon = icon,
                        selected = selected,
                        contentColor = if (selected) colors.onSurface else colors.onSurfaceVariant,
                        containerColor = if (selected) {
                            colors.surfaceContainerHighest.copy(alpha = 1f)
                        } else {
                            Color.Transparent
                        },
                        shape = CouiTabShape,
                        labelStyle = MaterialTheme.typography.bodySmall.copy(
                            letterSpacing = 0.15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        iconSize = 22.dp,
                        minHeight = 56.dp,
                        verticalPadding = 6.dp,
                        onClick = { onSelect(index) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SolidNavigationTab(
    modifier: Modifier,
    label: String,
    icon: ImageVector,
    selected: Boolean,
    contentColor: Color,
    containerColor: Color,
    shape: Shape,
    labelStyle: TextStyle,
    iconSize: Dp,
    minHeight: Dp,
    verticalPadding: Dp,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    Column(
        modifier = modifier
            .sizeIn(minWidth = MinTabTarget, minHeight = minHeight)
            .clip(shape)
            .background(containerColor)
            .then(if (focused) Modifier.border(2.dp, contentColor, shape) else Modifier)
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = ripple(color = contentColor),
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = 4.dp, vertical = verticalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        // The visible, merged label is the only accessibility name.
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(iconSize))
        Text(text = label, color = contentColor, style = labelStyle, textAlign = TextAlign.Center)
    }
}

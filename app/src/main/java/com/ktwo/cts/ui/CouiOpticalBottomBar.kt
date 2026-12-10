package com.ktwo.cts.ui

import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.effect.CouiFloatingShadow
import com.itos.coui.effect.CouiFloatingSurface
import com.itos.coui.effect.SpotlightPreset
import com.itos.coui.effect.couiFloatingSurface
import com.itos.coui.effect.rememberCouiSpotlight
import com.itos.coui.motion.couiPressMotion
import com.itos.coui.motion.couiTouchMotion
import com.itos.coui.motion.rememberCouiPressMotion
import com.itos.coui.motion.rememberCouiTouchMotion
import com.itos.coui.navigation.CouiNavigationBarDefaults
import com.itos.coui.shape.CouiCapsuleShape
import com.ktwo.cts.ui.theme.LocalDarkMode

internal class CouiNavigationOptics(val backdrop: CouiBackdrop, val renderer: CouiFloatingRenderer) {
    var available by mutableStateOf(true)
        private set
    private var failurePosted = false

    fun fallback(view: android.view.View) {
        if (failurePosted) return
        failurePosted = true
        // Do not switch composition from a draw callback. Stop capturing on the next frame.
        view.post { available = false }
    }
}

@RequiresApi(34)
@Composable
internal fun rememberCouiNavigationOptics(background: Color): CouiNavigationOptics? {
    val renderer = remember {
        try {
            CouiFloatingRenderer.standalone()
        } catch (_: RuntimeException) {
            null
        } catch (_: LinkageError) {
            null
        }
    } ?: return null
    val backdrop = rememberCouiBackdrop {
        drawRect(background.copy(alpha = 1f))
        drawContent()
    }
    return remember(backdrop, renderer) { CouiNavigationOptics(backdrop, renderer) }
}

/** Keep Kin's four-tab geometry; use COUI-Kit's single-surface pipeline, not the three-slot dock. */
@RequiresApi(34)
@Composable
internal fun CouiOpticalBottomBar(
    optics: CouiNavigationOptics,
    items: List<Pair<String, ImageVector>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val dark = LocalDarkMode.current
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val view = LocalView.current
    val font = density.fontScale
    val height = when {
        font > 2f -> 104.dp
        font > 1.5f -> 88.dp
        font > 1.3f -> 76.dp
        else -> 64.dp
    }
    val material = CouiNavigationBarDefaults.material(dark, themeTint = colors.primary)
    val shadow = remember(density, material.lightColor) {
        // Published COUI-Kit navigation capsule preset, applied to one full-width surface.
        with(density) {
            CouiFloatingShadow(
                elevation = 24.dp.roundToPx().toFloat(),
                color = Color(0x2D000000),
                lightY = -320.dp.roundToPx().toFloat(), lightZ = 0f,
                lightRadius = 1600.dp.roundToPx().toFloat(),
                causticColor = material.lightColor.copy(alpha = 0x42 / 255f),
                layout = Rect(0f, 0f, 0f, 4.9.dp.toPx()),
                sdf = 10.4.dp.toPx(), smoothCorner = true,
            )
        }
    }
    val motion = rememberCouiTouchMotion(expanded = true)
    val press = rememberCouiPressMotion()
    val (lightInput, drawLight) = rememberCouiSpotlight(
        interactive = true, preset = SpotlightPreset.OpaqueSmall2, dark = dark, color = material.lightColor,
    )
    val light by rememberUpdatedState(drawLight)
    val contentLayer = rememberGraphicsLayer()
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    fun frame(): CouiFloatingSurface = CouiFloatingSurface(
        bounds = Rect(
            motion.translationX.value, motion.translationY.value,
            motion.translationX.value + bounds.width, motion.translationY.value + bounds.height,
        ),
        scaleX = (motion.scaleX.value + press.scale.value - 1f).coerceAtLeast(0.5f),
        scaleY = (motion.scaleY.value + press.scale.value - 1f).coerceAtLeast(0.5f),
    )

    BoxWithConstraints(
        Modifier.fillMaxWidth().windowInsetsPadding(
            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
        ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val width = (maxWidth - 20.dp).coerceIn(0.dp, 336.dp)
        Box(Modifier.width(width).padding(bottom = 12.dp)) {
            Box(
                Modifier.fillMaxWidth().height(height).onSizeChanged { bounds = it }
                    .drawWithContent {
                        try {
                            drawContent()
                        } catch (_: IllegalArgumentException) {
                            optics.fallback(view)
                        } catch (_: IllegalStateException) {
                            optics.fallback(view)
                        } catch (_: UnsupportedOperationException) {
                            optics.fallback(view)
                        } catch (_: LinkageError) {
                            optics.fallback(view)
                        }
                    }
                    .couiFloatingSurface(
                        backdrop = optics.backdrop,
                        renderer = optics.renderer,
                        material = material,
                        shadow = shadow,
                        shape = CouiCapsuleShape,
                        contentLayer = contentLayer,
                        contourGlowEnabled = true,
                        foregroundComposition = true,
                        beforeContent = { path ->
                            // OVERLAY must see the actual material, not a transparent icon recording.
                            light?.let { draw ->
                                val current = frame()
                                translate(current.bounds.left, current.bounds.top) {
                                    scale(current.scaleX, current.scaleY,
                                        pivot = Offset(bounds.width / 2f, bounds.height / 2f)) {
                                        inset(left = 0f, top = 0f,
                                            right = size.width - bounds.width, bottom = size.height - bounds.height) {
                                            clipPath(path) { draw(this) }
                                        }
                                    }
                                }
                            }
                        },
                        surface = ::frame,
                    ),
            ) {
                Box(Modifier.fillMaxSize().graphicsLayer {
                    val current = frame()
                    translationX = current.bounds.left
                    translationY = current.bounds.top
                    scaleX = current.scaleX
                    scaleY = current.scaleY
                }.couiTouchMotion(motion, expanded = true)
                    .couiPressMotion(press).then(lightInput)
                    .drawWithContent {
                        if (bounds == IntSize.Zero) drawContent()
                        else contentLayer.record { this@drawWithContent.drawContent() }
                    }) {
                    CouiOpticalTabRow(items, selectedIndex, onSelect, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
internal fun CouiOpticalTabRow(
    items: List<Pair<String, ImageVector>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val direction = LocalLayoutDirection.current
    val font = LocalDensity.current.fontScale
    val select by rememberUpdatedState(onSelect)
    val selected by rememberUpdatedState(selectedIndex)
    var draggingTab by remember(items.size, direction) { mutableStateOf<Int?>(null) }
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).selectableGroup()
            .pointerInput(items.size, direction) {
                fun hit(x: Float) = couiDragIndex(x, size.width, items.size, direction == LayoutDirection.Rtl)
                var endPosition = Float.NaN
                detectHorizontalDragGestures(
                    onDragStart = { draggingTab = hit(it.x); endPosition = it.x },
                    onHorizontalDrag = { change, _ ->
                        endPosition = change.position.x
                        draggingTab = hit(endPosition)
                    },
                    onDragCancel = { draggingTab = null },
                    onDragEnd = {
                        val destination = hit(endPosition)
                        draggingTab = null
                        if (destination != null && destination != selected) select(destination)
                    },
                )
            }
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, (label, icon) ->
            val actual = index == selectedIndex
            val preview = index == (draggingTab ?: selectedIndex)
            val focusSource = remember { MutableInteractionSource() }
            val focused by focusSource.collectIsFocusedAsState()
            val shape = RoundedCornerShape(24.dp)
            val tint = if (preview) colors.primary else colors.onSurface
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .clip(shape)
                    .then(if (preview) Modifier.background(colors.primaryContainer.copy(alpha = 0.42f)) else Modifier)
                    .then(if (focused) Modifier.border(2.dp, colors.primary, shape) else Modifier)
                    .selectable(selected = actual, interactionSource = focusSource, indication = null,
                        role = Role.Tab, onClick = { if (index != selected) select(index) })
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(if (font > 1.5f) 20.dp else 24.dp))
                Text(label, color = tint, fontSize = 11.sp, lineHeight = 13.sp,
                    fontWeight = if (preview) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
    }
}

internal fun couiDragIndex(x: Float, width: Int, count: Int, rtl: Boolean): Int? {
    if (!x.isFinite() || width <= 0 || count <= 0 || x < 0f || x >= width) return null
    val physical = ((x.toDouble() / width) * count).toInt().coerceIn(0, count - 1)
    return if (rtl) count - 1 - physical else physical
}

package com.ktwo.cts.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.squircle.addSquircleRect

internal val LiquidCardRadius = 26.dp
internal val LiquidCardShape: Shape = RoundedCornerShape(LiquidCardRadius)
internal val MiuixCardRadius = 22.dp
internal val MiuixCardShape: Shape = ContinuousCardShape(MiuixCardRadius)
internal val CouiCardShape: Shape = ContinuousCardShape(24.dp)

/** Match native Miuix's smooth 1.1x corner reach (24.2dp / 26.4dp), not a circular arc. */
private data class ContinuousCardShape(val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        if (size.isEmpty()) return Outline.Rectangle(Rect(0f, 0f, size.width, size.height))
        val px = with(density) { radius.toPx() }
        return Outline.Generic(Path().apply { addSquircleRect(size.width, size.height, px) })
    }
}

package com.ktwo.cts.ui.theme

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.PathHitTester
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KinCardShapeTest {
    @Test
    fun originalLiquidClipUsesTheExact26DpCircularRadius() {
        assertEquals(26.dp, LiquidCardRadius)
        val outline = LiquidCardShape.createOutline(Size(656f, 192f), LayoutDirection.Ltr, Density(2f)) as Outline.Rounded
        val radius = outline.roundRect.topLeftCornerRadius
        assertEquals(52f, radius.x, 0f)
        assertEquals(52f, radius.y, 0f)
    }

    @Test
    fun smoothCardArcsStayCloseToLiquidScaleAndClipAtSmallSizes() {
        assertEquals(22.dp, MiuixCardRadius)
        for (shape in listOf(MiuixCardShape, CouiCardShape)) {
            for (size in listOf(Size(328f, 96f), Size(42f, 36f))) {
                val outline = shape.createOutline(size, LayoutDirection.Rtl, Density(1f)) as Outline.Generic
                assertEquals(Rect(0f, 0f, size.width, size.height), outline.bounds)
                val clip = PathHitTester().apply { updatePath(outline.path, tolerance = 0.1f) }
                val center = Offset(size.width / 2, size.height / 2)
                for (x in listOf(1f, size.width - 1f)) {
                    assertFalse(Offset(x, 1f) in clip)
                    assertFalse(Offset(x, size.height - 1f) in clip)
                    assertTrue(Offset(x, center.y) in clip)
                }
                assertTrue(center in clip)
                if (size.width == 328f) {
                    assertFalse(Offset(6f, 6f) in clip)
                    // Both shoulders meet the diagonal just before the 26dp circle (~7.6px).
                    assertTrue(Offset(7.5f, 7.5f) in clip)
                }
            }
        }
        assertTrue(CouiCardShape.createOutline(Size.Zero, LayoutDirection.Ltr, Density(1f)) is Outline.Rectangle)
    }
}

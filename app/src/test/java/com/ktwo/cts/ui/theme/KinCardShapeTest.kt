package com.ktwo.cts.ui.theme

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.asAndroidPath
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
                val w = size.width.toInt()
                val h = size.height.toInt()
                val test = Bitmap.createBitmap(w * 4, h * 4, Bitmap.Config.ARGB_8888)
                try {
                    Canvas(test).apply {
                        scale(4f, 4f)
                        drawPath(outline.path.asAndroidPath(), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1 })
                    }
                    fun filled(x: Float, y: Float): Boolean = test.getPixel((x * 4).toInt(), (y * 4).toInt()) ushr 24 > 127
                    for (x in listOf(1f, w - 1f)) {
                        assertFalse(filled(x, 1f))
                        assertFalse(filled(x, h - 1f))
                        assertTrue(filled(x, h / 2f))
                    }
                    assertTrue(filled(w / 2f, h / 2f))
                    if (w == 328) {
                        assertFalse(filled(5f, 5f))
                        assertTrue(filled(8.5f, 8.5f))
                    }
                } finally { test.recycle() }
            }
        }
        assertTrue(CouiCardShape.createOutline(Size.Zero, LayoutDirection.Ltr, Density(1f)) is Outline.Rectangle)
    }
}

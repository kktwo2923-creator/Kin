package com.ktwo.cts.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.ui.theme.AppTheme
import com.ktwo.cts.ui.theme.ThemeMode
import com.ktwo.cts.ui.theme.UiStyle
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KinHomeContinuityTest {
    @Test fun glassHeaderPreservesBackdrop() = assertHomeContinuity(UiStyle.GLASS)
    @Test fun miuixHeaderPreservesBackdrop() = assertHomeContinuity(UiStyle.MIUIX)
    @Test fun couiHeaderPreservesBackdrop() = assertHomeContinuity(UiStyle.COUI)

    private fun assertHomeContinuity(style: UiStyle) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            WindowCompat.setDecorFitsSystemWindows(activity.window, false)
            var composeView: View? = null
            activity.setContent {
                val view = LocalView.current
                SideEffect { composeView = view }
                CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                    AppTheme(mode = ThemeMode.LIGHT, uiStyle = style, appearance = KinAppearance(style = style.key)) {
                        Box(Modifier.fillMaxSize().drawBehind {
                            drawRect(upperBand)
                            drawRect(lowerBand, Offset(0f, bandEdge), Size(size.width, size.height - bandEdge))
                        }) {
                            Scaffold(containerColor = Color.Transparent, topBar = { KinHomeHeader() }) { inner ->
                                Spacer(Modifier.padding(inner).fillMaxWidth().height(1.dp).testTag(bodyTag))
                            }
                        }
                    }
                }
            }

            val decor = activity.window.decorView
            fun exact(px: Int) = View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY)
            repeat(3) {
                Snapshot.sendApplyNotifications()
                decor.measure(exact(widthPx), exact(heightPx))
                decor.layout(0, 0, widthPx, heightPx)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            }
            val view = checkNotNull(composeView) { "Compose host did not attach" }
            val layout = view.javaClass.getMethod("measureAndLayoutForTest")
            layout.invoke(view)

            // Supply deterministic edge-to-edge insets to Compose after its real listener attaches.
            // Dispatch to the content view, so Robolectric's window decor cannot consume them.
            val statusBars = WindowInsets.Type.statusBars()
            view.dispatchApplyWindowInsets(WindowInsets.Builder()
                .setInsets(statusBars, Insets.of(0, statusBarPx, 0, 0))
                .setVisible(statusBars, true)
                .build())
            Snapshot.sendApplyNotifications()
            layout.invoke(view)

            // Sweep both off-text edges, including y=24, 52, 63/65 and the actual inset-adjusted
            // header boundary. A one-pixel divider fails even when all measured bounds agree.
            val headerEnd = statusBarPx + 64
            val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            try {
                view.draw(Canvas(bitmap))
                for (y in 0..headerEnd + 4) {
                    val expected = (if (y < bandEdge) upperBand else lowerBand).toArgb()
                    for (x in listOf(4, widthPx - 5)) {
                        val actual = bitmap.getPixel(x, y)
                        assertEquals("${style.key} backdrop at ($x,$y): expected #${expected.toUInt().toString(16)}, " +
                            "rendered #${actual.toUInt().toString(16)}", expected, actual)
                    }
                }
            } finally {
                bitmap.recycle()
            }

            val owner = view.javaClass.getMethod("getSemanticsOwner").invoke(view) as SemanticsOwner
            val nodes = walk(owner.rootSemanticsNode).toList()
            val title = nodes.single {
                it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "OnePlus V Pro" } == true
            }.boundsInRoot
            assertTrue("${style.key} title must stay within the 64dp corridor below the status inset: $title",
                title.width > 0f && title.height > 0f && title.top >= statusBarPx && title.bottom <= headerEnd)
            val body = nodes.single { it.config.getOrNull(SemanticsProperties.TestTag) == bodyTag }.boundsInRoot
            assertEquals("${style.key} must apply the status bar inset exactly once", headerEnd.toFloat(), body.top, 0.5f)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun walk(node: SemanticsNode): Sequence<SemanticsNode> = sequence {
        yield(node)
        node.children.forEach { yieldAll(walk(it)) }
    }

    private companion object {
        const val widthPx = 360
        const val heightPx = 800
        const val statusBarPx = 29
        const val bandEdge = 40f
        const val bodyTag = "kin.test.home-body"
        val upperBand = Color(0xFF35BDED)
        val lowerBand = Color(0xFFFF6E31)
    }
}

package com.ktwo.cts.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import com.ktwo.cts.R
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
class KinMainTabContinuityTest {
    @Test fun glassTabsContinueHomeHeader() {
        assertTabs(UiStyle.GLASS)
        assertTabs(UiStyle.GLASS, KinLanguage.ANIME)
    }

    @Test fun miuixTabsContinueHomeHeader() = assertTabs(UiStyle.MIUIX)
    @Test fun couiTabsContinueHomeHeader() = assertTabs(UiStyle.COUI)

    private fun assertTabs(style: UiStyle, language: KinLanguage = KinLanguage.STANDARD) {
        for (tab in Tab.entries) assertTab(style, language, tab)
    }

    private fun assertTab(style: UiStyle, language: KinLanguage, tab: Tab) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val case = "${style.key}/${language.key}/${tab.name}"
        try {
            val activity = controller.get()
            WindowCompat.setDecorFitsSystemWindows(activity.window, false)
            var composeView: View? = null
            var actionCalls = 0
            val headerInsets = WindowInsets(sidePx, statusBarPx, sidePx, 0)
            activity.setContent {
                val view = LocalView.current
                SideEffect { composeView = view }
                CompositionLocalProvider(
                    LocalDensity provides Density(1f, 1f),
                    LocalKinLanguage provides language,
                ) {
                    AppTheme(mode = ThemeMode.LIGHT, uiStyle = style, appearance = KinAppearance(style = style.key)) {
                        Box(Modifier.fillMaxSize().drawBehind {
                            drawRect(upperBand)
                            drawRect(lowerBand, Offset(0f, bandEdge), Size(size.width, size.height - bandEdge))
                        }) {
                            when (tab) {
                                Tab.FEATURES -> FeaturesScreen(onOpenKinAi = { actionCalls++ }, headerInsets = headerInsets)
                                Tab.ABOUT -> AboutScreen(onOpenSetting = { actionCalls++ }, headerInsets = headerInsets)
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
            val view = checkNotNull(composeView) { "$case Compose host did not attach" }
            view.javaClass.getMethod("measureAndLayoutForTest").invoke(view)
            val owner = view.javaClass.getMethod("getSemanticsOwner").invoke(view) as SemanticsOwner
            val nodes = walk(owner.rootSemanticsNode).filter { it.boundsInRoot.isVisible() }.toList()
            fun node(label: String) = nodes.singleOrNull { label in labels(it) }
                ?: error("$case missing or ambiguous '$label': ${nodes.flatMap { labels(it) }}")

            val title = node(if (language == KinLanguage.ANIME) tab.anime else tab.standard).boundsInRoot
            assertTrue("$case title must stay inside the compact inset header: $title",
                title.top >= statusBarPx && title.bottom <= headerEnd &&
                    title.left >= sidePx && title.right <= widthPx - sidePx)
            val viewport = nodes.single { it.config.contains(SemanticsProperties.VerticalScrollAxisRange) }.boundsInRoot
            assertEquals("$case first viewport consumes the top inset once", headerEnd.toFloat(), viewport.top, 0.5f)

            val actionLabel = node(tab.action)
            val action = generateSequence(actionLabel) { it.parent }.firstOrNull {
                it.config.getOrNull(SemanticsActions.OnClick)?.action != null &&
                    !it.config.contains(SemanticsProperties.Disabled)
            } ?: error("$case '${tab.action}' is not actionable")
            val actionBounds = action.boundsInRoot
            when (tab) {
                Tab.FEATURES -> assertEquals("$case first AI row must follow the 8dp body gutter",
                    (headerEnd + 8).toFloat(), actionBounds.top, 0.5f)
                Tab.ABOUT -> {
                    val identity = node(activity.getString(R.string.app_name)).boundsInRoot
                    // First card: 8dp body gutter, 14dp padding, 48dp app icon, 4dp spacing.
                    assertEquals("$case first identity label below the app icon",
                        (headerEnd + 8 + 14 + 48 + 4).toFloat(), identity.top, 0.5f)
                    assertTrue("$case Settings must follow the identity and remain visible: $actionBounds",
                        actionBounds.top >= identity.bottom && actionBounds.bottom <= heightPx)
                }
            }

            assertHeaderPixels(view, title, case)
            assertEquals("$case callback before click", 0, actionCalls)
            assertTrue("$case '${tab.action}' semantics click was not handled",
                action.config[SemanticsActions.OnClick].action!!.invoke())
            assertEquals("$case '${tab.action}' must call its own callback exactly once", 1, actionCalls)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun assertHeaderPixels(view: View, title: Rect, case: String) {
        // Draw the real page, but read only the header and the first five rows after it. The
        // body begins with an 8dp gutter, so none of these samples belongs to a card.
        val bitmap = Bitmap.createBitmap(widthPx, headerEnd + 5, Bitmap.Config.ARGB_8888)
        try {
            view.draw(HeaderCanvas(bitmap))
            var ink = false
            for (y in 0 until bitmap.height) {
                val expected = (if (y < bandEdge) upperBand else lowerBand).toArgb()
                for (x in 0 until widthPx) {
                    val actual = bitmap.getPixel(x, y)
                    val inTitle = x >= title.left - 2 && x < title.right + 2 &&
                        y >= title.top - 2 && y < title.bottom + 2
                    if (inTitle) {
                        if (actual != expected) ink = true
                    } else if (actual != expected) {
                        assertEquals("$case backdrop changed at ($x,$y)", expected, actual)
                    }
                }
            }
            assertTrue("$case title must actually paint in the captured header", ink)
        } finally {
            bitmap.recycle()
        }
    }

    // A smaller bitmap clips pixels but BaseCanvas still validates a RuntimeShader before
    // Skia clips its primitive. Reject only geometry wholly outside the current clip, in
    // its current transform. In-clip fills/dividers and shaders are never swallowed.
    private class HeaderCanvas(bitmap: Bitmap) : Canvas(bitmap) {
        private val pathBounds = RectF()

        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
            if (!reject(left, top, right, bottom, paint)) super.drawRect(left, top, right, bottom, paint)
        }

        override fun drawRoundRect(
            left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, paint: Paint,
        ) {
            if (!reject(left, top, right, bottom, paint)) super.drawRoundRect(left, top, right, bottom, rx, ry, paint)
        }

        override fun drawPath(path: Path, paint: Paint) {
            path.computeBounds(pathBounds, true)
            if (!reject(pathBounds.left, pathBounds.top, pathBounds.right, pathBounds.bottom, paint)) {
                super.drawPath(path, paint)
            }
        }

        private fun reject(left: Float, top: Float, right: Float, bottom: Float, paint: Paint): Boolean {
            // Ordinary Canvas drawing is unchanged, including hairlines and solid fills.
            return paint.shader is RuntimeShader && paint.style == Paint.Style.FILL &&
                paint.maskFilter == null && quickReject(left - 1f, top - 1f, right + 1f, bottom + 1f)
        }
    }

    private fun walk(node: SemanticsNode): Sequence<SemanticsNode> = sequence {
        yield(node)
        node.children.forEach { yieldAll(walk(it)) }
    }

    private fun labels(node: SemanticsNode) = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    private fun Rect.isVisible() = width > 0f && height > 0f

    private enum class Tab(val standard: String, val anime: String, val action: String) {
        FEATURES("功能", "功能小站", "AI 调节"),
        ABOUT("关于", "关于我", "设置"),
    }

    private companion object {
        const val widthPx = 360
        const val heightPx = 800
        const val statusBarPx = 29
        const val sidePx = 17
        const val headerEnd = statusBarPx + 64
        const val bandEdge = 40f
        val upperBand = Color(0xFF35BDED)
        val lowerBand = Color(0xFFFF6E31)
    }
}

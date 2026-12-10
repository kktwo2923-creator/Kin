package com.ktwo.cts.ui

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.data.ThemeNavigation
import com.ktwo.cts.ui.theme.AppTheme
import com.ktwo.cts.ui.theme.ThemeMode
import com.ktwo.cts.ui.theme.UiStyle
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class KinCouiOpticalRuntimeTest {
    @Test
    fun opticalDockContentExposesFourSelectableTabs() = assertDock { selected, select ->
        // The production optical bar uses this same content. Kit's renderer also requires
        // native MeshSpecification; this host exercises semantics, not the AGSL draw path.
        CouiOpticalTabRow(
            items = items,
            selectedIndex = selected,
            onSelect = select,
            modifier = Modifier.size(width = 336.dp, height = 64.dp),
        )
    }

    @Test
    fun couiGlassRequestWithoutBackdropKeepsFourSelectableTabs() = assertDock { selected, select ->
        BottomBar(
            backdrop = null,
            navigation = ThemeNavigation.GLASS,
            items = items,
            selectedIndex = selected,
            onSelect = select,
        )
    }

    private fun assertDock(content: @Composable (Int, (Int) -> Unit) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).create()
        val activity = controller.get()
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        controller.start().postCreate(null).resume().visible().topActivityResumed(true)
        try {
            var composeView: View? = null
            val selected = mutableIntStateOf(1)
            val delivered = mutableListOf<Int>()
            activity.setContent {
                val view = LocalView.current
                SideEffect { composeView = view }
                CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                    AppTheme(
                        mode = ThemeMode.LIGHT,
                        uiStyle = UiStyle.COUI,
                        appearance = KinAppearance(style = UiStyle.COUI.key),
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                            content(selected.intValue) { index ->
                                delivered.add(index)
                                selected.intValue = index
                            }
                        }
                    }
                }
            }

            val decor = activity.window.decorView
            fun exact(px: Int) = View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY)
            fun tabs(expectedSelection: Int): List<SemanticsNode> {
                repeat(3) {
                    Snapshot.sendApplyNotifications()
                    decor.measure(exact(widthPx), exact(heightPx))
                    decor.layout(0, 0, widthPx, heightPx)
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                }
                val view = checkNotNull(composeView) { "Compose host did not attach" }
                assertFalse("This host must not use a hardware-accelerated window", view.isHardwareAccelerated)
                view.javaClass.getMethod("measureAndLayoutForTest").invoke(view)
                val owner = view.javaClass.getMethod("getSemanticsOwner").invoke(view) as SemanticsOwner
                val tabs = walk(owner.rootSemanticsNode)
                    .filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
                    .sortedBy { it.boundsInRoot.left }
                    .toList()
                assertEquals(labels.map { listOf(it) }, tabs.map { tab ->
                    tab.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
                })
                tabs.forEachIndexed { index, tab ->
                    val label = labels[index]
                    val bounds = tab.boundsInRoot
                    assertTrue("$label target must be at least 48 × 48 dp and inside the host: $bounds",
                        bounds.width >= 48f && bounds.height >= 48f && bounds.left >= 0f && bounds.top >= 0f &&
                            bounds.right <= widthPx && bounds.bottom <= heightPx)
                    assertEquals("$label selected", index == expectedSelection,
                        tab.config.getOrNull(SemanticsProperties.Selected))
                    assertFalse("$label disabled", tab.config.contains(SemanticsProperties.Disabled))
                    assertTrue("$label has no accessibility click", tab.config.getOrNull(SemanticsActions.OnClick)?.action != null)
                }
                return tabs
            }

            var tabs = tabs(expectedSelection = 1)
            assertTrue("Initial composition dispatched a selection: $delivered", delivered.isEmpty())
            val visitOrder = listOf(3, 0, 2, 1)
            visitOrder.forEachIndexed { step, index ->
                val click = checkNotNull(tabs[index].config.getOrNull(SemanticsActions.OnClick)?.action)
                assertTrue("${labels[index]} did not handle its semantic click", click())
                tabs = tabs(expectedSelection = index)
                assertEquals("${labels[index]} must dispatch its index exactly once", visitOrder.take(step + 1), delivered)
            }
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
        val labels = listOf("首页", "功能", "日志", "关于")
        val items = listOf(
            labels[0] to CtsIcons.Speed,
            labels[1] to Icons.Outlined.GridView,
            labels[2] to CtsIcons.Logs,
            labels[3] to Icons.Outlined.Info,
        )
    }
}

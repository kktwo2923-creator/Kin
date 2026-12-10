package com.ktwo.cts.ui

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Density
import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.data.Prefs
import com.ktwo.cts.data.ThemeNavigation
import com.ktwo.cts.ui.theme.AppTheme
import com.ktwo.cts.ui.theme.ThemeMode
import com.ktwo.cts.ui.theme.UiStyle
import com.ktwo.cts.ui.theme.capturesNavigationBackdrop
import com.ktwo.cts.ui.theme.glassCardsEnabled
import com.ktwo.cts.ui.theme.navigationMode
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import org.robolectric.shadows.ShadowDialog

/** Real production Compose settings in an offline host; no AppRoot, image capture or services. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KinGlassStyleRuntimeTest {
    @Test
    fun aboutToCouiGlassNavigationAndCardsPersistWithoutChangingOtherStyles() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val ctx = activity.applicationContext
        fun persisted() = runBlocking { withTimeout(5_000L) { Prefs.appearanceFlow(ctx).first() } }
        var inTheme by mutableStateOf(false)
        var themeVisits = 0
        try {
            runBlocking {
                Prefs.setUiStyle(ctx, UiStyle.COUI.key)
                Prefs.setThemeMode(ctx, ThemeMode.LIGHT.key)
                Prefs.setThemeMonet(ctx, false)
                // Non-default sentinels; do not set either COUI preference in the fixture.
                Prefs.setThemeNavigation(ctx, UiStyle.MIUIX.key, ThemeNavigation.FLOATING)
                Prefs.setThemeGlassCards(ctx, UiStyle.MIUIX.key, true)
                Prefs.setThemeNavigation(ctx, UiStyle.METRIC.key, ThemeNavigation.DOCKED)
                Prefs.setThemeGlassCards(ctx, UiStyle.METRIC.key, false)
            }
            val baseline = persisted()
            assertEquals(ThemeNavigation.FLOATING, baseline.miuixNavigation)
            assertTrue(baseline.miuixGlassCards)
            assertEquals(ThemeNavigation.DOCKED, baseline.metricNavigation)
            assertFalse(baseline.metricStyleCards)

            activity.setContent {
                val appearance by remember { Prefs.appearanceFlow(ctx) }.collectAsState(initial = baseline)
                CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                    AppTheme(
                        mode = ThemeMode.fromKey(appearance.mode),
                        uiStyle = UiStyle.fromKey(appearance.style),
                        snowTheme = appearance.visual == "snow",
                        appearance = appearance,
                    ) {
                        if (inTheme) KinThemeScreen(onBack = { inTheme = false })
                        else AboutScreen(onOpenTheme = { themeVisits++; inTheme = true })
                    }
                }
            }
            val ui = Host(activity)
            fun enterTheme() {
                ui.node("应用设置")
                ui.click(ui.control("主题设置"))
            }
            fun chromeTab() = ui.control("底栏与材质", Role.Tab)

            enterTheme()
            ui.node("COUI · 浅色")
            val defaults = persisted()
            assertEquals(baseline, defaults)
            assertEquals(ThemeNavigation.DOCKED, defaults.couiNavigation)
            assertFalse(defaults.couiGlassCards)

            ui.click(chromeTab())
            ui.node("底栏样式")
            ui.option("固定", selected = true)
            ui.option("实色悬浮", selected = false)
            ui.click(ui.option("液态玻璃", selected = false))
            ui.option("液态玻璃", selected = true)
            val navigationSaved = defaults.copy(couiNavigation = ThemeNavigation.GLASS)
            assertEquals("Only COUI navigation may change", navigationSaved, persisted())

            ui.click(ui.cardSwitch(ToggleableState.Off))
            ui.cardSwitch(ToggleableState.On)
            val cardsSaved = navigationSaved.copy(couiGlassCards = true)
            assertEquals("Only COUI cards may change", cardsSaved, persisted())

            // Remove the real settings composition, then reopen from the real About action.
            ui.click(ui.control("返回"))
            enterTheme()
            assertEquals(2, themeVisits)
            ui.node("COUI · 浅色")
            val tab = chromeTab()
            if (tab.config.getOrNull(SemanticsProperties.Selected) != true) ui.click(tab)
            ui.option("液态玻璃", selected = true)
            ui.cardSwitch(ToggleableState.On)
            val restored = persisted()
            assertEquals(cardsSaved, restored)

            // Separate production policy assertion, not a claim about rendered pixels/shaders.
            val restoredNavigation = restored.navigationMode(UiStyle.COUI)
            assertEquals(ThemeNavigation.GLASS, restoredNavigation)
            assertTrue(restoredNavigation.capturesNavigationBackdrop(visible = true, available = true))
            assertTrue(restored.glassCardsEnabled(UiStyle.COUI))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private class Host(private val activity: ComponentActivity) {
        private val decor get() = activity.window.decorView
        private data class Entry(val window: View, val node: SemanticsNode)

        private fun roots(): List<View> = (listOf(decor) + WindowInspector.getGlobalWindowViews() +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView })
            .distinctBy { System.identityHashCode(it) }.filter { it.isAttachedToWindow || it === decor }

        private fun tick() {
            fun exact(px: Int) = View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY)
            fun windowSpec(px: Int, cap: Int) = if (px == ViewGroup.LayoutParams.WRAP_CONTENT) {
                View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.AT_MOST)
            } else exact(if (px > 0) px else cap)
            repeat(3) {
                decor.measure(exact(360), exact(800))
                decor.layout(0, 0, 360, 800)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                // An off-device window can skip a hardware draw after same-size state changes.
                // Flush pending Compose placement before using real bounds and click actions.
                views(decor).firstOrNull { it.javaClass.name.endsWith(".AndroidComposeView") }?.let { view ->
                    view.javaClass.getMethod("measureAndLayoutForTest").invoke(view)
                }
                // Normally the window traversal already measures the separate dialog/popup.
                for (window in roots()) if (window !== decor && (window.width == 0 || window.height == 0)) {
                    val lp = window.layoutParams
                    window.measure(windowSpec(lp?.width ?: 0, 360), windowSpec(lp?.height ?: 0, 800))
                    window.layout(window.left, window.top, window.left + window.measuredWidth,
                        window.top + window.measuredHeight)
                }
            }
        }

        private fun views(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
        }

        private fun walk(node: SemanticsNode): Sequence<SemanticsNode> = sequence {
            yield(node)
            node.children.forEach { yieldAll(walk(it)) }
        }

        private fun tree(): List<Entry> = roots().flatMap { window ->
            views(window).filter { it.isAttachedToWindow && it.javaClass.name.endsWith(".AndroidComposeView") }
                .flatMap { view ->
                    val owner = view.javaClass.getMethod("getSemanticsOwner").invoke(view) as SemanticsOwner
                    walk(owner.rootSemanticsNode).map { Entry(window, it) }
                }.toList()
        }

        private fun labels(node: SemanticsNode): List<String> =
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

        private fun role(node: SemanticsNode) = node.config.getOrNull(SemanticsProperties.Role)
        private fun ready(node: SemanticsNode) = node.boundsInRoot.width > 0f && node.boundsInRoot.height > 0f
        private fun clickable(node: SemanticsNode) = ready(node) &&
            node.config.getOrNull(SemanticsActions.OnClick)?.action != null &&
            !node.config.contains(SemanticsProperties.Disabled)

        private fun dump(entries: List<Entry>) = entries.joinToString("\n") { (window, n) ->
            "${if (window === decor) "activity" else window.javaClass.simpleName}: ${labels(n)} ${role(n)} " +
                "selected=${n.config.getOrNull(SemanticsProperties.Selected)} " +
                "toggle=${n.config.getOrNull(SemanticsProperties.ToggleableState)} " +
                "click=${clickable(n)} ${n.boundsInRoot}"
        }

        private fun <T : Any> await(description: String, match: (List<Entry>) -> T?): T {
            repeat(40) {
                tick()
                match(tree())?.let { return it }
                Thread.sleep(18L) // Give DataStore's real IO dispatcher a chance between UI frames.
            }
            throw AssertionError("Missing or ambiguous $description\n${dump(tree())}")
        }

        fun node(label: String) = await(label) { entries ->
            entries.firstOrNull { ready(it.node) && label in labels(it.node) }?.node
        }

        fun control(label: String, expectedRole: Role? = null, value: String? = null) = await("control $label / $value") { entries ->
            entries.filter { (window, n) ->
                window === decor && label in labels(n) && clickable(n) &&
                    (expectedRole == null || role(n) == expectedRole) && (value == null || value in labels(n))
            }.singleOrNull()?.node
        }

        fun option(label: String, selected: Boolean) = await("dock option $label (selected=$selected)") { entries ->
            entries.filter { (window, n) ->
                window === decor && label in labels(n) && clickable(n) && role(n) == Role.RadioButton &&
                    n.config.getOrNull(SemanticsProperties.Selected) == selected
            }.singleOrNull()?.node
        }

        fun cardSwitch(state: ToggleableState) = await("液态玻璃卡片 switch ($state)") { entries ->
            val row = entries.filter { (window, n) ->
                window === decor && ready(n) && role(n) == Role.Switch && "液态玻璃卡片" in labels(n)
            }.singleOrNull()?.node
            // Miuix labels the outer preference row; its actual Switch owns ToggleableState.
            row?.let { walk(it).filter { n ->
                role(n) == Role.Switch && clickable(n) &&
                    n.config.getOrNull(SemanticsProperties.ToggleableState) == state
            }.singleOrNull() }
        }

        fun click(node: SemanticsNode) {
            assertTrue("Semantic OnClick for ${labels(node)}", node.config[SemanticsActions.OnClick].action!!.invoke())
        }
    }
}

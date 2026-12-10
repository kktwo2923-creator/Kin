package com.ktwo.cts.ui

import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.ktwo.cts.ui.theme.displayedWallpaper
import java.io.File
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
import androidx.compose.runtime.snapshots.Snapshot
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        val manual = ManualComposeHost(activity)
        val ctx = activity.applicationContext
        fun persisted() = runBlocking { withTimeout(5_000L) { Prefs.appearanceFlow(ctx).first() } }
        val themeVisible = kotlinx.coroutines.flow.MutableStateFlow(false)
        var themeVisits = 0
        try {
            runBlocking {
                Prefs.setUiStyle(ctx, UiStyle.COUI.key)
                Prefs.setThemeMode(ctx, ThemeMode.LIGHT.key)
                Prefs.setThemeMonet(ctx, false)
                // Non-default sentinels; do not set either COUI preference in the fixture.
                Prefs.setThemeNavigation(ctx, UiStyle.MIUIX.key, ThemeNavigation.FLOATING)
                Prefs.setThemeGlassCards(ctx, UiStyle.MIUIX.key, true)
                Prefs.setThemeNavigation(ctx, UiStyle.GLASS.key, ThemeNavigation.DOCKED)
                Prefs.setThemeGlassCards(ctx, UiStyle.GLASS.key, false)
            }
            val baseline = persisted()
            assertEquals(ThemeNavigation.FLOATING, baseline.miuixNavigation)
            assertTrue(baseline.miuixGlassCards)
            assertEquals(ThemeNavigation.DOCKED, baseline.glassNavigation)
            assertFalse(baseline.glassStyleCards)

            manual.setContent {
                val appearance by remember { Prefs.appearanceFlow(ctx) }.collectAsState(initial = baseline)
                val inTheme by themeVisible.collectAsState()
                CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                    AppTheme(
                        mode = ThemeMode.fromKey(appearance.mode),
                        uiStyle = UiStyle.fromKey(appearance.style),
                        snowTheme = appearance.visual == "snow",
                        appearance = appearance,
                    ) {
                        if (inTheme) KinThemeScreen(onBack = { themeVisible.value = false })
                        else AboutScreen(onOpenTheme = { themeVisits++; themeVisible.value = true })
                    }
                }
            }
            val ui = Host(activity, manual)
            fun enterTheme() {
                ui.node("应用设置")
                ui.click(ui.control("主题设置"))
            }
            fun chromeTab() = ui.control("底栏与材质", Role.Tab)

            enterTheme()
            ui.node("COUI · 浅色")
            val defaults = persisted()
            assertEquals(baseline, defaults)
            assertEquals(ThemeNavigation.GLASS, defaults.couiNavigation)
            assertTrue(defaults.couiGlassCards)
            assertNull(defaults.couiCardAlpha)

            ui.click(chromeTab())
            ui.node("底栏样式")
            ui.option("液态玻璃", selected = true)
            ui.click(ui.option("固定", selected = false))
            ui.option("固定", selected = true)
            val navigationSaved = defaults.copy(couiNavigation = ThemeNavigation.DOCKED)
            assertEquals("Only COUI navigation may change", navigationSaved, persisted())
            ui.click(ui.option("液态玻璃", selected = false))
            ui.option("液态玻璃", selected = true)
            assertEquals(defaults, persisted())

            ui.scrollPage(176f)
            ui.click(ui.cardSwitch(ToggleableState.On))
            ui.cardSwitch(ToggleableState.Off)
            val cardsSaved = defaults.copy(couiGlassCards = false)
            assertEquals("Only COUI cards may change", cardsSaved, persisted())

            // Remove the real settings composition, then reopen from the real About action.
            ui.click(ui.control("返回"))
            enterTheme()
            assertEquals(2, themeVisits)
            ui.node("COUI · 浅色")
            val tab = chromeTab()
            if (tab.config.getOrNull(SemanticsProperties.Selected) != true) ui.click(tab)
            ui.option("液态玻璃", selected = true)
            ui.scrollPage(130f)
            ui.cardSwitch(ToggleableState.Off)
            val restored = persisted()
            assertEquals(cardsSaved, restored)

            // Separate production policy assertion, not a claim about rendered pixels/shaders.
            val restoredNavigation = restored.navigationMode(UiStyle.COUI)
            assertEquals(ThemeNavigation.GLASS, restoredNavigation)
            assertTrue(restoredNavigation.capturesNavigationBackdrop(visible = true, available = true))
            assertFalse(restored.glassCardsEnabled(UiStyle.COUI))
        } finally {
            manual.close()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun headerAndDecodedPhotoStayVisibleAcrossAllStyles() {
        val ctl = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val act = ctl.get()
        val ctx = act.applicationContext
        val album = File(ctx.filesDir, "theme-wallpapers").apply { mkdirs() }
        val fixture = File(album, "wallpaper-96550c54-9dc6-41c8-9368-e9a396c58733.jpg")
        try {
            Bitmap.createBitmap(36, 54, Bitmap.Config.ARGB_8888).useBitmap { photo ->
                photo.eraseColor(android.graphics.Color.rgb(64, 131, 207))
                fixture.outputStream().use { assertTrue(photo.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            }
            // Windows Robolectric has no Android ImageDecoder provider bridge. Seed the exact
            // private JPEG/pointer format produced by the picker, then test real decoding and layout.
            runBlocking { Prefs.setWallpaperUri(ctx, fixture.absolutePath) }
            val saved = runBlocking { withTimeout(5_000L) { Prefs.appearanceFlow(ctx).first().wallpaper } }
            assertEquals(fixture.absolutePath, saved)
            val decoded = decodeThemeWallpaper(ctx, saved, 520)
            assertNotNull("Saved JPEG could not be decoded by the shared loader: ${fixture.length()} bytes", decoded)
            val image = requireNotNull(decoded).asImageBitmap()
            assertEquals(36, decoded.width)
            assertEquals(54, decoded.height)
            assertTrue(android.graphics.Color.blue(decoded.getPixel(18, 27)) > 170)
            assertNull(decodeThemeWallpaper(ctx, "$saved.missing", 520))
            // Separate host surfaces avoid testing a background through a full-screen Scaffold's
            // accessibility occlusion. Interactive setting changes are covered by the preceding test.
            val starts = mutableMapOf<UiStyle, Float>()
            for (style in UiStyle.entries) {
                val home = Robolectric.buildActivity(ComponentActivity::class.java).setup()
                try {
                    home.get().setContent {
                        CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                            AppTheme(mode = ThemeMode.LIGHT, uiStyle = style, snowTheme = true,
                                appearance = KinAppearance(style = style.key)) {
                                Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent,
                                    topBar = { KinHomeHeader() }) { pad ->
                                    Box(Modifier.padding(pad).padding(top = 8.dp).fillMaxWidth().height(60.dp)
                                        .testTag("kin.test.first-card.${style.key}"))
                                }
                            }
                        }
                    }
                    val ui = Host(home.get())
                    starts[style] = ui.tag("kin.test.first-card.${style.key}").boundsInRoot.top
                    ui.node("OnePlus V Pro")
                } finally { home.pause().stop().destroy() }
                val backgroundHost = Robolectric.buildActivity(ComponentActivity::class.java).setup()
                val roleBackground = java.util.concurrent.atomic.AtomicInteger()
                try {
                    val appearance = KinAppearance(style = style.key, visual = "snow", wallpaper = saved,
                        miuixWallpaper = style == UiStyle.MIUIX)
                    assertEquals(saved, appearance.displayedWallpaper(style))
                    backgroundHost.get().setContent {
                        CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                            AppTheme(mode = ThemeMode.LIGHT, uiStyle = style, snowTheme = true, appearance = appearance) {
                                val bg = androidx.compose.material3.MaterialTheme.colorScheme.background
                                androidx.compose.runtime.SideEffect { roleBackground.set(bg.toArgb()) }
                                WallpaperBackgroundLayer(null, image)
                            }
                        }
                    }
                    val ui = Host(backgroundHost.get())
                    val image = ui.tag("kin.wallpaper.image", style.key)
                    assertTrue("${style.key} wallpaper bounds: ${image.boundsInRoot}",
                        image.boundsInRoot.width >= 359f && image.boundsInRoot.height >= 799f)
                    val px = ui.centerPixel()
                    val bg = roleBackground.get()
                    val delta = listOf(16, 8, 0).maxOf { shift ->
                        kotlin.math.abs(((px shr shift) and 255) - ((bg shr shift) and 255))
                    }
                    assertTrue("${style.key} photo must alter actual background pixel, delta=$delta", delta >= 12)
                } finally { backgroundHost.pause().stop().destroy() }
            }
            assertTrue(starts.toString(), starts.values.all { it in 71f..110f })
            assertTrue(starts.toString(), starts.values.max() - starts.values.min() <= 1f)
        } finally {
            fixture.delete()
            ctl.pause().stop().destroy()
        }
    }

    private inline fun Bitmap.useBitmap(block: (Bitmap) -> Unit) {
        try { block(this) } finally { recycle() }
    }

    private class Host(private val activity: ComponentActivity, private val manual: ManualComposeHost? = null) {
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
                Snapshot.sendApplyNotifications()
                decor.measure(exact(360), exact(800))
                decor.layout(0, 0, 360, 800)
                if (manual != null) {
                    manual.measure(360, 800)
                    repeat(3) { manual.frame() }
                } else shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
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
                "tag=${n.config.getOrNull(SemanticsProperties.TestTag)} click=${clickable(n)} ${n.boundsInRoot}"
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

        fun tag(value: String, style: String = ""): SemanticsNode = await("tag $value ($style)") { entries ->
            entries.firstOrNull { ready(it.node) && it.node.config.getOrNull(SemanticsProperties.TestTag) == value }?.node
        }

        fun noTag(value: String) = await("removed tag $value") { entries ->
            if (entries.none { it.node.config.getOrNull(SemanticsProperties.TestTag) == value }) Unit else null
        }

        fun centerPixel(): Int {
            repeat(2) { tick() }
            val bitmap = Bitmap.createBitmap(360, 800, Bitmap.Config.ARGB_8888)
            return try {
                decor.draw(android.graphics.Canvas(bitmap))
                bitmap.getPixel(180, 400)
            } finally { bitmap.recycle() }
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

        fun scrollPage(dy: Float) {
            val scroll = await("scrollable theme page") { entries ->
                entries.firstOrNull { (window, node) -> window === decor && ready(node) &&
                    node.config.getOrNull(SemanticsActions.ScrollBy)?.action != null &&
                    node.config.contains(SemanticsProperties.VerticalScrollAxisRange) }?.node
            }
            assertTrue(scroll.config[SemanticsActions.ScrollBy].action!!.invoke(0f, dy))
        }

        fun click(node: SemanticsNode) {
            assertTrue("Semantic OnClick for ${labels(node)}", node.config[SemanticsActions.OnClick].action!!.invoke())
        }
    }
}

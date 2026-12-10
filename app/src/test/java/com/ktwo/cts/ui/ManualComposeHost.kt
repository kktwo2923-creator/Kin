package com.ktwo.cts.ui

import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** Own the frame clock in hosted tests rather than rely on hardware window vsync. */
internal class ManualComposeHost(activity: ComponentActivity) : AutoCloseable {
    private val job = Job()
    private val clock = BroadcastFrameClock()
    private val scope = CoroutineScope(Dispatchers.Main.immediate + job + clock)
    private val recomposer = Recomposer(scope.coroutineContext)
    private val view = ComposeView(activity)
    private var timeNanos = 0L

    init {
        view.setParentCompositionContext(recomposer)
        activity.setContentView(view)
        scope.launch(start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
    }

    fun setContent(content: @Composable () -> Unit) = view.setContent(content)

    fun frame() {
        Snapshot.sendApplyNotifications()
        val looper = shadowOf(Looper.getMainLooper())
        looper.idle()
        timeNanos += 16_666_667L
        clock.sendFrame(timeNanos)
        looper.idleFor(Duration.ofMillis(17))
    }

    fun measure(width: Int, height: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
    }

    override fun close() {
        view.disposeComposition()
        recomposer.cancel()
        job.cancel()
        shadowOf(Looper.getMainLooper()).idle()
    }
}

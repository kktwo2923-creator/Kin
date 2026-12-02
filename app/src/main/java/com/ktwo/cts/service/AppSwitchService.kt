package com.ktwo.cts.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import com.ktwo.cts.root.RootShell
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 无障碍服务:监听窗口焦点变化(TYPE_WINDOW_STATE_CHANGED),把前台包名推给 daemon
 * (写 /sdcard/Android/Kin/topapp.txt,daemon inotify 即时消费)。
 *
 * 定位是 daemon dumpsys 轮询的"加速器":启用后 daemon 直接用推送值(零 dumpsys popen、零延迟);
 * 未启用/被杀时推送变陈旧,daemon 自动回退自身 dumpsys 检测,不影响"不开 App 也能用"。
 * 系统UI/输入法等非应用窗口会频繁触发本事件, 必须忽略, 否则 topapp.txt 会被 systemui 等刷屏覆盖。
 * 其余过滤(黑名单/小窗/游戏保活)交给 daemon。参考 Scene(helloklf/vtools)AppSwitchHandler 的事件来源。
 */
class AppSwitchService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private val bg = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "kin-a11y-io").apply { isDaemon = true }
    }
    // WMS 焦点校验在独立线程执行，避免阻塞无障碍主线程。用它兜住切换事件/窗口快照不同步。
    private val focusProbe = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "kin-focus-probe").apply { isDaemon = true }
    }
    private val focusProbeRunning = AtomicBoolean(false)
    @Volatile private var lastFocusProbeAtMs = 0L
    private var lastPkg: String = ""
    private val focusPoll = object : Runnable {
        override fun run() {
            if (isInteractive()) probeWindowFocus()
            main.postDelayed(this, FOCUS_POLL_MS)
        }
    }
    // 切换动画期间 windows 可能暂时仍返回旧的最大窗口；保留明确的窗口状态事件包名，
    // 防止旧窗口快照覆盖刚切入的微信等前台应用。
    private var pendingEventPkg: String? = null

    // 息屏判定: 息屏时前台不会变, 且 daemon 息屏本就不读前台 —— 此时重推 topapp.txt 只会每 2s 白白
    // 唤醒 daemon(用户反馈"息屏还一直检测前台")。故息屏不写, 亮屏后心跳/事件自然恢复推送。
    private val power by lazy { getSystemService(Context.POWER_SERVICE) as android.os.PowerManager }
    private fun isInteractive(): Boolean = runCatching { power.isInteractive }.getOrDefault(true)

    // 非应用窗口忽略集: 这些包频繁触发窗口事件却不是"前台应用", 推了会盖掉真实前台
    private val ignore = mutableSetOf(
        "com.android.systemui", "com.oplus.systemui", "com.coloros.systemui",
        "android", "com.android.intentresolver",
    )

    private fun loadImePackages() {
        runCatching {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.inputMethodList.forEach { ignore.add(it.packageName) }
        }
    }

    private fun shouldIgnore(pkg: String): Boolean =
        pkg.isEmpty() || !pkg.contains('.') || pkg in ignore

    /** 通过系统 mFocusedApp 复核当前窗口焦点，最多每秒发起一次，单次命令 1 秒硬超时。 */
    private fun probeWindowFocus() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastFocusProbeAtMs < 1_000L) return
        if (!focusProbeRunning.compareAndSet(false, true)) return
        lastFocusProbeAtMs = now
        focusProbe.execute {
            try {
                val out = RootShell.execTimed(1,
                    "dumpsys window visible-apps 2>/dev/null | grep -m1 'mFocusedApp='")
                val pkg = Regex("\\bu\\d+\\s+([A-Za-z][A-Za-z0-9._]+)/")
                    .find(out)?.groupValues?.getOrNull(1)
                if (!pkg.isNullOrBlank() && !shouldIgnore(pkg) && pkg != lastPkg && isInteractive()) {
                    main.post { push(pkg) }
                }
            } catch (_: Throwable) {
                // WMS 取不到时继续使用 AccessibilityEvent/窗口列表，不阻断服务。
            } finally {
                focusProbeRunning.set(false)
            }
        }
    }

    // 心跳:前台长时间不变时无障碍不再回调,定时重推让 daemon 端推送值保持新鲜(否则 daemon 回退 dumpsys)。
    // 重推前【重新枚举窗口】而不是盲推 lastPkg: 若切换瞬间的事件被漏掉(节流/系统丢事件),
    // lastPkg 是旧应用, 盲推会让 daemon 永远以为"推送新鲜且没换应用" —— 心跳自检后最多 2s 自愈。
    private val heartbeat = object : Runnable {
        override fun run() {
            // 息屏跳过重推(只保留轻量 Handler 计时, 不做 root 写 / 不唤醒 daemon); 亮屏后下一拍自然恢复。
            if (isInteractive()) {
                // 窗口状态事件比切换动画期间的窗口列表快；优先消费事件包名，
                // 避免旧的最大窗口把新前台覆盖回上一个应用。
                val eventPkg = pendingEventPkg
                pendingEventPkg = null
                val cur = eventPkg ?: mainAppFromWindows()
                if (cur != null && cur != lastPkg) push(cur)
                else if (lastPkg.isNotEmpty()) RootShell.pushTopApp(lastPkg)  // 仅刷新鲜度
                maybePushHeadroom()   // P2-⑧ ADPF 热余量: 与前台推送同栖(守护存活时本服务仍在跑)
            }
            main.postDelayed(this, HEARTBEAT_MS)
        }
    }

    // P2-⑧ ADPF 热余量: ~15s 读一次 getThermalHeadroom(10) 推给守护(root 写放后台线程, 不卡主线程)。
    // 放在无障碍心跳里 —— 它才是守护存活时仍在运行的伴生组件(ScheduleService 见守护存活会自停)。
    private var lastHrMs = 0L
    private fun maybePushHeadroom() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastHrMs < 15_000L) return
        lastHrMs = now
        if (android.os.Build.VERSION.SDK_INT < 30) return
        val hr = runCatching { power.getThermalHeadroom(10) }.getOrDefault(Float.NaN)
        if (hr.isNaN() || hr < 0f) return                 // 限频/不支持 → 不推(守护 30s 后作废旧值)
        bg.execute { runCatching { RootShell.writeThermalHeadroom(hr) } }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        loadImePackages()
        push(mainAppFromWindows())   // 启用后立刻推一次, 不必等下次切换
        // 服务可能被系统解绑后重连: 先摘旧心跳链/挂起的尾沿补评再挂新的, 保证任意时刻只有一条
        main.removeCallbacks(heartbeat)
        main.removeCallbacks(trailingEval)
        main.removeCallbacks(focusPoll)
        trailingQueued = false
        main.postDelayed(heartbeat, HEARTBEAT_MS)
        main.postDelayed(focusPoll, FOCUS_POLL_MS)
    }

    private var lastEvalMs = 0L
    private var trailingQueued = false

    // 节流的尾沿补评: 切换应用时事件在几百毫秒内连发, 首个事件评估时切换动画未完成、
    // 窗口列表里面积最大的还是【旧应用】; 若把窗口期内后续事件直接丢弃, "反映新前台的最后一发"
    // 就没了 → topapp.txt 卡在旧应用(心跳又不断重推旧值保新鲜, daemon 永远不回退 dumpsys)。
    // 故节流期内只标记, 安静后统一补评一次, 保证最终状态一定被推送。
    private val trailingEval = Runnable {
        trailingQueued = false
        lastEvalMs = android.os.SystemClock.uptimeMillis()
        val eventPkg = pendingEventPkg
        pendingEventPkg = null
        (eventPkg ?: mainAppFromWindows())?.let { push(it) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            e.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED) return
        // typeWindowsChanged 触发频繁: 节流避免主线程频繁枚举窗口造成卡顿; 被节流的事件不丢, 尾沿补评
        // 只有 TYPE_WINDOW_STATE_CHANGED 才代表某个 Activity 刚获得窗口状态；
        // TYPE_WINDOWS_CHANGED 会携带旧窗口/系统窗口包名，不能拿它覆盖已记录的切换事件。
        val eventPkg = if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            e.packageName?.toString() else null
        if (!shouldIgnore(eventPkg.orEmpty())) pendingEventPkg = eventPkg
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastEvalMs < 300) {
            if (!trailingQueued) {
                trailingQueued = true
                main.postDelayed(trailingEval, 300)   // 尾沿补评: 450→300ms, 切换更跟手
            }
            return
        }
        lastEvalMs = now
        val eventCandidate = pendingEventPkg
        pendingEventPkg = null
        // 明确事件优先；没有事件包名时才用面积最大的窗口作为多窗口兜底。
        push(eventCandidate ?: mainAppFromWindows())
    }

    private fun push(pkg: String?) {
        val p = pkg.orEmpty()
        if (p == lastPkg || shouldIgnore(p)) return
        lastPkg = p
        foreground = p   // 进程内前台缓存照常更新(供 NotifyService 零 root 读)
        // 仅亮屏时写 topapp.txt: 息屏 daemon 不读前台, 写了只会无谓唤醒 daemon。
        if (isInteractive()) RootShell.pushTopApp(p)
    }

    /** 枚举所有窗口, 取面积最大的应用窗口的包名 = 全屏主应用(小窗面积小, 不会胜出)。 */
    private fun mainAppFromWindows(): String? {
        val wins = runCatching { windows }.getOrNull() ?: return null
        val r = android.graphics.Rect()
        var best: String? = null
        var bestArea = 0L
        try {
            for (w in wins) {
                try {
                    if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue
                    w.getBoundsInScreen(r)
                    val area = r.width().toLong() * r.height().toLong()
                    if (area <= bestArea) continue
                    val root = runCatching { w.root }.getOrNull()
                    try {
                        val pkg = root?.packageName?.toString() ?: continue
                        if (pkg.isEmpty() || shouldIgnore(pkg)) continue
                        bestArea = area
                        best = pkg
                    } finally {
                        // API 33+ 标记过时, 但仍要归还窗口/节点, 否则无障碍长驻会攒 Binder 引用。
                        @Suppress("DEPRECATION")
                        runCatching { root?.recycle() }
                    }
                } finally {
                    @Suppress("DEPRECATION")
                    runCatching { w.recycle() }
                }
            }
        } catch (_: Throwable) {
            // 单个窗口 recycle 失败不影响已经选出的包名
        }
        return best
    }

    // 服务被系统解绑时允许重新绑定(无障碍服务异常后自动恢复)
    override fun onUnbind(intent: android.content.Intent?): Boolean = true

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        main.removeCallbacks(heartbeat)
        main.removeCallbacks(trailingEval)
        main.removeCallbacks(focusPoll)
        bg.shutdown()
        focusProbe.shutdownNow()
    }

    companion object {
        private const val HEARTBEAT_MS = 2_000L
        private const val FOCUS_POLL_MS = 1_000L

        /** 最近一次焦点包名(无障碍在进程内即时可得, 供通知服务零 root 读取); 服务未启用时为空。 */
        @Volatile var foreground: String = ""
            private set

        /** 当前无障碍服务是否已被用户启用。 */
        fun isEnabled(ctx: Context): Boolean {
            val flat = Settings.Secure.getString(
                ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val full = ComponentName(ctx, AppSwitchService::class.java).flattenToString()
            val short = ComponentName(ctx, AppSwitchService::class.java).flattenToShortString()
            return flat.split(':').any { it.equals(full, true) || it.equals(short, true) }
        }
    }
}

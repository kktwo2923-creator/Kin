// 线程规则守护(AppOpt 式执行层): 前台应用命中已配置规则时, 每 3 秒把其线程按
// 「线程名通配 → 核区间」taskset 绑核(周期重申, 覆盖新出生线程/系统改回)。
// 规则来自 ThreadAllocRuleStore; 全部规则被删空时自动退出。需要 Root, 无 root 空转不打扰。
package com.ktwo.cts.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.ktwo.cts.R
import com.ktwo.cts.data.TaRule
import com.ktwo.cts.data.ThreadAllocRuleStore
import com.ktwo.cts.data.ThreadAllocRules
import com.ktwo.cts.data.ThreadAllocator
import com.ktwo.cts.root.RootShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ThreadRuleService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var rules: Map<String, List<TaRule>> = emptyMap()
    @Volatile private var blacklist: Set<String> = emptySet()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIF_ID, buildNotif())
        scope.launch {
            // 绑核执行权归 Kin 守护(前台由 App 无障碍推送精准驱动 + 周期覆盖新线程):
            // 守护在跑时本服务立即退出, 不做重复的前台检测/绑核; 仅在守护缺席
            // (未刷模块/守护被杀)时才作为兜底执行层工作。
            val daemonAlive = kotlinx.coroutines.withContext(Dispatchers.IO) {
                runCatching { RootShell.daemonAlive() }.getOrDefault(false)
            }
            if (daemonAlive) {
                stopSelf()
                return@launch
            }
            // 订阅规则表: 变化即生效; 清空则自动退出
            launch {
                ThreadAllocRuleStore.flow(this@ThreadRuleService).collect { m ->
                    rules = m
                    if (m.isEmpty()) stopSelf()
                }
            }
            // 订阅应用黑名单: 黑名单中的应用即使配了规则也不绑核(与守护语义一致)
            launch {
                com.ktwo.cts.data.ThreadAllocCfg.blacklistPkgsFlow(this@ThreadRuleService)
                    .collect { blacklist = it }
            }
            loop()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    // ── 主循环: 3s 一拍(AppOpt/守护同款节奏), 前台命中规则才动手 ──
    private suspend fun loop() {
        var fgDetector: ForegroundDetector? = null
        var tick = 0L
        while (scope.isActive) {
            runCatching {
                var fg = AppSwitchService.foreground
                if ((fg.isEmpty() || fg == packageName) && tick % 3 == 0L) {
                    val d = fgDetector ?: ForegroundDetector(this).also { fgDetector = it }
                    fg = runCatching { d.currentForegroundPackage() }.getOrNull().orEmpty()
                }
                if (fg.isNotEmpty() && fg != packageName) applyFor(fg)
            }
            tick++
            delay(3000)
        }
    }

    /**
     * 对前台应用应用规则:
     *  - 匹配包名的全部进程(主进程 + :render/:push 等子进程, 用完整进程名匹配 pkg:sub 键);
     *  - 每条线程按序取第一条命中的通配规则; 线程名规则都未命中时落到包默认(thread="");
     *  - 用一条 root shell 枚举 /proc/<pid>/task 与 comm(应用自身进程读不到其它 UID 的 procfs,
     *    Android 9+ hidepid 下 File API 一律返回 null, 必须走 root), 匹配后合并成单次 root taskset。
     */
    private fun applyFor(fgPkg: String) {
        if (rules.isEmpty() || !RootShell.isRooted()) return
        val base = fgPkg.substringBefore(':')
        if (base in blacklist) return   // 应用黑名单: 不执行线程分配
        // 该应用相关的规则键: 包名 + 任意 base:xxx 子进程键
        val relevantKeys = rules.keys.filter { it == base || it.startsWith("$base:") }
        if (relevantKeys.isEmpty()) return

        // ① root 枚举 base 包的所有进程 pid(pidof 会给出主+子进程全部 pid)。
        //    base 来自前台包名, 仍按包名字符过滤 + 单引号包裹, 防拼进 root shell。
        if (base.isEmpty() || !base.all { it.isLetterOrDigit() || it == '.' || it == '_' }) return
        val pids = runCatching {
            RootShell.exec("pidof '$base' 2>/dev/null").trim()
                .split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }
        }.getOrDefault(emptyList())
        if (pids.isEmpty()) return

        val sb = StringBuilder()
        var n = 0
        for (pid in pids) {
            // ② 该 pid 的完整进程名(cmdline 首段, 形如 com.x.y 或 com.x.y:push)
            val procName = runCatching {
                RootShell.exec("cat /proc/$pid/cmdline 2>/dev/null")
                    .substringBefore('\u0000').substringBefore(' ').trim()
            }.getOrDefault("").ifEmpty { base }
            // ③ 选规则: 优先完整进程名键(pkg:sub), 否则退包名键
            val rs = rules[procName] ?: rules[base] ?: continue
            if (rs.isEmpty()) continue
            val threadRules = rs.filter { it.thread.isNotEmpty() }
            val defaultRule = rs.firstOrNull { it.thread.isEmpty() }

            // ④ root 一次列出该 pid 全部 tid + comm(分行避免线程名含空格污染)
            val out = runCatching {
                RootShell.exec(
                    "for t in /proc/$pid/task/[0-9]*; do " +
                        "echo \"\$(basename \$t) \$(cat \$t/comm 2>/dev/null)\"; done"
                )
            }.getOrDefault("")
            if (out.isBlank()) continue

            for (line in out.lineSequence()) {
                val sp = line.indexOf(' ')
                if (sp <= 0) continue
                val tid = line.substring(0, sp).toIntOrNull() ?: continue
                val comm = line.substring(sp + 1).trim()
                if (comm.isEmpty()) continue
                val rule = threadRules.firstOrNull { ThreadAllocRules.globMatch(it.thread, comm) }
                    ?: defaultRule ?: continue
                val cpus = ThreadAllocator.parseCpuList(rule.cpus)
                if (cpus.isEmpty()) continue
                // 掩码支持到 63 核(Long), 避免 >30 核被静默丢弃
                var mask = 0L
                cpus.forEach { c -> if (c in 0..63) mask = mask or (1L shl c) }
                if (mask == 0L) continue
                sb.append("taskset -p ").append(java.lang.Long.toHexString(mask)).append(' ')
                    .append(tid).append(" >/dev/null 2>&1\n")
                n++
            }
        }
        if (n > 0) runCatching { RootShell.execSilent(sb.toString()) }
    }

    private fun buildNotif(): Notification {
        val mgr = getSystemService(NotificationManager::class.java)
        if (mgr?.getNotificationChannel(CH_ID) == null) {
            mgr?.createNotificationChannel(
                NotificationChannel(CH_ID, "线程规则守护", NotificationManager.IMPORTANCE_MIN)
                    .apply { setShowBadge(false) }
            )
        }
        return NotificationCompat.Builder(this, CH_ID)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("线程规则守护运行中")
            .setContentText("前台应用命中规则时自动绑核")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CH_ID = "cts_thread_rules"
        private const val NOTIF_ID = 0x6CB2

        fun start(ctx: Context) {
            runCatching {
                ctx.startForegroundService(Intent(ctx, ThreadRuleService::class.java))
            }
        }
        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, ThreadRuleService::class.java)) }
        }
    }
}

package com.ktwo.cts.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ktwo.cts.data.Prefs
import com.ktwo.cts.root.RootShell
import kotlinx.coroutines.*

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        // 本接收器在清单里 exported=true(否则部分 ROM 投递不到开机广播)。显式 Intent 不受
        // intent-filter 约束: 任意第三方应用都能直接 StartService 一个自定义 action 打到本组件,
        // 从而触发下面的 root 配置回写 / 前台服务拉起。这里按 action 白名单拦掉非开机广播。
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> Unit
            // QUICKBOOT_POWERON 是厂商自定义广播, 不是系统 protected-broadcast: 任何 App 都能
            // 显式 setComponent 打进来。只在 OPPO 系机型上接受(本模块的适配范围), 其它厂商忽略。
            "android.intent.action.QUICKBOOT_POWERON" -> {
                val m = android.os.Build.MANUFACTURER.lowercase()
                if (m != "oneplus" && m != "oppo" && m != "realme") return
            }
            else -> return
        }
        val pending = goAsync()
        // goAsync 协程只做即时动作, 受 10s 限制; 耗时的延迟补偿/重试交独立 daemon 线程, 避免阻塞超时。
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // AI/ 子目录迁移: 老版本运行数据在 CTS_DIR 根目录, 先搬进 AI/ 再做后续读操作
                runCatching { RootShell.migrateAiDirIfNeeded() }
                restoreUserConfig(ctx)   // 数据恢复与自启开关无关, 始终执行(仅即时写一次)
                // 开机把当前付费状态同步给守护(App 是付费权威, 守护据此知道是否已付费)
                if (RootShell.isRooted()) com.ktwo.cts.license.License.pushEntitlementToDaemon()
                // 重新断言无障碍授权: 部分 ROM 重启会掉 sideload 应用的无障碍, root 写回 secure settings
                if (Prefs.a11yWanted(ctx) && RootShell.isRooted()) RootShell.setAccessibility(true)
                // 刷新率手动锁定重应用(ColorOS 重启会复位刷新率档位)。OEM 显示服务在 BOOT_COMPLETED
                // 后才起, 一次写常被它覆盖 → 立即写一次; 晚 9s 的补偿重写交给下方 daemon 线程。
                val rr = Prefs.refreshRate(ctx)
                if (rr > 0 && RootShell.isRooted()) RootShell.setRefreshRate(ctx, rr)
                if (Prefs.autostart(ctx)) {
                    if (Prefs.enabled(ctx) && !RootShell.daemonAlive()) ScheduleService.start(ctx)
                    if (Prefs.notifyEnabled(ctx)) NotifyService.start(ctx)
                }
                // 悬浮监视器: 开机若有已启用的窗且有悬浮窗权限, 拉起服务恢复
                if (Prefs.enabledOverlayTypes(ctx).isNotEmpty() &&
                    android.provider.Settings.canDrawOverlays(ctx)) {
                    com.ktwo.cts.overlay.FloatWindowService.sync(ctx)
                }
            } finally { pending.finish() }
        }
        // 延迟补偿线程: 把"等待系统就绪后再重写"类耗时操作从 goAsync 协程拆出,
        // 避免 goAsync 的 10s 限制; daemon 线程不阻塞主流程。
        // 注意两段是【串行】的: 恢复配置先睡 5s, 刷新率再睡 9s —— 刷新率实际在 t≈14s 才写,
        // 不是注释早期写的 9s。要更早写就把刷新率那段提到前面, 但会和 restoreFromBackup 抢 su 会话。
        Thread {
            // 覆盖"模块拷贝略晚于 BOOT_COMPLETED"的竞态: 延迟 5s 再写一次配置 + 设置
            runCatching {
                if (RootShell.isRooted()) {
                    Thread.sleep(5000)
                    kotlinx.coroutines.runBlocking {
                        com.ktwo.cts.data.KinSettings.restoreFromBackup(ctx)
                    }
                }
            }
            // OEM 显示服务在 BOOT_COMPLETED 后才起, 一次写刷新率常被覆盖; 延迟 9s 再写一次
            runCatching {
                val rr = kotlinx.coroutines.runBlocking { Prefs.refreshRate(ctx) }
                if (rr > 0 && RootShell.isRooted()) {
                    Thread.sleep(9000)
                    RootShell.setRefreshRate(ctx, rr)
                }
            }
        }.apply { isDaemon = true }.start()
    }

    /**
     * 模块开机/更新脚本可能用默认 config.json 覆盖 sdcard 上的用户配置。
     * BOOT_COMPLETED 晚于模块拷贝, 用 App 私有备份即时写回, 触发 daemon inotify 热重载。
     * 覆盖层架构: config_backup(频率表等) + settings_backup(所有 App 开关/智能设置)两份都恢复。
     * 走 KinSettings.restoreFromBackup: 与 App 写入器同一把锁, 不会把旧备份横插进正在进行的保存。
     * 延迟 5s 的补偿重写已交给独立 daemon 线程, 不在此阻塞 goAsync 协程。
     */
    private suspend fun restoreUserConfig(ctx: Context) {
        if (!RootShell.isRooted()) return
        runCatching { com.ktwo.cts.data.KinSettings.restoreFromBackup(ctx) }
    }
}

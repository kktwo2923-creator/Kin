package com.ktwo.cts

import android.app.Application
import com.topjohnwu.superuser.Shell

class CtsApp : Application() {
    companion object {
        init {
            Shell.enableVerboseLogging = BuildConfig.DEBUG
            Shell.setDefaultBuilder(
                Shell.Builder.create()
                    .setFlags(Shell.FLAG_REDIRECT_STDERR)
                    .setTimeout(10)
            )
        }
    }
    override fun onCreate() {
        super.onCreate()
        installCrashLogger()
        // 异步预热 shell,避免首次切换卡顿;同时识别 SoC 并缓存进程内供 CPU 面板直接用
        Shell.getShell {
            Thread {
                runCatching { com.ktwo.cts.root.RootShell.detectSoc() }
                // AI/ 子目录迁移: 老版本运行数据在 CTS_DIR 根目录, 统一搬进 AI/, 早于任何 perapp 读取
                runCatching { com.ktwo.cts.root.RootShell.migrateAiDirIfNeeded() }
                // 自动 root 授权无障碍前台推送: 未启用则用 root 写 secure settings 开启, 省去手动去系统设置。
                runCatching {
                    if (com.ktwo.cts.root.RootShell.isRooted()
                        && !com.ktwo.cts.service.AppSwitchService.isEnabled(this@CtsApp)
                    ) {
                        com.ktwo.cts.root.RootShell.setAccessibility(true)
                        kotlinx.coroutines.runBlocking {
                            com.ktwo.cts.data.Prefs.setA11yWanted(this@CtsApp, true)
                        }
                    }
                }
            }.start()
        }
    }

    /** 崩溃堆栈经 root+base64 写到 app_crash.log,可在日志页查看;写完交还系统默认处理器。 */
    private fun installCrashLogger() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            // 崩溃路径上同步新建 su 会话会卡授权窗/超时乃至 ANR, 所以 /sdcard 那份仍走后台线程;
            // 但也不能全靠异步: 下面紧接着交给系统默认处理器会立刻杀进程, daemon 线程往往还没被调度,
            // 日志就永久丢了。折中 —— 先在崩溃线程同步写一份 App 私有目录(纯本地 append, 无 IPC/root),
            // 再异步补一份到 /sdcard(供日志页与 root 视角查看)。
            val sw = java.io.StringWriter()
            runCatching { e.printStackTrace(java.io.PrintWriter(sw)) }
            val ts = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                .format(java.util.Date())
            val text = "==== APP CRASH $ts thread=${t.name} ====\n$sw\n"
            runCatching { java.io.File(filesDir, "app_crash.log").appendText(text) }

            Thread {
                runCatching {
                    // 崩溃线程同步新建 su 会话会卡授权窗/超时乃至 ANR;只复用已存活的 shell。
                    val shell = Shell.getCachedShell()
                    if (shell != null && shell.isAlive) {
                        val b64 = android.util.Base64.encodeToString(
                            text.toByteArray(), android.util.Base64.NO_WRAP,
                        )
                        Shell.cmd(
                            "mkdir -p /sdcard/Android/Kin; " +
                                "echo '$b64' | base64 -d >> /sdcard/Android/Kin/app_crash.log",
                        ).exec()
                    }
                }
            }.apply { isDaemon = true }.start()
            prev?.uncaughtException(t, e)
        }
    }
}

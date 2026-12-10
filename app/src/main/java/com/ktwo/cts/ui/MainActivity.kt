package com.ktwo.cts.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.ktwo.cts.BuildConfig
import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.data.Prefs
import com.ktwo.cts.license.KinActivity
import com.ktwo.cts.license.License
import com.ktwo.cts.root.RootShell
import com.ktwo.cts.service.NotifyService
import com.ktwo.cts.ui.theme.AppTheme
import com.ktwo.cts.ui.theme.LocalDarkMode
import com.ktwo.cts.ui.theme.LocalEnableFloatingBottomBar
import com.ktwo.cts.ui.theme.LocalEnableFloatingBottomBarBlur
import com.ktwo.cts.ui.theme.ThemeMode
import com.ktwo.cts.ui.theme.UiStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) { KinActivity.trackForeground(applicationContext) }
        }
        // 不在主线程 runBlocking 读 DataStore(冷启动卡顿/ANR 风险), 改协程异步
        lifecycleScope.launch {
            runCatching {
                if (Prefs.notifyEnabled(this@MainActivity)) NotifyService.start(this@MainActivity)
            }
            // Thread-rule service is no longer started by the app.
        }
        // 生成 pkg→App名字 映射给守护(让日志把包名显示成 App 名字); 枚举应用较重放 IO, 无 root 静默失败
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                val pm = packageManager
                val labels = pm.getInstalledApplications(0).associate {
                    it.packageName to pm.getApplicationLabel(it).toString()
                }
                RootShell.writeAppLabels(labels)
            }
        }
        // 捐赠版:打开即验(LicenseGate 负责)+ 联网恢复立刻验(下面登记);离线不锁,被吊销则红屏锁定并停守护。
        // 公益版(NO_LICENSE):彻底跳过,不登记自动复验。
        if (!BuildConfig.NO_LICENSE) {
            runCatching { License.installAutoRevalidation(this) }
        }
        enableEdgeToEdge()
        setContent {
            val ctx = LocalContext.current
            val appearanceFlow = remember(ctx) { Prefs.appearanceFlow(ctx) }
            val appearance by appearanceFlow.collectAsStateWithLifecycle(initialValue = KinAppearance())
            AppTheme(
                mode = ThemeMode.fromKey(appearance.mode),
                uiStyle = UiStyle.fromKey(appearance.style),
                snowTheme = appearance.visual == "snow",
                appearance = appearance,
            ) {
                val dark = LocalDarkMode.current
                // Activity's edge-to-edge callback can reapply system defaults after a config change.
                val configuration = LocalConfiguration.current
                LaunchedEffect(dark, configuration) {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                }
                CompositionLocalProvider(
                    LocalEnableFloatingBottomBar provides appearance.floating,
                    LocalEnableFloatingBottomBarBlur provides appearance.glass,
                ) {
                    ProvideKinLanguage {
                        // 捐赠版:授权门(未激活→激活页);公益版:直接进入主界面
                        if (BuildConfig.NO_LICENSE) {
                            AppRoot()
                        } else {
                            LicenseGate { AppRoot() }
                        }
                    }
                }
            }
        }
    }
}

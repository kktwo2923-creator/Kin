package com.ktwo.cts.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ktwo.cts.data.Mode
import com.ktwo.cts.data.Prefs
import com.ktwo.cts.root.RootShell
import com.ktwo.cts.ui.theme.AppTheme
import com.ktwo.cts.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 无悬浮窗权限时的快切回退对话框(由 NotifyService 启动) */
class QuickSwitchActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val ctx = LocalContext.current
            val appearance by Prefs.appearanceFlow(ctx).collectAsState(initial = com.ktwo.cts.data.KinAppearance())
            ProvideKinLanguage {
                // 与主界面同一套主题色 / 风格 / 纯黑设置
                AppTheme(
                    mode = ThemeMode.fromKey(appearance.mode),
                    uiStyle = com.ktwo.cts.ui.theme.UiStyle.fromKey(appearance.style),
                    snowTheme = appearance.visual == "snow",
                    appearance = appearance,
                ) {
                    QuickSwitchDialog(onDismiss = { finish() })
                }
            }
        }
    }
}

@Composable
private fun QuickSwitchDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var smartOn by remember { mutableStateOf(false) }

    suspend fun reloadMode() {
        val snap = withContext(Dispatchers.IO) {
            val file = RootShell.readModeFile()
            val shown = file ?: RootShell.currentMode().ifEmpty { RootShell.readGlobalMode() }
            shown to (file == "auto")
        }
        current = snap.first
        smartOn = snap.second
    }
    LaunchedEffect(Unit) { reloadMode() }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) scope.launch { reloadMode() }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("快速切换模式", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                val hint = if (smartOn) {
                    kinText(
                        "智能调度开启中,正在自动选档,无法手动切换。\n请到 App 设置 → 智能调度 关闭智能模式后再手动切档。",
                        "智能调度在自动选档，手动切不了哦。\n要手动切档，先到 App 设置 → 智能调度 关闭智能模式。",
                    )
                } else if (current.isNotEmpty()) {
                    kinText("", "K2娘：想用哪一档？")
                } else {
                    ""
                }
                if (hint.isNotEmpty()) {
                    Text(
                        hint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Mode.DOWNSTREAM.forEach { m ->
                        QuickModeButton(m, m.key == current, !smartOn, Modifier.weight(1f)) {
                            val prev = current
                            current = m.key
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    val wrote = RootShell.setGlobalMode(m.key)
                                    val applied = RootShell.applyMode(m.key)
                                    if (!applied && wrote) RootShell.setGlobalMode(prev)
                                    applied
                                }
                                if (!ok) {
                                    current = prev
                                    android.widget.Toast.makeText(
                                        ctx, "模式切换失败，已恢复", android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                } else {
                                    onDismiss()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickModeButton(
    mode: Mode, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    val accent = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
        selected -> MaterialTheme.colorScheme.primary
        else     -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(80.dp),
        shape = RoundedCornerShape(18.dp),
        color = if (selected && enabled) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Column(
            Modifier.fillMaxSize().padding(8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(CtsIcons.forMode(mode.key), null, tint = accent, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(4.dp))
            Text(mode.label, color = accent, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
        }
    }
}

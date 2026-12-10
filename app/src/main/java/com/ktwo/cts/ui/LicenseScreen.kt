package com.ktwo.cts.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ktwo.cts.license.Integrity
import com.ktwo.cts.license.KinActivity
import com.ktwo.cts.license.License
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class GateState { CHECKING, REPACKED, ALLOWED, NEEDS_ACTIVATION, LOCKED }

/** 非公益构建的授权门：完整性校验优先，明确吊销仍锁定。 */
@Composable
fun LicenseGate(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    var state by remember { mutableStateOf(GateState.CHECKING) }
    var recheck by remember { mutableIntStateOf(0) }
    LaunchedEffect(ctx, recheck) {
        val initialState = withContext(Dispatchers.IO) {
            if (!Integrity.verify(ctx)) return@withContext GateState.REPACKED
            when (runCatching { License.state() }.getOrDefault(License.State.NOT_ACTIVATED)) {
                License.State.TAMPERED -> {
                    if (recheck == 0) License.reportTamper("本机授权未通过校验")
                    GateState.LOCKED
                }
                License.State.VALID -> GateState.ALLOWED
                License.State.NOT_ACTIVATED -> if (KinActivity.hasActivation(ctx)) {
                    GateState.ALLOWED
                } else {
                    GateState.NEEDS_ACTIVATION
                }
            }
        }
        state = initialState
        if (initialState == GateState.ALLOWED) {
            // 仅旧授权需要既有的联网复验；离线不锁，明确吊销才锁。
            val revoked = withContext(Dispatchers.IO) {
                runCatching {
                    when (License.state()) {
                        License.State.TAMPERED -> true
                        License.State.VALID -> License.isOnline(ctx) && License.revalidate() == License.Reval.REVOKED
                        License.State.NOT_ACTIVATED -> false
                    }
                }.getOrDefault(false)
            }
            if (revoked) state = GateState.LOCKED
        }
    }
    when (state) {
        GateState.REPACKED -> LicenseGateScreen(
            title = "安装包校验未通过",
            description = "应用签名与官方发布不一致。请从官方渠道重新安装。",
            locked = true,
        )
        GateState.ALLOWED -> content()
        GateState.NEEDS_ACTIVATION -> LicenseGateScreen(
            title = "激活本安装",
            description = "联网后，服务器会为本安装签发激活凭证。此操作不需要 Root，也不发送硬件信息。",
        ) {
            KinActivationAction(onActivated = {
                state = GateState.CHECKING
                recheck++
            })
        }
        GateState.LOCKED -> LicenseGateScreen(
            title = "授权未通过验证",
            description = "本机原有授权无效或已被撤销，应用仍处于锁定状态。请联系官方支持，恢复授权后再检查。",
            locked = true,
        ) {
            // 新活动凭证不替代明确吊销的旧授权。
            OutlinedButton(
                onClick = {
                    state = GateState.CHECKING
                    recheck++
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("重新检查") }
        }
        GateState.CHECKING -> Box(
            Modifier.fillMaxSize().safeDrawingPadding(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(Modifier.semantics { contentDescription = "正在检查授权状态" })
        }
    }
}

@Composable
private fun LicenseGateScreen(
    title: String,
    description: String,
    locked: Boolean = false,
    actions: @Composable ColumnScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Scaffold(
        containerColor = if (locked) colors.errorContainer else colors.surface,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                title,
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                color = if (locked) colors.onErrorContainer else colors.onSurface,
            )
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = if (locked) colors.onErrorContainer else colors.onSurfaceVariant,
            )
            actions()
        }
    }
}

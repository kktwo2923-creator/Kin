// 智能版解锁页:领取卡密入口 + 卡密/历史订单号激活。
// 解锁范围:智能模式 + 智能设置里的「系统优化」。真值来源 License.state()==VALID。
package com.ktwo.cts.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.ktwo.cts.R
import com.ktwo.cts.data.Prefs
import com.ktwo.cts.license.FreeClaim
import com.ktwo.cts.license.License
import com.ktwo.cts.license.Pro
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProUnlockScreen(onBack: () -> Unit, onUnlocked: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val unlocked by Prefs.proUnlockedFlow(ctx).collectAsState(initial = false)

    var cardKey by rememberSaveable { mutableStateOf("") }
    var orderNo by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var msgOk by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }

    // ── App 内领取卡密 ──────────────────────────────────────────────────
    var claimBusy by remember { mutableStateOf(false) }
    var claimKey by rememberSaveable { mutableStateOf("") }
    var claimMsg by remember { mutableStateOf("") }
    var claimError by remember { mutableStateOf(false) }
    var claimedAt by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf(false) }

    // ── 今日在线人数 ────────────────────────────────────────────────────
    var onlineToday by remember { mutableStateOf<Int?>(null) }
    var onlineNow by remember { mutableStateOf<Int?>(null) }
    var onlineLoading by remember { mutableStateOf(false) }
    var onlineFailed by remember { mutableStateOf(false) }

    fun applyStats(s: FreeClaim.Stats?) {
        if (s == null) { onlineFailed = true; return }
        onlineFailed = false
        s.todayOnline?.let { onlineToday = it }
        s.onlineNow?.let { onlineNow = it }
    }

    suspend fun loadOnline(ping: Boolean): FreeClaim.Stats? = withContext(Dispatchers.IO) {
        if (ping) FreeClaim.presence() else FreeClaim.online()
    }

    // 进页面先登记在线(记录给服务器), 之后每 60s 只读刷新一次人数。
    LaunchedEffect(Unit) {
        onlineLoading = true
        applyStats(loadOnline(ping = true))
        onlineLoading = false
        while (true) {
            delay(60_000)
            applyStats(loadOnline(ping = false))
        }
    }

    fun refreshOnline() {
        if (onlineLoading) return
        onlineLoading = true
        scope.launch {
            applyStats(loadOnline(ping = false))
            onlineLoading = false
        }
    }

    fun copyKey() {
        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Kin 卡密", claimKey))
        copied = true
        scope.launch { delay(1800); copied = false }
    }

    // 一键领取: 服务端按设备发卡并记账 → 立即激活本机。全程不跳浏览器。
    fun doClaim() {
        if (claimBusy) return
        claimBusy = true
        claimMsg = ""
        claimError = false
        scope.launch {
            val r = withContext(Dispatchers.IO) { FreeClaim.claim() }
            r.stats?.let { applyStats(it) }
            if (!r.ok) {
                claimBusy = false
                claimError = true
                claimMsg = r.message
                return@launch
            }
            claimKey = r.licenseKey
            claimedAt = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date())
            claimMsg = "卡密已发放并记录到服务器，正在激活本机…"
            val act = withContext(Dispatchers.IO) { License.activate(r.licenseKey) }
            claimBusy = false
            if (act.ok) {
                Pro.markUnlocked(ctx)
                claimMsg = "领取成功，已自动激活本机"
                onUnlocked()
            } else {
                cardKey = r.licenseKey
                claimError = true
                claimMsg = "卡密已领取并记录到服务器；自动激活失败：${act.message}。可复制卡密手动激活"
            }
        }
    }

    // 「曾购买过会员」——诚信自助:点激活直接本地解锁, 不联网/不验证(同 Metric)。
    fun doHonorUnlock() {
        scope.launch {
            Pro.markUnlocked(ctx)
            msgOk = true; msg = "已解锁, 感谢支持!"
            onUnlocked()
        }
    }

    // 激活:卡密优先, 否则用订单号自动取卡再激活。成功即置解锁缓存并回调。
    fun doActivate() {
        if (busy) return
        val key = cardKey.trim()
        val no = orderNo.trim()
        if (key.isEmpty() && no.isEmpty()) {
            msgOk = false; msg = "请先填写卡密, 或填写付款订单号"
            return
        }
        msg = ""; busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                if (key.isNotEmpty()) License.activate(key) else License.redeemByOrder(no)
            }
            if (r.ok) Pro.markUnlocked(ctx)
            busy = false
            msgOk = r.ok
            msg = if (r.ok) "解锁成功, 感谢支持!" else r.message
            if (r.ok) onUnlocked()
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("智能版 · Pro") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // ── 顶部标题 ──
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.height(8.dp))
                Icon(
                    Icons.Outlined.AutoAwesome, contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text("解锁智能版", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (unlocked) "已解锁 · 感谢购买" else "输入卡密激活, 解锁全部智能功能",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                OnlineBadge(
                    today = onlineToday,
                    now = onlineNow,
                    loading = onlineLoading,
                    failed = onlineFailed,
                    onRefresh = { refreshOnline() },
                )
            }

            if (unlocked) {
                TonalCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Text("智能版已解锁", fontWeight = FontWeight.Medium)
                    }
                }
                if (claimKey.isNotBlank()) {
                    SectionTitle("本次领取的卡密")
                    TonalCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            ClaimedKeyCard(
                                key = claimKey,
                                claimedAt = claimedAt,
                                copied = copied,
                                onCopy = { copyKey() },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(48.dp))
                return@Column
            }

            // ── 解锁后可用的额外功能 ──
            SectionTitle("解锁后可用")
            TonalCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    ProFeature(Icons.Outlined.Speed, "智能模式", "守护自学习使用习惯, 在省电/均衡/性能间自动调度")
                    HorizontalDivider()
                    ProFeature(Icons.Outlined.Tune, "智能高级调节", "主动调频、温控阈值、学习强度、夜间安静等全部旋钮")
                    HorizontalDivider()
                    ProFeature(Icons.Outlined.Memory, "系统优化", "WiFi/网络/内存调优、开机精简、后台内存回收")
                }
            }

            SectionTitle("领取卡密")
            TonalCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        ) {
                            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Outlined.Key, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("免费领取智能版卡密", fontWeight = FontWeight.Medium)
                            Text(
                                "点一下直接领取并激活，无需跳转网站",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Button(
                        onClick = { doClaim() },
                        enabled = !claimBusy && claimKey.isBlank(),
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                    ) {
                        when {
                            claimBusy -> {
                                CircularProgressIndicator(
                                    Modifier.size(18.dp), strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(if (claimKey.isNotBlank()) "正在激活…" else "正在领取…")
                            }
                            claimKey.isNotBlank() -> {
                                Icon(Icons.Outlined.CheckCircle, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("已领取")
                            }
                            else -> {
                                Icon(Icons.Outlined.Key, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("一键领取卡密")
                            }
                        }
                    }

                    Text(
                        "领取即自动绑定本机并记录到服务器；同一设备每天限领 1 张。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (claimMsg.isNotEmpty()) {
                        Text(
                            claimMsg,
                            color = if (claimError) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }

                    if (claimKey.isNotBlank()) {
                        HorizontalDivider()
                        ClaimedKeyCard(
                            key = claimKey,
                            claimedAt = claimedAt,
                            copied = copied,
                            onCopy = { copyKey() },
                        )
                    }
                }
            }

            // ── 卡密 / 订单号 ──
            SectionTitle("激活")
            TonalCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = cardKey,
                        onValueChange = { cardKey = it.trim() },
                        label = { Text("卡密(有卡密填这里)") },
                        placeholder = { Text("VPRO-XXXX-XXXX-XXXX-XXXX") },
                        singleLine = true,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = orderNo,
                        onValueChange = { orderNo = it.trim() },
                        label = { Text("付款订单号(付了没自动到账时填这里)") },
                        placeholder = { Text("支付宝/微信账单里的订单号") },
                        singleLine = true,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { doActivate() },
                        enabled = !busy && (cardKey.isNotBlank() || orderNo.isNotBlank()),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Text("激活")
                    }
                    if (msg.isNotEmpty()) {
                        Text(
                            msg,
                            color = if (msgOk) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // ── 底部小标题:曾购买过会员 → 弹窗 → 激活 ──
            Text(
                "曾购买过会员",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                textDecoration = TextDecoration.Underline,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !busy) { showConfirm = true }
                    .padding(vertical = 8.dp),
            )

            Spacer(Modifier.height(72.dp))
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("已购买本产品") },
            text = {
                Text("确认你已购买本产品?\n点「激活」即可直接解锁, 无需卡密、无需联网验证。")
            },
            confirmButton = {
                TextButton(onClick = {
                    showConfirm = false
                    doHonorUnlock()
                }) { Text("激活") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun ProFeature(icon: ImageVector, title: String, desc: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 今日在线人数徽标: 绿点 + 「今日在线 N 人」+ 手动刷新。 */
@Composable
private fun OnlineBadge(
    today: Int?,
    now: Int?,
    loading: Boolean,
    failed: Boolean,
    onRefresh: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFF35C759)))
            Spacer(Modifier.width(6.dp))
            Text(
                when {
                    today != null -> "今日在线 ${fmtCount(today)} 人"
                    failed -> "今日在线 —"
                    else -> "正在获取今日在线…"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            if (now != null) {
                Text(
                    "  ·  当前 ${fmtCount(now)} 人",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                )
            }
            IconButton(onClick = onRefresh, enabled = !loading, modifier = Modifier.size(28.dp)) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 1.5.dp)
                } else {
                    Icon(
                        Icons.Outlined.Refresh, contentDescription = "刷新在线人数",
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}

/** 已领取的卡密展示: 只读等宽字体 + 一键复制 + 服务器记录时间。 */
@Composable
private fun ClaimedKeyCard(
    key: String,
    claimedAt: String,
    copied: Boolean,
    onCopy: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = key,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text("你的卡密") },
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier.fillMaxWidth(),
            trailingIcon = {
                IconButton(onClick = onCopy) {
                    Icon(
                        if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = if (copied) "已复制" else "复制卡密",
                    )
                }
            },
        )
        Text(
            if (claimedAt.isNotBlank()) "已记录到服务器 · $claimedAt" else "已记录到服务器",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun fmtCount(n: Int): String = NumberFormat.getIntegerInstance(Locale.CHINA).format(n)

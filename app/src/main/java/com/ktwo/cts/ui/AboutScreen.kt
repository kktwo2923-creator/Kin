package com.ktwo.cts.ui

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ktwo.cts.BuildConfig
import com.ktwo.cts.R
import com.ktwo.cts.ui.theme.LocalUiStyle
import com.ktwo.cts.ui.theme.UiStyle
import com.ktwo.cts.ui.theme.groupInset
import top.yukonga.miuix.kmp.basic.BasicComponent

private data class AboutProject(
    val icon: ImageVector,
    val title: String,
    val summary: String,
    val url: String,
)

private val aboutProjects = listOf(
    AboutProject(Icons.Outlined.Code, "Kin 源代码", "GitHub", "https://github.com/kktwo2923-creator/Kin"),
    AboutProject(Icons.Outlined.Memory, "Kin 调度守护进程", "GitHub", "https://github.com/kktwo2923-creator/Kin-Daemon"),
    AboutProject(
        Icons.Outlined.Public, "SukiSU-Nova", "关于页布局参考",
        "https://github.com/SukiSU-Nova/SukiSU-Nova/tree/1439545f12bffe0263690ba862139b70ee5f20cf",
    ),
    AboutProject(
        Icons.Outlined.Public, "SukiSU-Ultra", "界面风格参考",
        "https://github.com/SukiSU-Ultra/SukiSU-Ultra",
    ),
    AboutProject(
        Icons.Outlined.Public, "Metric", "仪表盘风格参考",
        "https://www.coolapk.com/link?url=https%3A%2F%2Fgithub.com%2FItosEO%2FMetric%2Freleases",
    ),
)

// Layout reference only: SukiSU-Nova AboutScreen.kt and AboutMaterial.kt at 1439545f12bffe0263690ba862139b70ee5f20cf.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    onOpenSetting: () -> Unit = {},
    onOpenPro: () -> Unit = {},
    onOpenDocs: () -> Unit = {},
    onOpenUpdate: () -> Unit = {},
    onOpenActivity: () -> Unit = {},
    onOpenTheme: () -> Unit = onOpenSetting,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val style = LocalUiStyle.current
    val title = kinText("关于", "关于我")
    val activitySummary = kinText("查看在线设备统计", "来看看有多少台设备在线～")

    // Glass and Metric tab content extends under the bottom bar; docked Miuix/COUI is inset by AppRoot.
    val bottomPadding = if (style.usesGlass) {
        92.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    } else 16.dp

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            DesignHeader(title, expanded = false) {
                TopAppBar(
                    title = { Text(title, Modifier.semantics { heading() }) },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                    ),
                )
            }
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
    ) { inner ->
        Box(
            Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 600.dp).fillMaxSize(),
                contentPadding = PaddingValues(
                    start = style.groupInset, end = style.groupInset,
                    top = 8.dp, bottom = bottomPadding,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "identity") { AboutIdentityCard() }
                item(key = "settings") {
                    AboutGroup("应用设置") {
                        AboutAction("设置", Icons.Outlined.Settings, "常规偏好与权限", primary = true, onClick = onOpenSetting)
                        PrefDivider()
                        AboutAction("主题设置", Icons.Outlined.Palette, "界面风格、配色与壁纸", onClick = onOpenTheme)
                    }
                }
                item(key = "version") {
                    AboutGroup("版本") {
                        AboutAction("检查更新", Icons.Outlined.SystemUpdate, onClick = onOpenUpdate)
                        PrefDivider()
                        AboutBuildInfo(context.packageName)
                    }
                }
                item(key = "help") {
                    AboutGroup("帮助与服务") {
                        AboutAction("使用文档", Icons.AutoMirrored.Outlined.MenuBook, onClick = onOpenDocs)
                        PrefDivider()
                        AboutAction("智能版 · Pro", Icons.Outlined.AutoAwesome, onClick = onOpenPro)
                        PrefDivider()
                        AboutAction("活动", Icons.Outlined.Insights, activitySummary, onClick = onOpenActivity)
                    }
                }
                item(key = "projects") {
                    AboutGroup("项目与致谢") {
                        aboutProjects.forEachIndexed { index, project ->
                            if (index > 0) PrefDivider()
                            AboutAction(project.title, project.icon, project.summary, external = true) {
                                try {
                                    uriHandler.openUri(project.url)
                                } catch (_: IllegalArgumentException) {
                                    Toast.makeText(context, "无法打开链接，请检查浏览器设置。", Toast.LENGTH_SHORT).show()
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
private fun AboutIdentityCard() {
    val colors = MaterialTheme.colorScheme
    val usesGlass = LocalUiStyle.current.usesGlass
    val titleColor = if (usesGlass) colors.onSurface else colors.onPrimaryContainer
    val version = if (BuildConfig.EDITION.isBlank()) "v${BuildConfig.VERSION_NAME}"
                  else "v${BuildConfig.VERSION_NAME} · ${BuildConfig.EDITION}"
    TonalCard(
        modifier = Modifier.fillMaxWidth(),
        color = if (usesGlass) Color.Unspecified else colors.primaryContainer,
        contentColor = titleColor,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Image(
                painter = painterResource(R.mipmap.ic_launcher_round),
                contentDescription = null,
                modifier = Modifier.size(48.dp),
            )
            Text(
                text = stringResource(R.string.app_name),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                color = titleColor,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = version,
                style = MaterialTheme.typography.bodyMedium,
                color = if (usesGlass) colors.onSurfaceVariant else titleColor,
                textAlign = TextAlign.Center,
            )
            if (LocalKinLanguage.current == KinLanguage.ANIME) {
                Text("想认识我？从这儿看就好。", color = titleColor,
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun AboutGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle(title, Modifier.semantics { heading() })
        TonalCard(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun AboutBuildInfo(packageName: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(
            horizontal = LocalUiStyle.current.groupInset,
            vertical = 10.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AboutBuildValue("版本号", BuildConfig.VERSION_CODE.toString())
        AboutBuildValue("应用 ID", packageName)
    }
}

@Composable
private fun AboutBuildValue(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(0.38f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            modifier = Modifier.weight(0.62f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun AboutAction(
    title: String,
    icon: ImageVector,
    summary: String? = null,
    primary: Boolean = false,
    external: Boolean = false,
    onClick: () -> Unit,
) {
    val style = LocalUiStyle.current
    val openLabel = if (external) "在浏览器中打开" else null
    if (style == UiStyle.MIUIX) {
        BasicComponent(
            startAction = { AboutLeadingIcon(icon, primary) },
            endActions = { AboutTrailingIcon(external) },
            insideMargin = PaddingValues(horizontal = style.groupInset, vertical = 10.dp),
            onClick = onClick,
            onClickLabel = openLabel,
            role = Role.Button,
        ) { AboutActionText(title, summary, primary) }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .clickable(role = Role.Button, onClickLabel = openLabel, onClick = onClick)
                .padding(horizontal = style.groupInset, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AboutLeadingIcon(icon, primary)
            Column(Modifier.weight(1f)) { AboutActionText(title, summary, primary) }
            AboutTrailingIcon(external)
        }
    }
}

@Composable
private fun AboutActionText(title: String, summary: String?, primary: Boolean) {
    val colors = MaterialTheme.colorScheme
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium,
        color = colors.onSurface,
    )
    if (summary != null) {
        Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun AboutLeadingIcon(icon: ImageVector, primary: Boolean) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
        if (primary) {
            androidx.compose.material3.Surface(
                color = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.matchParentSize(),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                }
            }
        } else {
            Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun AboutTrailingIcon(external: Boolean) {
    Icon(
        imageVector = if (external) Icons.AutoMirrored.Outlined.OpenInNew
                      else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
        contentDescription = null,
        modifier = Modifier.size(20.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

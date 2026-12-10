package com.ktwo.cts.ui

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ktwo.cts.ui.theme.CouiCardShape
import com.ktwo.cts.ui.theme.LiquidCardRadius
import com.ktwo.cts.ui.theme.LiquidCardShape
import com.ktwo.cts.ui.theme.LocalGlassStyle
import com.ktwo.cts.ui.theme.LocalKinAppearance
import com.ktwo.cts.ui.theme.LocalUiStyle
import com.ktwo.cts.ui.theme.MiuixCardRadius
import com.ktwo.cts.ui.theme.MiuixCardShape
import com.ktwo.cts.ui.theme.UiStyle
import com.ktwo.cts.ui.theme.glassCardsEnabled
import com.ktwo.cts.ui.theme.wallpaperScrimAlpha
import com.ktwo.cts.ui.theme.groupInset
import com.ktwo.cts.ui.theme.isInDarkTheme
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CardDefaults as MiuixCardDefaults
import top.yukonga.miuix.kmp.basic.Switch as MiuixSwitch

/** 当前页面的 Haze 模糊源状态;为 null 时玻璃退化为半透明拟态。 */
val LocalHazeState = compositionLocalOf<HazeState?> { null }

/** 按压时轻微缩小后弹回的点击效果(M3 Expressive 手感)。 */
@Composable
fun Modifier.pressClickable(
    pressedScale: Float = 0.96f,
    onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val s by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "pressScale",
    )
    return this
        .scale(s)
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
}

/** Draw the wallpaper selected by the caller, or the theme fallback, as one Haze source. */
@Composable
fun WallpaperBackground(
    hazeState: HazeState?,
    wallpaperUri: String = "",
    modifier: Modifier = Modifier,
) {
    val bitmap = rememberThemeWallpaper(wallpaperUri, 1920)
    WallpaperBackgroundLayer(hazeState = hazeState, bitmap = bitmap, modifier = modifier)
}

/** Same production image/scrim composable, also reachable from an off-device host fixture. */
@Composable
internal fun WallpaperBackgroundLayer(
    hazeState: HazeState?,
    bitmap: androidx.compose.ui.graphics.ImageBitmap?,
    modifier: Modifier = Modifier,
) {
    val source = if (hazeState != null) Modifier.hazeSource(hazeState) else Modifier
    val background = MaterialTheme.colorScheme.background
    val applied = if (bitmap == null) Modifier else Modifier.testTag("kin.wallpaper.image")
    Box(modifier.fillMaxSize().then(source).background(background).then(applied)) {
        if (bitmap == null) {
            AmbientBackground(Modifier.matchParentSize())
        } else {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            // Preserve the photo while keeping extreme light/dark areas behind glass content in check.
            val scrimAlpha = wallpaperScrimAlpha(isInDarkTheme())
            Box(Modifier.matchParentSize().background(background.copy(alpha = scrimAlpha)))
        }
    }
}

/**
 * 默认背景: 通透浅底 + 主题色柔光(取代原来的灰色渐变 / K2 娘纯色底)。
 * 玻璃卡片模糊的就是这一层 —— 底色干净、带一点主题色, 卡片才会「透」而不是「灰」。
 * 「背景柔光」关闭或当前风格不透出背景时只画纯色背景。
 */
@Composable
fun AmbientBackground(modifier: Modifier = Modifier) {
    val bg = MaterialTheme.colorScheme.background
    val glass = LocalGlassStyle.current
    val base = modifier.background(bg)
    if (!glass.ambientGlow || glass.glow.size < 3) {
        Box(base)
        return
    }
    Box(base.drawWithCache {
        if (size.isEmpty()) return@drawWithCache onDrawBehind {}
        val w = size.width
        val h = size.height
        fun blob(color: Color, x: Float, y: Float, radius: Float): Brush = Brush.radialGradient(
            0f to color, 0.55f to color.copy(alpha = color.alpha * 0.35f), 1f to Color.Transparent,
            center = Offset(w * x, h * y), radius = w * radius,
        )
        val top = blob(glass.glow[0], 0.92f, 0.04f, 1f)
        val middle = blob(glass.glow[1], 0.02f, 0.46f, 0.85f)
        val bottom = blob(glass.glow[2], 0.85f, 0.98f, 0.95f)
        onDrawBehind {
            drawRect(top)
            drawRect(middle)
            drawRect(bottom)
        }
    })
}

// AGSL 折射着色器(Android 13+):边缘带内折射放大 + 高光/阴影。
private const val LIQUID_GLASS_AGSL = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float band;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

half4 main(float2 coord) {
    float2 hsz = size * 0.5;
    float2 c = coord - hsz;
    float r = min(radius, min(hsz.x, hsz.y));
    float d = sdRoundBox(c, hsz, r);
    float edge = -d;
    float t = clamp(1.0 - edge / band, 0.0, 1.0);
    float2 dir = c / max(length(c), 1.0);
    // R/G/B 用略不同折射率采样产生色散(iOS26 标志性彩色镶边)
    float pull = t * t * 14.0;
    half4 col;
    col.r = content.eval(coord - dir * (pull * 1.14)).r;
    col.g = content.eval(coord - dir * pull).g;
    half4 cb = content.eval(coord - dir * (pull * 0.86));
    col.b = cb.b;
    col.a = cb.a;
    float tl = clamp((-dir.x - dir.y) * 0.5 + 0.5, 0.0, 1.0);
    float rim = smoothstep(0.78, 1.0, t);
    col.rgb += (t * t) * tl * 0.22;   // 高光
    col.rgb += rim * tl * 0.18;       // 边缘补光
    col.rgb -= (t * t) * (1.0 - tl) * 0.05;
    return col;
}
"""

/** Android 13+ 在玻璃背景层叠 AGSL 折射;个别驱动拒绝编译时安全退化为无折射。 */
@Composable
private fun Modifier.liquidRefraction(cornerRadiusPx: Float, shape: Shape): Modifier {
    if (Build.VERSION.SDK_INT < 33) return this
    val shader = remember {
        runCatching { android.graphics.RuntimeShader(LIQUID_GLASS_AGSL) }.getOrNull()
    } ?: return this
    var sz by remember { mutableStateOf(IntSize.Zero) }
    return this
        .onSizeChanged { sz = it }
        .graphicsLayer {
            this.clip = true
            this.shape = shape
            if (sz.width > 0 && sz.height > 0) {
                runCatching {
                    shader.setFloatUniform("size", sz.width.toFloat(), sz.height.toFloat())
                    shader.setFloatUniform("radius", cornerRadiusPx)
                    shader.setFloatUniform("band", 15f)
                    val lens = android.graphics.RenderEffect
                        .createRuntimeShaderEffect(shader, "content")
                    // 先提饱和度再折射,模拟 vibrancy 效果
                    val sat = android.graphics.ColorMatrix().apply { setSaturation(1.35f) }
                    val vibrancy = android.graphics.RenderEffect
                        .createColorFilterEffect(android.graphics.ColorMatrixColorFilter(sat))
                    renderEffect = android.graphics.RenderEffect
                        .createChainEffect(lens, vibrancy)
                        .asComposeRenderEffect()
                }
            }
        }
}

@Composable
private fun cardHazeState(style: UiStyle): HazeState? = LocalHazeState.current?.takeIf {
    LocalKinAppearance.current.glassCardsEnabled(style) && LocalView.current.isHardwareAccelerated
}

/** Liquid glass controls fall back to a solid surface when blur is unavailable or disabled. */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = LiquidCardShape,
    tint: Color = Color.Unspecified,
    blurRadius: Dp = 30.dp,
    cornerDp: Dp = LiquidCardRadius,
    content: @Composable BoxScope.() -> Unit,
) {
    val style = LocalUiStyle.current
    val hazeState = cardHazeState(style)
    if (hazeState == null) {
        val fill = if (tint == Color.Unspecified) MaterialTheme.colorScheme.surface else tint
        Box(modifier.clip(shape).background(fill.copy(alpha = 1f)), content = content)
        return
    }
    HazeCardSurface(hazeState, style, modifier, shape, tint, blurRadius, cornerDp, content)
}

@Composable
private fun HazeCardSurface(
    hazeState: HazeState,
    style: UiStyle,
    modifier: Modifier,
    shape: Shape,
    tint: Color,
    blurRadius: Dp = 30.dp,
    cornerDp: Dp = LiquidCardRadius,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val dark = isInDarkTheme()
    val themedNeutral = if (dark) colors.surfaceContainer else colors.surfaceContainerLowest
    val fill = if (tint == Color.Unspecified) {
        if (style.usesGlass) themedNeutral else colors.surface
    } else tint
    // Tint only the sampled background. Text, icons, and interactive content are siblings.
    val tintLayer = HazeTint(fill.copy(alpha = LocalGlassStyle.current.cardAlpha))
    val haze = Modifier.hazeEffect(
        state = hazeState,
        style = HazeStyle(
            backgroundColor = if (style.usesGlass) themedNeutral else fill,
            tints = listOf(tintLayer),
            fallbackTint = tintLayer,
            blurRadius = blurRadius,
            noiseFactor = 0.015f,
        ),
    ) {
        inputScale = HazeInputScale.Auto
    }
    // The circular SDF and rim belong only to the original Liquid layout, not smooth paths.
    val frame = if (style.usesGlass) {
        modifier.shadow(
            elevation = 12.dp,
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = 0.10f),
            spotColor = Color.Black.copy(alpha = 0.16f),
        )
    } else modifier
    Box(frame.clip(shape)) {
        if (style.usesGlass) {
            val cornerPx = with(LocalDensity.current) { cornerDp.toPx() }
            Box(
                Modifier.matchParentSize().liquidRefraction(cornerPx, shape).then(haze).background(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.24f),
                        0.16f to Color.White.copy(alpha = 0.06f),
                        0.66f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.035f),
                    )
                )
            )
            Box(
                Modifier.matchParentSize().border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.95f),
                        0.22f to Color.White.copy(alpha = 0.22f),
                        0.7f to Color.White.copy(alpha = 0.06f),
                        1f to Color.White.copy(alpha = 0.34f),
                    ),
                    shape = shape,
                )
            )
        } else {
            Box(Modifier.matchParentSize().then(haze))
        }
        if (style == UiStyle.COUI) {
            Box(Modifier.matchParentSize().border(1.dp, colors.outlineVariant, shape))
        }
        content()
    }
}

/** Shared panel. It chooses the real Miuix card, COUI solid surface, or the legacy glass. */
@Composable
fun TonalCard(
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    contentColor: Color = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurface
                          else contentColorFor(color),
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalUiStyle.current
    val scheme = MaterialTheme.colorScheme
    val fill = (if (color == Color.Unspecified) scheme.surface else color).copy(alpha = 1f)
    val shape = when (style) {
        UiStyle.GLASS -> LiquidCardShape
        UiStyle.MIUIX -> MiuixCardShape
        UiStyle.COUI -> CouiCardShape
    }
    val hazeState = cardHazeState(style)
    if (hazeState != null) {
        HazeCardSurface(hazeState, style, modifier, shape, color) {
            CompositionLocalProvider(LocalContentColor provides contentColor) { Column(content = content) }
        }
    } else if (style == UiStyle.MIUIX) {
        MiuixCard(
            modifier = modifier,
            cornerRadius = MiuixCardRadius,
            colors = MiuixCardDefaults.defaultColors(color = fill, contentColor = contentColor),
        ) {
            val column = this
            CompositionLocalProvider(LocalContentColor provides contentColor) { column.content() }
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = fill,
            contentColor = contentColor,
            border = if (style == UiStyle.COUI) BorderStroke(1.dp, scheme.outlineVariant) else null,
        ) { Column(content = content) }
    }
}

/** 顶部状态主卡:working=true 用 secondaryContainer,否则 errorContainer。 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun StatusHeroCard(
    working: Boolean,
    showMascot: Boolean = false,
    icon: ImageVector,
    title: String,
    subtitle: String,
    badges: List<Pair<String, Boolean>> = emptyList(), // text to isPrimary
    trailing: (@Composable () -> Unit)? = null,
) {
    var cardLeft by remember { mutableStateOf(0f) }
    var badgeCenter by remember { mutableStateOf<Float?>(null) }
    val container = if (working)
        MaterialTheme.colorScheme.secondaryContainer
    else
        MaterialTheme.colorScheme.errorContainer
    val onContainer = if (working)
        MaterialTheme.colorScheme.onSecondaryContainer
    else
        MaterialTheme.colorScheme.onErrorContainer

    TonalCard(
        modifier = Modifier.fillMaxWidth(),
        color = container,
        contentColor = onContainer,
    ) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .onGloballyPositioned { cardLeft = it.positionInRoot().x }) {
            if (showMascot) SnowMascot(
                Modifier.matchParentSize(),
                targetCenterX = badgeCenter?.minus(cardLeft),
            )
            Row(
                Modifier.fillMaxWidth().padding(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
            Icon(icon, null, modifier = Modifier.size(40.dp))
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                // FlowRow: 一行放不下时徽章整块换行,避免被挤成 0 宽竖排
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    badges.forEachIndexed { index, (text, primary) ->
                        Box(Modifier.onGloballyPositioned {
                            if (index == 0) badgeCenter = it.positionInRoot().x + it.size.width / 2f
                        }) {
                            Badge(text, primary)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = onContainer.copy(alpha = 0.8f),
                )
            }
            if (trailing != null) {
                Spacer(Modifier.width(12.dp))
                trailing()
            }
            }
        }
    }
}

/** 内联小徽章(LKM/GKI 之类) */
@Composable
fun Badge(text: String, primary: Boolean = true) {
    val bg = if (primary) MaterialTheme.colorScheme.primary
             else MaterialTheme.colorScheme.error
    val fg = if (primary) MaterialTheme.colorScheme.onPrimary
             else MaterialTheme.colorScheme.onError
    Surface(shape = RoundedCornerShape(8.dp), color = bg, contentColor = fg) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** 统计小卡(并排,如 Superuser 数 / 模块数) */
@Composable
fun StatCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    value: String,
    label: String,
    tint: Color = MaterialTheme.colorScheme.primary,
) {
    TonalCard(modifier = modifier) {
        Column(
            Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, null, modifier = Modifier.size(26.dp), tint = tint)
            Text(
                value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 信息卡 - 堆叠的 label/value 行(对应 SukiSU InfoCard) */
@Composable
fun InfoCard(title: String, rows: List<Pair<String, String>>) {
    TonalCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(12.dp))
            rows.forEachIndexed { i, (label, value) ->
                if (i > 0) Spacer(Modifier.height(14.dp))
                Text(label, style = MaterialTheme.typography.bodyLarge)
                Text(
                    value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

/** 分区标题 */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    val style = LocalUiStyle.current
    Text(
        text,
        style = if (style == UiStyle.COUI) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
        fontWeight = if (style == UiStyle.MIUIX) FontWeight.SemiBold else FontWeight.Bold,
        color = if (style == UiStyle.MIUIX) MaterialTheme.colorScheme.onSurfaceVariant
                else if (style == UiStyle.COUI) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
        modifier = if (style.usesGlass) modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp)
                   else modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp).semantics { heading() },
    )
}

// ============ 统一的 preference 行规范(组=标题+卡片; 行自带内距; 分隔线 16dp 缩进) ============
// 从 SettingsScreen.kt 提取为公共组件, 供 AboutSettingScreen / FeaturesScreen 等复用。

/** 设置分组: 组标题 + 一张卡片; 标题与卡片间 8dp, 组间距由父级 spacedBy(16dp) 控制。 */
@Composable
fun PrefGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(title)
        TonalCard(modifier = Modifier.fillMaxWidth()) {
            Column(content = content)
        }
    }
}

/** 组内分隔线, 两侧 16dp 缩进, 与行内距对齐。 */
@Composable
fun PrefDivider() {
    val style = LocalUiStyle.current
    HorizontalDivider(Modifier.padding(horizontal = style.groupInset))
}

/** 开关行: 标题 + 说明 + Switch, 行自带内距。 */
@Composable
fun PrefToggleRow(
    title: String, desc: String,
    checked: Boolean, onCheckedChange: (Boolean) -> Unit,
) {
    val style = LocalUiStyle.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = style.groupInset, vertical = if (style == UiStyle.COUI) 14.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        KinToggle(checked = checked, onCheckedChange = onCheckedChange, label = if (style.usesGlass) null else title)
    }
}

@Composable
internal fun KinToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit, label: String? = null) {
    val style = LocalUiStyle.current
    val labelModifier = if (label == null) Modifier else Modifier.semantics {
        this.contentDescription = label
    }
    if (style == UiStyle.MIUIX) {
        MiuixSwitch(checked = checked, onCheckedChange = onCheckedChange,
            modifier = labelModifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp))
    } else {
        Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = labelModifier)
    }
}

/** 导航/对话框行: (可选图标 +) 标题 + 说明 + 右箭头, 整行(含内距)可点击。 */
@Composable
fun PrefNavRow(
    title: String, desc: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val style = LocalUiStyle.current
    val row = Modifier.fillMaxWidth()
    Row(
        (if (style.usesGlass) row.clickable(onClick = onClick)
         else row.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick))
            .padding(horizontal = style.groupInset, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 选择行: 标题 (+ 说明) + FilterChip 流式排列。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrefChipsRow(
    title: String,
    desc: String?,
    chips: @Composable FlowRowScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, fontWeight = FontWeight.Medium)
        if (desc != null) {
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            content = chips,
        )
    }
}

/** 权限状态行: 图标颜色表示已授/未授, 尾部对勾或「设置」按钮, 行自带内距。 */
@Composable
fun PermRow(
    name: String, granted: Boolean, desc: String,
    icon: ImageVector,
    onAction: (() -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon, null,
            modifier = Modifier.size(24.dp),
            tint = if (granted) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontWeight = FontWeight.Medium)
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (granted) {
            Icon(Icons.Outlined.CheckCircle, null,
                tint = MaterialTheme.colorScheme.primary)
        } else if (onAction != null) {
            TextButton(onClick = onAction) { Text("设置") }
        }
    }
}

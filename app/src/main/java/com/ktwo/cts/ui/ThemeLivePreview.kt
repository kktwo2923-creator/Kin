package com.ktwo.cts.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.data.ThemeNavigation
import com.ktwo.cts.ui.theme.CouiCardShape
import com.ktwo.cts.ui.theme.LocalDarkMode
import com.ktwo.cts.ui.theme.MiuixCardShape
import com.ktwo.cts.ui.theme.UiStyle
import com.ktwo.cts.ui.theme.cardAlphaPercent
import com.ktwo.cts.ui.theme.displayedWallpaper
import com.ktwo.cts.ui.theme.glassCardsEnabled
import com.ktwo.cts.ui.theme.miuixWallpaperOverlayAlpha
import com.ktwo.cts.ui.theme.navigationMode
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal fun themePresentationSummary(appearance: KinAppearance, style: UiStyle): String {
    val cards = if (appearance.glassCardsEnabled(style)) "液态玻璃" else "实色"
    return "底栏：${appearance.navigationMode(style).label} · 卡片：$cards"
}

@Composable
internal fun CompactThemePreview(
    appearance: KinAppearance,
    modeLabel: String,
    wallpaper: ImageBitmap?,
    onOpen: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val style = UiStyle.fromKey(appearance.style)
    val presentation = themePresentationSummary(appearance, style)
    Card(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClickLabel = "打开大图预览", onClick = onOpen),
        colors = CardDefaults.defaultColors(color = colors.surfaceContainer, contentColor = colors.onSurfaceContainer),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(12.dp)) {
            if (maxWidth < 235.dp || LocalDensity.current.fontScale > 1.45f) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ThemeSample(appearance, wallpaper, Modifier.fillMaxWidth(), compact = true)
                    PreviewCaption(style.label, modeLabel, presentation, Modifier.fillMaxWidth())
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ThemeSample(appearance, wallpaper, Modifier.width(100.dp), compact = true)
                    PreviewCaption(style.label, modeLabel, presentation, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun PreviewCaption(styleLabel: String, modeLabel: String, presentation: String, modifier: Modifier) {
    val c = MiuixTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("主题预览", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, color = c.onSurfaceContainer)
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(18.dp), tint = c.primary)
        }
        Text("$styleLabel · $modeLabel", fontSize = 13.sp, color = c.onSurfaceVariantSummary)
        val applied = androidx.compose.material3.MaterialTheme.colorScheme
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.clearAndSetSemantics {}) {
            listOf(applied.primary, applied.primaryContainer, applied.secondaryContainer, applied.surfaceContainerHighest).forEach { swatch ->
                Box(Modifier.size(17.dp).background(swatch, CircleShape).border(1.dp, c.dividerLine, CircleShape))
            }
        }
        Text(presentation, fontSize = 12.sp, color = c.onSurfaceVariantSummary)
        Text("布局与材质示意 · 点开看大图", fontSize = 12.sp, color = c.onSurfaceVariantSummary)
    }
}

/** Native composables using the currently applied roles, but no live device read or fake runtime stats. */
@Composable
internal fun ThemeSample(
    appearance: KinAppearance,
    wallpaper: ImageBitmap?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val roles = androidx.compose.material3.MaterialTheme.colorScheme
    val c = MiuixTheme.colorScheme.copy(
        background = roles.background, onBackground = roles.onBackground,
        surfaceVariant = roles.surfaceVariant, surfaceContainer = roles.surfaceContainer,
        onSurfaceContainer = roles.onSurface, onSurfaceVariantSummary = roles.onSurfaceVariant,
        primary = roles.primary, primaryContainer = roles.primaryContainer,
        onPrimaryContainer = roles.onPrimaryContainer, dividerLine = roles.outlineVariant,
    )
    val style = UiStyle.fromKey(appearance.style)
    val miuix = style == UiStyle.MIUIX
    val navigation = appearance.navigationMode(style)
    val floated = navigation != ThemeNavigation.DOCKED
    val glassCards = appearance.glassCardsEnabled(style)
    val cardTintAlpha = appearance.cardAlphaPercent(style) / 100f
    val panelShape = when (style) {
        UiStyle.MIUIX -> MiuixCardShape
        UiStyle.COUI -> CouiCardShape
        UiStyle.GLASS -> RoundedCornerShape(14.dp)
    }
    val shownWallpaper = wallpaper?.takeIf { appearance.displayedWallpaper(style).isNotBlank() }
    val shape = RoundedCornerShape(if (compact) 12.dp else 22.dp)
    val gutter = if (compact) 6.dp else 16.dp
    val fontScale = LocalDensity.current.fontScale
    val frame = if (compact) 126.dp else 258.dp * fontScale.coerceIn(1f, 1.65f)
    Box(
        modifier.height(frame).clip(shape).background(c.background)
            .border(1.dp, c.dividerLine, shape).clearAndSetSemantics {},
    ) {
        if (shownWallpaper != null) {
            Image(shownWallpaper, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (miuix) Box(Modifier.fillMaxSize().background(c.background.copy(alpha = appearance.miuixWallpaperOverlayAlpha)))
        } else {
            AmbientBackground(Modifier.fillMaxSize())
        }
        Column(Modifier.fillMaxSize().padding(top = gutter)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = gutter), verticalAlignment = Alignment.CenterVertically) {
                Text("OnePlus V Pro", Modifier.weight(1f), color = c.onBackground,
                    fontSize = if (compact) 8.sp else 21.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!compact) Icon(Icons.Outlined.Search, null, Modifier.size(17.dp), tint = c.onSurfaceVariantSummary)
            }
            Spacer(Modifier.height(if (compact) 6.dp else 14.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = gutter)
                .sampleCard(glassCards, if (compact || style.usesGlass) RoundedCornerShape(if (compact) 7.dp else 15.dp) else panelShape,
                    c.primaryContainer, c.primary, c.dividerLine, cardTintAlpha)
                .padding(if (compact) 4.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.CheckCircleOutline, null, Modifier.size(if (compact) 9.dp else 21.dp), tint = c.onPrimaryContainer)
                Spacer(Modifier.width(if (compact) 4.dp else 8.dp))
                Text("外观示例", color = c.onPrimaryContainer, fontSize = if (compact) 8.sp else 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(if (compact) 5.dp else 10.dp))
            if (compact) {
                repeat(2) { index ->
                    Box(Modifier.fillMaxWidth().padding(horizontal = gutter).height(11.dp)
                        .sampleCard(glassCards, RoundedCornerShape(4.dp), c.surfaceContainer, c.primaryContainer, c.dividerLine, cardTintAlpha)) {
                        Box(Modifier.align(Alignment.CenterStart).padding(start = 6.dp)
                            .size(if (index == 0) 32.dp else 23.dp, 2.dp).background(c.onSurfaceVariantSummary, CircleShape))
                    }
                    Spacer(Modifier.height(4.dp))
                }
            } else {
                Column(Modifier.fillMaxWidth().padding(horizontal = gutter)
                    .sampleCard(glassCards, panelShape,
                        c.surfaceContainer, c.primaryContainer, c.dividerLine, cardTintAlpha)
                    .padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(if (glassCards) "液态玻璃卡片" else "实色卡片", color = c.onSurfaceContainer,
                        fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("主色、次要文字和控件示例", color = c.onSurfaceVariantSummary, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.weight(1f))
            val barShape = RoundedCornerShape(if (floated) 50 else 0)
            val barFill = if (floated) roles.surfaceContainerHigh else c.surfaceContainer
            Row(Modifier.fillMaxWidth()
                .padding(horizontal = if (floated) gutter else 0.dp, vertical = if (floated) gutter else 0.dp)
                .then(if (floated) Modifier.shadow(if (compact) 2.dp else 4.dp, barShape, clip = false) else Modifier)
                .then(when (navigation) {
                    ThemeNavigation.GLASS -> Modifier.sampleGlass(barShape, barFill, c.primaryContainer, c.dividerLine)
                    ThemeNavigation.FLOATING, ThemeNavigation.DOCKED -> Modifier
                        .background(barFill.copy(alpha = 1f), barShape).border(1.dp, c.dividerLine, barShape)
                })
                .padding(vertical = if (compact) 5.dp else 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                listOf(CtsIcons.Speed, Icons.Outlined.GridView, CtsIcons.Logs, Icons.Outlined.Info).forEachIndexed { index, image ->
                    Icon(image, null, Modifier.size(if (compact) 9.dp else 18.dp),
                        tint = if (index == 0) c.primary else c.onSurfaceVariantSummary)
                }
            }
        }
    }
}

private fun Modifier.sampleCard(
    glass: Boolean, shape: Shape, fill: Color, tint: Color, outline: Color, tintAlpha: Float,
): Modifier = if (glass) sampleGlass(shape, fill, tint, outline, tintAlpha)
    else clip(shape).background(fill.copy(alpha = 1f))

// Schematic only: keep the neutral backing and rim; only the tint reacts to card opacity.
private fun Modifier.sampleGlass(
    shape: Shape, fill: Color, tint: Color, outline: Color, tintAlpha: Float? = null,
): Modifier = clip(shape)
    .background(Brush.verticalGradient(listOf(
        lerp(fill, tint, if (tintAlpha == null) 0.32f else tintAlpha * 0.45f).copy(alpha = 0.78f),
        fill.copy(alpha = 0.84f),
    )))
    .border(1.dp, Brush.verticalGradient(listOf(lerp(outline, tint, 0.40f), outline.copy(alpha = 0.60f))), shape)

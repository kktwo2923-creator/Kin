package com.ktwo.cts.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.ktwo.cts.data.KinAppearance
import com.ktwo.cts.data.ThemePalette
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.DynamicScheme
import com.materialkolor.scheme.SchemeExpressive
import com.materialkolor.scheme.SchemeNeutral
import com.materialkolor.scheme.SchemeTonalSpot
import com.materialkolor.scheme.SchemeVibrant
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.darkColorScheme as miuixDarkColors
import top.yukonga.miuix.kmp.theme.lightColorScheme as miuixLightColors

// ============================================================================
// Kin 主题色 (Monet 关闭时生效; 参考 SukiSU-Nova 的 keyColor + 配色风格)
//
// 「通透」不是堆饱和度:
//   1) 背景 / 卡片保持高明度, 只掺极少量主题色, 蓝色系得冷白、粉色系得暖白;
//   2) 饱和度集中在按钮、开关、图标、徽章等小面积强调色上;
//   3) 玻璃风格背后铺 2~3 团主题色柔光, 毛玻璃透出的是颜色而不是灰。
// 「跟随风格」：COUI 用晴空，液态玻璃用晴空（K2 娘用冰樱），Miuix 保留自身配色。
// ============================================================================

@Immutable
data class ThemePreset(val key: String, val label: String, val seed: Color, val handTuned: Boolean = false)

const val ACCENT_KIN = "kin"
const val ACCENT_K2 = "k2"

/** 主题色色板(顺序即设置页顺序)。前两个为手调配色, 不受「配色风格」影响。 */
val ThemePresets: List<ThemePreset> = listOf(
    ThemePreset(ACCENT_KIN, "晴空", Color(0xFF1F6BFF), handTuned = true),
    ThemePreset(ACCENT_K2, "冰樱", Color(0xFF0FA8E8), handTuned = true),
    ThemePreset("lake", "湖青", Color(0xFF00A3BF)),
    ThemePreset("mint", "薄荷", Color(0xFF12B886)),
    ThemePreset("lime", "青柠", Color(0xFF7CB518)),
    ThemePreset("amber", "琥珀", Color(0xFFF2A100)),
    ThemePreset("coral", "珊瑚", Color(0xFFFF6B5A)),
    ThemePreset("sakura", "樱粉", Color(0xFFF0609E)),
    ThemePreset("lilac", "丁香", Color(0xFF8B5CF6)),
    ThemePreset("indigo", "靛青", Color(0xFF4F5BD5)),
)

/** Resolved preset/custom seed; null retains the native Miuix palette. */
@Immutable
data class KinAccent(val key: String, val seed: Color, val handTuned: Boolean)

internal fun KinAppearance.accentPreset(): ThemePreset? = ThemePresets.firstOrNull { it.key == accent }

/** 「跟随风格」在玻璃类风格下的实际色板: K2 娘 → 冰樱, 其他 → 晴空。 */
internal fun KinAppearance.styleDefaultAccent(): String = if (visual == "snow") ACCENT_K2 else ACCENT_KIN

internal fun KinAppearance.resolveAccent(style: UiStyle): KinAccent? {
    val key = when {
        accent == KinAppearance.ACCENT_CUSTOM -> return KinAccent(accent, Color(customColor), false)
        accent == KinAppearance.ACCENT_STYLE || ThemePresets.none { it.key == accent } -> when (style) {
            UiStyle.GLASS -> styleDefaultAccent()
            UiStyle.COUI -> ACCENT_KIN
            UiStyle.MIUIX -> return null
        }
        else -> accent
    }
    val preset = ThemePresets.first { it.key == key }
    return KinAccent(preset.key, preset.seed, preset.handTuned)
}

// ---------------------------------------------------------------------------
// 卡片不透明度(各风格独立)
// ---------------------------------------------------------------------------
internal fun KinAppearance.storedCardAlpha(style: UiStyle): Int? = when (style) {
    UiStyle.GLASS -> glassStyleCardAlpha
    UiStyle.MIUIX -> miuixCardAlpha
    UiStyle.COUI -> couiCardAlpha
}

private const val MIUIX_DEFAULT_CARD_ALPHA = 60

/** Only glass-card tint alpha changes; text, icons and the navigation dock remain independent. */
internal fun KinAppearance.cardAlphaPercent(style: UiStyle): Int =
    storedCardAlpha(style) ?: if (style == UiStyle.MIUIX) MIUIX_DEFAULT_CARD_ALPHA else KinAppearance.DEFAULT_CARD_ALPHA

/** 柔光只铺在会透出背景的地方: 两种玻璃布局, 或开了玻璃卡片的 Miuix / COUI。 */
internal fun KinAppearance.showsAmbientGlow(style: UiStyle): Boolean =
    ambientGlow && (style.usesGlass || glassCardsEnabled(style))

// ---------------------------------------------------------------------------
// 通透中性色
// ---------------------------------------------------------------------------
private fun mix(base: Long, seed: Color, t: Float): Color {
    val b = Color(base)
    return Color(
        red = b.red + (seed.red - b.red) * t,
        green = b.green + (seed.green - b.green) * t,
        blue = b.blue + (seed.blue - b.blue) * t,
    )
}

/** 用主题色重铺背景 / 表面 / 描边等中性角色; 所有色板共用, 保证任何主题色下卡片都干净透亮。 */
internal fun ColorScheme.withAiryNeutrals(seed: Color, dark: Boolean, amoled: Boolean): ColorScheme {
    fun m(base: Long, t: Float) = mix(base, seed, t)
    return if (!dark) copy(
        background = m(0xFFF7F8FA, 0.03f),
        onBackground = m(0xFF15171B, 0.06f),
        surface = m(0xFFFCFCFD, 0.015f),
        onSurface = m(0xFF15171B, 0.06f),
        surfaceVariant = m(0xFFE8EAEE, 0.06f),
        onSurfaceVariant = m(0xFF4C515A, 0.10f),
        surfaceTint = primary,
        inverseSurface = m(0xFF2A2D33, 0.05f),
        inverseOnSurface = m(0xFFF1F2F5, 0.03f),
        outline = m(0xFF8A8F99, 0.08f),
        outlineVariant = m(0xFFD8DBE1, 0.06f),
        surfaceBright = Color.White,
        surfaceDim = m(0xFFD9DCE1, 0.04f),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = m(0xFFFAFBFC, 0.02f),
        surfaceContainer = m(0xFFF3F4F7, 0.03f),
        surfaceContainerHigh = m(0xFFEDEFF2, 0.04f),
        surfaceContainerHighest = m(0xFFE6E8EC, 0.05f),
    ) else copy(
        background = if (amoled) Color.Black else m(0xFF0B0C0F, 0.07f),
        onBackground = m(0xFFE8EAEE, 0.03f),
        surface = m(if (amoled) 0xFF0C0D10 else 0xFF15171B, 0.06f),
        onSurface = m(0xFFE8EAEE, 0.03f),
        surfaceVariant = m(0xFF2A2D34, 0.09f),
        onSurfaceVariant = m(0xFFACB1BB, 0.06f),
        surfaceTint = primary,
        inverseSurface = m(0xFFE8EAEE, 0.03f),
        inverseOnSurface = m(0xFF1A1C20, 0.05f),
        outline = m(0xFF6B707A, 0.08f),
        outlineVariant = m(0xFF2E3138, 0.08f),
        surfaceBright = m(0xFF2C2F36, 0.08f),
        surfaceDim = if (amoled) Color.Black else m(0xFF0B0C0F, 0.07f),
        surfaceContainerLowest = if (amoled) Color.Black else m(0xFF07080A, 0.05f),
        surfaceContainerLow = m(if (amoled) 0xFF0A0B0D else 0xFF131418, 0.06f),
        surfaceContainer = m(if (amoled) 0xFF0F1013 else 0xFF181A1F, 0.07f),
        surfaceContainerHigh = m(if (amoled) 0xFF15171B else 0xFF1F2127, 0.08f),
        surfaceContainerHighest = m(if (amoled) 0xFF1C1E23 else 0xFF272A30, 0.08f),
    )
}

/** 原生配色(Miuix / COUI 跟随风格、Monet)只把背景换成纯黑, 卡片层次不变。 */
internal fun ColorScheme.withAmoled(): ColorScheme =
    copy(background = Color.Black, surfaceDim = Color.Black, surfaceContainerLowest = Color.Black)

internal fun Colors.withAmoled(): Colors = copy(background = Color.Black)

internal fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return maxOf(la, lb) / minOf(la, lb)
}

/** Vibrant 对绿 / 黄种子会生成荧光容器(如 #3FFFBE), 大面积使用显得廉价: 封顶容器彩度。 */
private fun ColorScheme.tameContainers(dark: Boolean): ColorScheme {
    val cap = if (dark) 48.0 else 34.0
    fun t(c: Color): Color {
        val h = Hct.fromInt(c.toArgb())
        return if (h.chroma <= cap) c else Color(Hct.from(h.hue, cap, h.tone).toInt())
    }
    return copy(
        primaryContainer = t(primaryContainer),
        secondaryContainer = t(secondaryContainer),
        tertiaryContainer = t(tertiaryContainer),
    )
}

/** 算法在浅色下把 primary 压在 tone 40(发闷); 保持色相彩度, 提到白字仍 ≥4.5:1 的最高明度。 */
private fun ColorScheme.vividPrimaryLight(): ColorScheme {
    val cur = Hct.fromInt(primary.toArgb())
    var best = primary
    var t = cur.tone + 1.0
    while (t <= 62.0) {
        val c = Color(Hct.from(cur.hue, cur.chroma, t).toInt())
        if (contrastRatio(Color.White, c) >= 4.5f) best = c else break
        t += 1.0
    }
    return copy(primary = best, surfaceTint = best)
}

// ---------------------------------------------------------------------------
// 手调配色 1: 晴空 — 清透钴蓝 + 冰青点缀
// ---------------------------------------------------------------------------
private val KinLight = lightColorScheme(
    primary = Color(0xFF1F6BFF), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE7FF), onPrimaryContainer = Color(0xFF00205F),
    inversePrimary = Color(0xFFAFC6FF),
    secondary = Color(0xFF4A63C8), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2EAFF), onSecondaryContainer = Color(0xFF0F2563),
    tertiary = Color(0xFF007C9D), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCDF2FB), onTertiaryContainer = Color(0xFF003543),
    error = Color(0xFFD93A3F), onError = Color.White,
    errorContainer = Color(0xFFFFE5E3), onErrorContainer = Color(0xFF5C0A0E),
)
private val KinDark = darkColorScheme(
    primary = Color(0xFF8AB0FF), onPrimary = Color(0xFF002A73),
    primaryContainer = Color(0xFF1A3F8F), onPrimaryContainer = Color(0xFFDCE7FF),
    inversePrimary = Color(0xFF1F6BFF),
    secondary = Color(0xFFB4C5FF), onSecondary = Color(0xFF162F75),
    secondaryContainer = Color(0xFF1F2F5C), onSecondaryContainer = Color(0xFFDCE5FF),
    tertiary = Color(0xFF5CD6F0), onTertiary = Color(0xFF003543),
    tertiaryContainer = Color(0xFF004E62), onTertiaryContainer = Color(0xFFC9F3FC),
    error = Color(0xFFFF8A85), onError = Color(0xFF4A0006),
    errorContainer = Color(0xFF4A1418), onErrorContainer = Color(0xFFFFDAD6),
)

// ---------------------------------------------------------------------------
// 手调配色 2: 冰樱 — 原 K2 娘 冰蓝 / 樱粉 / 薄荷的提亮版
// ---------------------------------------------------------------------------
private val K2Light = lightColorScheme(
    primary = Color(0xFF0077C8), onPrimary = Color.White,
    primaryContainer = Color(0xFFD3EEFF), onPrimaryContainer = Color(0xFF002A45),
    inversePrimary = Color(0xFF8FD0FF),
    secondary = Color(0xFFC8287A), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE0EE), onSecondaryContainer = Color(0xFF5E0A35),
    tertiary = Color(0xFF007E6D), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFC8F5EC), onTertiaryContainer = Color(0xFF00382F),
    error = Color(0xFFD93A3F), onError = Color.White,
    errorContainer = Color(0xFFFFE5E3), onErrorContainer = Color(0xFF5C0A0E),
)
private val K2Dark = darkColorScheme(
    primary = Color(0xFF5CCFFF), onPrimary = Color(0xFF00344D),
    primaryContainer = Color(0xFF004C70), onPrimaryContainer = Color(0xFFD8F5FF),
    inversePrimary = Color(0xFF0077C8),
    secondary = Color(0xFFFF8CC4), onSecondary = Color(0xFF4E0028),
    secondaryContainer = Color(0xFF5E1D42), onSecondaryContainer = Color(0xFFFFD9E9),
    tertiary = Color(0xFF4FE0C4), onTertiary = Color(0xFF00382D),
    tertiaryContainer = Color(0xFF005144), onTertiaryContainer = Color(0xFFB8F5E8),
    error = Color(0xFFFF8A85), onError = Color(0xFF4A0006),
    errorContainer = Color(0xFF4A1418), onErrorContainer = Color(0xFFFFDAD6),
)

// ---------------------------------------------------------------------------
// 种子色 → 配色(与 Miuix 同一个 material-color-utilities)
// ---------------------------------------------------------------------------
private fun dynamicSchemeOf(seed: Color, dark: Boolean, palette: ThemePalette): DynamicScheme {
    val picked = Hct.fromInt(seed.toArgb())
    // 黑 / 白 / 灰这类无彩色: 算法会退回默认色相(偏青), 改用低彩度石墨蓝, 观感与所选的「无色」一致。
    val achromatic = picked.chroma < 12.0
    val h = if (achromatic) Hct.from(255.0, 18.0, 45.0) else picked
    if (achromatic) return SchemeTonalSpot(h, dark, 0.0)
    return when (palette) {
        ThemePalette.VIBRANT -> SchemeVibrant(h, dark, 0.0)
        ThemePalette.TONAL -> SchemeTonalSpot(h, dark, 0.0)
        ThemePalette.EXPRESSIVE -> SchemeExpressive(h, dark, 0.0)
        ThemePalette.NEUTRAL -> SchemeNeutral(h, dark, 0.0)
    }
}

private fun DynamicScheme.toColorScheme(dark: Boolean): ColorScheme {
    fun c(i: Int) = Color(i)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c(primary), onPrimary = c(onPrimary),
        primaryContainer = c(primaryContainer), onPrimaryContainer = c(onPrimaryContainer),
        inversePrimary = c(inversePrimary),
        secondary = c(secondary), onSecondary = c(onSecondary),
        secondaryContainer = c(secondaryContainer), onSecondaryContainer = c(onSecondaryContainer),
        tertiary = c(tertiary), onTertiary = c(onTertiary),
        tertiaryContainer = c(tertiaryContainer), onTertiaryContainer = c(onTertiaryContainer),
        error = c(error), onError = c(onError),
        errorContainer = c(errorContainer), onErrorContainer = c(onErrorContainer),
        scrim = c(scrim),
    )
}

/** 主题色 → 完整 Material 配色(背景 / 表面统一为通透中性色)。 */
fun buildKinColorScheme(accent: KinAccent, palette: ThemePalette, dark: Boolean, amoled: Boolean): ColorScheme {
    val accents = when {
        accent.handTuned && accent.key == ACCENT_K2 -> if (dark) K2Dark else K2Light
        accent.handTuned -> if (dark) KinDark else KinLight
        else -> dynamicSchemeOf(accent.seed, dark, palette).toColorScheme(dark)
            .tameContainers(dark)
            .let { if (dark) it else it.vividPrimaryLight() }
    }
    return accents.withAiryNeutrals(accent.seed, dark, dark && amoled)
}

/** 背景柔光(含透明度): 右上主色 / 左中第三色 / 右下第二色。 */
fun glowColorsOf(scheme: ColorScheme, dark: Boolean): List<Color> = if (dark) listOf(
    scheme.primary.copy(alpha = 0.26f),
    scheme.tertiary.copy(alpha = 0.18f),
    scheme.secondary.copy(alpha = 0.14f),
) else listOf(
    scheme.primary.copy(alpha = 0.20f),
    scheme.tertiary.copy(alpha = 0.16f),
    scheme.secondary.copy(alpha = 0.12f),
)

/**
 * Kin 配色 → Miuix 原生角色。主题设置、关于页和底栏用的是 Miuix 组件,
 * 这样它们与页面卡片使用同一套主题色, 而不是固定的 Miuix 默认蓝。
 */
internal fun ColorScheme.toMiuixColors(dark: Boolean): Colors {
    val base = if (dark) miuixDarkColors() else miuixLightColors()
    return base.copy(
        primary = primary, onPrimary = onPrimary,
        primaryVariant = primary, onPrimaryVariant = onPrimary,
        primaryContainer = primaryContainer, onPrimaryContainer = onPrimaryContainer,
        secondaryContainer = secondaryContainer, onSecondaryContainer = onSecondaryContainer,
        secondaryContainerVariant = primaryContainer, onSecondaryContainerVariant = onPrimaryContainer,
        tertiaryContainer = tertiaryContainer, onTertiaryContainer = onTertiaryContainer,
        tertiaryContainerVariant = tertiaryContainer,
        background = background, onBackground = onBackground, onBackgroundVariant = onSurfaceVariant,
        surface = surface, onSurface = onSurface, surfaceVariant = surfaceVariant,
        onSurfaceSecondary = onSurfaceVariant, onSurfaceVariantSummary = onSurfaceVariant,
        onSurfaceVariantActions = outline,
        surfaceContainer = surfaceContainerLowest.takeIf { !dark } ?: surfaceContainer,
        onSurfaceContainer = onSurface, onSurfaceContainerVariant = onSurfaceVariant,
        surfaceContainerHigh = surfaceContainerHigh, onSurfaceContainerHigh = onSurface,
        surfaceContainerHighest = surfaceContainerHighest, onSurfaceContainerHighest = onSurface,
        outline = outline, dividerLine = outlineVariant,
        error = error, onError = onError, errorContainer = errorContainer, onErrorContainer = onErrorContainer,
    )
}

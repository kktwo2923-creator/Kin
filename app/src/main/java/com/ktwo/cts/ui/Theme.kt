package com.ktwo.cts.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.ktwo.cts.data.KinAppearance
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme as miuixDarkColors
import top.yukonga.miuix.kmp.theme.lightColorScheme as miuixLightColors

/** 当前主题是否为暗色(考虑强制浅/深色模式, 而非只看系统)。 */
val LocalDarkMode = staticCompositionLocalOf { false }
val LocalSnowTheme = staticCompositionLocalOf { false }

@Composable
fun isInDarkTheme(): Boolean = LocalDarkMode.current

// SukiSU-Ultra 非 Monet 默认配色(取自 miuix 0.9.2 lightColorScheme/darkColorScheme)
private val LightScheme = lightColorScheme(
    primary = Color(0xFF3482FF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC2D9FF),
    onPrimaryContainer = Color(0xFF0B2D5C),
    secondary = Color(0xFF5D9BFF),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAF2FF),
    onSecondaryContainer = Color(0xFF25406B),
    tertiary = Color(0xFF6EB5FF),
    background = Color(0xFFF7F7F7),
    onBackground = Color(0xFF303030),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF303030),
    surfaceVariant = Color(0xFFF0F0F0),
    onSurfaceVariant = Color(0xFF666666),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF2F2F2),
    surfaceContainerHighest = Color(0xFFE8E8E8),
    outline = Color(0xFFA8A8A8),
    outlineVariant = Color(0xFFD9D9D9),
    error = Color(0xFFE94634),
    onError = Color.White,
    errorContainer = Color(0xFFFDF6F4),
    onErrorContainer = Color(0xFF410002),
)
private val DarkScheme = darkColorScheme(
    primary = Color(0xFF277AF7),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF2B3B54),
    onPrimaryContainer = Color(0xFF99C7F1),
    secondary = Color(0xFF4788FF),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF253E64),
    onSecondaryContainer = Color(0xFFC2D9FF),
    tertiary = Color(0xFF338FE4),
    background = Color(0xFF131313),
    onBackground = Color(0xFFECECEC),
    surface = Color(0xFF1E1E1E),
    onSurface = Color(0xFFE6E6E6),
    surfaceVariant = Color(0xFF2A2A2A),
    onSurfaceVariant = Color(0xFF9A9A9A),
    surfaceContainer = Color(0xFF242424),
    surfaceContainerHigh = Color(0xFF2C2C2C),
    surfaceContainerHighest = Color(0xFF343434),
    outline = Color(0xFF4F4F4F),
    outlineVariant = Color(0xFF3F3F3F),
    error = Color(0xFFF12522),
    onError = Color.White,
    errorContainer = Color(0xFF2E0603),
    onErrorContainer = Color(0xFFF12522),
)

/** 主题模式: 同 SukiSU 主题设置 — 跟随系统 / 浅色 / 深色 */
enum class ThemeMode(val key: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色");

    companion object {
        fun fromKey(k: String?): ThemeMode = entries.firstOrNull { it.key == k } ?: SYSTEM
    }
}

/** 玻璃卡片与背景柔光的派生参数(当前风格), 供 GlassSurface / WallpaperBackground 读取。 */
@androidx.compose.runtime.Immutable
data class GlassStyle(
    /** 玻璃卡片中性色的不透明度(0.2~1); 各风格分别保存。 */
    val cardAlpha: Float = KinAppearance.DEFAULT_CARD_ALPHA / 100f,
    val ambientGlow: Boolean = true,
    /** 背景柔光的三种颜色(已含透明度)。 */
    val glow: List<Color> = emptyList(),
)

val LocalGlassStyle = staticCompositionLocalOf { GlassStyle() }

@Composable
fun AppTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    uiStyle: UiStyle = UiStyle.GLASS,
    snowTheme: Boolean = false,
    appearance: KinAppearance = KinAppearance(),
    content: @Composable () -> Unit,
) {
    val dark = mode.resolveDark(isSystemInDarkTheme())
    val monet = uiStyle.usesMonet(appearance)
    val amoled = dark && appearance.amoled
    val base = if (dark) DarkScheme else LightScheme
    val design = uiStyle.designColors(dark, snowTheme)
    // Without Monet, a resolved preset applies to all roles; null keeps the native Miuix palette.
    val accent = if (monet) null else appearance.resolveAccent(uiStyle)
    val kin = remember(accent, appearance.palette, dark, amoled) {
        accent?.let { buildKinColorScheme(it, appearance.palette, dark, amoled) }
    }
    val fallback: ColorScheme = remember(kin, design, base, amoled) {
        val native = kin ?: design?.material(base) ?: base
        if (kin == null && amoled) native.withAmoled() else native
    }
    val miuix = remember(uiStyle, dark, snowTheme, kin, amoled) {
        val native = when {
            kin != null -> kin.toMiuixColors(dark)
            design != null -> design.nativeMiuix(dark)
            dark -> miuixDarkColors()
            else -> miuixLightColors()
        }
        if (kin == null && amoled) native.withAmoled() else native
    }
    val controller = rememberMiuixController(mode, dark, monet, appearance, miuix)
    val normalIndication = LocalIndication.current
    val normalOverscroll = LocalOverscrollFactory.current
    CompositionLocalProvider(
        LocalDarkMode provides dark,
        LocalSnowTheme provides snowTheme,
        LocalUiStyle provides uiStyle,
        LocalKinAppearance provides appearance,
    ) {
        // Keep the same composition slot on every style: no lost route, draft or ongoing work.
        MiuixTheme(controller = controller) {
            val generated = MiuixTheme.colorScheme
            val scheme = if (!monet) fallback else remember(generated, dark, amoled, uiStyle) {
                val bridged = generated.toMaterialMonet(base, dark)
                when {
                    // 玻璃布局的卡片是半透明的: Monet 下同样换成通透中性色, 只保留系统强调色。
                    uiStyle.usesGlass -> bridged.withAiryNeutrals(bridged.primary, dark, amoled)
                    amoled -> bridged.withAmoled()
                    else -> bridged
                }
            }
            val glass = remember(scheme, dark, appearance, uiStyle) {
                GlassStyle(
                    cardAlpha = appearance.cardAlphaPercent(uiStyle) / 100f,
                    ambientGlow = appearance.showsAmbientGlow(uiStyle),
                    glow = glowColorsOf(scheme, dark),
                )
            }
            // Monet 的 Miuix 角色由控制器生成; 纯黑只替换背景。外层始终保留这一层, 切换时不重建页面。
            MiuixTheme(colors = if (monet && amoled) generated.withAmoled() else generated) {
                val indication = if (uiStyle == UiStyle.MIUIX) LocalIndication.current else normalIndication
                val overscroll = if (uiStyle == UiStyle.MIUIX) LocalOverscrollFactory.current else normalOverscroll
                MaterialTheme(colorScheme = scheme, typography = uiStyle.designTypography, shapes = uiStyle.designShapes) {
                    CompositionLocalProvider(
                        LocalGlassStyle provides glass,
                        LocalIndication provides if (uiStyle == UiStyle.MIUIX) indication else LocalIndication.current,
                        LocalOverscrollFactory provides overscroll,
                        LocalContentColor provides if (uiStyle.usesGlass) LocalContentColor.current else scheme.onBackground,
                        content = content,
                    )
                }
            }
        }
    }
}

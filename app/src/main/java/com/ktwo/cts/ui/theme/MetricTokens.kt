package com.ktwo.cts.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Metric 仪表盘的图表设计令牌(仅图表用色 + 卡片几何; 文字颜色一律随主题取 colorScheme)。 */
object MetricTokens {
    val Accent = Color(0xFF2A6DF4)
    val RingOrange = Color(0xFFFF8A34)
    val BarBlue = Color(0xFF3D7BFF)
    val RingGrey = Color(0xFFB8BFCC)
    val CardShape = RoundedCornerShape(24.dp)
    val CardElevation = 2.dp
}

/** 仪表盘大数值专用等宽字体样式(系统内置 Monospace, 不依赖任何字体资源)。 */
val MonoNumber = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Bold,
)

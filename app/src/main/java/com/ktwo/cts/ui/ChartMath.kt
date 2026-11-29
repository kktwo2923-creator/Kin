package com.ktwo.cts.ui

/**
 * 折线图 / 曲线数据清洗: 把 NaN、±Infinity 换成前一个有效值(开头还没有有效值时用第一个有效值)。
 *
 * 这些值最终会变成 Canvas 的 Offset、Path 与坐标轴文字。NaN 经过 coerceIn / 除法不会被夹住,
 * 会原样写进 Path(整条线消失或个别机型 Skia 断言), roundToInt 出来的刻度还会变成 2147483647。
 * 全表都是非有限值(或空表)时返回空列表, 调用方应据此走「数据不足」分支。
 */
internal fun finiteOrPrevious(values: List<Float>): List<Float> {
    val first = values.firstOrNull { it.isFinite() } ?: return emptyList()
    var prev = first
    val out = ArrayList<Float>(values.size)
    for (v in values) {
        if (v.isFinite()) prev = v
        out.add(prev)
    }
    return out
}

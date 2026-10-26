package com.ktwo.cts.ui

import com.ktwo.cts.data.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 首页英雄卡「当前」和调度状态「全局模式」都走 [HomeModeDisplay.fromModeFile]，
 * 入参只有 mode.txt。没有 coreturbo_powermode / perapp `*` 的参数。
 */
class HomeModeDisplayTest {
    @Test
    fun currentAndGlobalBothFollowModeFile() {
        val cases = listOf(
            "auto" to Mode.AUTO.label,
            "powersave" to Mode.POWERSAVE.label,
            "balance" to Mode.BALANCE.label,
            "performance" to Mode.PERFORMANCE.label,
            "fast" to Mode.FAST.label,
        )
        assertEquals("智能", Mode.AUTO.label)
        for ((key, label) in cases) {
            val shown = HomeModeDisplay.fromModeFile(key)
            assertEquals(key, shown.key)
            assertEquals(label, shown.current)
            assertEquals(shown.current, shown.global)
        }
    }

    @Test
    fun unreadableModeFileStaysBlank() {
        val missing = HomeModeDisplay.fromModeFile(null)
        assertNull(missing.key)
        assertEquals("—", missing.current)
        assertEquals("—", missing.global)
        assertEquals("—", HomeModeDisplay.fromModeFile("  ").current)
    }
}

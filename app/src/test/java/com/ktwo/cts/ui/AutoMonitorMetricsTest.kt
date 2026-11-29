package com.ktwo.cts.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoMonitorMetricsTest {
    @Test
    fun capLabelIsMhzWithoutSecondDivide() {
        val label = AutoMonitorMetrics.capLabel(2467, 2211)
        assertEquals("频率上限 小核 2467MHz · 大核 2211MHz", label)
        assertFalse(label.contains("/"))
    }

    @Test
    fun hidesNumbersWhenModeIsNotAutoOrFsmInactive() {
        assertFalse(AutoMonitorMetrics.showNumbers("balance", "LIGHT_IDLE", true))
        assertFalse(AutoMonitorMetrics.showNumbers("performance", "GAMING", true))
        assertFalse(AutoMonitorMetrics.showNumbers("", "LIGHT_IDLE", true))
        assertFalse(AutoMonitorMetrics.showNumbers("auto", "", true))
        assertFalse(AutoMonitorMetrics.showNumbers("auto", "INACTIVE", true))
        assertFalse(AutoMonitorMetrics.showNumbers("AUTO", "inactive", true))
        assertFalse(AutoMonitorMetrics.showNumbers("auto", "LIGHT_IDLE", false))
    }

    @Test
    fun showsNumbersWhenAutoAndFsmLive() {
        assertTrue(AutoMonitorMetrics.showNumbers("auto", "LIGHT_IDLE", true))
        assertTrue(AutoMonitorMetrics.showNumbers("Auto", "GAMING", null))
        // 这一轮没读到 mode.txt 时不凭空否决仍在跑的 FSM。
        assertTrue(AutoMonitorMetrics.showNumbers(null, "DEEP_IDLE", true))
        assertFalse(AutoMonitorMetrics.showNumbers(null, "", true))
        assertFalse(AutoMonitorMetrics.showNumbers(null, "INACTIVE", true))
    }

    @Test
    fun expiresOnlyAfterTenSeconds() {
        assertFalse(AutoMonitorMetrics.expired(10))
        assertFalse(AutoMonitorMetrics.expired(0))
        assertFalse(AutoMonitorMetrics.expired(-1))
        assertTrue(AutoMonitorMetrics.expired(11))
    }
}

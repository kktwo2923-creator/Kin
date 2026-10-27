package com.ktwo.cts.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun autoInactiveUnderFiveSecondsIsPendingNotSilent() {
        assertEquals("正在接管…", head("auto", "INACTIVE", 0))
        assertEquals("正在接管…", head("auto", "", 4_999))
        assertEquals("正在接管…", head("AUTO", "inactive", 1_000))
        assertNull(AutoMonitorMetrics.takeoverFault("auto", "INACTIVE", 4_999, true))
        assertFalse(head("auto", "INACTIVE", 4_999).contains("智能调度未激活"))
    }

    @Test
    fun autoInactiveAtFiveSecondsIsDistinctFault() {
        for (fsm in listOf("", "INACTIVE", "inactive")) {
            val label = head("auto", fsm, 5_000)
            val fault = AutoMonitorMetrics.takeoverFault("auto", fsm, 5_000, true)
            assertEquals(AutoMonitorMetrics.TAKEOVER_FAULT_LABEL, label)
            assertEquals("智能档未接管", label)
            assertFalse(label.contains("智能调度未激活"))
            assertEquals(AutoMonitorMetrics.TAKEOVER_FAULT_HINT, fault!!.hint)
            assertTrue(fault.hint.contains("AutoMode.enable"))
            assertTrue(fault.hint.contains("守护"))
            assertEquals(fault.hint, AutoMonitorMetrics.suppressHint(true, "auto", fsm, 5_000))
        }
        // 过了阈值仍然是故障态，不是六态文案。
        assertEquals("智能档未接管", head("auto", "INACTIVE", 12_000))
    }

    @Test
    fun faultDoesNotReplaceLiveFsmManualModeOrDeadDaemon() {
        assertEquals("低负载", head("auto", "LIGHT_IDLE", 9_000))
        assertEquals("整档 · 均衡", head("balance", "INACTIVE", 9_000))
        assertEquals("整档 · 性能", head("performance", "", 9_000))
        assertEquals("守护未运行", head("auto", "INACTIVE", 9_000, alive = false))
        assertNull(AutoMonitorMetrics.takeoverFault("auto", "INACTIVE", 9_000, false))
        assertNull(AutoMonitorMetrics.takeoverFault("balance", "INACTIVE", 9_000, true))
        assertEquals("智能调度未激活", head(null, "INACTIVE", 9_000))
        assertFalse(AutoMonitorMetrics.shouldTrackTakeover("balance", "INACTIVE"))
        assertFalse(AutoMonitorMetrics.shouldTrackTakeover(null, ""))
        assertTrue(AutoMonitorMetrics.shouldTrackTakeover("auto", ""))
    }

    private fun head(
        mode: String?,
        fsm: String,
        inactiveForMs: Long,
        alive: Boolean? = true,
    ): String = AutoMonitorMetrics.headline(
        daemonAlive = alive,
        mode = mode,
        fsm = fsm,
        inactiveForMs = inactiveForMs,
        resolved = "",
        valid = true,
        readFail = 0,
        noRoot = false,
        noFile = false,
    )
}

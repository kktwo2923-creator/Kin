package com.ktwo.cts.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class StatusTextTest {
    @Test
    fun negativeNumbersIncludingMinusOneRenderAsDash() {
        assertEquals("—", StatusText.number(-1))
        assertEquals("—", StatusText.number(-1, "℃"))
        assertEquals("—", StatusText.number(-1, "%"))
        assertEquals("—", StatusText.number(-7))
        assertEquals("—", StatusText.number(-1L, "MHz"))
        assertEquals("—", StatusText.number(-1f))
        assertEquals("—", StatusText.number(-0.01))
        assertEquals("—", StatusText.number(Float.NaN))
        assertEquals("—", StatusText.number(Double.NaN))
        assertFalse(StatusText.number(-1).contains("-1"))
        assertFalse(StatusText.number(-1, "mA").contains("1"))
    }

    @Test
    fun zeroAndPositiveStayVisible() {
        assertEquals("0", StatusText.number(0))
        assertEquals("0℃", StatusText.number(0, "℃"))
        assertEquals("36%", StatusText.number(36, "%"))
        assertEquals("1.50", StatusText.number(1.5f))
        assertEquals("0.00", StatusText.number(0.0))
    }

    @Test
    fun manualTelemetryMinusOneIsDash() {
        assertEquals("—", AutoMonitorMetrics.tempText(-1, false))
        assertEquals("—", AutoMonitorMetrics.battText(-1, false, false))
        assertEquals("—", AutoMonitorMetrics.currentText(-1, true, false))
        assertEquals("—", AutoMonitorMetrics.tempText(-1, true))
        assertFalse(AutoMonitorMetrics.currentText(-1, false, true).contains("-1"))
    }

    @Test
    fun frequencyCapHidesNegativeMhz() {
        assertEquals("频率上限 小核 — · 大核 —", AutoMonitorMetrics.capLabel(-1, -1))
        assertEquals("频率上限 小核 — · 大核 2211MHz", AutoMonitorMetrics.capLabel(-1, 2211))
        assertFalse(AutoMonitorMetrics.capLabel(-1, -5).contains("-1"))
    }
}

package com.ktwo.cts.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusProbeGateTest {
    @Test fun slowReplyCannotOverwriteNewerEvent() {
        val gate = FocusProbeGate()
        val old = requireNotNull(gate.begin(0))
        gate.observeChange()
        assertFalse(gate.finish(old))
        assertNull(gate.begin(999))
        assertTrue(gate.finish(requireNotNull(gate.begin(1_000))))
    }

    @Test fun steadyWindowChecksAtMostOncePerFourSeconds() {
        val gate = FocusProbeGate()
        assertTrue(gate.finish(requireNotNull(gate.begin(0))))
        for (ms in 1_000L..3_999L step 100) assertNull(gate.begin(ms))
        assertNotNull(gate.begin(4_000))
    }

    @Test fun changedWindowRestoresFastBoundedProbe() {
        val gate = FocusProbeGate()
        assertTrue(gate.finish(requireNotNull(gate.begin(0))))
        gate.observeChange()
        assertNull(gate.begin(999))
        assertTrue(gate.finish(requireNotNull(gate.begin(1_000))))
        assertNull(gate.begin(4_999))
        assertNotNull(gate.begin(5_000))
    }

    @Test fun screenCycleDiscardsOldReplyWithoutAllowingTwoConcurrentCommands() {
        val gate = FocusProbeGate()
        val pending = requireNotNull(gate.begin(0))
        gate.reset() // screen off
        gate.reset() // screen on
        assertNull(gate.begin(20_000))
        assertFalse(gate.finish(pending))
        val fresh = requireNotNull(gate.begin(20_000))
        assertFalse(gate.finish(pending))
        assertNull(gate.begin(22_000))
        assertTrue(gate.finish(fresh))
    }
}

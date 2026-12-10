package com.ktwo.cts.data

import org.junit.Assert.*
import org.junit.Test

class KinAiFreshnessTest {
    @Test fun `only recent active lit FSM snapshots can be sent`() {
        val now = System.currentTimeMillis() / 1000
        fun status(at: Long, screen: Int = 1, phase: String = "active") =
            "timestamp=$at\ntakeover_phase=$phase\ntakeover_owner=fsm\nscreen=$screen\nalpha=600\ncpu_busy=40\n"
        assertTrue(KinAiFreshness.current(status(now), now))
        assertFalse(KinAiFreshness.current(status(now - 31), now))
        assertFalse(KinAiFreshness.current(status(now + 3), now))
        assertFalse(KinAiFreshness.current(status(now, 0), now))
        assertFalse(KinAiFreshness.current(status(now, phase="restoring"), now))
        assertFalse(KinAiFreshness.current("alpha=600\ncpu_busy=40", now))
    }
}

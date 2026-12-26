package com.ktwo.cts.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartModeOptimizationTest {
    @Test fun `parse and merge preserve existing config while writing supported optimization fields`() {
        val raw = """
            {"meta":{"keep":7},"Function":{"AutoMode":{
              "tick_sec":"4","fsm_weighted_load":"false",
              "fsm_warmup_grace_s":"90","fsm_warmup_bypass_temp":"62",
              "power_boost_jank_enable":"false","power_boost_jank_psi":"28",
              "power_boost_jank_busy_floor":"55","unknown":"keep"
            }}}
        """.trimIndent()
        val parsed = SmartModeOptimization.parse(raw)
        assertEquals(4, parsed.tickSec)
        assertEquals(false, parsed.weightedLoad)
        assertEquals(90, parsed.warmupGraceSec)
        assertEquals(62, parsed.warmupBypassTemp)
        assertEquals(false, parsed.powerBoostJankEnable)
        assertEquals(28, parsed.powerBoostJankPsi)
        assertEquals(55, parsed.powerBoostJankBusyFloor)

        val next = parsed.copy(warmupGraceSec = 120).mergeInto(raw)
        val root = JSONObject(next)
        assertEquals(7, root.getJSONObject("meta").getInt("keep"))
        val a = root.getJSONObject("Function").getJSONObject("AutoMode")
        assertEquals("120", a.getString("fsm_warmup_grace_s"))
        assertEquals("keep", a.getString("unknown"))
        assertTrue(a.has("power_boost_jank_busy_floor"))
    }
}

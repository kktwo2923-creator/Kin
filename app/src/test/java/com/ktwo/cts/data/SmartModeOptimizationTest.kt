package com.ktwo.cts.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartModeOptimizationTest {
    @Test fun `unrelated edits keep inherited and newer options intact`() {
        val raw = """{"Function":{"AutoMode":{}}}"""
        val cfg = AutoModeCfg.parse(raw)
        assertEquals(SmartModeOptimization.DEFAULT, cfg.smartOptimization)
        val current = """{"Function":{"AutoMode":{"fsm_weighted_load":"false"}}}"""
        val auto = SmartPlanPatch.auto(JSONObject(cfg.copy(tickSec = 8).mergeInto(current)))
        assertEquals("8", auto.getString("tick_sec"))
        assertEquals("false", auto.getString("fsm_weighted_load"))
        assertTrue(!auto.has("fsm_warmup_grace_s") && !auto.has("power_boost_jank_enable"))
    }

    @Test fun `options round trip through the actual settings serializer with bounds`() {
        val raw = """{"Function":{"AutoMode":{"night_quiet_enable":"false","learn_rate":"75"}}}"""
        val cfg = AutoModeCfg.parse(raw).copy(tickSec = 1, powerBoostJankPsi = 13,
            smartOptimization = SmartModeOptimization(false, -4, 100, false, 115))
        val after = AutoModeCfg.parse(cfg.mergeInto(raw))
        assertEquals(2, after.tickSec)
        assertEquals(13, after.powerBoostJankPsi)
        assertEquals(75, after.learnRate)
        assertEquals(false, after.nightQuietEnable)
        assertEquals(SmartModeOptimization(false, 0, 95, false, 100), after.smartOptimization)
    }

    @Test fun `parse and merge preserve existing config while writing supported optimization fields`() {
        val raw = """
            {"meta":{"keep":7},"Function":{"AutoMode":{
              "tick_sec":"4","fsm_weighted_load":"false",
              "fsm_warmup_grace_s":"90","fsm_warmup_bypass_temp":"62",
              "power_boost_jank_enable":"false","power_boost_jank_psi":"28",
              "power_boost_jank_busy_floor":"55","unknown":"keep"
            }}}
        """.trimIndent()
        val cfg = AutoModeCfg.parse(raw)
        val parsed = cfg.smartOptimization
        assertEquals(4, cfg.tickSec)
        assertEquals(false, parsed.weightedLoad)
        assertEquals(90, parsed.warmupGraceSec)
        assertEquals(62, parsed.warmupBypassTemp)
        assertEquals(false, parsed.powerBoostJankEnable)
        assertEquals(28, cfg.powerBoostJankPsi)
        assertEquals(55, parsed.powerBoostJankBusyFloor)

        val next = cfg.copy(smartOptimization = parsed.copy(warmupGraceSec = 120)).mergeInto(raw)
        assertEquals(120, AutoModeCfg.parse(next).smartOptimization.warmupGraceSec)
        val root = JSONObject(next)
        assertEquals(7, root.getJSONObject("meta").getInt("keep"))
        val a = root.getJSONObject("Function").getJSONObject("AutoMode")
        assertEquals("120", a.getString("fsm_warmup_grace_s"))
        assertEquals("keep", a.getString("unknown"))
        assertTrue(a.has("power_boost_jank_busy_floor"))
    }
}

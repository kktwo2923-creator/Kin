package com.ktwo.cts.data

import org.junit.Assert.*
import org.junit.Test

class KinAiCurrentConfigTest {
    private val raw = """{"Function":{"AutoMode":{"battery_bias":"450","learn_progress":"-1","learn_rate":"0"}}}"""
    private val prop = "versionCode=261211\nsmartTuningProtocol=2\n"
    private val f = "timestamp=100\nresolved=fsm\nfsm=SMART\ntakeover_phase=active\ntakeover_owner=fsm\nscreen=1\nsmart_tuning_protocol=2\nbattery_bias=450\nlearn_progress=-1\nlearn_rate=0\nlearning_weight=420\n"
    private fun read(mode: String = "auto", frame: String = f, alive: Boolean = true, now: Long = 100) =
        KinAiCurrentConfig.resolve(raw,mode,frame,alive,prop,now)

    @Test fun `whole profile and FSM are read from the controller frame`() {
        val whole = read()
        assertEquals("智能整档", whole.modeLabel)
        assertEquals(450L, whole.applied!!.batteryBias)
        assertEquals(0, whole.applied!!.learnRate)
        assertEquals(420, whole.weight)
        assertTrue(whole.ready)
        val fsm = read(frame=f.replace("fsm=SMART","fsm=HEAVY"))
        assertTrue(fsm.modeLabel.contains("六状态"))
        assertTrue(fsm.ready)
        assertTrue(read(frame=f.replace("fsm=SMART","fsm=GAMING")+"resolved_policy=rom_managed\n").modeLabel.contains("系统接管"))
    }

    @Test fun `stale or stopped never label saved numbers active`() {
        for (r in listOf(read(now=131),read(alive=false),read(frame=""))) {
            assertNull(r.applied)
            assertEquals(450L,r.configured!!.batteryBias)
            assertFalse(r.ready)
        }
    }

    @Test fun `runtime fallback and mode mismatch are not inferred from mode file`() {
        val r = read(frame="timestamp=100\nresolved=balance\ntakeover_phase=inactive\nlearn_rate=500\n")
        assertEquals("均衡档 · 非智能档",r.modeLabel)
        assertNull(r.applied)
        assertFalse(r.ready)
        assertFalse(read(mode="balance").ready)
    }

    @Test fun `configuration reload lag is shown not assumed`() {
        val r=read(frame=f.replace("battery_bias=450","battery_bias=300"))
        assertEquals(300L,r.applied!!.batteryBias)
        assertEquals(450L,r.configured!!.batteryBias)
        assertFalse(r.ready)
        assertTrue(r.modeNote.contains("热重载"))
    }
}

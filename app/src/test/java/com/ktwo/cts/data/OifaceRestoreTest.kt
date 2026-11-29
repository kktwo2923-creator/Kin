package com.ktwo.cts.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OifaceRestoreTest {

    private fun noOps(p: OifaceRestore.Plan) = !p.doSetprop && !p.startNow

    @Test
    fun parseOrig_firstDigitLineWins() {
        assertEquals("2", OifaceRestore.parseOrig("ro.x=1\npersist.sys.oiface.enable=2\nro.y=z\n"))
        assertEquals("1", OifaceRestore.parseOrig("persist.sys.oiface.enable=1\n"))
        assertEquals("0", OifaceRestore.parseOrig("persist.sys.oiface.enable=0\n"))
        assertEquals("2", OifaceRestore.parseOrig("persist.sys.oiface.enable=2abc\n"))
        assertEquals("2", OifaceRestore.parseOrig("persist.sys.oiface.enable= 2\n"))
        assertEquals("1", OifaceRestore.parseOrig("persist.sys.oiface.enable=1\npersist.sys.oiface.enable=2\n"))
        assertEquals("2", OifaceRestore.parseOrig(" persist.sys.oiface.enable=9\npersist.sys.oiface.enable=2\n"))
        assertNull(OifaceRestore.parseOrig("ro.build.version=1\npersist.sys.other=2\n"))
        assertNull(OifaceRestore.parseOrig("persist.sys.oiface.enable=\n"))
        assertNull(OifaceRestore.parseOrig("persist.sys.oiface.enable=abc\n"))
        assertNull(OifaceRestore.parseOrig("persist.sys.oiface.enable = 2\n"))
        assertEquals("02", OifaceRestore.parseOrig("persist.sys.oiface.enable=02\r\n"))
    }

    @Test
    fun decide_holdWhenOrigInvalidOrPropUnknown() {
        val invalid = OifaceRestore.decide(null, true, "0", OifaceRestore.ServiceState.Stopped)
        assertEquals(OifaceRestore.Action.HoldInvalidOrig, invalid.action)
        assertTrue(invalid.hold)
        assertTrue(noOps(invalid))

        val empty = OifaceRestore.decide("", true, "2", OifaceRestore.ServiceState.Running)
        assertEquals(OifaceRestore.Action.HoldInvalidOrig, empty.action)
        assertTrue(noOps(empty))

        val unkRun = OifaceRestore.decide("2", false, "2", OifaceRestore.ServiceState.Running)
        assertEquals(OifaceRestore.Action.HoldPropUnknown, unkRun.action)
        assertTrue(unkRun.hold)
        assertTrue(noOps(unkRun))

        val unkStop = OifaceRestore.decide("2", false, "", OifaceRestore.ServiceState.Stopped)
        assertEquals(OifaceRestore.Action.HoldPropUnknown, unkStop.action)
        assertTrue(noOps(unkStop))
    }

    @Test
    fun decide_skipWhenAlreadyOrigAndRunning() {
        val p2 = OifaceRestore.decide("2", true, "2", OifaceRestore.ServiceState.Running)
        assertEquals(OifaceRestore.Action.SkipAlreadyOk, p2.action)
        assertTrue(noOps(p2))
        assertEquals("2", p2.orig)

        val p1 = OifaceRestore.decide("1", true, "1", OifaceRestore.ServiceState.Running)
        assertEquals(OifaceRestore.Action.SkipAlreadyOk, p1.action)
        assertTrue(noOps(p1))
        assertEquals("1", p1.orig)
    }

    @Test
    fun decide_skipWhenOrigAndServiceUnknown() {
        val p = OifaceRestore.decide("2", true, "2", OifaceRestore.ServiceState.Unknown)
        assertEquals(OifaceRestore.Action.SkipServiceUnknown, p.action)
        assertTrue(noOps(p))
    }

    @Test
    fun decide_writeOnlyWhenDivergedAndRunning() {
        val p = OifaceRestore.decide("2", true, "1", OifaceRestore.ServiceState.Running)
        assertEquals(OifaceRestore.Action.WriteOrig, p.action)
        assertTrue(p.doSetprop)
        assertFalse(p.startNow)
        assertTrue(p.rereadThenMaybeStart)
        assertFalse(OifaceRestore.shouldStartAfterReread(OifaceRestore.ServiceState.Running))
        assertFalse(OifaceRestore.shouldStartAfterReread(OifaceRestore.ServiceState.Unknown))
    }

    @Test
    fun decide_writeThenStartIfStillStopped() {
        val p = OifaceRestore.decide("2", true, "0", OifaceRestore.ServiceState.Stopped)
        assertEquals(OifaceRestore.Action.WriteOrig, p.action)
        assertTrue(p.doSetprop)
        assertFalse(p.startNow)
        assertTrue(p.rereadThenMaybeStart)
        assertTrue(OifaceRestore.shouldStartAfterReread(OifaceRestore.ServiceState.Stopped))
    }

    @Test
    fun decide_startOnceWhenOrigAndStopped() {
        val p2 = OifaceRestore.decide("2", true, "2", OifaceRestore.ServiceState.Stopped)
        assertEquals(OifaceRestore.Action.StartOnce, p2.action)
        assertFalse(p2.doSetprop)
        assertTrue(p2.startNow)

        val p1 = OifaceRestore.decide("1", true, "1", OifaceRestore.ServiceState.Stopped)
        assertEquals(OifaceRestore.Action.StartOnce, p1.action)
        assertFalse(p1.doSetprop)
        assertTrue(p1.startNow)
    }

    @Test
    fun classifyService_andShellSafety() {
        assertEquals(
            OifaceRestore.ServiceState.Running,
            OifaceRestore.classifyService(true, "running", true, false),
        )
        assertEquals(
            OifaceRestore.ServiceState.Running,
            OifaceRestore.classifyService(true, "stopped", true, true),
        )
        assertEquals(
            OifaceRestore.ServiceState.Stopped,
            OifaceRestore.classifyService(true, "stopped", true, false),
        )
        assertEquals(
            OifaceRestore.ServiceState.Stopped,
            OifaceRestore.classifyService(true, "", true, false),
        )
        assertEquals(
            OifaceRestore.ServiceState.Unknown,
            OifaceRestore.classifyService(true, "stopped", false, false),
        )
        assertEquals(
            OifaceRestore.ServiceState.Unknown,
            OifaceRestore.classifyService(false, "", true, false),
        )
        assertTrue(OifaceRestore.isPureDigits("2"))
        assertFalse(OifaceRestore.isPureDigits("2a"))
        assertEquals(
            "timeout -k 1 1 setprop persist.sys.oiface.enable 2",
            OifaceRestore.makeSetpropCmd("2"),
        )
        assertNull(OifaceRestore.makeSetpropCmd("2;reboot"))
    }
}

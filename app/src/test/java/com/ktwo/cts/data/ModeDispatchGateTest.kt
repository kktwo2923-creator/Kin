package com.ktwo.cts.data

import com.ktwo.cts.data.ModeDispatchGate.Outcome
import com.ktwo.cts.data.ModeDispatchGate.Owner
import org.junit.Assert.assertEquals
import org.junit.Test

class ModeDispatchGateTest {
    private class RecordingIo : ModeDispatchGate.Io {
        var owner = Owner.Absent
        var current: String? = "balance\n"
        var script = 0
        var file = 0
        var afterScript: () -> Unit = {}
        var ownerProbe: () -> Owner = { owner }
        var modeProbe: () -> String? = { current }
        override fun owner() = ownerProbe()
        override fun readMode() = modeProbe()
        override fun runScript(mode: String, allowFallback: () -> Boolean): Boolean {
            script++
            afterScript()
            return true
        }
        override fun writeMode(mode: String): Boolean {
            file++
            current = mode
            return true
        }
    }

    @Test fun screenOffCannotOverwriteSmartModeEvenWithoutDaemon() {
        val io = RecordingIo().apply { current = "\uFEFF AuTo\r\npowersave" }
        assertEquals(Outcome.Skipped, ModeDispatchGate.dispatch("powersave", io))
        assertEquals(0, io.script + io.file)
    }

    @Test fun foregroundSelectionCannotWriteAfterDaemonAppears() {
        val io = RecordingIo()
        val targetChosenBeforeStart = "game_heavy"
        io.owner = Owner.Live
        assertEquals(Outcome.Skipped, ModeDispatchGate.dispatch(targetChosenBeforeStart, io))
        assertEquals(0, io.script + io.file)
    }

    @Test fun skipsWhenOwnerOrManualFileIsUnknown() {
        val unknownOwner = RecordingIo().apply { owner = Owner.Unknown }
        assertEquals(Outcome.Skipped, ModeDispatchGate.dispatch("powersave", unknownOwner))
        assertEquals(0, unknownOwner.script + unknownOwner.file)
        for (raw in listOf(null, "", "\nbalance", "invalid", "game_heavy")) {
            val io = RecordingIo().apply { current = raw }
            assertEquals(Outcome.Skipped, ModeDispatchGate.dispatch("powersave", io))
            assertEquals(0, io.script + io.file)
        }
    }

    @Test fun exceptionsAreNotTreatedAsAbsence() {
        val noOwner = RecordingIo().apply { ownerProbe = { error("root lost") } }
        val noMode = RecordingIo().apply { modeProbe = { error("I/O failed") } }
        for (io in listOf(noOwner, noMode)) {
            assertEquals(Outcome.Skipped, ModeDispatchGate.dispatch("powersave", io))
            assertEquals(0, io.script + io.file)
        }
    }

    @Test fun rechecksBetweenCompatScriptAndModeFileWrite() {
        val newOwner = RecordingIo().apply { afterScript = { owner = Owner.Live } }
        val newSmart = RecordingIo().apply { afterScript = { current = "auto" } }
        for (io in listOf(newOwner, newSmart)) {
            assertEquals(Outcome.Skipped, ModeDispatchGate.dispatch("powersave", io))
            assertEquals(1, io.script)
            assertEquals(0, io.file)
        }
    }

    @Test fun keepsManualFallbackAndProfileBehaviour() {
        val io = RecordingIo()
        assertEquals(Outcome.Applied, ModeDispatchGate.dispatch("powersave", io))
        assertEquals("powersave", io.current)
        assertEquals(Outcome.Applied, ModeDispatchGate.dispatch("game_heavy", io))
        assertEquals(2, io.script)
        assertEquals(1, io.file)
    }

    @Test fun doesNotUseBackgroundFallbackToEnableSmartOrFollow() {
        val io = RecordingIo()
        for (mode in listOf("auto", "follow", "not-a-mode")) {
            assertEquals(Outcome.Skipped, ModeDispatchGate.dispatch(mode, io))
        }
        assertEquals(0, io.script + io.file)
    }

    @Test fun processProbeRequiresKnownVisibleProcessTable() {
        assertEquals(Owner.Absent, ModeDispatchGate.readOwner(listOf(" PID CMD", " 1 init", " 23 system_server")))
        assertEquals(Owner.Live, ModeDispatchGate.readOwner(listOf(" PID CMD", " 1 init", " 42 Kinetic")))
        assertEquals(Owner.Unknown, ModeDispatchGate.readOwner(listOf(" PID CMD", " 23 app")))
        assertEquals(Owner.Unknown, ModeDispatchGate.readOwner(listOf("permission denied")))
    }
}

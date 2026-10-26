package com.ktwo.cts.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartModeSwitchTest {
    private class Fake : SmartModeSwitch.Io {
        var mode: String? = "performance"
        var enableWriteOk = true
        var enable: Boolean? = true
        var snapshot: String? = null
        var failSnapshot = false
        var failAutoWrite = false
        var star: String? = "performance"
        val events = mutableListOf<String>()

        override suspend fun readMode(): String? {
            events += "readMode"
            return mode
        }

        override suspend fun writeMode(mode: String): ModeFile.Result {
            events += "mode:$mode"
            if (mode == "auto" && failAutoWrite) return ModeFile.Result.WriteFailed("mv")
            this.mode = mode
            return ModeFile.Result.Ok
        }

        override suspend fun writeEnableTrue(): Boolean {
            events += "enableWrite"
            return enableWriteOk
        }

        override suspend fun readEnable(): Boolean? {
            events += "enableRead"
            return enable
        }

        override suspend fun readSnapshot(): String? {
            events += "readSnapshot"
            return snapshot
        }

        override suspend fun writeSnapshot(mode: String) {
            events += "snapshot:$mode"
            if (failSnapshot) error("disk")
            snapshot = mode
        }

        override suspend fun runPowercfg(mode: String) {
            events += "powercfg:$mode"
        }

        override suspend fun readStar(): String? {
            events += "readStar"
            return star
        }

        override suspend fun writeStarFour(mode: String) {
            events += "star:$mode"
            check(mode != "auto")
            star = mode
        }
    }

    private fun wroteAuto(fake: Fake) = fake.events.any { it == "mode:auto" }

    @Test
    fun enableWriteFailureDoesNotWriteAuto() = runBlocking {
        val fake = Fake().apply { enableWriteOk = false; enable = true }
        val outcome = SmartModeSwitch(fake).enable()
        assertFalse(outcome.ok)
        assertFalse(outcome.smartOn)
        assertFalse(outcome.overlayWritten)
        assertEquals(SmartModeSwitch.MSG_ENABLE_WRITE, outcome.message)
        assertFalse(wroteAuto(fake))
        assertFalse(fake.events.any { it.startsWith("powercfg:") })
        assertFalse(fake.events.contains("enableRead"))
        assertEquals("performance", fake.mode)
        assertEquals("performance", fake.snapshot)
    }

    @Test
    fun enableReadbackFalseDoesNotWriteAuto() = runBlocking {
        val fake = Fake().apply { enableWriteOk = true; enable = false }
        val outcome = SmartModeSwitch(fake).enable()
        assertFalse(outcome.ok)
        assertFalse(outcome.smartOn)
        assertTrue(outcome.overlayWritten)
        assertEquals(SmartModeSwitch.MSG_ENABLE_READBACK, outcome.message)
        assertFalse(wroteAuto(fake))
        assertFalse(fake.events.any { it.startsWith("powercfg:") })
        assertEquals("performance", fake.mode)
        val writeAt = fake.events.indexOf("enableWrite")
        val readAt = fake.events.indexOf("enableRead")
        assertTrue(writeAt >= 0 && readAt > writeAt)
    }

    @Test
    fun enableReadbackMissingDoesNotWriteAuto() = runBlocking {
        val fake = Fake().apply { enable = null }
        val outcome = SmartModeSwitch(fake).enable()
        assertFalse(outcome.ok)
        assertFalse(wroteAuto(fake))
        assertEquals(SmartModeSwitch.MSG_ENABLE_READBACK, outcome.message)
    }

    @Test
    fun enableWritesAutoOnlyAfterReadbackAndKeepsStar() = runBlocking {
        val fake = Fake()
        val outcome = SmartModeSwitch(fake).enable()
        assertTrue(outcome.ok)
        assertTrue(outcome.smartOn)
        assertEquals(
            listOf(
                "readMode",
                "snapshot:performance",
                "enableWrite",
                "enableRead",
                "powercfg:auto",
                "mode:auto",
                "readStar",
            ),
            fake.events,
        )
        assertEquals("auto", fake.mode)
        assertEquals("performance", fake.snapshot)
        assertEquals("performance", fake.star)
        assertFalse(fake.events.any { it == "star:auto" || it == "mode:balance" })
    }

    @Test
    fun enableRepairsStarAutoToSnapshot() = runBlocking {
        val fake = Fake().apply { star = "auto" }
        val outcome = SmartModeSwitch(fake).enable()
        assertTrue(outcome.ok)
        assertEquals("performance", fake.star)
        assertTrue(fake.events.contains("star:performance"))
        assertFalse(fake.events.any { it.startsWith("star:auto") })
    }

    @Test
    fun snapshotFailureDoesNotWriteAuto() = runBlocking {
        val fake = Fake().apply { failSnapshot = true }
        val outcome = SmartModeSwitch(fake).enable()
        assertFalse(outcome.ok)
        assertEquals(SmartModeSwitch.MSG_SNAPSHOT, outcome.message)
        assertFalse(wroteAuto(fake))
        assertFalse(fake.events.contains("enableWrite"))
        assertEquals("performance", fake.mode)
    }

    @Test
    fun modeWriteFailureRollsBackToSnapshot() = runBlocking {
        val fake = Fake().apply { failAutoWrite = true }
        val outcome = SmartModeSwitch(fake).enable()
        assertFalse(outcome.ok)
        assertFalse(outcome.smartOn)
        assertTrue(outcome.overlayWritten)
        assertEquals("performance", fake.mode)
        assertEquals(
            listOf("powercfg:auto", "mode:auto", "powercfg:performance", "mode:performance"),
            fake.events.filter { it.startsWith("mode:") || it.startsWith("powercfg:") },
        )
    }

    @Test
    fun reenableDoesNotOverwriteExistingSnapshot() = runBlocking {
        val fake = Fake().apply {
            mode = "auto"
            snapshot = "fast"
            star = "fast"
        }
        val outcome = SmartModeSwitch(fake).enable()
        assertTrue(outcome.ok)
        assertEquals("fast", fake.snapshot)
        assertFalse(fake.events.any { it.startsWith("snapshot:") })
        assertEquals("auto", fake.mode)
    }

    @Test
    fun disableRestoresSnapshotInsteadOfBalance() = runBlocking {
        val fake = Fake().apply {
            mode = "auto"
            snapshot = "performance"
            star = "performance"
        }
        val outcome = SmartModeSwitch(fake).disable()
        assertTrue(outcome.ok)
        assertFalse(outcome.smartOn)
        assertEquals("performance", fake.mode)
        assertFalse(fake.events.contains("mode:balance"))
        assertFalse(fake.events.contains("mode:auto"))
        assertEquals(
            listOf("readSnapshot", "powercfg:performance", "mode:performance", "readStar"),
            fake.events,
        )
    }

    @Test
    fun disableWithoutSnapshotUsesBalance() = runBlocking {
        val fake = Fake().apply {
            mode = "auto"
            snapshot = null
            star = "balance"
        }
        val outcome = SmartModeSwitch(fake).disable()
        assertTrue(outcome.ok)
        assertEquals("balance", fake.mode)
        assertTrue(fake.events.contains("mode:balance"))
    }

    @Test
    fun disableIgnoresAutoSnapshot() = runBlocking {
        val fake = Fake().apply {
            mode = "auto"
            snapshot = "auto"
            star = "auto"
        }
        val outcome = SmartModeSwitch(fake).disable()
        assertTrue(outcome.ok)
        assertEquals("balance", fake.mode)
        assertEquals("balance", fake.star)
        assertFalse(fake.events.any { it.startsWith("star:auto") || it == "mode:auto" })
    }
}

class SmartModeEnableTest {
    @Test
    fun missingOrFalseIsNotReadBackAsEnabled() {
        assertNull(SmartModeEnable.parse(""))
        assertNull(SmartModeEnable.parse("{"))
        assertNull(SmartModeEnable.parse("""{"Function":{"AutoMode":{}}}"""))
        assertNull(SmartModeEnable.parse("""{"Function":{}}"""))
        assertEquals(false, SmartModeEnable.parse("""{"Function":{"AutoMode":{"enable":"false"}}}"""))
        assertEquals(false, SmartModeEnable.parse("""{"Function":{"AutoMode":{"enable":false}}}"""))
        assertEquals(true, SmartModeEnable.parse("""{"Function":{"AutoMode":{"enable":"true"}}}"""))
        assertEquals(true, SmartModeEnable.parse("""{"Function":{"AutoMode":{"enable":true}}}"""))
    }
}

class PerAppStarTest {
    @Test
    fun starNeverStoresAuto() {
        assertEquals("performance", PerAppStar.coerce("auto", "performance"))
        assertEquals("performance", PerAppStar.coerce("AUTO", "performance"))
        assertEquals("balance", PerAppStar.coerce("auto", "auto"))
        assertEquals("balance", PerAppStar.coerce("game_heavy", null))
        assertEquals("fast", PerAppStar.coerce("fast", "balance"))
        assertEquals("powersave", PerAppStar.coerce("  PowerSave ", "balance"))
        assertNull(PerAppStar.fourOrNull("auto"))
    }

    @Test
    fun renderKeepsProfileLinesAndFourModeStarOnly() {
        val text = PerAppStar.render(
            mapOf("com.example.game" to "game_heavy", "com.example.follow" to "follow"),
            requestedStar = "auto",
            existingStar = "performance",
        )
        val stars = text.lineSequence().filter { it.startsWith("* ") }.toList()
        assertEquals(listOf("* performance"), stars)
        assertTrue(text.contains("com.example.game game_heavy"))
        assertFalse(text.contains("com.example.follow"))
        assertFalse(text.contains("mode.txt"))
        assertFalse(text.contains("* auto"))
    }
}

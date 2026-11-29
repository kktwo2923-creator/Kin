package com.ktwo.cts.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModeFileTest {
    private class Mem : ModeFile.Io {
        var tmp: String? = null
        var file: String? = null
        var failWrite = false
        var failCommit = false
        var readOverride: String? = null
        var reads = 0
        override fun writeTemp(contents: String): Boolean {
            if (failWrite) return false
            tmp = contents
            return true
        }
        override fun commit(): Boolean {
            if (failCommit) return false
            file = tmp
            return true
        }
        override fun read(): String? {
            reads++
            return readOverride ?: file
        }
    }

    @Test
    fun rejectsValuesOutsideDaemonWhitelist() {
        val io = Mem()
        for (bad in listOf("", " ", "AUTO", "Auto", "game_heavy", "init", "pedestal", "fast ", "auto;reboot", "balance\n")) {
            val result = ModeFile.setMode(bad, io)
            assertTrue("$bad should be rejected, got $result", result is ModeFile.Result.Rejected)
        }
        assertNull(io.tmp)
        assertNull(io.file)
        assertEquals(0, io.reads)
    }

    @Test
    fun acceptsDaemonWhitelistAndRequiresMatchingReadback() {
        for (mode in listOf("powersave", "balance", "performance", "fast", "auto")) {
            val io = Mem()
            val result = ModeFile.setMode(mode, io)
            assertEquals(ModeFile.Result.Ok, result)
            assertEquals("$mode\n", io.tmp)
            assertEquals("$mode\n", io.file)
            assertEquals(mode, ModeFile.normalize(io.file!!))
        }
    }

    @Test
    fun readbackMismatchIsAnError() {
        val io = Mem()
        io.readOverride = "balance\n"
        val result = ModeFile.setMode("auto", io)
        assertEquals(ModeFile.Result.ReadbackMismatch("auto", "balance"), result)
        assertEquals("auto\n", io.file)
    }

    @Test
    fun unreadableReadbackIsReadFailedNotMismatch() {
        // 读不到(命令失败/会话瞬断)与"读到的值不对"是两回事: mv 已经成功, 不能算切档失败。
        val blind = object : ModeFile.Io {
            override fun writeTemp(contents: String) = true
            override fun commit() = true
            override fun read(): String? = null
        }
        assertEquals(ModeFile.Result.ReadFailed("readback"), ModeFile.setMode("fast", blind))
    }

    @Test
    fun readableButDifferentIsMismatch() {
        val io = Mem()
        io.readOverride = "balance\n"
        assertEquals(
            ModeFile.Result.ReadbackMismatch("fast", "balance"),
            ModeFile.setMode("fast", io),
        )
    }

    @Test
    fun trailingNewlineStillMatches() {
        val io = Mem()
        io.readOverride = "performance\r\n"
        assertEquals(ModeFile.Result.Ok, ModeFile.setMode("performance", io))
    }

    @Test
    fun writeOrRenameFailureDoesNotClaimSuccess() {
        val write = Mem().also { it.failWrite = true }
        assertTrue(ModeFile.setMode("auto", write) is ModeFile.Result.WriteFailed)
        assertEquals(0, write.reads)

        val rename = Mem().also { it.failCommit = true }
        assertEquals(ModeFile.Result.WriteFailed("mv"), ModeFile.setMode("balance", rename))
        assertNull(rename.file)
        assertEquals(0, rename.reads)
    }
}

package com.ktwo.cts.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoStatusSourceTest {
    @Test
    fun prefersNewerTimestampThenSeqThenAiPath() {
        val older = "fsm=INACTIVE\ntimestamp=10\nseq=1\n"
        val newer = "fsm=LIGHT_IDLE\ntimestamp=20\nseq=2\n"
        assertTrue(AutoStatusSource.choose(newer, older).contains("LIGHT_IDLE"))
        assertTrue(AutoStatusSource.choose(older, newer).contains("LIGHT_IDLE"))
        val aiSeq = "fsm=MODERATE\ntimestamp=5\nseq=9\n"
        val rootSeq = "fsm=INACTIVE\ntimestamp=5\nseq=3\n"
        assertTrue(AutoStatusSource.choose(aiSeq, rootSeq).contains("MODERATE"))
        assertTrue(AutoStatusSource.choose(rootSeq, aiSeq).contains("MODERATE"))
        val tie = "fsm=HEAVY\ntimestamp=5\nseq=1\n"
        assertTrue(AutoStatusSource.choose(tie, "fsm=INACTIVE\ntimestamp=5\nseq=1\n").contains("HEAVY"))
        assertEquals("fsm=INACTIVE", AutoStatusSource.choose("", "fsm=INACTIVE").trim())
        assertEquals("fsm=GAMING", AutoStatusSource.choose("fsm=GAMING", "").trim())
    }

    @Test
    fun snapshotParseUsesNewerFrameAndModeFile() {
        val out = """
            @@KIN_AI@@
            fsm=INACTIVE
            timestamp=10
            seq=1
            @@KIN_ROOT@@
            fsm=LIGHT_IDLE
            timestamp=30
            seq=4
            @@KIN_ALIVE@@
            4242
            @@KIN_MODE@@
            auto
        """.trimIndent()
        val parts = AutoStatusSource.parse(out)
        assertTrue(parts.shellOk)
        assertTrue(parts.alive == true)
        assertEquals("auto", parts.mode)
        assertTrue(parts.raw.contains("LIGHT_IDLE"))
        assertFalse(parts.raw.contains("fsm=INACTIVE"))
    }

    @Test
    fun missingSeparatorsAreNotAFrame() {
        val parts = AutoStatusSource.parse("fsm=INACTIVE\n")
        assertFalse(parts.shellOk)
        assertEquals("", parts.raw)
        assertNull(parts.mode)
        assertNull(parts.alive)
    }
}
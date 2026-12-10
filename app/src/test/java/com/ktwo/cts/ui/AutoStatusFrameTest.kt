package com.ktwo.cts.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoStatusFrameTest {
    @Test
    fun missingFieldsDoNotCrashAndStayEmpty() {
        val st = AutoStatus.parse("fsm=INACTIVE\n")
        assertTrue(st.valid)
        assertEquals("INACTIVE", st.fsm)
        assertEquals("", st.mode)
        assertEquals("", st.fgPkg)
        assertEquals("", st.profile)
        assertEquals("", st.policyReason)
        assertNull(st.oiface)
        assertEquals(-1, st.temp)
        // An unknown alpha is null; a daemon-supplied -1 is a real signed value.
        assertNull(st.alpha)
        assertNull(AutoStatus.parse("alpha=invalid\n").alpha)
        assertEquals(-1, AutoStatus.parse("alpha=-1\n").alpha)
    }

    @Test
    fun parsesSpecFields() {
        val raw = """
            fsm=INACTIVE
            mode=balance
            fg_pkg=com.tencent.tmgp.pubgmhd
            profile=game_heavy
            policy_reason=fengchi_takeover
            oiface=1
            cpu_max_little=-1
            alpha=-1
        """.trimIndent()
        val st = AutoStatus.parse(raw)
        assertEquals("balance", st.mode)
        assertEquals("com.tencent.tmgp.pubgmhd", st.fgPkg)
        assertEquals("game_heavy", st.profile)
        assertEquals("fengchi_takeover", st.policyReason)
        assertEquals(1, st.oiface)
        assertEquals(-1, st.cpuMaxLittle)
        assertEquals(-1, st.alpha)
    }

    @Test
    fun fallsBackToCurrentDaemonKeys() {
        // Kin-Daemon 1f040a7 写 resolved / foreground_package，还没有 mode / fg_pkg / oiface。
        val raw = """
            resolved=balance
            fsm=INACTIVE
            foreground_package=com.demo.game
            policy_reason=fengchi_takeover
            oiface=nope
        """.trimIndent()
        val st = AutoStatus.parse(raw)
        assertEquals("balance", st.mode)
        assertEquals("com.demo.game", st.fgPkg)
        assertNull(st.oiface)
        assertEquals("", st.profile)
    }

    @Test
    fun specKeysWinOverDaemonAliases() {
        val raw = """
            mode=performance
            resolved=balance
            fg_pkg=com.app.spec
            foreground_package=com.app.daemon
        """.trimIndent()
        val st = AutoStatus.parse(raw)
        assertEquals("performance", st.mode)
        assertEquals("balance", st.resolved)
        assertEquals("com.app.spec", st.fgPkg)
    }

    @Test
    fun blankBodyIsInvalid() {
        val st = AutoStatus.parse("   \n")
        assertTrue(!st.valid)
    }

    @Test
    fun foregroundLineForTakeoverProfileAndGlobal() {
        assertEquals(
            "前台：高能英雄 · 风驰游戏（系统接管）",
            ForegroundStatusLine.text(
                "fengchi_takeover", "game_heavy", "com.tencent.tmgp.pubgmhd",
            ) { "高能英雄" },
        )
        assertEquals(
            "前台：高能英雄 · 风驰游戏（系统接管）",
            ForegroundStatusLine.text("Fengchi_Takeover", "", "com.demo", { "高能英雄" }),
        )
        assertEquals(
            "前台：视频App · 视频",
            ForegroundStatusLine.text("", "video", "com.video", { "视频App" }),
        )
        assertEquals(
            "前台：桌面 · 跟随全局",
            ForegroundStatusLine.text("", "", "com.launcher", { "桌面" }),
        )
        assertEquals(
            "前台：桌面 · 跟随全局",
            ForegroundStatusLine.text("frame_target", "follow", "com.launcher", { "桌面" }),
        )
        assertEquals(
            "前台：— · 跟随全局",
            ForegroundStatusLine.text("", "", "  "),
        )
        assertEquals(
            "前台：com.unknown · custom_profile",
            ForegroundStatusLine.text("", "custom_profile", "com.unknown") { throw IllegalStateException("pm") },
        )
    }
}

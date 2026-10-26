package com.ktwo.cts.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        assertEquals(-1, st.alpha)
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
    fun manualFrameUsesFgPkgAndMatchingResolved() {
        // Kin-Daemon PR #3 writeManualForeground：无 foreground_package，resolved 与 mode 相同。
        val raw = """
            resolved=balance
            mode=balance
            fsm=INACTIVE
            fg_pkg=com.tencent.tmgp.sgame
            profile=game_heavy
            policy_reason=fengchi_takeover
            oiface=1
            alpha=-1
            cpu_max_little=-1
            cpu_max_big=-1
            batt=-1
            cur_ma=-1
            temp=-1
            foreground_package=com.stale.auto
        """.trimIndent()
        val st = AutoStatus.parse(raw)
        assertEquals("balance", st.mode)
        assertEquals(st.mode, st.resolved)
        assertEquals("com.tencent.tmgp.sgame", st.fgPkg)
        assertEquals("game_heavy", st.profile)
        assertEquals("fengchi_takeover", st.policyReason)
        assertEquals(1, st.oiface)
        assertEquals(-1, st.batt)
        assertEquals(-1, st.curMa)
        assertEquals(-1, st.temp)
    }

    @Test
    fun foregroundPackageAloneDoesNotFillFgPkg() {
        val raw = """
            resolved=balance
            fsm=INACTIVE
            foreground_package=com.demo.game
            policy_reason=global
        """.trimIndent()
        val st = AutoStatus.parse(raw)
        assertEquals("balance", st.mode)
        assertEquals("balance", st.resolved)
        assertEquals("", st.fgPkg)
        assertEquals("global", st.policyReason)
    }

    @Test
    fun autoResolvedFsmIsNotABaseMode() {
        val st = AutoStatus.parse("resolved=fsm\nfsm=GAMING\nforeground_package=com.live\n")
        assertEquals("", st.mode)
        assertEquals("fsm", st.resolved)
        assertEquals("", st.fgPkg)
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
            ForegroundStatusLine.text("profile", "video", "com.video", { "视频App" }),
        )
        assertEquals(
            "前台：桌面 · 跟随全局",
            ForegroundStatusLine.text("global", "", "com.launcher", { "桌面" }),
        )
        assertEquals(
            "前台：桌面 · 跟随全局",
            ForegroundStatusLine.text("global", "game_heavy", "com.launcher", { "桌面" }),
        )
        assertEquals(
            "前台：桌面 · 跟随全局",
            ForegroundStatusLine.text("profile", "", "com.launcher", { "桌面" }),
        )
        assertEquals(
            "前台：— · 跟随全局",
            ForegroundStatusLine.text("global", "", "  "),
        )
        assertEquals(
            "前台：com.unknown · custom_profile",
            ForegroundStatusLine.text("profile", "custom_profile", "com.unknown") { throw IllegalStateException("pm") },
        )
    }

    @Test
    fun manualFrameNegativeBattCurrentTempRenderAsDash() {
        val raw = """
            mode=balance
            resolved=balance
            fsm=INACTIVE
            fg_pkg=com.tencent.tmgp.sgame
            policy_reason=global
            batt=-1
            cur_ma=-1
            temp=-1
        """.trimIndent()
        val st = AutoStatus.parse(raw)
        assertEquals("—", AutoMonitorMetrics.tempText(st.temp, false))
        assertEquals("—", AutoMonitorMetrics.battText(st.batt, false, false))
        assertEquals("—", AutoMonitorMetrics.currentText(st.curMa, false, false))
        assertTrue(!AutoMonitorMetrics.tempText(st.temp, false).contains("-1"))
        assertTrue(!AutoMonitorMetrics.battText(st.batt, true, false).contains("-1"))
        assertTrue(!AutoMonitorMetrics.currentText(st.curMa, true, false).contains("-1"))
        assertEquals("41℃", AutoMonitorMetrics.tempText(41, true))
        assertEquals("77%", AutoMonitorMetrics.battText(77, false, true))
        assertEquals("放电 510 mA", AutoMonitorMetrics.currentText(510, false, true))
        // live=false 只表示这一帧已过期、不能当当前读数，不是「非 auto 一律不出正数」。
        assertEquals("—", AutoMonitorMetrics.tempText(41, false))
    }

    @Test
    fun nonAutoFrameShowsFreshBattAndHidesFsmNumbers() {
        val raw = """
            mode=balance
            resolved=balance
            fsm=INACTIVE
            fg_pkg=com.demo.game
            policy_reason=global
            batt=72
            cur_ma=410
            temp=36
            gpu=55
            cpu_max_little=1800
            cpu_max_big=2400
            timestamp=1000
        """.trimIndent()
        val st = AutoStatus.parse(raw)
        val fresh = AutoMonitorMetrics.telemetryFresh(st.valid, 2)
        assertTrue(fresh)
        assertEquals("72%", AutoMonitorMetrics.battText(st.batt, st.charging, fresh))
        assertTrue(AutoMonitorMetrics.battText(st.batt, st.charging, fresh).contains("72"))
        assertEquals("36℃", AutoMonitorMetrics.tempText(st.temp, fresh))
        assertEquals("放电 410 mA", AutoMonitorMetrics.currentText(st.curMa, st.charging, fresh))

        val missing = AutoStatus.parse(raw.replace("batt=72", "batt=-1"))
        val missingFresh = AutoMonitorMetrics.telemetryFresh(missing.valid, 0)
        assertEquals("—", AutoMonitorMetrics.battText(missing.batt, missing.charging, missingFresh))
        assertFalse(AutoMonitorMetrics.battText(missing.batt, true, missingFresh).contains("-1"))

        val fsmVisible = st.valid && AutoMonitorMetrics.showNumbers(st.mode, st.fsm, true)
        assertFalse(fsmVisible)
        assertFalse(fsmVisible && (st.cpuMaxLittle > 0 || st.cpuMaxBig > 0))
        assertEquals("—", if (fsmVisible) StatusText.number(st.gpu, "%") else StatusText.MISSING)

        val stale = AutoMonitorMetrics.telemetryFresh(st.valid, 11)
        assertFalse(stale)
        assertEquals("—", AutoMonitorMetrics.battText(st.batt, st.charging, stale))
    }
}

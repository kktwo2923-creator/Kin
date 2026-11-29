package com.ktwo.cts.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 问答调优映射的纯函数单测(不需要 root/设备):
 *  - 步长按余量取比例, 同一状态在不同起点上"至少能感知、最多不过冲";
 *  - 累计偏移护栏只对"问答调优"生效, 撞到边界时标记 capped 并给出提示;
 *  - 充电开关写 charge_lean; "保持现状"不产生任何改动。
 */
class SmartSurveyTest {

    // 8E5 实机频率(kHz): 小核 3628.8MHz / 大核 4396.8MHz。
    // FsmCurve 按 REF(2035.2/3302.4) 缩放, alpha=500 时六状态百分比见下。
    private val ctx = SurveyContext(alpha = 500, hwMaxL = 3_628_800L, hwMaxB = 4_396_800L)

    private fun rawWith(fsmPolicy: String = ""): String =
        if (fsmPolicy.isBlank()) """{"Function":{"AutoMode":{}}}"""
        else """{"Function":{"AutoMode":{"fsm_policy":$fsmPolicy}}}"""

    private fun baseAnswers() = SurveyAnswers(nightOk = true)

    @Test
    fun keepEverythingChangesNothing() {
        val plan = SmartSurvey.plan(baseAnswers(), rawWith(), ctx)
        assertTrue("keep 不应产生改动: ${plan.changes}", plan.changes.isEmpty())
        assertTrue(plan.warnings.isEmpty())
    }

    @Test
    fun dailyLagUsesHeadroomProportionalStep() {
        // alpha=500: light_idle 小核约 59%, 大核约 48%。
        // 明显卡顿: 小核 grow(59,0.40,6,20) = 59+16 = 75; 大核 grow(48,0.40,6,20) = 48+20 = 68。
        val plan = SmartSurvey.plan(
            baseAnswers().copy(dailyLag = "lag_bad"),
            rawWith(), ctx,
        )
        val l = plan.changes.first { it.stateKey == "light_idle" && it.kind == "cpu_l" }
        val b = plan.changes.first { it.stateKey == "light_idle" && it.kind == "cpu_b" }
        assertTrue("小核应抬到 75%: ${l.to}", l.to.contains("(75%)"))
        assertTrue("大核应抬到 68%: ${b.to}", b.to.contains("(68%)"))
        assertTrue(l.delta.endsWith("MHz"))
    }

    @Test
    fun unchangedDimensionsAreNotMaterialized() {
        // light_idle 两簇已钉在 100%(到了顶): 再答"卡顿"应零变化, 且 GPU 不得从"跟随智能"被物化成固定值。
        val raw = rawWith("""{"light_idle":{"maxL":"100","maxB":"100"}}""")
        val plan = SmartSurvey.plan(baseAnswers().copy(dailyLag = "lag_bad"), raw, ctx)
        assertFalse(
            "已到顶时不应产生 light_idle 改动: ${plan.changes}",
            plan.changes.any { it.stateKey == "light_idle" },
        )
        val after = SmartPolicyCfg.parse(plan.json).states["light_idle"]
        assertEquals(100, after?.maxL ?: -1)
        assertEquals(100, after?.maxB ?: -1)
        assertEquals(0, after?.gpu ?: -1)
    }

    @Test
    fun gpuAboveLimitIsNotPushedFurther() {
        // 手工把 LIGHT GPU 设到 90%(内置 45%): 答"卡顿"不应继续推到 100%, 应保持 90%。
        val raw = rawWith("""{"light_idle":{"gpu":"90"}}""")
        val plan = SmartSurvey.plan(baseAnswers().copy(dailyLag = "lag_bad"), raw, ctx)
        assertFalse(
            "GPU 已越过 +25pp 时不应继续抬高: ${plan.changes}",
            plan.changes.any { it.stateKey == "light_idle" && it.kind == "gpu" },
        )
        assertEquals(90, SmartPolicyCfg.parse(plan.json).states["light_idle"]?.gpu ?: -1)
    }

    @Test
    fun nightSwitchChangeIsVisibleInPreview() {
        // 原本关闭夜间安静, 用户只改了时段: 开关变化也必须出现在改动清单里。
        val raw = """{"Function":{"AutoMode":{"night_quiet_enable":"false","night_start":"23","night_end":"6"}}}"""
        val plan = SmartSurvey.plan(
            baseAnswers().copy(nightOk = false, nightTouched = true, sleepStart = 23, sleepEnd = 6),
            raw, ctx,
        )
        assertTrue("应提示夜间安静被打开: ${plan.changes}", plan.changes.any { it.label == "夜间安静" })
    }

    @Test
    fun dailyLagAlsoAdjustsJankBoostThreshold() {
        // 上限只是天花板: 同时把 PSI 触发阈下调, boost 才会更早介入。
        val lag = SmartSurvey.plan(baseAnswers().copy(dailyLag = "lag_bad"), rawWith(), ctx)
        val c = lag.changes.first { it.kind == "boost" }
        assertEquals("PSI≥20%", c.from)
        assertEquals("PSI≥12%", c.to)

        val save = SmartSurvey.plan(baseAnswers().copy(dailyLag = "save_more"), rawWith(), ctx)
        assertEquals("PSI≥24%", save.changes.first { it.kind == "boost" }.to)
    }

    @Test
    fun cumulativeOffsetIsCappedAtLimit() {
        // light_idle 小核固定在 34%: 智能曲线 59% → 已到 -25pp 护栏。
        // 再答「想更省电」不应继续下探, 也不应产生改动。
        val raw = rawWith("""{"light_idle":{"maxL":"34","maxB":"34"}}""")
        val plan = SmartSurvey.plan(baseAnswers().copy(dailyLag = "save_more"), raw, ctx)
        // 小核 34% 正好是 59-25, 不能再降; 大核 34% 只偏 -14pp, 仍可合法降到 27%。
        assertFalse(
            "小核已到 -25pp 护栏时不应再降: ${plan.changes}",
            plan.changes.any { it.stateKey == "light_idle" && it.kind == "cpu_l" },
        )
        assertEquals(27, SmartPolicyCfg.parse(plan.json).states["light_idle"]?.maxB ?: -1)
    }

    @Test
    fun alreadyBeyondLimitIsNotRaisedBySavingAnswer() {
        // 手动把 light_idle 小核拖到 20%(曲线 59% → 已在 -25pp 之外)。
        // 此时答「想更省电」必须保持 20%, 不能因为护栏把它抬回 34%。
        val raw = rawWith("""{"light_idle":{"maxL":"20","maxB":"20"}}""")
        val plan = SmartSurvey.plan(baseAnswers().copy(dailyLag = "save_more"), raw, ctx)
        val after = SmartPolicyCfg.parse(plan.json).states["light_idle"]
        assertEquals(20, after?.maxL ?: -1)
    }

    @Test
    fun chargeSaverWritesChargeLean() {
        val plan = SmartSurvey.plan(
            baseAnswers().copy(chargeSaver = true),
            rawWith(), ctx,
        )
        assertTrue("应有充电策略改动: ${plan.changes}", plan.changes.any { it.kind == "charge" })
        assertTrue(plan.json.contains("\"charge_lean\": \"saver\""))
    }

    @Test
    fun nightOnlyChangesWhenUserTouchedIt() {
        val untouched = SmartSurvey.plan(
            baseAnswers().copy(nightOk = false, nightTouched = false, sleepStart = 22),
            rawWith(), ctx,
        )
        assertFalse(untouched.changes.any { it.kind == "night" })

        val touched = SmartSurvey.plan(
            baseAnswers().copy(nightOk = false, nightTouched = true, sleepStart = 22, sleepEnd = 6),
            rawWith(), ctx,
        )
        assertTrue(touched.changes.any { it.kind == "night" })
    }

    @Test
    fun heavyLagDoesNotPretendToChangeGaming() {
        val plan = SmartSurvey.plan(baseAnswers().copy(heavyLag = "lag"), rawWith(), ctx)
        assertTrue(plan.changes.any { it.stateKey == "heavy" })
        assertTrue(plan.changes.any { it.stateKey == "sustained" })
        assertFalse(
            "gaming 由风驰接管, 不应产生覆盖: ${plan.changes}",
            plan.changes.any { it.stateKey == "gaming" },
        )
        assertTrue("应提示游戏态不生效", plan.warnings.any { it.contains("风驰") })
    }

    @Test
    fun heatAdjustsSustainedThresholdWithinRange() {
        val raw = """{"Function":{"AutoMode":{"fsm_sustained_enter":"54","fsm_sustained_exit":"48"}}}"""
        val cooler = SmartSurvey.plan(baseAnswers().copy(heat = "cooler"), raw, ctx)
        val change = cooler.changes.first { it.kind == "temp" }
        assertEquals("≥54℃", change.from)
        assertEquals("≥50℃", change.to)

        // 已在 46℃ 下限: 不能再降, 只给提示。
        val low = """{"Function":{"AutoMode":{"fsm_sustained_enter":"46","fsm_sustained_exit":"40"}}}"""
        val atFloor = SmartSurvey.plan(baseAnswers().copy(heat = "cooler"), low, ctx)
        assertFalse(atFloor.changes.any { it.kind == "temp" })
        assertTrue(atFloor.warnings.any { it.contains("46℃") })
    }
}

package com.ktwo.cts.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** AppOpt 文本解析的回归用例: 重点是「行内注释不能让整条规则静默消失」。 */
class ThreadAllocRulesTest {

    @Test
    fun parsesPlainRule() {
        val out = ThreadAllocRules.parse("com.example.game=0-3")
        assertEquals(1, out.size)
        assertEquals(listOf(0, 1, 2, 3), ThreadAllocator.parseCpuList(out["com.example.game"]?.firstOrNull()?.cpus.orEmpty()))
    }

    @Test
    fun parsesThreadScopedRule() {
        val out = ThreadAllocRules.parse("com.example.game{UnityMain}=4-7")
        val rule = out["com.example.game"]?.firstOrNull()
        assertEquals("UnityMain", rule?.thread)
        assertEquals(listOf(4, 5, 6, 7), ThreadAllocator.parseCpuList(rule?.cpus.orEmpty()))
    }

    @Test
    fun inlineCommentDoesNotDropRule() {
        // 导出文件里很常见: `pkg=0-3  # 游戏渲染线程`。不剥行内注释时右侧解析不出核号,
        // 整条规则会被丢弃 —— 用户导入后"看起来成功但规则没生效"。
        val out = ThreadAllocRules.parse(
            """
            # 头部注释
            com.example.game=0-3   # 小核跑满
            com.example.other{Worker}=4-7  # 大核
            USER_flag=1
            """.trimIndent()
        )
        assertEquals(2, out.size)
        assertEquals(listOf(0, 1, 2, 3), ThreadAllocator.parseCpuList(out["com.example.game"]?.firstOrNull()?.cpus.orEmpty()))
        assertEquals(listOf(4, 5, 6, 7), ThreadAllocator.parseCpuList(out["com.example.other"]?.firstOrNull()?.cpus.orEmpty()))
    }

    @Test
    fun fullCommentLineIsSkipped() {
        val out = ThreadAllocRules.parse("# com.example.game=0-3")
        assertTrue(out.isEmpty())
    }

    @Test
    fun invalidRangeIsDropped() {
        assertTrue(ThreadAllocRules.parse("com.example.game=abc").isEmpty())
        assertTrue(ThreadAllocRules.parse("not a rule").isEmpty())
    }
}

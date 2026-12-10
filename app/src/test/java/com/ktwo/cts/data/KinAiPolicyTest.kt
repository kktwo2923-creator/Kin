package com.ktwo.cts.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class KinAiPolicyTest {
    private fun rec(changes: String) = JSONObject("""{"recommendation":{"summary":"兼顾续航。","changes":$changes}}""")
    private val base = SmartTuningValues(9007199254741000L, 500, 80)

    @Test fun `large bias string stays exact and model scope is bounded`() {
        val plan = KinAiPolicy.parseRecommendation(rec("""{"battery_bias":"9007199254741017","learn_progress":1000,"learn_rate":0}"""), base)!!
        assertEquals(9007199254741017L, plan.values.batteryBias)
        assertEquals(1000, plan.values.learnProgress)
        assertEquals(0, plan.values.learnRate)
        assertNull(KinAiPolicy.parseRecommendation(rec("""{"battery_bias":"9007199254741501"}"""), base))
        assertNull(KinAiPolicy.parseRecommendation(rec("""{"battery_bias":9007199254741017}"""), base))
        assertNull(KinAiPolicy.parseRecommendation(rec("""{"battery_bias":"9223372036854775808"}"""), base))
        assertNull(KinAiPolicy.parseRecommendation(rec("""{"battery_bias":"09007199254741017"}"""), base))
        assertNull(KinAiPolicy.parseRecommendation(rec("""{"FSM_ALPHA":700}"""), base))
    }

    @Test fun `learning decreases increases returns to auto and blocks coercion`() {
        for(n in listOf(-1,0,700,1000)) assertEquals(n,
            KinAiPolicy.parseRecommendation(rec("""{"learn_progress":$n}"""), base)!!.values.learnProgress)
        for(n in listOf("500", "1001", "-2", "true", "3.0", "\"800\""))
            assertNull(KinAiPolicy.parseRecommendation(rec("""{"learn_progress":$n}"""), base))
    }

    @Test fun `explicit local values own conflicting keys`() {
        val plan = KinAiPolicy.parseRecommendation(rec("""{"learn_progress":900,"learn_rate":100}"""), base)!!
        val merged = KinAiPolicy.merge(base, base.copy(learnProgress=200), plan)
        assertEquals(200, merged.learnProgress)
        assertEquals(100, merged.learnRate)
    }

    @Test fun `manual bias has no policy cap and reductions saturate at zero`() {
        assertEquals(480L,SmartTuningValues(380).withBiasDelta(100))
        assertEquals(0L,SmartTuningValues(30).withBiasDelta(-100))
        assertEquals(Long.MAX_VALUE,SmartTuningValues(Long.MAX_VALUE-1).withBiasDelta(100))
        assertEquals(Long.MAX_VALUE-100,SmartTuningValues(Long.MAX_VALUE).withBiasDelta(-100))
    }
}

package com.ktwo.cts.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class KinAiGuestProtocolTest {
    private val id = "0123456789abcdef0123456789abcdef"
    private val request = """{"requestId":"same-request-1","preference":"balanced","telemetry":{"current":{"battery_bias":"500","learn_progress":250,"learn_rate":80}},"answers":{"powerPref":"keep","dailyLag":"keep","heavyLag":"keep","heat":"keep"}}"""

    @Test fun `guest envelope adds only an installation nonce and preserves request ID across retries`() {
        val first = KinAiGuestProtocol.attach(request, id)
        assertEquals(first, KinAiGuestProtocol.attach(request, id))
        val sent = JSONObject(first)
        assertEquals(id, sent.remove("installationId"))
        assertEquals(JSONObject(request).toStableString(), sent.toStableString())
        assertFalse(first.contains("username") || first.contains("Authorization") || first.contains("password"))
        listOf("", "0".repeat(32), id.uppercase(), id + "0", id + "\n").forEach {
            assertThrows(IllegalArgumentException::class.java) { KinAiGuestProtocol.attach(request, it) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            KinAiGuestProtocol.attach(JSONObject(request).put("installationId", id).toString(), id)
        }
    }

    @Test fun `quota is tied to Beijing midnight and local display unlocks after reset`() {
        val q = KinAiGuestProtocol.quota(JSONObject("""{"limit":3,"used":3,"remaining":0,"day":"2026-12-09","resetAt":"2026-12-10T00:00:00+08:00"}"""))
        assertTrue(q.isCurrent(Instant.parse("2026-12-09T15:59:59Z")))
        assertFalse(q.isCurrent(Instant.parse("2026-12-09T16:00:00Z")))
        for (time in listOf("2026-12-11T00:00:00+08:00", "2026-12-10T00:01:00+08:00", "2026-12-10T00:00:00Z")) {
            val bad = JSONObject("""{"limit":3,"used":1,"remaining":2,"day":"2026-12-09","resetAt":"$time"}""")
            assertThrows(IllegalArgumentException::class.java) { KinAiGuestProtocol.quota(bad) }
        }
    }

    @Test fun `retry identity compares normalized prompt text and no longer reuses an edited request`() {
        fun key(goal: String) = KinAiGuestProtocol.retryKey("base", "auto", "261211", "balanced", null, goal)
        assertEquals(key(""),key(KinAiPrompts.default.text))
        assertEquals(key("发热时优先降温\n保留保护"),key("\u3000发热时优先降温\r\n保留保护 "))
        assertNotEquals(key("发热时优先降温"),key("优先保持跟手"))
    }

    @Test fun `retry identity depends on the planned fields and survey but not on rapidly changing telemetry`() {
        val first = KinAiGuestProtocol.retryKey("base", "auto", "261211", "balanced", "draft")
        assertEquals(first, KinAiGuestProtocol.retryKey("base", "auto", "261211", "balanced", "draft"))
        assertNotEquals(first, KinAiGuestProtocol.retryKey("new base", "auto", "261211", "balanced", "draft"))
        assertNotEquals(first, KinAiGuestProtocol.retryKey("base", "auto", "261211", "battery", "draft"))
        assertNotEquals(first, KinAiGuestProtocol.retryKey("base", "auto", "261211", "balanced", "edited draft"))
        assertNotEquals(first, KinAiGuestProtocol.retryKey("base", "auto", null, "balanced", "draft"))
        assertNotEquals(first, KinAiGuestProtocol.retryKey("base", "auto", "261211", "balanced", null))
    }
}

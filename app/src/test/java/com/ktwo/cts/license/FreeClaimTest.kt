package com.ktwo.cts.license

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** FreeClaim 响应解析: 服务端契约见 docs/FREE_CLAIM_API.md。 */
class FreeClaimTest {

    @Test
    fun `parses data wrapper counts`() {
        val s = FreeClaim.parseStats(
            JSONObject("""{"success":true,"data":{"today_online":1286,"online_now":143}}""")
        )
        assertEquals(1286, s?.todayOnline ?: -1)
        assertEquals(143, s?.onlineNow ?: -1)
    }

    @Test
    fun `parses flat response and string numbers`() {
        val s = FreeClaim.parseStats(
            JSONObject("""{"online_today":"42","current_online":"7"}""")
        )
        assertEquals(42, s?.todayOnline ?: -1)
        assertEquals(7, s?.onlineNow ?: -1)
    }

    @Test
    fun `keeps missing count as null`() {
        val s = FreeClaim.parseStats(JSONObject("""{"success":true,"data":{"today_online":9}}"""))
        assertEquals(9, s?.todayOnline ?: -1)
        assertNull(s?.onlineNow)
    }

    @Test
    fun `returns null when response has no counts`() {
        assertNull(FreeClaim.parseStats(JSONObject("""{"success":true,"data":{}}""")))
        assertNull(FreeClaim.parseStats(JSONObject("""{"success":true,"data":{"license_key":"FREE-ABC"}}""")))
    }

    @Test
    fun `ignores negative and non numeric counts`() {
        assertNull(
            FreeClaim.parseStats(
                JSONObject("""{"data":{"today_online":-1,"online_now":"many"}}""")
            )
        )
    }
}

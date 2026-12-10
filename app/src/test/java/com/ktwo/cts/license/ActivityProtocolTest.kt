package com.ktwo.cts.license

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.HexFormat

class ActivityProtocolTest {
    private val id = "f709b3d68e82465bbef065b78ce86dfe"
    private val otherId = "e4a85d1c377b4247b99eae2e531d8584"
    private val timestamp = 1_797_805_280_000L
    private val domain = "KIN-ACTIVITY-ACTIVATION-V1"

    @Test fun `only anonymous id and version leave the installation`() {
        val json = ActivityProtocol.request(id, 20209)
        assertEquals(setOf("installation_id", "app_version_code"), json.keys().asSequence().toSet())
        assertEquals(id, json.getString("installation_id"))
        assertEquals(20209, json.getInt("app_version_code"))
        for (invalid in listOf("", "0".repeat(32), id.uppercase(), id + "a", "serial-42")) {
            assertFalse(ActivityProtocol.validId(invalid))
            assertThrows(IllegalArgumentException::class.java) { ActivityProtocol.request(invalid, 20209) }
        }
    }

    @Test fun `valid receipt roundtrips and binds action time and installation`() {
        val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val raw = keys.public.encoded.takeLast(32).toByteArray()
        fun sign(text: String): String = Signature.getInstance("Ed25519").run {
            initSign(keys.private)
            update(text.toByteArray(Charsets.UTF_8))
            HexFormat.of().formatHex(sign())
        }
        val receipt = ActivityProtocol.Receipt(id, timestamp, sign("$domain\n$id\n$timestamp"))
        val parsed = ActivityProtocol.parseReceipt(receipt.toJson())!!
        assertEquals(receipt, parsed)
        assertTrue(ActivityProtocol.verify(parsed, id, raw))
        assertFalse(ActivityProtocol.verify(parsed, otherId, raw))
        assertFalse(ActivityProtocol.verify(parsed.copy(installationId = otherId), otherId, raw))
        assertFalse(ActivityProtocol.verify(parsed.copy(activatedAtMs = timestamp + 1), id, raw))
        assertFalse(ActivityProtocol.verify(parsed.copy(signature = sign("$domain\n$id\n$timestamp\n")), id, raw))
        assertFalse(ActivityProtocol.verify(parsed.copy(signature = sign("FREE-X|$id|0|$timestamp")), id, raw))
        assertFalse(ActivityProtocol.verify(parsed, id)) // scratch signing key is not the shipping server
    }

    @Test fun `malformed or legacy receipt cannot activate`() {
        val body = JSONObject().put("installation_id", id).put("activated_at_ms", timestamp)
        assertNull(ActivityProtocol.parseReceipt(body.put("license_key", "legacy")))
        assertNull(ActivityProtocol.parseReceipt(body.put("signature", "z".repeat(128))))
        body.put("signature", "a".repeat(128))
        assertNull(ActivityProtocol.parseReceipt(body.put("activated_at_ms", true)))
        assertNull(ActivityProtocol.parseReceipt(body.put("activated_at_ms", "1797805280000")))
        assertNull(ActivityProtocol.parseReceipt(body.put("activated_at_ms", 0)))
        assertNull(ActivityProtocol.parseReceipt(body.put("activated_at_ms", timestamp).put("installation_id", "0".repeat(32))))
    }

    @Test fun `response requires HTTP success and native JSON booleans`() {
        assertNotNull(ActivityProtocol.successData(200, JSONObject("""{"success":true,"data":{}}""")))
        assertNull(ActivityProtocol.successData(500, JSONObject("""{"success":true,"data":{}}""")))
        assertNull(ActivityProtocol.successData(200, JSONObject("""{"success":"true","data":{}}""")))
        assertNull(ActivityProtocol.successData(200, JSONObject("""{"success":true,"data":null}""")))
    }

    @Test fun `zero is real and rolling online may exceed todays count`() {
        val d = JSONObject("""{"stats":{"day":"2026-12-09","today_online":0,"online_now":4}}""")
        val stats = ActivityProtocol.counts(d)!!
        assertEquals("2026-12-09", stats.day)
        assertEquals(0, stats.todayOnline)
        assertEquals(4, stats.onlineNow)
        d.getJSONObject("stats").put("day", "2026-02-29")
        assertNull(ActivityProtocol.counts(d))
        d.getJSONObject("stats").put("day", "2026-12-09").put("today_online", 2147483648L)
        assertNull(ActivityProtocol.counts(d))
        d.getJSONObject("stats").put("today_online", "7")
        assertNull(ActivityProtocol.counts(d))
        assertNull(ActivityProtocol.counts(null))
    }

    @Test fun `foreground entry races share a monotonic throttle`() {
        val gate = ForegroundPulseGate()
        assertEquals(0L, gate.reserveOrDelay(0L))
        assertEquals(45_000L, gate.reserveOrDelay(0L))
        assertEquals(1L, gate.reserveOrDelay(44_999L))
        assertEquals(0L, gate.reserveOrDelay(45_000L))
        assertEquals(44_999L, gate.reserveOrDelay(45_001L))
        assertEquals(44_990L, gate.reserveOrDelay(45_010L))
        assertEquals(0L, gate.reserveOrDelay(90_000L))
    }
}

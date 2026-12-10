package com.ktwo.cts.license

import net.i2p.crypto.eddsa.EdDSAPublicKey
import net.i2p.crypto.eddsa.EdDSASecurityProvider
import net.i2p.crypto.eddsa.spec.EdDSANamedCurveTable
import net.i2p.crypto.eddsa.spec.EdDSAPublicKeySpec
import org.json.JSONObject
import java.security.Signature
import java.time.LocalDate
import java.util.Base64

/** Wire format for free activation. Receipts cannot be repurposed as legacy licence tokens. */
internal object ActivityProtocol {
    const val ACTIVATE = "/api/activity/activate"
    const val PRESENCE = "/api/activity/presence"
    const val ONLINE = "/api/activity/online"
    private const val DOMAIN = "KIN-ACTIVITY-ACTIVATION-V1"
    private val publicKey = Base64.getDecoder().decode("70GMLQKZ3xu8+d0QKnJ/dv0P4lw1RL/lcxfmjyU2atE=")
    private val idPattern = Regex("[0-9a-f]{32}")
    private val signaturePattern = Regex("[0-9a-f]{128}")
    private val dayPattern = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

    data class Receipt(val installationId: String, val activatedAtMs: Long, val signature: String) {
        fun toJson(): JSONObject = JSONObject()
            .put("installation_id", installationId)
            .put("activated_at_ms", activatedAtMs)
            .put("signature", signature)
    }

    data class Counts(val day: String, val todayOnline: Int, val onlineNow: Int)

    fun validId(text: String): Boolean = idPattern.matches(text) && text.any { it != '0' }

    fun request(id: String, versionCode: Int): JSONObject {
        require(validId(id) && versionCode > 0)
        return JSONObject().put("installation_id", id).put("app_version_code", versionCode)
    }

    fun successData(status: Int, body: JSONObject?): JSONObject? =
        if (status == 200 && body?.opt("success") == true) body.optJSONObject("data") else null

    fun parseReceipt(body: JSONObject?): Receipt? {
        body ?: return null
        val id = body.opt("installation_id") as? String ?: return null
        val time = integer(body.opt("activated_at_ms")) ?: return null
        val sig = body.opt("signature") as? String ?: return null
        if (!validId(id) || time <= 0 || time > 253402300799999L || !signaturePattern.matches(sig)) return null
        return Receipt(id, time, sig)
    }

    fun verify(receipt: Receipt, expectedId: String, keyBytes: ByteArray = publicKey): Boolean {
        if (!validId(expectedId) || receipt.installationId != expectedId ||
            receipt.activatedAtMs <= 0 || !signaturePattern.matches(receipt.signature) || keyBytes.size != 32) return false
        return runCatching {
            val key = EdDSAPublicKey(EdDSAPublicKeySpec(keyBytes, EdDSANamedCurveTable.ED_25519_CURVE_SPEC))
            val verifier = Signature.getInstance("NONEwithEdDSA", EdDSASecurityProvider())
            verifier.initVerify(key)
            verifier.update("$DOMAIN\n$expectedId\n${receipt.activatedAtMs}".toByteArray(Charsets.UTF_8))
            val sig = ByteArray(64) { receipt.signature.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            verifier.verify(sig)
        }.getOrDefault(false)
    }

    fun counts(data: JSONObject?): Counts? {
        val stats = data?.optJSONObject("stats") ?: return null
        val day = stats.opt("day") as? String ?: return null
        val today = integer(stats.opt("today_online")) ?: return null
        val now = integer(stats.opt("online_now")) ?: return null
        if (!dayPattern.matches(day) || runCatching { LocalDate.parse(day) }.isFailure ||
            today !in 0..Int.MAX_VALUE.toLong() || now !in 0..Int.MAX_VALUE.toLong()) return null
        // A recently active installation from yesterday can still count in the last five minutes.
        return Counts(day, today.toInt(), now.toInt())
    }

    private fun integer(value: Any?): Long? = when (value) {
        is Int -> value.toLong()
        is Long -> value
        else -> null
    }
}

/** Stop frequent foreground re-entry or configuration changes from duplicating sends. */
internal class ForegroundPulseGate(private val minIntervalMs: Long = 45_000L) {
    private var lastAttempt: Long? = null

    /** Zero reserves a send; a positive result is the remaining cancellable wait. */
    @Synchronized
    fun reserveOrDelay(nowMs: Long): Long {
        val last = lastAttempt
        if (last != null && nowMs >= last && nowMs - last < minIntervalMs)
            return minIntervalMs - (nowMs - last)
        lastAttempt = nowMs
        return 0L
    }
}

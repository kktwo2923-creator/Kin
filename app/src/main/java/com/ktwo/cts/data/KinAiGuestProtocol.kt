package com.ktwo.cts.data

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Pure guest wire contract; the nonce is only an abuse-control key, never an account. */
internal object KinAiGuestProtocol {
    const val REQUEST_MAX = 4096
    private val nonceFormat = Regex("[0-9a-f]{32}")
    private val emptyNonce = "0".repeat(32)
    private val requestId = Regex("[A-Za-z0-9_-]{8,64}")
    private val required = setOf("requestId", "preference", "telemetry")
    private val beijing = ZoneOffset.ofHours(8)

    data class Quota(val limit: Int, val used: Int, val remaining: Int, val day: LocalDate, val resetAt: OffsetDateTime) {
        fun isCurrent(now: Instant = Instant.now()): Boolean = now.atOffset(beijing).toLocalDate() == day
    }

    data class RetryKey(val rawConfig: String, val mode: String, val version: String?,
                        val preference: String, val surveyDraft: String?, val goal: String?, val strategy: String? = null)

    fun retryKey(rawConfig: String, mode: String, version: String?, preference: String,
                 surveyDraft: String?, goal: String? = null, strategy: String? = null) =
        RetryKey(rawConfig, mode, version, preference, surveyDraft, goal?.let { requireNotNull(KinAiPrompts.effective(it)) }, strategy)

    fun validId(value: String): Boolean = nonceFormat.matches(value) && value != emptyNonce

    fun attach(request: String, installationId: String): String {
        require(validId(installationId))
        val body = JSONObject(request)
        val keys = body.keys().asSequence().toSet()
        require(keys.containsAll(required) && keys.all { it in required || it == "answers" || it == "goal" || it == "strategy" })
        if (body.has("strategy")) require(!body.has("answers") && KinAiStrategy.validWire(body.getJSONObject("strategy")))
        require(requestId.matches(body.get("requestId") as String))
        require((body.get("preference") as String) in setOf("balanced", "battery", "smooth"))
        require(body.optJSONObject("telemetry") != null)
        if (body.has("answers")) require(body.optJSONObject("answers") != null)
        if (body.has("goal")) {
            val goal = requireNotNull(body.get("goal") as? String)
            body.put("goal", requireNotNull(KinAiPrompts.effective(goal)))
        }
        return body.put("installationId", installationId).toString().also {
            require(it.toByteArray(Charsets.UTF_8).size in 2..REQUEST_MAX)
        }
    }

    fun quota(body: JSONObject): Quota {
        fun integer(key: String, range: IntRange): Int {
            val value = body.get(key)
            require(value is Int && value in range)
            return value
        }
        val limit = integer("limit", 3..3)
        val used = integer("used", 0..limit)
        val remaining = integer("remaining", 0..limit)
        val day = LocalDate.parse(body.get("day") as String)
        val reset = OffsetDateTime.parse(body.get("resetAt") as String)
        require(used + remaining == limit && reset.offset == beijing && reset.toLocalTime() == LocalTime.MIDNIGHT &&
            reset.toLocalDate() == day.plusDays(1))
        return Quota(limit, used, remaining, day, reset)
    }
}

package com.ktwo.cts.license

import android.os.Build
import com.ktwo.cts.BuildConfig
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 智能版「一键领取卡密」客户端。
 *
 * 与网页领取(/api/free/claim + claim_token)不同:App 内领取按设备登记, 不需要跳转浏览器,
 * 也不需要 IP 绑定的领取凭证。服务端按 device_id 记录「谁在什么时候领了哪张卡」,
 * 领取成功后直接返回卡密, 客户端可立即激活本机。
 *
 * 接口契约(与服务端约定, 详见 docs/FREE_CLAIM_API.md):
 *   POST /api/free/presence   登记在线, 返回今日在线人数
 *   GET  /api/free/online     只读今日在线人数
 *   POST /api/free/claim-app  领取卡密(服务端记账), 返回卡密 + 在线人数
 *
 * 所有方法都要在 IO 线程调用; 网络/解析失败一律返回 null / ok=false, 不抛异常。
 */
object FreeClaim {

    private const val PRESENCE_PATH = "/api/free/presence"
    private const val ONLINE_PATH = "/api/free/online"
    private const val CLAIM_PATH = "/api/free/claim-app"

    /** 在线人数。字段缺失为 null。 */
    data class Stats(val todayOnline: Int? = null, val onlineNow: Int? = null)

    /** 领取结果。ok=false 时 message 已可直接展示给用户。 */
    data class ClaimResult(
        val ok: Boolean,
        val licenseKey: String = "",
        val message: String = "",
        val stats: Stats? = null,
    )

    private val baseUrl: String get() = License.BASE_URL.trimEnd('/')

    /** 本机设备号(需 Root); 读不到返回空串。 */
    fun deviceId(): String = runCatching { License.serialNo() }.getOrDefault("").trim()

    private fun deviceInfo(): String =
        listOf(Build.MANUFACTURER, Build.MODEL)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { "Android" }

    /**
     * 登记在线(进入智能版解锁页时调用一次)。
     * 服务端据此统计「今日在线人数」, 同时把设备/版本记录到领取日志。
     */
    fun presence(): Stats? {
        val dev = deviceId()
        if (dev.isBlank()) return null
        val body = JSONObject()
            .put("device_id", dev)
            .put("device_info", deviceInfo())
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("app_version_code", BuildConfig.VERSION_CODE)
            .put("source", "smart_unlock")
            .toString()
        val resp = runCatching { request("POST", PRESENCE_PATH, body) }.getOrNull() ?: return null
        return parseStats(resp.second)
    }

    /** 只读拉取今日在线人数(定时刷新用)。 */
    fun online(): Stats? {
        val resp = runCatching { request("GET", ONLINE_PATH, null) }.getOrNull() ?: return null
        return parseStats(resp.second)
    }

    /**
     * 领取一张智能版卡密。服务端按 device_id 限频/记账, 返回卡密后由调用方决定是否立即激活。
     * 返回的 stats 是服务端在领取响应里顺带下发的在线人数, 可用于即时刷新 UI。
     */
    fun claim(): ClaimResult {
        val dev = deviceId()
        if (dev.isBlank()) return ClaimResult(false, message = "无法读取设备号，请确认已授予 Root 权限")
        val body = JSONObject()
            .put("device_id", dev)
            .put("device_info", deviceInfo())
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("app_version_code", BuildConfig.VERSION_CODE)
            .put("channel", "app")
            .toString()
        val resp = runCatching { request("POST", CLAIM_PATH, body) }.getOrElse {
            return ClaimResult(false, message = "连不上服务器，请检查网络后重试")
        }
        val (code, text) = resp
        val json = runCatching { JSONObject(text) }.getOrElse {
            return ClaimResult(
                false,
                message = if (code == 404) httpMessage(404)
                          else if (code >= 500) "领取服务暂时不可用（HTTP $code）"
                          else "服务器返回异常，请稍后再试",
            )
        }
        val stats = parseStats(json)
        if (!json.optBoolean("success", false)) {
            val msg = json.optString("message").trim()
            return ClaimResult(
                false,
                message = if (code == 404) httpMessage(404) else msg.ifBlank { httpMessage(code) },
                stats = stats,
            )
        }
        val data = json.optJSONObject("data")
        val key = data?.let {
            firstNonBlank(it.optString("license_key"), it.optString("key"))
        }.orEmpty()
        if (key.isBlank()) {
            return ClaimResult(false, message = "领取成功但服务器未返回卡密，请稍后重试", stats = stats)
        }
        return ClaimResult(true, licenseKey = key, message = "领取成功", stats = stats)
    }

    // ── 解析 ──────────────────────────────────────────────────────────────

    private fun parseStats(text: String): Stats? =
        runCatching { parseStats(JSONObject(text)) }.getOrNull()

    /** 兼容 data 包裹与顶层平铺两种返回; 人数允许数字或数字字符串。 */
    internal fun parseStats(json: JSONObject): Stats? {
        val d = json.optJSONObject("data") ?: json
        val today = intOf(d, "today_online", "online_today", "today", "todayOnline")
        val now = intOf(d, "online_now", "current_online", "now", "onlineNow")
        return if (today == null && now == null) null else Stats(today, now)
    }

    private fun intOf(o: JSONObject, vararg keys: String): Int? {
        for (k in keys) {
            if (!o.has(k) || o.isNull(k)) continue
            val n = when (val v = o.opt(k)) {
                is Number -> v.toInt()
                is String -> v.trim().toIntOrNull()
                else -> null
            }
            if (n != null && n >= 0) return n
        }
        return null
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    private fun httpMessage(code: Int): String = when {
        code == 429 -> "本机今日领取次数已用完，明天再来吧"
        code == 409 -> "本机今日已领取过，请勿重复领取"
        code == 403 -> "领取入口校验失败，请更新到最新版本后重试"
        code == 404 -> "领取服务暂未开放，请稍后再试"
        code in 500..599 -> "领取服务暂时不可用（HTTP $code）"
        else -> "领取失败（HTTP $code）"
    }

    /**
     * 最小 HTTP 客户端: 与 License.post 相同, 带 X-API-Key, 统一 12s 超时。
     * 返回 (HTTP 状态码, 响应体); 4xx/5xx 读 errorStream, 不因非 2xx 抛异常。
     */
    private fun request(method: String, path: String, body: String?): Pair<Int, String> {
        val conn = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 12_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-API-Key", BuildConfig.LICENSE_API_KEY)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: runCatching { conn.inputStream }.getOrNull())
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return code to text
        } finally {
            conn.disconnect()
        }
    }
}

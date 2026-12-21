package com.ktwo.cts.data

import android.content.Context
import com.ktwo.cts.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URL
import java.nio.ByteBuffer
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

/** One bounded HTTPS request per explicit tap, without an account or bearer. */
internal object KinAiCloud {
    private val endpoint = parseEndpoint(BuildConfig.KIN_AI_ENDPOINT)
    val isConfigured: Boolean get() = endpoint != null
    fun isConfigured(context: Context): Boolean = isConfigured || KinAiOpenAi.isConfigured(context)

    // Empty or malformed configuration must not create an installation ID or open a socket.
    internal fun parseEndpoint(raw: String): URL? = runCatching {
        val uri = URI(raw)
        uri.takeIf {
            it.scheme.equals("https", ignoreCase = true) && !it.host.isNullOrEmpty() &&
                it.rawUserInfo == null && it.rawQuery == null && it.rawFragment == null &&
                !it.rawPath.isNullOrEmpty() && it.rawPath != "/" &&
                it.rawAuthority?.endsWith(':') == false && (it.port == -1 || it.port in 1..65535)
        }?.toURL()
    }.getOrNull()
    private const val RESPONSE_MAX = 16 * 1024
    private val codeFormat = Regex("[A-Z_]{1,64}")
    private val nonceLock = Any()

    data class Suggestion(val response: JSONObject, val quota: KinAiGuestProtocol.Quota)
    sealed interface Result<out T> {
        data class Ok<T>(val value: T) : Result<T>
        data class Error(val code: String, val retryAfterSeconds: Int? = null,
                         val quota: KinAiGuestProtocol.Quota? = null) : Result<Nothing>
    }

    /** App-private random nonce, unrelated to activation or any hardware ID. No background upload. */
    private fun installationId(context: Context): String = synchronized(nonceLock) {
        val prefs = context.applicationContext.getSharedPreferences("kin_ai_guest_v1", Context.MODE_PRIVATE)
        val saved = prefs.getString("installation_nonce", null)
        if (saved != null) {
            check(KinAiGuestProtocol.validId(saved))
            return@synchronized saved
        }
        val generated = UUID.randomUUID().toString().replace("-", "")
        check(KinAiGuestProtocol.validId(generated) && prefs.edit().putString("installation_nonce", generated).commit())
        generated
    }

    /** Retry with the same request string so the server can return a cached result without double charging. */
    suspend fun tune(context: Context, request: String, current: SmartTuningValues,
                     strategy: KinAiStrategy.Input? = null): Result<Suggestion> =
        withContext(Dispatchers.IO) {
            val target = endpoint ?: return@withContext Result.Error("CLOUD_NOT_CONFIGURED")
            val id = try { installationId(context) } catch (_: Exception) {
                return@withContext Result.Error("INSTALLATION_STORAGE")
            }
            val bytes = try {
                val body = JSONObject(request)
                require(body.has("strategy") == (strategy != null))
                if (strategy != null) require(body.getJSONObject("strategy").toStableString() == JSONObject(strategy.wire).toStableString())
                KinAiGuestProtocol.attach(request, id).toByteArray(Charsets.UTF_8)
            } catch (_: Exception) { return@withContext Result.Error("INVALID_TUNE_REQUEST") }
            try {
                val conn = target.openConnection() as HttpsURLConnection
                try {
                    conn.instanceFollowRedirects = false
                    conn.useCaches = false
                    conn.connectTimeout = 7_000
                    conn.readTimeout = 42_000
                    conn.requestMethod = "POST"
                    conn.setRequestProperty("Accept", "application/json")
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.doOutput = true
                    conn.setFixedLengthStreamingMode(bytes.size)
                    conn.outputStream.use { it.write(bytes) }
                    val status = conn.responseCode
                    val retry = conn.getHeaderField("Retry-After")?.toIntOrNull()?.takeIf { it in 1..86_400 }
                    val contentType = conn.contentType?.substringBefore(';')?.trim()
                    if (status == 404) return@withContext Result.Error("NOT_FOUND")
                    if (status == 401 || status == 403) return@withContext Result.Error("GUEST_UNAVAILABLE")
                    if (status in 300..399 || contentType?.equals("application/json", true) != true) {
                        return@withContext Result.Error(if (status == 429) "AI_RATE_LIMITED" else "SERVICE_UNAVAILABLE", retry)
                    }
                    val body = readJson(if (status in 200..299) conn.inputStream else conn.errorStream)
                    val quota = body.optJSONObject("quota")?.let { runCatching { KinAiGuestProtocol.quota(it) }.getOrNull() }
                    if (status != 200) {
                        val code = body.optJSONObject("error")?.opt("code") as? String
                        return@withContext Result.Error(code?.takeIf(codeFormat::matches) ?: "SERVICE_UNAVAILABLE", retry, quota)
                    }
                    val valid = if (strategy == null) KinAiPolicy.parseRecommendation(body, current) != null
                        else KinAiStrategy.parse(body, strategy) != null
                    if (quota == null || !valid)
                        return@withContext Result.Error("BAD_RESPONSE", quota = quota)
                    Result.Ok(Suggestion(body, quota))
                } finally { conn.disconnect() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                Result.Error("NETWORK_ERROR")
            } catch (_: Exception) {
                Result.Error("BAD_RESPONSE")
            }
        }

    private fun readJson(input: InputStream?): JSONObject {
        requireNotNull(input)
        return input.use { stream ->
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(2048)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                require(bytes.size() + read <= RESPONSE_MAX)
                bytes.write(buffer, 0, read)
            }
            JSONObject(Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString())
        }
    }
}

package com.ktwo.cts.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.nio.ByteBuffer
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

/** OpenAI-compatible adapter. Model output is converted into Kin's bounded recommendation schema. */
internal object KinAiOpenAi {
    private const val RESPONSE_MAX = 64 * 1024
    private const val REQUEST_MAX = 16 * 1024
    private val codeFormat = Regex("[A-Z_]{1,64}")

    data class Suggestion(val response: JSONObject)
    sealed interface Result<out T> {
        data class Ok<T>(val value: T) : Result<T>
        data class Error(val code: String, val retryAfterSeconds: Int? = null) : Result<Nothing>
    }

    fun isConfigured(context: Context): Boolean = KinAiProviderConfig.load(context).isConfigured &&
        KinAiProviderConfig.readApiKey(context) != null

    suspend fun tune(context: Context, request: String, current: SmartTuningValues,
                     strategy: KinAiStrategy.Input? = null): Result<Suggestion> = withContext(Dispatchers.IO) {
        val config = KinAiProviderConfig.load(context)
        val endpoint = KinAiProviderConfig.chatEndpoint(config.baseUrl)
        val key = KinAiProviderConfig.readApiKey(context)
        if (endpoint == null || !config.isConfigured || key == null) {
            return@withContext Result.Error("CUSTOM_NOT_CONFIGURED")
        }
        val source = try {
            val kinRequest = JSONObject(request)
            require(kinRequest.has("strategy") == (strategy != null))
            if (strategy != null) require(kinRequest.getJSONObject("strategy").toStableString() == JSONObject(strategy.wire).toStableString())
            kinRequest
        } catch (_: Exception) { return@withContext Result.Error("INVALID_TUNE_REQUEST") }
        val instruction = if (strategy == null) {
            "Return only JSON object {\\\"recommendation\\\":{\\\"summary\\\":string,\\\"changes\\\":{...}}}. " +
                "Allowed changes keys are battery_bias (decimal string), learn_progress (-1..1000 integer), learn_rate (0..1000 integer). " +
                "Only include changed keys. Never return commands, paths, frequencies, or extra keys."
        } else {
            "Return only JSON object {\\\"recommendation\\\":{\\\"summary\\\":string,\\\"steps\\\":{axis: -1|0|1}}}. " +
                "Steps must contain exactly the same axes as strategy.current. Never return commands, paths, or absolute frequencies."
        }
        val body = JSONObject()
            .put("model", config.model)
            .put("temperature", 0)
            .put("max_tokens", 512)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", instruction))
                .put(JSONObject().put("role", "user").put("content", source.toStableString())))
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        if (bytes.size > REQUEST_MAX) return@withContext Result.Error("INVALID_TUNE_REQUEST")
        try {
            val conn = endpoint.openConnection() as HttpsURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.connectTimeout = 7_000
                conn.readTimeout = 42_000
                conn.requestMethod = "POST"
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Authorization", "Bearer $key")
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
                val status = conn.responseCode
                val retry = conn.getHeaderField("Retry-After")?.toIntOrNull()?.takeIf { it in 1..86_400 }
                val type = conn.contentType?.substringBefore(';')?.trim()
                if (status == 401 || status == 403) return@withContext Result.Error("CUSTOM_UNAUTHORIZED", retry)
                if (status == 429) return@withContext Result.Error("CUSTOM_RATE_LIMITED", retry)
                if (status !in 200..299 || !type.equals("application/json", true))
                    return@withContext Result.Error("CUSTOM_SERVICE_UNAVAILABLE", retry)
                val outer = readJson(conn.inputStream)
                val content = outer.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")
                    ?: outer.optString("output_text", "").takeIf { it.isNotBlank() }
                    ?: return@withContext Result.Error("CUSTOM_BAD_RESPONSE")
                val normalized = extractJson(content)
                val valid = if (strategy == null) KinAiPolicy.parseRecommendation(normalized, current) != null
                    else KinAiStrategy.parse(normalized, strategy) != null
                if (!valid) return@withContext Result.Error("CUSTOM_BAD_RESPONSE")
                Result.Ok(Suggestion(normalized))
            } finally { conn.disconnect() }
        } catch (e: CancellationException) { throw e
        } catch (_: IOException) { Result.Error("CUSTOM_NETWORK_ERROR")
        } catch (_: Exception) { Result.Error("CUSTOM_BAD_RESPONSE") }
    }

    private fun extractJson(raw: String): JSONObject {
        val text = raw.trim()
        val candidate = if (text.startsWith("{") && text.endsWith("}")) text else {
            val start = text.indexOf('{'); val end = text.lastIndexOf('}')
            require(start >= 0 && end > start)
            text.substring(start, end + 1)
        }
        return JSONObject(candidate)
    }

    private fun readJson(input: InputStream?): JSONObject {
        requireNotNull(input)
        return input.use { stream ->
            val bytes = ByteArrayOutputStream(); val buffer = ByteArray(4096)
            while (true) {
                val read = stream.read(buffer); if (read < 0) break
                require(bytes.size() + read <= RESPONSE_MAX)
                bytes.write(buffer, 0, read)
            }
            JSONObject(Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString())
        }
    }
}

package com.ktwo.cts.license

import android.content.Context
import android.os.SystemClock
import android.util.AtomicFile
import com.ktwo.cts.BuildConfig
import com.ktwo.cts.data.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/** Public activation is authorized by the server, never by a new local boolean or a card fallback. */
object KinActivity {
    data class Stats(val day: String, val todayOnline: Int, val onlineNow: Int, val fetchedAtMs: Long)
    data class ActivationResult(val ok: Boolean, val message: String)

    private val mutableStats = MutableStateFlow<Stats?>(null)
    val stats = mutableStats.asStateFlow()
    private val activationLock = Mutex()
    private val refreshLock = Mutex()
    private val storageLock = Any()
    private val statsLock = Any()
    private val requestSeq = AtomicLong()
    private var statsSeq = 0L
    private val pulses = ForegroundPulseGate()
    private const val HEARTBEAT_MS = 60_000L
    private const val MAX_BODY_BYTES = 16 * 1024

    private data class Local(val id: String, val receipt: ActivityProtocol.Receipt? = null)
    private data class Reply(val status: Int, val json: JSONObject?)

    /** Call on IO. Read and check the cached server receipt without network, Root or hardware IDs. */
    fun hasActivation(context: Context): Boolean = attempt {
        synchronized(storageLock) {
            val local = readLocal(file(context)) ?: return@synchronized false
            local.receipt?.let { ActivityProtocol.verify(it, local.id) } ?: false
        }
    }.getOrDefault(false)

    suspend fun activate(context: Context): ActivationResult = activationLock.withLock {
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            if (hasActivation(app)) return@withContext publishActivated(app)
            val local = attempt { installation(app) }.getOrElse {
                return@withContext ActivationResult(false, "无法保存本机激活记录，请重试")
            }
            currentCoroutineContext().ensureActive()
            val seq = requestSeq.incrementAndGet()
            val r = attempt { request(ActivityProtocol.ACTIVATE, payload(local.id)) }.getOrElse {
                return@withContext ActivationResult(false, "连接失败，请检查网络后重试")
            }
            val data = ActivityProtocol.successData(r.status, r.json)
                ?: return@withContext ActivationResult(false, failure(r.status))
            val receipt = ActivityProtocol.parseReceipt(data.optJSONObject("activation"))
            if (receipt == null || !ActivityProtocol.verify(receipt, local.id))
                return@withContext ActivationResult(false, "服务器激活凭据校验失败，请重试")
            // Store the verified receipt even if the page closes after the response.
            val saved = attempt {
                synchronized(storageLock) { writeLocal(file(app), Local(local.id, receipt)) }
            }.getOrDefault(false)
            if (!saved) return@withContext ActivationResult(false, "激活记录保存失败，请重新点击激活")
            publishCounts(seq, data)
            // The receipt is durable; persist its UI flag even if navigation cancels the click scope.
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { publishActivated(app) }
        }
    }

    /** Only called by the main Activity's RESUMED lifecycle; leaving it stops further sends. */
    suspend fun trackForeground(context: Context) {
        val app = context.applicationContext
        while (true) {
            currentCoroutineContext().ensureActive()
            val waitMs = pulses.reserveOrDelay(SystemClock.elapsedRealtime())
            if (waitMs > 0) {
                delay(waitMs)
                continue
            }
            withContext(Dispatchers.IO) {
                val id = attempt { installation(app).id }.getOrNull()
                if (id != null) {
                    currentCoroutineContext().ensureActive()
                    val seq = requestSeq.incrementAndGet()
                    attempt { request(ActivityProtocol.PRESENCE, payload(id)) }.getOrNull()?.let {
                        publishCounts(seq, ActivityProtocol.successData(it.status, it.json))
                    }
                }
            }
            delay(HEARTBEAT_MS)
        }
    }

    /** Activities may refresh the aggregate only. This never creates an ID or records presence. */
    suspend fun refresh(): Boolean = refreshLock.withLock {
        withContext(Dispatchers.IO) {
            val seq = requestSeq.incrementAndGet()
            val r = attempt { request(ActivityProtocol.ONLINE, null) }.getOrNull() ?: return@withContext false
            publishCounts(seq, ActivityProtocol.successData(r.status, r.json))
        }
    }

    private suspend fun publishActivated(context: Context): ActivationResult {
        return attempt { Prefs.setProUnlocked(context, true) }.fold(
            onSuccess = {
                Pro.syncActivityEntitlement()
                ActivationResult(true, "已激活")
            },
            onFailure = { ActivationResult(false, "已收到激活凭据，但本机状态更新失败，请重试") },
        )
    }

    private fun publishCounts(seq: Long, data: JSONObject?): Boolean {
        val counts = ActivityProtocol.counts(data) ?: return false
        synchronized(statsLock) {
            if (seq >= statsSeq) {
                statsSeq = seq
                mutableStats.value = Stats(counts.day, counts.todayOnline, counts.onlineNow, System.currentTimeMillis())
            }
        }
        return true
    }

    private fun file(context: Context) = AtomicFile(File(context.noBackupFilesDir, "kin_activity_v1.json"))

    private fun installation(context: Context): Local = synchronized(storageLock) {
        val file = file(context)
        readLocal(file)?.let { return@synchronized it }
        // Confirm persistence before first send, so a timeout/retry is always the same installation.
        val generated = Local(UUID.randomUUID().toString().replace("-", ""))
        check(writeLocal(file, generated))
        generated
    }

    private fun readLocal(file: AtomicFile): Local? {
        val text = try {
            file.openRead().use { input ->
                val bytes = input.readNBytes(2049)
                check(bytes.size <= 2048)
                bytes.toString(Charsets.UTF_8)
            }
        } catch (missing: FileNotFoundException) {
            if (file.baseFile.exists()) throw missing
            return null
        }
        val data = JSONObject(text)
        val id = data.getString("installation_id")
        check(ActivityProtocol.validId(id))
        return Local(id, ActivityProtocol.parseReceipt(data.optJSONObject("receipt")))
    }

    private fun writeLocal(file: AtomicFile, local: Local): Boolean {
        val json = JSONObject().put("installation_id", local.id)
        local.receipt?.let { json.put("receipt", it.toJson()) }
        val stream = file.startWrite()
        try {
            stream.write(json.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        return readLocal(file) == local
    }

    private fun payload(id: String) = ActivityProtocol.request(id, BuildConfig.VERSION_CODE).toString()

    private fun request(path: String, body: String?): Reply {
        val url = URL(BuildConfig.LICENSE_BASE_URL.trimEnd('/') + path)
        check(url.protocol == "https" && url.userInfo == null)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = 6_000
            readTimeout = 6_000
            requestMethod = if (body == null) "GET" else "POST"
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-API-Key", BuildConfig.LICENSE_API_KEY)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                val bytes = body.toByteArray(Charsets.UTF_8)
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val status = conn.responseCode
            if (status != 200) return Reply(status, null)
            val text = conn.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val chunk = ByteArray(2048)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    check(output.size() + n <= MAX_BODY_BYTES)
                    output.write(chunk, 0, n)
                }
                output.toString(Charsets.UTF_8.name())
            }
            return Reply(status, attempt { JSONObject(text) }.getOrNull())
        } finally {
            conn.disconnect()
        }
    }

    private fun failure(status: Int): String = when (status) {
        401, 403 -> "激活服务拒绝了请求，请确认使用正式版本"
        404 -> "一键激活服务暂不可用，请稍后再试"
        429 -> "请求太频繁，请稍后再试"
        200 -> "服务器返回异常，请稍后再试"
        else -> "激活暂未完成，请稍后重试"
    }

    private inline fun <T> attempt(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}

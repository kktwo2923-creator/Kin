package com.ktwo.cts.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.net.URI
import java.net.URL
import java.security.KeyStore
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** No device backup, shared folder or root access. Never expose the secret to Compose state on load. */
internal object KinAiProviderConfig {
    private const val ALIAS = "kin_ai_provider_key_v1"
    private const val IV_SIZE = 12
    private val lock = Any()
    data class Saved(val baseUrl: String = "", val model: String = "", val revision: String = "") {
        val endpoint: URL? get() = chatEndpoint(baseUrl)
        val modelsEndpoint: URL? get() = modelListEndpoint(baseUrl)
        val isConfigured: Boolean get() = revision.isNotEmpty() && endpoint != null && validModel(model)
    }

    private data class Endpoints(val scheme: String, val host: String, val port: Int, val chatPath: String, val modelsPath: String)

    private fun endpoints(raw: String): Endpoints? = runCatching {
        require(raw.length in 1..512 && raw.all { it.code in 33..126 })
        val u = URI(raw)
        val scheme = requireNotNull(u.scheme).lowercase()
        require(scheme == "http" || scheme == "https")
        val host = requireNotNull(u.host)
        require(host.isNotBlank() && u.rawUserInfo == null)
        require(u.rawQuery == null && u.rawFragment == null && u.rawAuthority?.endsWith(':') == false)
        require(u.port == -1 || u.port in 1..65535)
        val p = u.rawPath.orEmpty().removeSuffix("/")
        require(p.matches(Regex("(/[A-Za-z0-9._~+:-]+)*")) && p.split('/').none { it == "." || it == ".." })
        val chatPath = when {
            p.isEmpty() -> "/v1/chat/completions"
            p.endsWith("/chat/completions") -> p
            else -> "$p/chat/completions"
        }
        val modelsPath = chatPath.removeSuffix("/chat/completions") + "/models"
        Endpoints(scheme, host.lowercase(), u.port, chatPath, modelsPath)
    }.getOrNull()

    private fun Endpoints.url(path: String): URL =
        URI(scheme, null, host, port, path, null, null).toURL()

    internal fun chatEndpoint(raw: String): URL? = endpoints(raw)?.let { it.url(it.chatPath) }

    internal fun modelListEndpoint(raw: String): URL? = endpoints(raw)?.let { it.url(it.modelsPath) }

    internal fun validModel(value: String) = value.length in 1..128 && value == value.trim() &&
        value.none { it.isISOControl() || it.isSurrogate() || Character.getType(it) == Character.FORMAT.toInt() }
    internal fun validKey(value: String) = value.length in 1..4096 && value.all { it.code in 33..126 }

    fun problem(old: Saved, url: String, model: String, key: String): String? = when {
        chatEndpoint(url) == null -> "请填写有效的 HTTP 或 HTTPS 地址，不要包含账号、查询参数或片段。"
        !validModel(model) -> "请填写服务商提供的模型 ID（最多 128 个字符）。"
        key.isEmpty() && !old.isConfigured -> "请填写 API Key。"
        key.isEmpty() && old.endpoint?.toExternalForm() != chatEndpoint(url)?.toExternalForm() ->
            "接口地址已更改，请重新输入对应的 API Key。"
        key.isNotEmpty() && !validKey(key) -> "只填写 Key 本身，不要带 Bearer、空格或换行。"
        else -> null
    }

    private fun file(ctx: Context) = AtomicFile(File(ctx.applicationContext.noBackupFilesDir, "kin_ai_provider_v1.json"))
    private fun read(f: AtomicFile): JSONObject? = try {
        JSONObject(f.readFully().toString(Charsets.UTF_8))
    } catch (_: java.io.FileNotFoundException) { null }
    private fun metadata(o: JSONObject?) = if (o == null) Saved() else
        Saved(o.getString("url"), o.getString("model"), o.getString("revision")).also {
            check(it.isConfigured && o.getString("sealed").isNotEmpty())
        }

    suspend fun load(ctx: Context): Saved = withContext(Dispatchers.IO) {
        synchronized(lock) { metadata(read(file(ctx))) }
    }

    suspend fun save(ctx: Context, old: Saved, url: String, model: String, key: String): Saved =
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                require(problem(old, url, model, key) == null)
                val f = file(ctx)
                val prior = read(f)
                check(metadata(prior) == old)
                val next = Saved(url, model, UUID.randomUUID().toString())
                val secret = androidKey(create = key.isNotEmpty())
                val target = requireNotNull(next.endpoint).toExternalForm()
                val sealed = if (key.isEmpty()) requireNotNull(prior).getString("sealed")
                    else seal(secret, target, key)
                val verified = open(secret, target, sealed)
                check(validKey(verified) && (key.isEmpty() || key == verified))
                val json = JSONObject().put("url", url).put("model", model)
                    .put("revision", next.revision).put("sealed", sealed).toString()
                val out = f.startWrite()
                try {
                    out.write(json.toByteArray())
                    f.finishWrite(out)
                } catch (e: Exception) { f.failWrite(out); throw e }
                check(f.readFully().toString(Charsets.UTF_8) == json)
                next
            }
        }

    suspend fun clear(ctx: Context): Saved = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val f = file(ctx)
            f.delete()
            check(!f.baseFile.exists())
            KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(ALIAS) }
            Saved()
        }
    }

    /** Called only on IO for an explicit request. A stale page cannot send to a newly edited URL. */
    fun keyFor(ctx: Context, expected: Saved): String = synchronized(lock) {
        val current = requireNotNull(read(file(ctx)))
        check(metadata(current) == expected)
        open(androidKey(false), requireNotNull(expected.endpoint).toExternalForm(), current.getString("sealed"))
            .also { check(validKey(it)) }
    }

    private fun androidKey(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create)
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generator.generateKey()
    }

    internal fun seal(secret: SecretKey, target: String, value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        // AndroidKeyStore requires a provider-generated IV for randomized encryption.
        cipher.init(Cipher.ENCRYPT_MODE, secret)
        val iv = cipher.iv.also { check(it.size == IV_SIZE) }
        cipher.updateAAD(target.toByteArray())
        return Base64.getEncoder().encodeToString(iv + cipher.doFinal(value.toByteArray()))
    }

    internal fun open(secret: SecretKey, target: String, encoded: String): String {
        val all = Base64.getDecoder().decode(encoded)
        require(all.size > IV_SIZE + 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, all, 0, IV_SIZE))
        cipher.updateAAD(target.toByteArray())
        return cipher.doFinal(all, IV_SIZE, all.size - IV_SIZE).toString(Charsets.UTF_8)
    }
}

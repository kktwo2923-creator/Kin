package com.ktwo.cts.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.URI
import java.net.URL
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** User-owned OpenAI-compatible provider settings. The API key never enters DataStore or logs. */
internal object KinAiProviderConfig {
    private const val PREFS = "kin_ai_provider_v1"
    private const val BASE_URL = "base_url"
    private const val MODEL = "model"
    private const val ENCRYPTED_KEY = "encrypted_api_key"
    private const val USE_CUSTOM = "use_custom"
    private const val KEY_ALIAS = "kin_ai_provider_key_v1"
    private const val MAX_URL = 512
    private const val MAX_MODEL = 128
    private const val MAX_KEY = 4096

    data class Saved(
        val baseUrl: String = "",
        val model: String = "",
        val hasApiKey: Boolean = false,
        val useCustom: Boolean = false,
    ) {
        val isConfigured: Boolean
            get() = parseBaseUrl(baseUrl) != null && validModel(model) && hasApiKey
    }

    fun load(context: Context): Saved {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Saved(
            baseUrl = p.getString(BASE_URL, "").orEmpty(),
            model = p.getString(MODEL, "").orEmpty(),
            hasApiKey = !p.getString(ENCRYPTED_KEY, null).isNullOrBlank(),
            useCustom = p.getBoolean(USE_CUSTOM, false),
        )
    }

    fun setUseCustom(context: Context, enabled: Boolean) {
        check(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(USE_CUSTOM, enabled).commit())
    }

    /** Save URL/model and optionally replace the key. A blank key keeps an existing key. */
    fun save(context: Context, rawBaseUrl: String, rawModel: String, rawApiKey: String?) {
        val base = rawBaseUrl.trim()
        val model = rawModel.trim()
        require(parseBaseUrl(base) != null) { "请输入 HTTPS API 地址" }
        require(validModel(model)) { "模型名称无效或过长" }
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val oldKey = p.getString(ENCRYPTED_KEY, null)
        val key = rawApiKey?.trim().orEmpty()
        require(key.isNotEmpty() || !oldKey.isNullOrBlank()) { "请输入 API Key" }
        val edit = p.edit().putString(BASE_URL, base).putString(MODEL, model)
        if (key.isNotEmpty()) edit.putString(ENCRYPTED_KEY, encrypt(key))
        check(edit.commit())
    }

    fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(KEY_ALIAS) }
        }
    }

    internal fun parseBaseUrl(raw: String): URI? = runCatching {
        val uri = URI(raw)
        uri.takeIf {
            raw.length in 1..MAX_URL && it.scheme.equals("https", ignoreCase = true) &&
                !it.host.isNullOrEmpty() && it.rawUserInfo == null &&
                it.rawQuery == null && it.rawFragment == null &&
                it.rawAuthority?.endsWith(':') == false && (it.port == -1 || it.port in 1..65535)
        }
    }.getOrNull()

    internal fun chatEndpoint(raw: String): URL? = runCatching {
        val uri = parseBaseUrl(raw) ?: return null
        val path = uri.rawPath.orEmpty().trimEnd('/')
        val endpointPath = if (path.endsWith("/chat/completions")) path else "$path/chat/completions"
        URI(uri.scheme, null, uri.host, uri.port, endpointPath, null, null).toURL()
    }.getOrNull()

    internal fun validModel(model: String): Boolean = model.length in 1..MAX_MODEL &&
        model == model.trim() && model.none { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }

    internal fun readApiKey(context: Context): String? = runCatching {
        val encoded = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(ENCRYPTED_KEY, null) ?: return null
        decrypt(encoded)
    }.getOrNull()?.takeIf { it.length in 1..MAX_KEY }

    private fun androidKey(): SecretKey = synchronized(this) {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return@synchronized it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build())
        generator.generateKey()
    }

    private fun encrypt(value: String): String {
        require(value.length <= MAX_KEY)
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, androidKey(), GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val all = Base64.decode(encoded, Base64.NO_WRAP)
        require(all.size > 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, androidKey(), GCMParameterSpec(128, all.copyOfRange(0, 12)))
        return String(cipher.doFinal(all.copyOfRange(12, all.size)), Charsets.UTF_8)
    }
}

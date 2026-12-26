package com.ktwo.cts.data

import java.util.Base64
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Test

class KinAiProviderConfigTest {
    private val host = "https://api.example.invalid"
    private val full = "$host/v1/chat/completions"
    private val old = KinAiProviderConfig.Saved("$host/v1", "demo", "revision")

    @Test fun `bare host or v1 or full endpoint resolve to the same request`() {
        for (base in listOf(host, "$host/", "$host/v1", "$host/v1/", full, "$full/")) {
            assertEquals(full, KinAiProviderConfig.chatEndpoint(base)?.toExternalForm())
        }
        val custom = "https://gateway.invalid:8443/compatible-mode/v1"
        assertEquals("$custom/chat/completions", KinAiProviderConfig.chatEndpoint(custom)?.toExternalForm())
    }

    @Test fun `http custom endpoint and model list resolve`() {
        val http = "http://192.168.1.20:8080/v1"
        assertEquals("http://192.168.1.20:8080/v1/chat/completions",
            KinAiProviderConfig.chatEndpoint(http)?.toExternalForm())
        assertEquals("http://192.168.1.20:8080/v1/models",
            KinAiProviderConfig.modelListEndpoint(http)?.toExternalForm())
    }

    @Test fun `reject ambiguous or unsafe URLs before using any credentials`() {
        for (url in listOf("", "https://user@api.invalid/v1", "$host/v1?key=x",
            "$host/v1#x", "$host:/v1", "$host:0/v1", "$host:65536/v1", "https:///v1", "$host/v1/../x",
            "$host//v1", "$host/%2e/x", "$host/v1\n", "$host/\\x", "https://bad_host/v1", host + "x".repeat(512))) {
            assertNull(url, KinAiProviderConfig.chatEndpoint(url))
        }
    }

    @Test fun `keep a key only for precisely the same destination`() {
        assertNull(KinAiProviderConfig.problem(old, full, "vendor/model", ""))
        for (url in listOf("https://other.invalid/v1", "$host:8443/v1", "$host/other/v1")) {
            assertNotNull(KinAiProviderConfig.problem(old, url, "id", ""))
            assertNull(KinAiProviderConfig.problem(old, url, "id", "test-only"))
        }
        assertFalse(KinAiProviderConfig.Saved().isConfigured)
        assertNotNull(KinAiProviderConfig.problem(KinAiProviderConfig.Saved(), full, "id", ""))
    }

    @Test fun `reject header injection and invalid models`() {
        for (value in listOf("Bearer test", "test\n", "test\r\nX: y", "\t", "\u0000", "x".repeat(4097)))
            assertNotNull(KinAiProviderConfig.problem(old, full, "id", value))
        for (model in listOf("", " model", "a\nb", "x\u200by", "x".repeat(129)))
            assertFalse(KinAiProviderConfig.validModel(model))
    }

    @Test fun `provider generated IV round trip and address binding`() {
        val key = KeyGenerator.getInstance("AES").generateKey()
        val sample = "local-test-value"
        val encoded = KinAiProviderConfig.seal(key, full, sample)
        assertNotEquals(encoded, KinAiProviderConfig.seal(key, full, sample))
        assertEquals(sample, KinAiProviderConfig.open(key, full, encoded))
        assertThrows(java.security.GeneralSecurityException::class.java) {
            KinAiProviderConfig.open(key, "$host/other", encoded)
        }
        val bytes = Base64.getDecoder().decode(encoded)
        bytes[13] = (bytes[13].toInt() xor 1).toByte()
        assertThrows(java.security.GeneralSecurityException::class.java) {
            KinAiProviderConfig.open(key, full, Base64.getEncoder().encodeToString(bytes))
        }
    }
}

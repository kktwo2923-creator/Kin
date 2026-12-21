package com.ktwo.cts.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class KinAiProviderConfigTest {
    @Test fun `accepts HTTPS base URLs and appends chat completions`() {
        assertNotNull(KinAiProviderConfig.parseBaseUrl("https://api.example.invalid/v1"))
        assertEquals(
            "https://api.example.invalid/v1/chat/completions",
            KinAiProviderConfig.chatEndpoint("https://api.example.invalid/v1")?.toExternalForm(),
        )
        assertEquals(
            "https://api.example.invalid/v1/chat/completions",
            KinAiProviderConfig.chatEndpoint("https://api.example.invalid/v1/chat/completions")?.toExternalForm(),
        )
        assertEquals(
            "https://api.example.invalid/chat/completions",
            KinAiProviderConfig.chatEndpoint("https://api.example.invalid")?.toExternalForm(),
        )
    }

    @Test fun `rejects unsafe or ambiguous provider values`() {
        listOf(
            "", "http://api.example.invalid/v1", "https://user@api.example.invalid/v1",
            "https://api.example.invalid/v1?x=1", "https://api.example.invalid/v1#x",
            "https://api.example.invalid:/v1", "https://api.example.invalid:0/v1",
        ).forEach { assertNull(it, KinAiProviderConfig.parseBaseUrl(it)) }
    }

    @Test fun `validates model names without control characters`() {
        assert(KinAiProviderConfig.validModel("gpt-4o-mini"))
        assert(!KinAiProviderConfig.validModel(""))
        assert(!KinAiProviderConfig.validModel(" model"))
        assert(!KinAiProviderConfig.validModel("model\nname"))
    }
}

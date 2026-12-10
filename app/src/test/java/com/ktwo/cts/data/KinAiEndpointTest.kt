package com.ktwo.cts.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class KinAiEndpointTest {
    @Test fun `accepts an explicitly configured HTTPS endpoint`() {
        val full = "https://kin.example.invalid:8443/socfreq/v1/ai/kin-tune"
        val endpoint = KinAiCloud.parseEndpoint(full)
        assertNotNull(endpoint)
        assertEquals(full, endpoint?.toExternalForm())
    }

    @Test fun `does not infer an endpoint from empty or unsafe values`() {
        for (raw in listOf(
            "", " ", "not a url", "//kin.example.invalid/tune", "http://kin.example.invalid/tune",
            "https:///tune", "https://bad_host/tune", "https://kin.example.invalid/",
            "https://kin.example.invalid", "https://kin.example.invalid:/tune",
            "https://kin.example.invalid:0/tune", "https://kin.example.invalid:65536/tune",
            "https://name@kin.example.invalid/tune", "https://kin.example.invalid/tune?mode=test",
            "https://kin.example.invalid/tune#sample", "https://kin.example.invalid/\nnext",
        )) assertNull(raw, KinAiCloud.parseEndpoint(raw))
    }
}

package com.ktwo.cts.data

import java.io.ByteArrayOutputStream
import java.net.URL
import java.net.URLStreamHandler
import java.net.HttpURLConnection
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class KinAiOpenAiTest {
    private val values = SmartTuningValues()
    private val endpoint = "https://example.invalid/v1/chat/completions"
    private val sample = """{"recommendation":{"summary":"减少波动。","changes":{"learn_rate":70}}}"""
    private val model = "provider/model-id"
    private val input = KinAiStrategy.Input(KinAiStrategy.Target("state", "moderate"),
        KinAiStrategy.Hardware(0, 6, 3600000, 4600000, emptyList(), emptyList(), emptyList()),
        mapOf("little" to 55, "big" to 65), emptyMap(), emptySet(), 1L, true, emptyList(), "not-for-wire")

    private fun request() = JSONObject().put("requestId", "test-request-1234").put("preference", "battery")
        .put("goal", "适当降低能耗").put("telemetry", JSONObject().put("current", values.toCloud()).put("cpuLoadPct", 22))
    private fun wire(text: String = sample, finish: String = "stop") = JSONObject().put("choices", JSONArray().put(
        JSONObject().put("finish_reason", finish).put("message", JSONObject().put("role", "assistant").put("content", text))
    )).toString()

    @Test fun `standard chat request contains no Kin identifiers`() {
        val req = request().put("answers", JSONObject().put("heat", "keep"))
        val data = KinAiOpenAi.payload(model, req.toString(), values, null).decodeToString()
        val sent = JSONObject(data)
        assertEquals(setOf("model", "stream", "messages"), sent.keys().asSequence().toSet())
        assertFalse(sent.getBoolean("stream"))
        assertEquals(model, sent.get("model"))
        val messages = sent.getJSONArray("messages")
        assertEquals(2, messages.length())
        assertEquals("system", messages.getJSONObject(0).get("role"))
        assertEquals("user", messages.getJSONObject(1).get("role"))
        val body = JSONObject(messages.getJSONObject(1).getString("content"))
        assertEquals(22, body.getJSONObject("telemetry").getInt("cpuLoadPct"))
        assertEquals("keep", body.getJSONObject("answers").get("heat"))
        assertFalse(data.contains("requestId") || data.contains("installationId") || data.contains("test-request-1234"))
    }

    @Test fun `reject additional data or a stale strategy`() {
        val other = request().apply { getJSONObject("telemetry").put("packages", JSONArray()) }
        for (bad in listOf(other, request().put("installationId", "must not be sent"), request().put("strategy", JSONObject()))) {
            assertThrows(IllegalArgumentException::class.java) { KinAiOpenAi.payload(model, bad.toString(), values, null) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            KinAiOpenAi.payload(model, request().toString(), values, input)
        }
    }

    @Test fun `normal and fenced output yield only the type checked plan`() {
        for (content in listOf(sample, "```json\n$sample\n```")) {
            val result = KinAiOpenAi.parse(wire(content), values, null) as KinAiOpenAi.Result.Learning
            assertEquals(70, result.plan.values.learnRate)
        }
    }

    @Test fun `strategy only admits requested axes and directions`() {
        val data = KinAiOpenAi.payload(model, request().put("strategy", JSONObject(input.wire)).toString(), values, input)
        assertFalse(data.decodeToString().contains(input.sourceStamp))
        val plan = """{"recommendation":{"summary":"减少波动。","steps":{"little":-1,"big":0}}}"""
        val advice = KinAiOpenAi.parse(wire(plan), values, input) as KinAiOpenAi.Result.Strategy
        assertEquals(-1, advice.advice.steps["little"])
        for (bad in listOf(plan.replace("-1", "3000000"), plan.replace("big", "gpu"), sample))
            assertTrue(runCatching { KinAiOpenAi.parse(wire(bad), values, input) }.isFailure)
    }

    @Test fun `reject unsafe truncated mixed and oversized advice`() {
        for (text in listOf(wire("text $sample"), wire("$sample {}"), wire(sample, "length"), wire("{"),
                 wire(sample.replace("70", "1001")), wire(sample.replace("70", "80")), wire(sample.replace("learn_rate", "shell")),
                 wire(sample.replaceFirst("{", "{\"write\":1,")), wire(sample.replace("减少", "长".repeat(5000))),
                 "[".repeat(10000), wire() + "[]", "{}")) {
            assertTrue(runCatching { KinAiOpenAi.parse(text, values, null) }.isFailure)
        }
    }

    @Test fun `loopback HTTP discovery and tuning use the same prefix without leaking on redirects`() {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        val hits = java.util.concurrent.CopyOnWriteArrayList<String>()
        val key = "fake-test-only"
        val rows = JSONArray().put(JSONObject().put("id", "vendor/chat")).put(JSONObject().put("id", "vendor/chat"))
            .put(JSONObject().put("id", 123)).put(JSONObject().put("id", "bad\nname")).put(JSONObject().put("id", key))
        repeat(80) { rows.put(JSONObject().put("id", "m-$it").put("metadata", "x".repeat(1024))) }
        server.createContext("/") { http ->
            val path = http.requestURI.path
            val auth = http.requestHeaders.getFirst("Authorization") == "Bearer $key"
            val body = http.requestBody.use { it.readBytes().decodeToString() }
            hits.add("${http.requestMethod}:$path:$auth:${body.isEmpty()}")
            val status = if (path == "/other/models") 307 else 200
            if (status == 307) http.responseHeaders.set("Location", "/bad")
            http.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
            val reply = (if (path.endsWith("/models")) JSONObject().put("data", rows).toString() else wire()).toByteArray()
            http.sendResponseHeaders(status, reply.size.toLong())
            http.responseBody.use { it.write(reply) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val config = KinAiProviderConfig.Saved("$base/gateway/v1/chat/completions/", "", "")
            fun get(c: KinAiProviderConfig.Saved, k: String = key) = kotlinx.coroutines.runBlocking {
                KinAiOpenAi.listModelsWithKey(c, k)
            }
            assertTrue(get(config, "Bearer bad").ids.isEmpty())
            assertTrue(hits.isEmpty())
            val result = get(config)
            assertNull(result.warning)
            assertEquals(81, result.ids.size)
            assertTrue("vendor/chat" in result.ids)
            assertFalse(key in result.ids)
            assertTrue(get(config.copy(baseUrl = "$base/other" )).ids.isEmpty())
            val bytes = KinAiOpenAi.payload("vendor/chat", request().toString(), values, null)
            assertTrue(KinAiOpenAi.exchange(config.endpoint!!, key, bytes, values, null) is KinAiOpenAi.Result.Learning)
            assertEquals(listOf("GET:/gateway/v1/models:true:true", "GET:/other/models:true:true",
                "POST:/gateway/v1/chat/completions:true:false"), hits.toList())
        } finally { server.stop(0) }
    }

    private class Stub(url: URL, val status: Int, val data: String) : HttpURLConnection(url) {
        val body = ByteArrayOutputStream()
        var closed = false
        var reads = 0
        override fun connect() {}
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getContentType() = "application/json; charset=UTF-8"
        override fun getOutputStream() = body
        override fun getInputStream() = data.byteInputStream().also { reads++ }
    }

    private fun send(status: Int, content: String): Pair<Stub, KinAiOpenAi.Result> {
        lateinit var conn: Stub
        val target = URL(null, endpoint, object : URLStreamHandler() {
            override fun openConnection(u: URL) = Stub(u, status, content).also { conn = it }
        })
        val bytes = KinAiOpenAi.payload(model, request().toString(), values, null)
        val result = KinAiOpenAi.exchange(target, "fake-test-only", bytes, values, null)
        assertEquals("Bearer fake-test-only", conn.getRequestProperty("Authorization"))
        assertEquals("POST", conn.requestMethod)
        assertArrayEquals(bytes, conn.body.toByteArray())
        assertFalse(conn.body.toString("UTF-8").contains("fake-test-only"))
        assertFalse(conn.instanceFollowRedirects)
        assertFalse(conn.useCaches)
        assertTrue(conn.closed)
        return conn to result
    }

    @Test fun `one authenticated POST on success and no error body reflection`() {
        assertTrue(send(200, wire()).second is KinAiOpenAi.Result.Learning)
        for (status in listOf(301, 307, 400, 401, 403, 404, 429, 500)) {
            val (conn, result) = send(status, "fake-test-only")
            assertEquals(0, conn.reads)
            assertFalse((result as KinAiOpenAi.Result.Error).hint.contains("fake-test-only"))
        }
    }

    @Test fun `reject long or invalid responses without leaking the provider error`() {
        assertTrue(send(200, wire() + " ".repeat(65536)).second is KinAiOpenAi.Result.Error)
        assertTrue(send(200, "not JSON").second is KinAiOpenAi.Result.Error)
    }
}

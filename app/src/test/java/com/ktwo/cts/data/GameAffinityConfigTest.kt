package com.ktwo.cts.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GameAffinityConfigTest {
    @Test fun missingFlagDefaultsOffNotLegacyGeneralEnable() {
        val cfg = """{"Function":{"ThreadAlloc":{"enable":true,"rt_enable":true,"weight_enable":true,"game_pkgs":"com.example.game"}}}"""
        val state = GameAffinityConfig.read(cfg)
        assertFalse(state.enabled)
        assertEquals(setOf("com.example.game"), state.gamePkgs)
        assertEquals(GameAffinityConfig.State(false, emptySet(), emptySet()), GameAffinityConfig.read(null))
        assertFalse(GameAffinityConfig.read("""{"Function":{"ThreadAlloc":{"game_enable":"true"}}}""").enabled)
    }

    @Test fun switchWritesABooleanAndKeepsUnknownNodesAndLegacyKeys() {
        val old = """{"rootExtra":{"k":1},"Function":{"Future":{"v":[1,2]},"AutoMode":{"enable":true},"ThreadAlloc":{"enable":"legacy","rt_enable":true,"weight_enable":false,"ebpf_enable":true,"game_pkgs":"com.test.game","blacklist_pkgs":"com.test.skip","extra":[1]}}}"""
        val out = JSONObject(GameAffinityConfig.merge(old, GameAffinityConfig.Edit.Enable(true)))
        val f = out.getJSONObject("Function")
        val t = f.getJSONObject("ThreadAlloc")
        assertEquals(true, t.get("game_enable"))
        assertEquals("legacy", t.get("enable"))
        assertEquals(true, t.get("rt_enable"))
        assertEquals(false, t.get("weight_enable"))
        assertEquals(true, t.get("ebpf_enable"))
        assertEquals("com.test.game", t.get("game_pkgs"))
        assertEquals("com.test.skip", t.get("blacklist_pkgs"))
        assertEquals(1, t.getJSONArray("extra").getInt(0))
        assertTrue(f.getJSONObject("AutoMode").getBoolean("enable"))
        assertEquals(2, f.getJSONObject("Future").getJSONArray("v").length())
        assertEquals(1, out.getJSONObject("rootExtra").getInt("k"))
    }

    @Test fun editsUseCsvAndCanClearBlacklist() {
        val old = """{"Function":{"ThreadAlloc":{"blacklist_pkgs":"com.user.skip"}}}"""
        val game = GameAffinityConfig.merge(old, GameAffinityConfig.Edit.Games(setOf(" com.two.game ", "com.one.game", "")))
        val next = GameAffinityConfig.merge(game, GameAffinityConfig.Edit.Blacklist(emptySet()))
        val t = JSONObject(next).getJSONObject("Function").getJSONObject("ThreadAlloc")
        assertEquals("com.one.game,com.two.game", t.get("game_pkgs"))
        assertEquals("", t.get("blacklist_pkgs"))
        val state = GameAffinityConfig.read(next)
        assertFalse(state.enabled)
        assertEquals(setOf("com.one.game", "com.two.game"), state.gamePkgs)
        assertEquals(emptySet<String>(), state.blacklistPkgs)
        assertEquals(false, JSONObject(GameAffinityConfig.merge(next, GameAffinityConfig.Edit.Enable(false)))
            .getJSONObject("Function").getJSONObject("ThreadAlloc").get("game_enable"))
    }

    @Test fun invalidOverlayIsNotReplacedWithEmptySettings() {
        for (bad in listOf("{", "", "{\"Function\":7}", "{\"Function\":{\"ThreadAlloc\":[]}}")) {
            assertTrue(runCatching { GameAffinityConfig.merge(bad, GameAffinityConfig.Edit.Enable(true)) }.isFailure)
        }
    }

    @Test fun markerRequiresProtocolOneFromInstalledPropertyContent() {
        assertTrue(GameAffinityConfig.supported("id=Kin\r\ngameAffinityProtocol=1\r\nversionCode=261207"))
        for (raw in listOf("id=Kin", "#gameAffinityProtocol=1", "gameAffinityProtocol=10", "gameAffinityProtocol=1\ngameAffinityProtocol=0")) {
            assertFalse(GameAffinityConfig.supported(raw))
        }
    }
}

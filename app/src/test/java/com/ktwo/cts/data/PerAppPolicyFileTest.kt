package com.ktwo.cts.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerAppPolicyFileTest {
    private val a = "com.example.video"
    private val b = "com.example.social"

    @Test fun batchReplacesOnlySelectedRulesAndRetainsMetadata() {
        val original = listOf(
            "# 自定义策略", "* performance", "",
            "com.example.* game_lite 120", "\t$a\tbalance 90  # 我的注释",
            "$a powersave", "com.other.music\tmusic\t60",
        )
        val update = PerAppPolicyFile.apply(original, setOf(a, b), Mode.VIDEO) as PerAppPolicyFile.Edit.Ready
        assertEquals(listOf(
            "# 自定义策略", "* performance", "",
            "$b video", "\t$a\tvideo 90  # 我的注释",
            "com.example.* game_lite 120", "com.other.music\tmusic\t60",
        ), update.lines)
        assertEquals("performance", PerAppPolicyFile.globalMode(update.lines))
        assertEquals("video", PerAppPolicyFile.profiles(update.lines)[a])
        assertEquals("video", PerAppPolicyFile.profiles(update.lines)[b])
    }

    @Test fun followRemovesExactOverridesButPreservesWildcardsAndOtherPackages() {
        val kept = listOf("# 用户规则", "* powersave", "com.example.* social 60", "com.example.videoplayer music 30")
        val edit = PerAppPolicyFile.apply(kept + listOf("$a video", "$b social", "$a reading"),
            setOf(a, b), Mode.FOLLOW) as PerAppPolicyFile.Edit.Ready
        assertEquals(kept, edit.lines)
        assertFalse(PerAppPolicyFile.profiles(edit.lines).containsKey(a))
    }

    @Test fun respectsRuleCapacityWithoutBlockingRemovalOrReplacement() {
        val original = (0 until PerAppPolicyFile.MAX_RULES).map { "com.example.app$it video" }
        assertEquals(PerAppPolicyFile.Edit.LimitReached, PerAppPolicyFile.apply(original, setOf(a, b), Mode.VIDEO))
        val removed = PerAppPolicyFile.apply(original, setOf("com.example.app0"), Mode.FOLLOW)
            as PerAppPolicyFile.Edit.Ready
        val amended = PerAppPolicyFile.apply(removed.lines, setOf(a, "com.example.app1"), Mode.SOCIAL)
            as PerAppPolicyFile.Edit.Ready
        assertEquals(PerAppPolicyFile.MAX_RULES, amended.lines.size)
        assertEquals("social", PerAppPolicyFile.profiles(amended.lines)[a])
        assertEquals("social", PerAppPolicyFile.profiles(amended.lines)["com.example.app1"])
    }

    @Test fun rejectsInvalidTargetsAndAutoBeforeWriting() {
        for (invalid in listOf("", "*", "com.bad.*", "com.bad.app injected", "com.bad.app\n")) {
            assertEquals(PerAppPolicyFile.Edit.InvalidSelection,
                PerAppPolicyFile.apply(emptyList(), setOf(a, invalid), Mode.VIDEO))
        }
        assertEquals(PerAppPolicyFile.Edit.InvalidSelection, PerAppPolicyFile.apply(emptyList(), emptySet(), Mode.MUSIC))
        assertEquals(PerAppPolicyFile.Edit.InvalidSelection, PerAppPolicyFile.apply(emptyList(), setOf(a), Mode.AUTO))
    }

    @Test fun globalUpdateChangesOnlyTheLastStarAndKeepsCompatibilityFields() {
        val original = listOf("* fast", "# note", "\t* powersave", "$a\tvideo\t90", "$a reading 60")
        val updated = PerAppPolicyFile.withGlobalMode(original, "performance")
        assertEquals(original.toMutableList().apply { this[2] = "* performance" }, updated)
        assertEquals("video", PerAppPolicyFile.profiles(updated)[a])
        assertEquals("performance", PerAppPolicyFile.globalMode(updated))
        assertEquals(updated, PerAppPolicyFile.withGlobalMode(updated, "auto"))
        assertTrue(PerAppPolicyFile.withGlobalMode(emptyList(), "auto").single() == "* balance")
    }
}

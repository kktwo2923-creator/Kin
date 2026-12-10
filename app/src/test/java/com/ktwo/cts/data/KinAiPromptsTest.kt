package com.ktwo.cts.data

import com.ktwo.cts.data.KinAiPrompts.Edit
import com.ktwo.cts.data.KinAiPrompts.Library
import com.ktwo.cts.data.KinAiPrompts.Result
import com.ktwo.cts.data.KinAiPrompts.SavedPreset
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class KinAiPromptsTest {
    private fun id(i: Int) = "a0b1c2d3-e4f5-4000-8000-${i.toString().padStart(12, '0')}"
    private fun update(library: Library, edit: Edit, newIndex: Int = 1): Library =
        (KinAiPrompts.mutate(library, edit) { id(newIndex) } as Result.Updated).library

    @Test fun `blank uses the default while invalid remains invalid`() {
        assertEquals("", KinAiPrompts.normalize("\u3000 \r\n\u00a0"))
        assertEquals(KinAiPrompts.default.text, KinAiPrompts.effective("\u202f\n"))
        assertNull(KinAiPrompts.effective("\u0000"))
        assertEquals("一\n二\n三", KinAiPrompts.effective("　 一\r\n二\r三 \u2007"))
    }

    @Test fun `controls format and lone surrogates cannot be trimmed away`() {
        listOf("\t目标", "目标\u0085", "目\u200B标", "目标\uFEFF", "\uD800目标", "目标\uDC00", "目标\u0000")
            .forEach { assertNull(KinAiPrompts.normalize(it)) }
        assertEquals("目标\n🙂", KinAiPrompts.normalize("目标\n🙂"))
    }

    @Test fun `text uses codepoints and utf8 bytes`() {
        assertEquals("a".repeat(160), KinAiPrompts.normalize(" a" + "a".repeat(159) + "　"))
        assertNull(KinAiPrompts.normalize("a".repeat(161)))
        assertEquals("汉".repeat(160), KinAiPrompts.normalize("汉".repeat(160)))
        assertEquals("🙂".repeat(120), KinAiPrompts.normalize("🙂".repeat(120)))
        assertNull(KinAiPrompts.normalize("🙂".repeat(121)))
    }

    @Test fun `only an exact normalized built-in body selects a legacy preference`() {
        assertEquals(listOf("日常均衡", "省电优先", "流畅优先", "降温优先"), KinAiPrompts.builtIns.map { it.title })
        assertEquals(4, KinAiPrompts.builtIns.map { it.text }.toSet().size)
        assertEquals("balanced", KinAiPrompts.default.preference)
        val expectedPrefs = listOf("balanced", "battery", "smooth", "balanced")
        KinAiPrompts.builtIns.zip(expectedPrefs).forEach { (preset, expected) ->
            assertEquals(preset.text, KinAiPrompts.effective(preset.text))
            assertEquals(expected, KinAiPrompts.preference("\u00a0${preset.text}\r\n"))
            assertEquals("balanced", KinAiPrompts.preference(preset.text + "另外注意日常体验。"))
        }
        assertEquals("balanced", KinAiPrompts.preference("省电优先"))
        assertEquals("balanced", KinAiPrompts.preference("\u0000"))
    }

    @Test fun `save edit and delete preserve stable IDs and round trip versioned records`() {
        val start = update(Library(), Edit.Save(null, "　通勤　", " 省电\r\n流畅🙂 "))
        val added = update(start, Edit.Save(null, "阅读", "减少耗电"), newIndex = 2)
        val saved = update(added, Edit.Save(id(1), "常用", "兼顾\n温控"))
        assertEquals(listOf(SavedPreset(id(1), "常用", "兼顾\n温控"), SavedPreset(id(2), "阅读", "减少耗电")), saved.presets)
        assertEquals(SavedPreset(id(1), "通勤", "省电\n流畅🙂"), start.presets.single())
        val encoded = KinAiPrompts.encode(saved.presets)
        assertEquals(1, JSONObject(encoded).getInt("version"))
        assertEquals(saved, KinAiPrompts.decode(encoded))
        assertEquals(listOf(saved.presets[1]), update(saved, Edit.Delete(id(1))).presets)
        assertEquals(Result.Rejected.MISSING, KinAiPrompts.mutate(saved, Edit.Delete(id(99))))
        assertEquals(Result.Rejected.MISSING, KinAiPrompts.mutate(saved, Edit.Save(id(99), "标题", "内容")))
    }

    @Test fun `invalid title and body are rejected and edits still work when full`() {
        listOf("　", "一\n二", "一\u2028二", "一\u200D二", "字".repeat(25)).forEach { invalid ->
            assertEquals(Result.Rejected.TITLE, KinAiPrompts.mutate(Library(), Edit.Save(null, invalid, "内容")))
        }
        listOf(" \n", "\u0000", "🙂".repeat(121)).forEach { invalid ->
            assertEquals(Result.Rejected.TEXT, KinAiPrompts.mutate(Library(), Edit.Save(null, "标题", invalid)))
        }
        val full = (1..8).fold(Library()) { lib, i -> update(lib, Edit.Save(null, "模板 $i", "内容"), i) }
        assertEquals(Result.Rejected.FULL, KinAiPrompts.mutate(full, Edit.Save(null, "模板 9", "内容")))
        assertEquals(8, update(full, Edit.Save(id(1), "新标题", "新内容")).presets.size)
        val withSpace = update(full, Edit.Delete(id(1)))
        assertEquals(8, update(withSpace, Edit.Save(null, "新模板", "新内容"), 9).presets.size)
    }

    @Test fun `discard malformed duplicate and excess records but retain known good records`() {
        fun record(i: Int) = JSONObject().put("id", id(i)).put("title", " 模板 $i ").put("text", " 内容 ")
        val entries = JSONArray().put("不是记录").put(record(1).put("text", 7)).put(record(1)).put(record(1))
        (2..9).forEach { entries.put(record(it)) }
        val loaded = KinAiPrompts.decode(JSONObject().put("version", 1).put("presets", entries).toString())
        assertFalse(loaded.readOnly)
        assertTrue(loaded.skippedRecords)
        assertEquals((1..8).map { SavedPreset(id(it), "模板 $it", "内容") }, loaded.presets)
        val cleaned = update(loaded, Edit.Delete(id(1)))
        assertFalse(KinAiPrompts.decode(KinAiPrompts.encode(cleaned.presets)).skippedRecords)
    }

    @Test fun `unreadable and future versions must not be overwritten`() {
        assertEquals(Library(), KinAiPrompts.decode(null))
        listOf("bad", "{}", """{"version":2,"presets":[]}""", """{"version":"1","presets":[]}""").forEach {
            val loaded = KinAiPrompts.decode(it)
            assertTrue(loaded.readOnly)
            assertEquals(Result.Rejected.UNREADABLE, KinAiPrompts.mutate(loaded, Edit.Save(null, "标题", "内容")))
        }
    }
}

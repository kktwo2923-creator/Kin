package com.ktwo.cts.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal object KinAiPrompts {
    const val MAX_PRESETS = 8
    const val MAX_TITLE = 24
    const val MAX_TEXT = 160
    const val MAX_UTF8 = 480
    private const val VERSION = 1
    private const val MAX_FILE_BYTES = 16 * 1024
    private val idPattern = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val libraryKey = stringPreferencesKey("library")
    private var localStore: DataStore<Preferences>? = null

    @Synchronized
    private fun store(context: Context): DataStore<Preferences> = localStore ?: PreferenceDataStoreFactory.create {
        File(context.applicationContext.noBackupFilesDir, "kin_ai_prompts.preferences_pb")
    }.also { localStore = it }

    data class Preset(val title: String, val text: String, val preference: String)

    val default = Preset("日常均衡", "兼顾日常操作流畅、续航和温度，优先减少不必要的性能波动。", "balanced")
    val builtIns = listOf(
        default,
        Preset("省电优先", "优先延长续航，降低轻负载时的能耗，同时保持日常操作顺畅。", "battery"),
        Preset("流畅优先", "优先减少滑动和切换时的卡顿，在现有温控保护下提高操作响应。", "smooth"),
        Preset("降温优先", "优先减少持续发热，适度让出峰值性能，保持现有温控保护不变。", "balanced"),
    )

    /** Null means invalid; an empty normalized draft is a valid request for the default. */
    fun normalize(text: String): String? =
        clean(text, MAX_TEXT, allowLineFeed = true)?.takeIf { it.toByteArray(Charsets.UTF_8).size <= MAX_UTF8 }

    fun effective(text: String): String? = normalize(text)?.ifEmpty { default.text }

    fun preference(text: String): String {
        val normalized = normalize(text)
        return builtIns.firstOrNull { it.text == normalized }?.preference ?: default.preference
    }

    fun normalizeTitle(title: String): String? = clean(title, MAX_TITLE, allowLineFeed = false)
        ?.takeIf { it.isNotEmpty() }

    private fun clean(text: String, max: Int, allowLineFeed: Boolean): String? {
        val value = if (allowLineFeed && '\r' in text) text.replace("\r\n", "\n").replace('\r', '\n') else text
        var offset = 0
        while (offset < value.length) {
            val cp = value.codePointAt(offset)
            val category = Character.getType(cp)
            if ((!allowLineFeed || cp != '\n'.code) &&
                (category == Character.CONTROL.toInt() || category == Character.FORMAT.toInt() ||
                    category == Character.SURROGATE.toInt() || (!allowLineFeed &&
                    (category == Character.LINE_SEPARATOR.toInt() || category == Character.PARAGRAPH_SEPARATOR.toInt())))
            ) return null
            offset += Character.charCount(cp)
        }
        // Validate before trim so invisible controls at the edges are not silently accepted.
        return value.trim().takeIf { it.codePointCount(0, it.length) <= max }
    }

    data class SavedPreset(val id: String, val title: String, val text: String)
    data class Library(
        val presets: List<SavedPreset> = emptyList(),
        val skippedRecords: Boolean = false,
        val readOnly: Boolean = false,
    )

    sealed interface Edit {
        data class Save(val id: String?, val title: String, val text: String) : Edit // Null ID creates a record.
        data class Delete(val id: String) : Edit
    }

    sealed interface Result {
        data class Updated(val library: Library) : Result
        enum class Rejected : Result { TITLE, TEXT, FULL, MISSING, UNREADABLE }
    }

    fun decode(value: String?): Library {
        if (value == null) return Library()
        val invalid = Library(readOnly = true)
        if (value.length > MAX_FILE_BYTES) return invalid
        return try {
            val root = JSONObject(value)
            if (root.opt("version") != VERSION) return invalid
            val records = root.optJSONArray("presets") ?: return invalid
            val presets = mutableListOf<SavedPreset>()
            val ids = mutableSetOf<String>()
            var skipped = false
            for (i in 0 until records.length()) {
                if (presets.size == MAX_PRESETS) {
                    skipped = true
                    break
                }
                val json = records.optJSONObject(i)
                val id = (json?.opt("id") as? String)?.takeIf(idPattern::matches)
                val title = (json?.opt("title") as? String)?.let(::normalizeTitle)
                val text = (json?.opt("text") as? String)?.let(::normalize)?.takeIf { it.isNotEmpty() }
                if (id == null || title == null || text == null || !ids.add(id)) skipped = true
                else presets.add(SavedPreset(id, title, text))
            }
            Library(presets, skippedRecords = skipped)
        } catch (_: JSONException) {
            invalid
        }
    }

    fun encode(presets: List<SavedPreset>): String {
        require(presets.size <= MAX_PRESETS)
        val records = JSONArray()
        for (preset in presets) {
            records.put(JSONObject().put("id", preset.id).put("title", preset.title).put("text", preset.text))
        }
        return JSONObject().put("version", VERSION).put("presets", records).toString()
    }

    fun mutate(library: Library, edit: Edit, newId: () -> String = { UUID.randomUUID().toString() }): Result {
        if (library.readOnly) return Result.Rejected.UNREADABLE
        val records = library.presets.toMutableList()
        when (edit) {
            is Edit.Save -> {
                val title = normalizeTitle(edit.title) ?: return Result.Rejected.TITLE
                val text = normalize(edit.text)?.takeIf { it.isNotEmpty() } ?: return Result.Rejected.TEXT
                if (edit.id == null) {
                    if (records.size >= MAX_PRESETS) return Result.Rejected.FULL
                    val id = newId()
                    check(idPattern.matches(id) && records.none { it.id == id })
                    records.add(SavedPreset(id, title, text))
                } else {
                    val index = records.indexOfFirst { it.id == edit.id }
                    if (index < 0) return Result.Rejected.MISSING
                    records[index] = SavedPreset(edit.id, title, text)
                }
            }
            is Edit.Delete -> {
                if (!records.removeAll { it.id == edit.id }) return Result.Rejected.MISSING
            }
        }
        return Result.Updated(Library(records))
    }

    fun libraryFlow(context: Context): Flow<Library> = store(context.applicationContext).data
        .map { decode(it[libraryKey]) }
        .flowOn(Dispatchers.IO)

    suspend fun change(context: Context, edit: Edit): Result = withContext(Dispatchers.IO) {
        var result: Result = Result.Rejected.UNREADABLE
        store(context.applicationContext).edit { current ->
            val next = mutate(decode(current[libraryKey]), edit)
            if (next is Result.Updated) current[libraryKey] = encode(next.library.presets)
            result = next
        }
        result
    }
}

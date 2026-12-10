package com.ktwo.cts.data

import org.json.JSONObject

/** Protocol 1: edit only one game-affinity key at a time in the settings overlay. */
internal object GameAffinityConfig {
    private const val FUNCTION = "Function"
    private const val THREAD_ALLOC = "ThreadAlloc"
    private const val ENABLED = "game_enable"
    private const val GAMES = "game_pkgs"
    private const val BLACKLIST = "blacklist_pkgs"
    private const val PROTOCOL = "gameAffinityProtocol="

    data class State(val enabled: Boolean, val gamePkgs: Set<String>, val blacklistPkgs: Set<String>)

    sealed interface Edit {
        data class Enable(val value: Boolean) : Edit
        data class Games(val pkgs: Set<String>) : Edit
        data class Blacklist(val pkgs: Set<String>) : Edit
    }

    fun supported(moduleProp: String): Boolean = moduleProp.lineSequence().map(String::trim)
        .filter { it.startsWith(PROTOCOL) }.toList() == listOf("${PROTOCOL}1")

    fun read(overlay: String?): State {
        val settings = overlay?.let { threadAlloc(JSONObject(it)) }
        val blacklist = settings?.opt(BLACKLIST)
        // Daemon ignores factory ThreadAlloc, accepts only a real Boolean, and fails closed
        // when a configured blacklist isn't valid CSV.
        val blacklistValid = settings?.has(BLACKLIST) != true || blacklist is String &&
            blacklist.toByteArray(Charsets.UTF_8).size <= MAX_CSV_BYTES
        return State(
            enabled = settings?.opt(ENABLED) == true && blacklistValid,
            gamePkgs = parseCsv(settings?.opt(GAMES)),
            blacklistPkgs = parseCsv(blacklist),
        )
    }

    /** A null document means *confirmed missing*; an unreadable/invalid document must never be replaced. */
    fun merge(overlay: String?, edit: Edit): String {
        val root = overlay?.let(::JSONObject) ?: JSONObject()
        val function = child(root, FUNCTION) ?: JSONObject().also { root.put(FUNCTION, it) }
        val thread = child(function, THREAD_ALLOC) ?: JSONObject().also { function.put(THREAD_ALLOC, it) }
        when (edit) {
            is Edit.Enable -> thread.put(ENABLED, edit.value)
            is Edit.Games -> thread.put(GAMES, csv(edit.pkgs))
            is Edit.Blacklist -> thread.put(BLACKLIST, csv(edit.pkgs))
        }
        return root.toStableString()
    }

    private fun threadAlloc(doc: JSONObject): JSONObject? = child(doc, FUNCTION)?.let { child(it, THREAD_ALLOC) }
    private fun child(doc: JSONObject, key: String): JSONObject? = if (doc.has(key)) doc.getJSONObject(key) else null
    private const val MAX_CSV_BYTES = 64 * 1024
    private val packageName = Regex("[a-zA-Z0-9_]+(?:\\.[a-zA-Z0-9_]+)+")
    private fun parseCsv(value: Any?): Set<String> = (value as? String)
        ?.takeIf { it.toByteArray(Charsets.UTF_8).size <= MAX_CSV_BYTES }
        ?.split(',')?.map(String::trim)?.filter(packageName::matches)?.toSet().orEmpty()
    private fun csv(pkgs: Set<String>): String = pkgs.asSequence().map(String::trim)
        .filter(packageName::matches).toSortedSet().joinToString(",").also {
            require(it.toByteArray(Charsets.UTF_8).size <= MAX_CSV_BYTES) { "Package list exceeds daemon limit" }
        }
}

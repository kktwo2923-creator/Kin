package com.ktwo.cts.data

/** 按守护的首条应用规则优先约定编辑，不重建整张用户策略表。 */
internal object PerAppPolicyFile {
    const val MAX_RULES = 256 // Kin-Daemon: Config::AppProfile::MAX_PERAPP
    private val packageId = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)*")
    private val appRule = Regex("""^[ \t]*([^ \t]+)[ \t]+([^ \t\r]+).*""")

    private fun rule(line: String): MatchResult? = when (line.trimStart().firstOrNull()) {
        null, '#', '*' -> null
        else -> appRule.matchEntire(line.trimEnd('\r'))
    }

    fun profiles(lines: List<String>): Map<String, String> = buildMap {
        for (match in lines.asSequence().mapNotNull(::rule).take(MAX_RULES)) {
            val (pkg, mode) = match.destructured
            if (!containsKey(pkg)) put(pkg, mode.lowercase())
        }
    }

    fun globalMode(lines: List<String>): String? = lines.asReversed().firstNotNullOfOrNull { line ->
        val text = line.trimStart()
        if (text.startsWith('*')) text.drop(1).trim().takeIf(String::isNotEmpty)?.lowercase() else null
    }

    fun withGlobalMode(lines: List<String>, requested: String): List<String> {
        val existing = globalMode(lines)
        val resolved = PerAppStar.coerce(requested, existing)
        if (existing == resolved) return lines
        val index = lines.indexOfLast { it.trimStart().startsWith('*') }
        return if (index >= 0) lines.toMutableList().apply { this[index] = "* $resolved" }
        else listOf("* $resolved") + lines
    }

    sealed interface Edit {
        data class Ready(val lines: List<String>) : Edit
        data object InvalidSelection : Edit
        data object LimitReached : Edit
    }

    fun apply(lines: List<String>, packages: Set<String>, mode: Mode): Edit {
        if (mode !in Mode.PROFILES || packages.isEmpty() ||
            packages.any { it.length > 255 || !packageId.matches(it) }
        ) return Edit.InvalidSelection

        val remaining = ArrayList<String>(lines.size)
        val existing = HashMap<String, String>()
        for (line in lines) {
            val pkg = rule(line)?.groupValues?.get(1)
            if (pkg != null && pkg in packages) existing.putIfAbsent(pkg, line)
            else remaining.add(line)
        }
        if (mode == Mode.FOLLOW) return Edit.Ready(remaining)

        if (remaining.count { rule(it) != null } + packages.size > MAX_RULES) return Edit.LimitReached
        val overrides = packages.sorted().map { pkg ->
            val old = existing[pkg]
            val modeSpan = old?.let(::rule)?.groups?.get(2)?.range
            // 只替换模式，保留第三列（旧帧率）、自定义后缀和空白。
            if (old != null && modeSpan != null) old.replaceRange(modeSpan, mode.key)
            else "$pkg ${mode.key}"
        }
        // 新的精确规则置于预置通配规则之前，未选应用的所有规则仍保持相对顺序。
        val insertAt = remaining.indexOfFirst { rule(it) != null }.takeIf { it >= 0 } ?: remaining.size
        remaining.addAll(insertAt, overrides)
        return Edit.Ready(remaining)
    }
}

internal sealed interface PerAppPolicySave {
    data class Saved(val profiles: Map<String, String>) : PerAppPolicySave
    data object ReadFailed : PerAppPolicySave
    data object WriteFailed : PerAppPolicySave
    data object InvalidSelection : PerAppPolicySave
    data object LimitReached : PerAppPolicySave
}

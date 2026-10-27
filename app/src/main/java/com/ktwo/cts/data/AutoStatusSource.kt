package com.ktwo.cts.data

/**
 * 监控同时读 AI/auto_status.txt（守护写入路径）和根目录旧文件。
 * 两边都有内容时用较新的 timestamp，其次 seq；打平则用 AI/，避免根目录残留 INACTIVE 盖住新帧，
 * 也避免 AI/ 里一份更旧的 INACTIVE 盖住根目录上更新的帧。
 */
internal object AutoStatusSource {
    const val AI = "@@KIN_AI@@"
    const val ROOT = "@@KIN_ROOT@@"
    const val ALIVE = "@@KIN_ALIVE@@"
    const val MODE = "@@KIN_MODE@@"

    data class Parts(
        val raw: String,
        val alive: Boolean?,
        val mode: String?,
        val shellOk: Boolean,
    )

    fun parse(out: String): Parts {
        val aiAt = out.indexOf(AI)
        val rootAt = out.indexOf(ROOT)
        val aliveAt = out.indexOf(ALIVE)
        val modeAt = out.indexOf(MODE)
        if (aiAt < 0 || rootAt < aiAt || aliveAt < rootAt) {
            return Parts("", null, null, shellOk = false)
        }
        val ai = out.substring(aiAt + AI.length, rootAt).trim()
        val root = out.substring(rootAt + ROOT.length, aliveAt).trim()
        val pidEnd = if (modeAt > aliveAt) modeAt else out.length
        val pid = out.substring(aliveAt + ALIVE.length, pidEnd).trim()
        val mode = if (modeAt > aliveAt) {
            out.substring(modeAt + MODE.length).trim().lineSequence().firstOrNull()?.trim().orEmpty()
        } else {
            null
        }
        return Parts(choose(ai, root), pid.isNotEmpty(), mode, shellOk = true)
    }

    fun choose(ai: String, root: String): String {
        val a = ai.trim()
        val r = root.trim()
        if (a.isEmpty()) return r
        if (r.isEmpty()) return a
        val at = stamp(a, "timestamp")
        val rt = stamp(r, "timestamp")
        if (at != null && rt != null && at != rt) return if (at >= rt) a else r
        val asq = stamp(a, "seq")
        val rsq = stamp(r, "seq")
        if (asq != null && rsq != null && asq != rsq) return if (asq >= rsq) a else r
        return a
    }

    private fun stamp(raw: String, key: String): Long? =
        raw.lineSequence().firstNotNullOfOrNull { line ->
            val t = line.trim()
            val i = t.indexOf('=')
            if (i <= 0 || t.substring(0, i).trim() != key) null
            else t.substring(i + 1).trim().toLongOrNull()
        }
}

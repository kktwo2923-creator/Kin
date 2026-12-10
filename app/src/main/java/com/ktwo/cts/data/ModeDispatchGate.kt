package com.ktwo.cts.data

/** Only the App's autonomous scheduler uses this path; explicit mode selection is not gated. */
internal object ModeDispatchGate {
    enum class Owner { Live, Absent, Unknown }
    enum class Outcome { Applied, Skipped, Failed }

    interface Io {
        fun owner(): Owner
        fun readMode(): String?
        fun runScript(mode: String, allowFallback: () -> Boolean): Boolean
        fun writeMode(mode: String): Boolean
    }

    fun dispatch(mode: String, io: Io): Outcome {
        if (Mode.PROFILES.none { it.key == mode && it != Mode.FOLLOW }) return Outcome.Skipped
        fun canWrite(): Boolean = try {
            io.owner() == Owner.Absent && io.readMode()?.let(ModeFile::normalize)?.let {
                it != Mode.AUTO.key && ModeFile.isAllowed(it)
            } == true
        } catch (_: Exception) {
            false
        }
        if (!canWrite()) return Outcome.Skipped
        // The legacy script can itself write mode.txt. Check before it, before a second
        // script (via the callback) and again immediately before the explicit file write.
        var blocked = false
        val scriptOk = io.runScript(mode) { canWrite().also { blocked = !it } }
        if (blocked) return Outcome.Skipped
        val applied = if (ModeFile.isAllowed(mode)) {
            if (!canWrite()) return Outcome.Skipped
            io.writeMode(mode)
        } else scriptOk
        return if (applied) Outcome.Applied else Outcome.Failed
    }

    /** The caller must check root and ps exit status. Require PID 1 to prove visibility. */
    fun readOwner(lines: List<String>): Owner {
        if (lines.firstOrNull()?.trim()?.split(Regex("\\s+")) != listOf("PID", "CMD")) {
            return Owner.Unknown
        }
        var visible = false
        for (line in lines.drop(1)) {
            val row = line.trim().split(Regex("\\s+"), limit = 2)
            val pid = row.firstOrNull()?.toIntOrNull() ?: continue
            if (row.size != 2) continue
            if (row[1] == "Kinetic") return Owner.Live
            if (pid == 1) visible = true
        }
        return if (visible) Owner.Absent else Owner.Unknown
    }
}

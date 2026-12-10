package com.ktwo.cts.data

/** Dynamic status must be recent before we relay telemetry to the cloud. */
internal object KinAiFreshness {
    private const val MAX_AGE_SECONDS = 30L
    fun current(status: String, nowSeconds: Long): Boolean {
        val fields = status.lineSequence().mapNotNull { line ->
            val idx = line.indexOf('=')
            if (idx <= 0) null else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
        }.toMap()
        val stamp = fields["timestamp"]?.toLongOrNull() ?: return false
        if (stamp !in (nowSeconds - MAX_AGE_SECONDS)..(nowSeconds + 2L)) return false
        // For AI recommendations the runtime is only meaningful while the FSM owns it.
        return fields["takeover_phase"] == "active" && fields["takeover_owner"] == "fsm" &&
            fields["screen"] == "1" && fields["resolved"]?.let { it == "fsm" } != false
    }
}

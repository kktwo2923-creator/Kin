package com.ktwo.cts.data

/**
 * 智能开关的落盘顺序。开智能必须先把 settings.json 的 AutoMode.enable 写成 true
 * 并读回 true，之后才允许写 mode.txt=auto。任一步失败都不把开关当成已开启。
 * 关智能回到开智能前记下的四档；没有快照才用 balance。
 */
internal class SmartModeSwitch(private val io: Io) {

    interface Io {
        suspend fun readMode(): String?
        suspend fun writeMode(mode: String): ModeFile.Result
        suspend fun writeEnableTrue(): Boolean
        suspend fun readEnable(): Boolean?
        suspend fun readSnapshot(): String?
        suspend fun writeSnapshot(mode: String)
        suspend fun runPowercfg(mode: String)
        suspend fun readStar(): String?
        suspend fun writeStarFour(mode: String)
    }

    data class SwitchOutcome(
        val ok: Boolean,
        val message: String?,
        val smartOn: Boolean,
        /** enable 覆盖层已经写成功。失败回滚开关时，内存里的 enable 也要跟上，避免下次保存把 true 盖回 false。 */
        val overlayWritten: Boolean = false,
    )

    suspend fun enable(): SwitchOutcome {
        val fresh = PerAppStar.fourOrNull(io.readMode())
        if (fresh != null) {
            val saved = runCatching { io.writeSnapshot(fresh) }.isSuccess
            if (!saved) return fail(MSG_SNAPSHOT)
        }
        val snapshot = fresh ?: PerAppStar.fourOrNull(runCatching { io.readSnapshot() }.getOrNull())

        val wrote = runCatching { io.writeEnableTrue() }.getOrDefault(false)
        if (!wrote) return fail(MSG_ENABLE_WRITE)

        val enabled = runCatching { io.readEnable() }.getOrNull()
        if (enabled != true) return fail(MSG_ENABLE_READBACK, overlayWritten = true)

        runCatching { io.runPowercfg("auto") }
        val written = runCatching { io.writeMode("auto") }
            .getOrElse { ModeFile.Result.WriteFailed("exception") }
        if (written !is ModeFile.Result.Ok) {
            rollback(snapshot)
            return fail(ModeFile.userMessage(written) ?: MSG_MODE, overlayWritten = true)
        }
        repairStar(snapshot)
        return SwitchOutcome(ok = true, message = null, smartOn = true, overlayWritten = true)
    }

    suspend fun disable(): SwitchOutcome {
        val target = PerAppStar.fourOrNull(runCatching { io.readSnapshot() }.getOrNull())
            ?: PerAppStar.DEFAULT
        runCatching { io.runPowercfg(target) }
        val written = runCatching { io.writeMode(target) }
            .getOrElse { ModeFile.Result.WriteFailed("exception") }
        if (written !is ModeFile.Result.Ok) {
            return fail(ModeFile.userMessage(written) ?: MSG_MODE)
        }
        repairStar(target)
        return SwitchOutcome(ok = true, message = null, smartOn = false)
    }

    private suspend fun rollback(snapshot: String?) {
        val target = snapshot ?: PerAppStar.DEFAULT
        runCatching { io.runPowercfg(target) }
        runCatching { io.writeMode(target) }
    }

    /** `*` 已是四档则不动。是 auto 或其它值时改成快照档，没有快照才 balance。绝不写 auto。 */
    private suspend fun repairStar(preferred: String?) {
        val star = runCatching { io.readStar() }.getOrNull()
        if (PerAppStar.fourOrNull(star) != null) return
        val fixed = PerAppStar.coerce(preferred, null)
        runCatching { io.writeStarFour(fixed) }
    }

    private fun fail(message: String, overlayWritten: Boolean = false) =
        SwitchOutcome(ok = false, message = message, smartOn = false, overlayWritten = overlayWritten)

    companion object {
        const val MSG_ENABLE_WRITE = "AutoMode.enable 写入失败，已恢复开关"
        const val MSG_ENABLE_READBACK = "AutoMode.enable 读回不是开启，已恢复开关"
        const val MSG_SNAPSHOT = "未能记下进入智能前的情景，已恢复开关"
        const val MSG_MODE = "写入 mode.txt 失败，已恢复开关"
    }
}

/**
 * 从 settings.json 读 Function.AutoMode.enable。
 * 缺键、空文件、解析失败都是 null，不能把缺省当成 true，否则读回校验会被出厂默认值骗过。
 */
internal object SmartModeEnable {
    fun parse(settingsRaw: String): Boolean? {
        if (settingsRaw.isBlank()) return null
        val root = runCatching { org.json.JSONObject(settingsRaw) }.getOrNull() ?: return null
        val auto = root.optJSONObject("Function")?.optJSONObject("AutoMode") ?: return null
        if (!auto.has("enable")) return null
        return when (val v = auto.opt("enable")) {
            null -> null
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> when (v.trim().lowercase()) {
                "true", "1", "yes", "on" -> true
                "false", "0", "no", "off" -> false
                else -> null
            }
            else -> null
        }
    }
}

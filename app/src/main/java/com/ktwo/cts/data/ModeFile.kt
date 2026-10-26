package com.ktwo.cts.data

/**
 * mode.txt 直写。白名单与 Kin-Daemon main 1f040a7 解析结果一致，只收
 * [JsonConfig::switchConfig] 接受、非法时会回退 balance 的五个 token：
 * powersave / balance / performance / fast / auto
 * （include/JsonConfig.hpp:60-63；同集合还出现在 magisk/service.sh:167 的 is_base）。
 * powercfg.sh 的 init / pedestal 是脚本别名，不会原样留在 mode.txt，不在此列。
 */
object ModeFile {
    const val NAME = "mode.txt"
    const val TMP_NAME = "mode.txt.tmp"

    /** 与守护 switchConfig() 完全相同的集合，大小写敏感。 */
    val ALLOWED = setOf("powersave", "balance", "performance", "fast", "auto")

    fun isAllowed(v: String): Boolean = v in ALLOWED

    sealed class Result {
        data object Ok : Result()
        data class Rejected(val value: String) : Result()
        data class WriteFailed(val stage: String) : Result()
        data class ReadbackMismatch(val wanted: String, val actual: String) : Result()
    }

    /** 把 mode.txt 全文收成与写入 token 可比的一行。空文件得到空串。 */
    fun normalize(raw: String): String =
        raw.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    /**
     * 先拒绝白名单外的值（不碰文件），再写临时文件、mv 替换、读回必须等于 [v]。
     * [io] 由 RootShell 接到真实 shell；单测注入内存实现。
     */
    fun setMode(v: String, io: Io): Result {
        if (!isAllowed(v)) return Result.Rejected(v)
        if (!io.writeTemp("$v\n")) return Result.WriteFailed("tmp")
        if (!io.commit()) return Result.WriteFailed("mv")
        val actual = normalize(io.read().orEmpty())
        if (actual != v) return Result.ReadbackMismatch(v, actual)
        return Result.Ok
    }

    fun userMessage(result: Result): String? = when (result) {
        is Result.Ok -> null
        is Result.Rejected -> "不支持的模式，未写入"
        is Result.WriteFailed -> "写入 mode.txt 失败，已恢复开关"
        is Result.ReadbackMismatch -> "mode.txt 读回不一致，已恢复开关"
    }

    interface Io {
        /** 把正文写到 mode.txt.tmp，成功才返回 true。 */
        fun writeTemp(contents: String): Boolean
        /** mv mode.txt.tmp → mode.txt。 */
        fun commit(): Boolean
        /** 读 mode.txt 原文；读不到返回 null。 */
        fun read(): String?
    }
}

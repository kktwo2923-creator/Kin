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

        /** 写入已提交, 但读回命令失败(无法确认结果) —— 与"读回值不一致"区分开。 */
        data class ReadFailed(val stage: String) : Result()
    }

    /**
     * 把 mode.txt 全文收成与写入 token 可比的一行。空文件得到空串。
     *
     * 归一化必须与守护端一致(Kin-Daemon JsonConfig::LoadConfig 与 service.sh 的校验循环):
     * 去 UTF-8 BOM、两端空白、转小写。否则用户手写 `Auto`(或 Windows 编辑器保存带 BOM)时,
     * 守护按 auto 跑而 App 判 `isSmartOn()==false`, 两边状态对不上。
     */
    fun normalize(raw: String): String {
        // 只取【第一行】: 守护 JsonConfig::LoadConfig 就是 getline() 一次再裁空白。
        // 旧实现跳空行找第一条非空行, 首行为空的文件两边判定相反(守护判非法回退 balance, App 判 auto)。
        val first = raw.lineSequence().firstOrNull().orEmpty()
        return first.removePrefix("\uFEFF").trim().lowercase()
    }

    /**
     * 先拒绝白名单外的值（不碰文件），再写临时文件、mv 替换、读回必须等于 [v]。
     * [io] 由 RootShell 接到真实 shell；单测注入内存实现。
     */
    fun setMode(v: String, io: Io): Result {
        if (!isAllowed(v)) return Result.Rejected(v)
        if (!io.writeTemp("$v\n")) return Result.WriteFailed("tmp")
        if (!io.commit()) return Result.WriteFailed("mv")
        // 读不到(命令失败/会话瞬断)与"读到的值不对"是两回事: 前者不代表写入失败。
        val raw = io.read() ?: return Result.ReadFailed("readback")
        val actual = normalize(raw)
        if (actual != v) return Result.ReadbackMismatch(v, actual)
        return Result.Ok
    }

    fun userMessage(result: Result): String? = when (result) {
        is Result.Ok -> null
        is Result.Rejected -> "不支持的模式，未写入"
        is Result.WriteFailed ->
            if (result.stage == "overlay") "写入设置失败，请检查 Root 权限"
            else "写入 mode.txt 失败，已恢复开关"
        is Result.ReadbackMismatch -> "mode.txt 读回不一致，已恢复开关"
        is Result.ReadFailed -> "mode.txt 已写入，但读回失败（可能是 su 会话中断）"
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

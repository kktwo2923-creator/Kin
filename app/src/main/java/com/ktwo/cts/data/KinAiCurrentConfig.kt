package com.ktwo.cts.data

import com.ktwo.cts.root.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The current-config card is local and read-only. A mode file is not a daemon acknowledgement. */
internal object KinAiCurrentConfig {
    data class Reading(
        val modeLabel: String,
        val modeNote: String,
        val applied: SmartTuningValues?,
        val configured: SmartTuningValues?,
        val weight: Int?,
        val ready: Boolean,
        val effectiveContext: String,
    )

    private val manual = setOf("balance", "powersave", "performance", "fast")
    private val knownFsm = setOf("DEEP_IDLE", "LIGHT_IDLE", "MODERATE", "HEAVY", "SUSTAINED", "GAMING")

    private fun label(mode: String) = Mode.fromKey(mode).label + "档"

    private fun applied(fields: Map<String, String>): SmartTuningValues? {
        if (fields["smart_tuning_protocol"] != "2") return null
        val bias = fields["battery_bias"]?.let { SmartTuningValues.biasFromText(it) } ?: return null
        val progress = fields["learn_progress"]?.toIntOrNull()?.takeIf { it in -1..1000 } ?: return null
        val rate = fields["learn_rate"]?.toIntOrNull()?.takeIf { it in 0..1000 } ?: return null
        return SmartTuningValues(bias, progress, rate)
    }

    fun matchesLoaded(values: SmartTuningValues, frame: String): Boolean =
        applied(KinAiTuning.statusFields(frame)) == values

    fun resolve(raw: String, selected: String?, frame: String, alive: Boolean?, module: String?,
                now: Long): Reading {
        val requested = selected?.let(ModeFile::normalize)?.takeIf(ModeFile.ALLOWED::contains)
        val configured = runCatching {
            if (raw.isBlank()) null else SmartTuningValues.fromConfig(raw)
        }.getOrNull()
        val fields = KinAiTuning.statusFields(frame)
        val stamp = fields["timestamp"]?.toLongOrNull()
        val recent = stamp != null && stamp in (now - 30)..(now + 2)
        val mode = fields["resolved"]
        val phase = fields["takeover_phase"]
        val fsm = fields["fsm"]
        // The smart writer publishes 'resolved=fsm' for both branches. SMART is whole-profile mode.
        val smart = alive == true && recent && mode == "fsm" &&
            phase == "active" && fields["takeover_owner"] == "fsm"
        val activeManual = alive == true && recent && mode in manual && phase == "inactive"
        val applied = if (smart) applied(fields) else null
        val ready = requested == "auto" && smart && KinAiFreshness.current(frame, now) && SmartTuningValues.supported(module) &&
            applied != null && applied == configured
        val weight = if (applied == null) null else fields["learning_weight"]?.toIntOrNull()?.takeIf { it in 0..1000 }
        val selection = requested?.let { "配置请求：${label(it)}。" }.orEmpty()
        val title: String
        val note: String
        when {
            alive != true -> {
                title = if (alive == false) "守护未确认在运行" else "无法确认运行模式"
                note = selection + "未把配置档当成运行档。"
            }
            smart -> {
                val rom = fields["resolved_policy"] == "rom_managed"
                title = when {
                    fsm == "SMART" -> "智能整档"
                    rom -> "智能调频 · 系统接管"
                    fsm in knownFsm -> "智能调频 · 六状态"
                    else -> "智能档"
                }
                note = when {
                    ready -> "显示守护当前已加载的参数。"
                    requested != "auto" -> selection + "守护仍报告智能档，暂不提交调节。"
                    applied != null && configured != null && applied != configured -> "已保存配置与守护读数不同，等待热重载。"
                    !SmartTuningValues.supported(module) || applied == null -> "模块未提供完整参数回读，需使用配套新版模块。"
                    else -> "当前未取得亮屏智能状态，不能提交调节。"
                }
            }
            activeManual -> {
                title = "${label(requireNotNull(mode))} · 非智能档"
                note = if (mode != requested) selection + "以上以守护状态为准，智能参数未接管。" else "守护已报告此档；智能参数未接管。"
            }
            else -> {
                title = "运行模式未确认"
                note = selection + if (requested == "auto") "等待守护发布有效智能状态。" else "尚无足够的新鲜运行状态。"
            }
        }
        return Reading(title, note, applied, configured, weight, ready,
            if (smart && fsm == "SMART") "whole" else if (smart && fsm in knownFsm) "fsm" else "unknown")
    }

    /** Runs on page resume or explicit refresh. Reuses Root prepared by the rest of Kin. */
    suspend fun read(): Reading = withContext(Dispatchers.IO) {
        val live = RootShell.readAutoStatusSnapshot()
        val selected = live.mode ?: RootShell.readModeFile()
        val config = KinSettings.merged()
        val prop = RootShell.readInstalledKinModuleProp()
        resolve(config, selected, live.raw, live.alive, prop, System.currentTimeMillis() / 1000)
    }
}

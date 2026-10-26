package com.ktwo.cts.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ktwo.cts.data.AutoModeCfg
import com.ktwo.cts.data.Prefs
import com.ktwo.cts.data.SmartModeSwitch
import com.ktwo.cts.root.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 智能档(自动模式)设置 ViewModel。
 *  - editing 是内存编辑副本,改旋钮只动它;点"保存"才读-改-写回 config.json(触发 daemon inotify 热重载)。
 *  - 总开关(smartEnabled):开智能先把 AutoMode.enable 落盘并读回 true，才写 mode.txt=auto；
 *    关智能回到开智能前记下的四档（无快照才是 balance）。不把 auto 写进 perapp `*`。
 *  - 与 CpuControlVm 一致:写盘后备份到私有目录,供 BootReceiver 开机恢复。
 */
class AutoModeVm(app: Application) : AndroidViewModel(app) {

    private val _cfg = MutableStateFlow(AutoModeCfg.EMPTY)

    private val _editing = MutableStateFlow(AutoModeCfg.EMPTY)
    val editing: StateFlow<AutoModeCfg> = _editing.asStateFlow()

    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /** 全局模式当前是否为 auto(智能档已生效)。 */
    private val _smartEnabled = MutableStateFlow(false)
    val smartEnabled: StateFlow<Boolean> = _smartEnabled.asStateFlow()

    private val _saveResult = MutableStateFlow<Boolean?>(null)
    val saveResult: StateFlow<Boolean?> = _saveResult.asStateFlow()

    /** 智能开关写入/读回失败时的提示。成功不发消息，开关本身就是反馈。 */
    private val _switchMessage = MutableStateFlow<String?>(null)
    val switchMessage: StateFlow<String?> = _switchMessage.asStateFlow()

    private val switching = AtomicBoolean(false)

    /**
     * 关智能要回到的四档 key（powersave/balance/performance/fast）。
     * null = 还没有「进智能前」快照，关闭时才用均衡。
     */
    private val _restoreModeKey = MutableStateFlow<String?>(null)
    val restoreModeKey: StateFlow<String?> = _restoreModeKey.asStateFlow()

    /** editing 与已保存的 cfg 是否有差异(供"保存"按钮高亮/启用)。 */
    private val _dirty = MutableStateFlow(false)
    val dirty: StateFlow<Boolean> = _dirty.asStateFlow()

    init { reload() }

    fun reload() {
        viewModelScope.launch {
            _loading.value = true
            try {
                val raw = withContext(Dispatchers.IO) { com.ktwo.cts.data.KinSettings.merged() }
                val parsed = AutoModeCfg.parse(raw)
                _cfg.value = parsed
                _editing.value = parsed
                _dirty.value = false
                // 开关只认 mode.txt。读不到时保留当前显示，避免 root 抖动把开着的开关打成关。
                syncSmartFromModeFile()
            } catch (_: Throwable) {
                _cfg.value = AutoModeCfg.EMPTY
                _editing.value = AutoModeCfg.EMPTY
            } finally {
                _loading.value = false
            }
        }
    }

    /** 修改某个旋钮(仅改内存副本,标记 dirty)。 */
    fun update(f: (AutoModeCfg) -> AutoModeCfg) {
        val next = f(_editing.value)
        _editing.value = next
        _dirty.value = next != _cfg.value
    }

    /** 把当前编辑保存进覆盖层(settings.json),保留其它字段;成功后 reload。返回结果经 saveResult 发布。 */
    fun save() {
        viewModelScope.launch {
            val ok = runCatching {
                // 智能调度设置属覆盖层 → 读改写整体在 updateOverlay 锁内完成, config.json 不动。
                val editing = _editing.value
                val written = com.ktwo.cts.data.KinSettings.updateOverlay(getApplication()) { raw ->
                    editing.mergeInto(raw)
                }
                if (written) reload()
                written
            }.getOrDefault(false)
            _saveResult.value = ok
        }
    }

    /**
     * 回到本页时重读 mode.txt，让外部改过的文件把开关拨回去。
     * 写入进行中不打断；读不到文件则保持原开关。
     */
    fun refreshSmartFromModeFile() {
        if (switching.get()) return
        viewModelScope.launch {
            if (switching.get()) return@launch
            syncSmartFromModeFile()
        }
    }

    private suspend fun syncSmartFromModeFile() {
        _restoreModeKey.value = Prefs.preSmartMode(getApplication())
        val probed = withContext(Dispatchers.IO) { RootShell.probeSmartOn() } ?: return
        _smartEnabled.value = probed
        Prefs.setSmartEnabled(getApplication(), probed)
    }

    /**
     * 总开关。开：先记下当前非 auto 的 mode.txt，再写 AutoMode.enable=true 并读回，
     * 两步都成功才写 mode.txt=auto。关：写回快照四档，没有快照才写 balance。
     * 不把 auto 写进 perapp `*`。任一步失败开关留在原状态，并由 switchMessage 提示。
     */
    fun setSmartEnabled(on: Boolean) {
        if (!switching.compareAndSet(false, true)) return
        val previous = _smartEnabled.value
        viewModelScope.launch {
            try {
                val outcome = runCatching {
                    val gate = SmartModeSwitch(switchIo())
                    if (on) gate.enable() else gate.disable()
                }.getOrElse {
                    SmartModeSwitch.SwitchOutcome(
                        ok = false,
                        message = "写入失败，已恢复开关",
                        smartOn = false,
                    )
                }
                _restoreModeKey.value = Prefs.preSmartMode(getApplication())
                if (outcome.ok) {
                    _smartEnabled.value = on
                    Prefs.setSmartEnabled(getApplication<Application>(), on)
                    // 记录首次开启时间(智能策略问卷「运行满一天再提示」判据), 只记第一次。
                    if (on && Prefs.smartEnabledSince(getApplication()) == 0L) {
                        Prefs.setSmartEnabledSince(getApplication(), System.currentTimeMillis())
                    }
                    reload()
                } else {
                    _smartEnabled.value = previous
                    _switchMessage.value = outcome.message
                    // enable 已落盘但 mode 没切成 auto：内存副本跟上，避免下次保存把 enable 写回 false。
                    if (outcome.overlayWritten) {
                        val fixed = _editing.value.copy(enable = true)
                        _editing.value = fixed
                        _cfg.value = fixed
                        _dirty.value = false
                    }
                }
            } finally {
                switching.set(false)
            }
        }
    }

    private fun switchIo() = object : SmartModeSwitch.Io {
        override suspend fun readMode() =
            withContext(Dispatchers.IO) { RootShell.readModeFile() }

        override suspend fun writeMode(mode: String) =
            withContext(Dispatchers.IO) { RootShell.setMode(mode) }

        override suspend fun writeEnableTrue(): Boolean {
            val editing = _editing.value.copy(enable = true)
            return com.ktwo.cts.data.KinSettings.updateOverlay(getApplication()) { raw ->
                editing.mergeInto(raw)
            }
        }

        override suspend fun readEnable() = withContext(Dispatchers.IO) {
            com.ktwo.cts.data.SmartModeEnable.parse(RootShell.readSettingsRaw())
        }

        override suspend fun readSnapshot() = Prefs.preSmartMode(getApplication())

        override suspend fun writeSnapshot(mode: String) {
            Prefs.setPreSmartMode(getApplication(), mode)
        }

        override suspend fun runPowercfg(mode: String) {
            // 脚本失败只记日志，不决定开关。必须写在 setMode 之前，
            // 避免旧脚本在读回校验之后把 mode.txt 再盖掉。
            withContext(Dispatchers.IO) { RootShell.runPowercfgBestEffort(mode) }
        }

        override suspend fun readStar() =
            withContext(Dispatchers.IO) { RootShell.readGlobalMode() }

        override suspend fun writeStarFour(mode: String) {
            withContext(Dispatchers.IO) { RootShell.setGlobalMode(mode) }
        }
    }

    fun clearSaveResult() { _saveResult.value = null }
    fun clearSwitchMessage() { _switchMessage.value = null }
}

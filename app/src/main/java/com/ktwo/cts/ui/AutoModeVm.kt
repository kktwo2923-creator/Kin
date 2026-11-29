package com.ktwo.cts.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ktwo.cts.data.AutoModeCfg
import com.ktwo.cts.data.ModeFile
import com.ktwo.cts.data.Prefs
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
 *  - 总开关(smartEnabled)即时切换全局模式 auto<->balance,并把当前设置一并落盘。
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
     * 上次 reload 是否真的读到了 config。false 时 _editing 只是默认值,
     * 绝不能拿它 mergeInto 回盘 —— 那会把用户调过的 learn_rate/温度阈值等全部改写成默认值。
     */
    @Volatile private var loaded = false

    /** editing 与已保存的 cfg 是否有差异(供"保存"按钮高亮/启用)。 */
    private val _dirty = MutableStateFlow(false)
    val dirty: StateFlow<Boolean> = _dirty.asStateFlow()

    init { reload() }

    fun reload() {
        viewModelScope.launch {
            _loading.value = true
            try {
                val raw = withContext(Dispatchers.IO) { com.ktwo.cts.data.KinSettings.merged() }
                // 空串不是"配置为空", 而是"没读到"(无 root / 模块未装)。AutoModeCfg.parse("") 会
                // 安静地返回 EMPTY, 若把它当成功, 保存时就会拿一整套默认值去盖覆盖层。
                if (raw.isBlank()) { loaded = false; return@launch }
                val parsed = AutoModeCfg.parse(raw)
                _cfg.value = parsed
                _editing.value = parsed
                _dirty.value = false
                loaded = true
            } catch (_: Throwable) {
                // 读盘失败: 不清空副本(保留上次成功读到的值), 只标记"未加载"以阻止写回默认值。
                loaded = false
            } finally {
                _loading.value = false
            }
            // 开关同步放到 try 之外: Prefs(DataStore)写失败不该被当成"配置没读到",
            // 否则用户明明读到了配置, 保存却被拒绝且没有任何提示。
            if (loaded) runCatching { syncSmartFromModeFile() }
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
            // 读不到现有配置时不能写: mergeInto 会把 AutoMode 段的所有键都写成当前(默认)值。
            if (!loaded) {
                _saveResult.value = false
                return@launch
            }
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
        val probed = withContext(Dispatchers.IO) { RootShell.probeSmartOn() } ?: return
        _smartEnabled.value = probed
        Prefs.setSmartEnabled(getApplication(), probed)
    }

    /**
     * 总开关:开 = 全局切到智能档(auto);关 = 切回均衡(balance)。
     * 开启时先把当前设置落盘(确保 AutoMode 块存在且 enable=true),再写 mode.txt。
     * 写入或读回失败时开关留在原状态，并由 switchMessage 提示。
     */
    fun setSmartEnabled(on: Boolean) {
        if (!switching.compareAndSet(false, true)) return
        // 开启要先把当前设置落盘(含 enable=true); 读不到现有配置时这么做等于把整段写成默认值。
        if (on && !loaded) {
            switching.set(false)
            _switchMessage.value = "读取不到当前配置,请检查 Root 权限后重试"
            return
        }
        val previous = _smartEnabled.value
        viewModelScope.launch {
            try {
                val result = runCatching {
                    if (on) {
                        // 落盘当前设置(强制 enable=true),保证 auto 真正接管。写覆盖层 settings.json。
                        // 必须看返回值: 写失败还继续写 mode.txt=auto, 会得到"开关显示已开、守护按
                        // balance 跑"的假成功(enable 仍是 false), 实时数据永远停在上一帧。
                        val editing = _editing.value.copy(enable = true)
                        val overlayOk = com.ktwo.cts.data.KinSettings.updateOverlay(getApplication()) { raw ->
                            editing.mergeInto(raw)
                        }
                        if (!overlayOk) return@runCatching ModeFile.Result.WriteFailed("overlay")
                    }
                    val target = if (on) "auto" else "balance"
                    withContext(Dispatchers.IO) {
                        // powercfg.sh 可继续调用，失败只记日志，不决定开关。写在 setMode 之前，
                        // 避免旧脚本在读回校验之后把 mode.txt 再盖掉。
                        RootShell.runPowercfgBestEffort(target)
                        // 顺序与通知栏/快切/日志页一致: 先写 perapp 的 "*", 再写 mode.txt。
                        // 反过来会让 perapp 比 mode.txt 新, 守护的"谁最后写"裁决会倒向 perapp。
                        val prevGlobal = RootShell.readGlobalMode()
                        val wroteGlobal = RootShell.setGlobalMode(target)    // 持久化全局默认
                        val written = RootShell.setMode(target)
                        // mode.txt 没写成时必须把 "*" 回滚: 否则 perapp 比 mode.txt 新, 守护的
                        // "谁最后写"裁决会跟 perapp 走 —— 界面显示开关已回滚, 守护实际在跑新档。
                        if (wroteGlobal && written !is ModeFile.Result.Ok &&
                            written !is ModeFile.Result.ReadFailed) {
                            RootShell.setGlobalMode(prevGlobal)
                        }
                        written
                    }
                }.getOrElse { ModeFile.Result.WriteFailed("exception") }
                // ReadFailed: mv 已提交、只是读回命令失败(常见于 su 会话瞬断)。文件确实换了,
                // 当成失败会让开关回滚、而守护已按新档跑 —— 界面与守护长期不一致。
                if (result is ModeFile.Result.Ok || result is ModeFile.Result.ReadFailed) {
                    _smartEnabled.value = on
                    Prefs.setSmartEnabled(getApplication<Application>(), on)
                    // 记录首次开启时间(智能策略问卷「运行满一天再提示」判据), 只记第一次。
                    if (on && Prefs.smartEnabledSince(getApplication()) == 0L) {
                        Prefs.setSmartEnabledSince(getApplication(), System.currentTimeMillis())
                    }
                    reload()
                } else {
                    _smartEnabled.value = previous
                    _switchMessage.value = ModeFile.userMessage(result)
                }
            } finally {
                switching.set(false)
            }
        }
    }

    fun clearSaveResult() { _saveResult.value = null }
    fun clearSwitchMessage() { _switchMessage.value = null }
}

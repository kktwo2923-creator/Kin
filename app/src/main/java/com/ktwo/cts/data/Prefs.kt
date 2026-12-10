package com.ktwo.cts.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "cts_prefs")

// App 画像与全局模式已迁移到 perapp_powermode.txt;DataStore 只存本地设置。
object Prefs {
    private val ENABLED_KEY      = booleanPreferencesKey("service_enabled")
    private val POLL_MS_KEY      = intPreferencesKey("poll_ms")
    private val THEME_KEY        = stringPreferencesKey("theme_mode")
    private val WALLPAPER_KEY    = stringPreferencesKey("wallpaper_uri")
    private val NOTIFY_KEY       = booleanPreferencesKey("notify_enabled")

    // 智能调度(auto)是否开启。【底栏 tab 集的唯一可信来源】——
    // 由 App 开关时写入 + 启动时从 root 探测一次同步。不在 UI 热路径里反复读 root shell:
    // shell 偶发失败会让判定在 true/false 间抖动, 导致 tab 集乱切、页面被弹回。
    // 返回 null = 尚未写入(启动探测前), 此时调用方不应据此跳转。
    private val SMART_KEY = booleanPreferencesKey("smart_enabled")
    fun smartEnabledFlow(ctx: Context): Flow<Boolean?> =
        ctx.dataStore.data.map { it[SMART_KEY] }
    suspend fun setSmartEnabled(ctx: Context, b: Boolean) {
        ctx.dataStore.edit { it[SMART_KEY] = b }
    }

    // 付费解锁(Pro/智能版)是否已解锁。缓存本地供 UI 秒读, 真正的来源是 License.state()==VALID:
    // App 启动 / 激活成功时由 Pro.sync() 从 License 同步写入。智能模式与「系统优化」相关功能受它门控。
    private val PRO_KEY = booleanPreferencesKey("pro_unlocked")
    fun proUnlockedFlow(ctx: Context): Flow<Boolean> =
        ctx.dataStore.data.map { it[PRO_KEY] ?: false }
    suspend fun proUnlocked(ctx: Context): Boolean =
        ctx.dataStore.data.first()[PRO_KEY] ?: false
    suspend fun setProUnlocked(ctx: Context, b: Boolean) {
        ctx.dataStore.edit { it[PRO_KEY] = b }
    }

    fun notifyEnabledFlow(ctx: Context): Flow<Boolean> =
        ctx.dataStore.data.map { it[NOTIFY_KEY] ?: false }
    suspend fun notifyEnabled(ctx: Context): Boolean =
        ctx.dataStore.data.first()[NOTIFY_KEY] ?: false
    suspend fun setNotifyEnabled(ctx: Context, b: Boolean) {
        ctx.dataStore.edit { it[NOTIFY_KEY] = b }
    }

    // 日志页默认只显示 log.txt / mode.txt / topapp.txt;开启「更多日志」才显示其余文件。
    private val MORE_LOGS_KEY = booleanPreferencesKey("more_logs")
    fun moreLogsFlow(ctx: Context): Flow<Boolean> =
        ctx.dataStore.data.map { it[MORE_LOGS_KEY] ?: false }
    suspend fun setMoreLogs(ctx: Context, b: Boolean) {
        ctx.dataStore.edit { it[MORE_LOGS_KEY] = b }
    }

    // SukiSU-Ultra 同款外观开关: 悬浮底栏 / 液态玻璃(悬浮底栏的玻璃效果)
    private val ENABLE_FLOATING_BAR_KEY      = booleanPreferencesKey("enable_floating_bottom_bar")
    private val ENABLE_FLOATING_BAR_BLUR_KEY = booleanPreferencesKey("enable_floating_bottom_bar_blur")

    fun enableFloatingBottomBarFlow(ctx: Context): Flow<Boolean> =
        ctx.dataStore.data.map { it[ENABLE_FLOATING_BAR_KEY] ?: true }
    suspend fun setEnableFloatingBottomBar(ctx: Context, b: Boolean) {
        ctx.dataStore.edit { it[ENABLE_FLOATING_BAR_KEY] = b }
    }

    fun enableFloatingBottomBarBlurFlow(ctx: Context): Flow<Boolean> =
        ctx.dataStore.data.map { it[ENABLE_FLOATING_BAR_BLUR_KEY] ?: true }
    suspend fun setEnableFloatingBottomBarBlur(ctx: Context, b: Boolean) {
        ctx.dataStore.edit { it[ENABLE_FLOATING_BAR_BLUR_KEY] = b }
    }

    // 界面风格：液态玻璃 / Miuix / COUI。旧 Metric 只在读取时兼容。
    private val UI_STYLE_KEY = stringPreferencesKey("ui_style")
    fun uiStyleFlow(ctx: Context): Flow<String> =
        appearanceFlow(ctx).map { it.style }.distinctUntilChanged()
    suspend fun setUiStyle(ctx: Context, k: String) = KinThemePrefs.setStyle(ctx.dataStore, UI_STYLE_KEY, k)

    private val VISUAL_THEME_KEY = stringPreferencesKey("visual_theme")
    fun visualThemeFlow(ctx: Context): Flow<String> =
        ctx.dataStore.data.map { it[VISUAL_THEME_KEY] ?: "snow" }
    suspend fun setVisualTheme(ctx: Context, key: String) {
        ctx.dataStore.edit { it[VISUAL_THEME_KEY] = if (key == "snow") "snow" else "default" }
    }

    internal fun uiLanguageKeyFlow(ctx: Context): Flow<String?> = UiLanguagePreference.observe(ctx.dataStore)
    internal suspend fun setUiLanguageKey(ctx: Context, key: String) = UiLanguagePreference.save(ctx.dataStore, key)

    fun themeModeFlow(ctx: Context): Flow<String> =
        ctx.dataStore.data.map { it[THEME_KEY] ?: "system" }
    suspend fun setThemeMode(ctx: Context, mode: String) {
        ctx.dataStore.edit { it[THEME_KEY] = mode }
    }

    fun wallpaperUriFlow(ctx: Context): Flow<String> =
        ctx.dataStore.data.map { it[WALLPAPER_KEY] ?: "" }
    suspend fun setWallpaperUri(ctx: Context, uri: String) {
        ctx.dataStore.edit { it[WALLPAPER_KEY] = uri }
    }

    fun appearanceFlow(context: Context): Flow<KinAppearance> = KinThemePrefs.observe(
        context.dataStore, UI_STYLE_KEY, THEME_KEY, VISUAL_THEME_KEY, WALLPAPER_KEY,
        ENABLE_FLOATING_BAR_KEY, ENABLE_FLOATING_BAR_BLUR_KEY,
    )

    suspend fun setThemeMonet(context: Context, enabled: Boolean) =
        KinThemePrefs.setMonet(context.dataStore, enabled)

    suspend fun setThemeSeed(context: Context, seed: ThemeSeed) =
        KinThemePrefs.setSeed(context.dataStore, seed)

    suspend fun setThemePalette(context: Context, palette: ThemePalette) =
        KinThemePrefs.setPalette(context.dataStore, palette)

    suspend fun setMiuixNavigation(context: Context, navigation: ThemeNavigation) =
        KinThemePrefs.setNavigation(context.dataStore, navigation)

    suspend fun setThemeNavigation(context: Context, styleKey: String, navigation: ThemeNavigation) =
        KinThemePrefs.setNavigation(context.dataStore, styleKey, navigation)

    suspend fun setThemeGlassCards(context: Context, styleKey: String, enabled: Boolean) =
        KinThemePrefs.setGlassCards(context.dataStore, styleKey, enabled)

    suspend fun setThemeAccent(context: Context, accent: String) =
        KinThemePrefs.setAccent(context.dataStore, accent)

    suspend fun setThemeCustomColor(context: Context, argb: Int) =
        KinThemePrefs.setCustomColor(context.dataStore, argb)

    suspend fun setThemeAmoled(context: Context, enabled: Boolean) =
        KinThemePrefs.setAmoled(context.dataStore, enabled)

    suspend fun setThemeAmbientGlow(context: Context, enabled: Boolean) =
        KinThemePrefs.setAmbientGlow(context.dataStore, enabled)

    suspend fun setThemeCardAlpha(context: Context, styleKey: String, percent: Int) =
        KinThemePrefs.setCardAlpha(context.dataStore, styleKey, percent)

    suspend fun resetThemeColors(context: Context) =
        KinThemePrefs.resetColors(context.dataStore)

    suspend fun setMiuixWallpaper(context: Context, enabled: Boolean) =
        KinThemePrefs.setWallpaper(context.dataStore, enabled)

    fun enabledFlow(ctx: Context): Flow<Boolean> =
        ctx.dataStore.data.map { it[ENABLED_KEY] ?: true }
    suspend fun enabled(ctx: Context): Boolean =
        ctx.dataStore.data.first()[ENABLED_KEY] ?: true
    suspend fun setEnabled(ctx: Context, b: Boolean) {
        ctx.dataStore.edit { it[ENABLED_KEY] = b }
    }

    suspend fun pollMs(ctx: Context): Int =
        ctx.dataStore.data.first()[POLL_MS_KEY] ?: 2000
    suspend fun setPollMs(ctx: Context, ms: Int) {
        ctx.dataStore.edit { it[POLL_MS_KEY] = ms }
    }

    // 开机自启动:默认开。控制 BootReceiver 是否在开机后拉起常驻服务。
    private val AUTOSTART_KEY = booleanPreferencesKey("autostart")
    fun autostartFlow(ctx: Context): Flow<Boolean> =
        ctx.dataStore.data.map { it[AUTOSTART_KEY] ?: true }
    suspend fun autostart(ctx: Context): Boolean =
        ctx.dataStore.data.first()[AUTOSTART_KEY] ?: true
    suspend fun setAutostart(ctx: Context, b: Boolean) {
        ctx.dataStore.edit { it[AUTOSTART_KEY] = b }
    }

    // ── 悬浮窗管理器: 独立监视器各自开关、落点与共用字号(仿 Metric)──
    // 沿用已有存储键, 避免升级时重置独立悬浮窗的字号。
    private val OVERLAY_TEXT_SIZE_KEY = intPreferencesKey("monitor_text_size")
    suspend fun overlayTextSize(ctx: Context): Int =
        ctx.dataStore.data.first()[OVERLAY_TEXT_SIZE_KEY] ?: 12

    // key 动态生成 ovl_{id}_enabled / ovl_{id}_x / ovl_{id}_y。默认关、落点 MIN_VALUE(用错开默认)。
    private fun ovlEnabledKey(t: OverlayType) = booleanPreferencesKey("ovl_${t.id}_enabled")
    private fun ovlXKey(t: OverlayType) = intPreferencesKey("ovl_${t.id}_x")
    private fun ovlYKey(t: OverlayType) = intPreferencesKey("ovl_${t.id}_y")

    fun ovlEnabledFlow(ctx: Context, t: OverlayType): Flow<Boolean> =
        ctx.dataStore.data.map { it[ovlEnabledKey(t)] ?: false }
    suspend fun setOvlEnabled(ctx: Context, t: OverlayType, b: Boolean) {
        ctx.dataStore.edit { it[ovlEnabledKey(t)] = b }
    }
    /** 一次读出所有已开启的监视器(服务恢复 / 开机同步用)。 */
    suspend fun enabledOverlayTypes(ctx: Context): Set<OverlayType> {
        val p = ctx.dataStore.data.first()
        return OverlayType.entries.filter { p[ovlEnabledKey(it)] == true }.toSet()
    }
    suspend fun ovlPos(ctx: Context, t: OverlayType): Pair<Int, Int> {
        val p = ctx.dataStore.data.first()
        return (p[ovlXKey(t)] ?: Int.MIN_VALUE) to (p[ovlYKey(t)] ?: Int.MIN_VALUE)
    }
    suspend fun setOvlPos(ctx: Context, t: OverlayType, x: Int, y: Int) {
        ctx.dataStore.edit { it[ovlXKey(t)] = x; it[ovlYKey(t)] = y }
    }

    // 用户是否要求开启无障碍前台推送(root 授权): 开机由 BootReceiver 重新断言, 防 ROM 重启掉权限
    private val A11Y_WANTED_KEY = booleanPreferencesKey("a11y_wanted")
    suspend fun a11yWanted(ctx: Context): Boolean =
        ctx.dataStore.data.first()[A11Y_WANTED_KEY] ?: false
    suspend fun setA11yWanted(ctx: Context, b: Boolean) {
        ctx.dataStore.edit { it[A11Y_WANTED_KEY] = b }
    }

    // 刷新率手动档:0=自动(系统决定), 60/90/120=锁定该刷新率。开机由 BootReceiver 重应用。
    private val REFRESH_RATE_KEY = intPreferencesKey("refresh_rate_hz")
    fun refreshRateFlow(ctx: Context): Flow<Int> =
        ctx.dataStore.data.map { it[REFRESH_RATE_KEY] ?: 0 }
    suspend fun refreshRate(ctx: Context): Int =
        ctx.dataStore.data.first()[REFRESH_RATE_KEY] ?: 0
    suspend fun setRefreshRate(ctx: Context, hz: Int) {
        ctx.dataStore.edit { it[REFRESH_RATE_KEY] = hz }
    }

    // 电芯数:默认 1(单芯, voltage_now 即整包电压, 功率不翻倍)。双芯串联机型在「记录」首开矫正
    // 或「设置 → 重新矫正电池」里改为 2,届时 computeWatt 按整包电压判定是否 ×2。
    private val CELL_COUNT_KEY = intPreferencesKey("cell_count")
    // 归一化到 1..4: 0/负数会让"按电芯数换算"的使用方算出无意义结果(历史上这里没有校验)。
    private fun cellCountOf(v: Int?) = (v ?: 1).coerceIn(1, 4)
    fun cellCountFlow(ctx: Context): Flow<Int> =
        ctx.dataStore.data.map { cellCountOf(it[CELL_COUNT_KEY]) }
    suspend fun cellCount(ctx: Context): Int =
        cellCountOf(ctx.dataStore.data.first()[CELL_COUNT_KEY])
    suspend fun setCellCount(ctx: Context, n: Int) {
        ctx.dataStore.edit { it[CELL_COUNT_KEY] = n.coerceIn(1, 4) }
    }

    // 电芯矫正标记:「记录」页首开时若为 false 则弹一次矫正对话框(确认单/双电芯)。选后置 true 不再打扰。
    private val CELL_CALIBRATED_KEY = booleanPreferencesKey("cell_calibrated")
    fun cellCalibratedFlow(ctx: Context): Flow<Boolean> =
        ctx.dataStore.data.map { it[CELL_CALIBRATED_KEY] ?: false }
    suspend fun setCellCalibrated(ctx: Context, b: Boolean) {
        ctx.dataStore.edit { it[CELL_CALIBRATED_KEY] = b }
    }
    // 一次性矫正提交:同时写电芯数 + 置矫正完成(避免两次 edit)。
    suspend fun commitCellCalibration(ctx: Context, cells: Int) {
        ctx.dataStore.edit {
            it[CELL_COUNT_KEY] = cells.coerceIn(1, 4)
            it[CELL_CALIBRATED_KEY] = true
        }
    }

    // 初始化引导完成标记: 首次打开 App 先走 SetupScreen(ROOT 授权/模块检测/无障碍), 完成后置 true。
    private val SETUP_DONE_KEY = booleanPreferencesKey("setup_done")
    fun setupDoneFlow(ctx: Context): Flow<Boolean> =
        ctx.dataStore.data.map { it[SETUP_DONE_KEY] ?: false }
    suspend fun setSetupDone(ctx: Context, b: Boolean) {
        ctx.dataStore.edit { it[SETUP_DONE_KEY] = b }
    }

    // 初始化页选的接管方式在 config.json 尚不存在(模块未刷)时先记下, 配置出现后补写。
    // -1 = 无待办, 0 = 默认接管, 1 = 第三方接管。
    private val PENDING_TAKEOVER_KEY = intPreferencesKey("pending_takeover")
    suspend fun pendingTakeover(ctx: Context): Int =
        ctx.dataStore.data.first()[PENDING_TAKEOVER_KEY] ?: -1
    suspend fun setPendingTakeover(ctx: Context, v: Int) {
        ctx.dataStore.edit { it[PENDING_TAKEOVER_KEY] = v }
    }

    // 使用文档已读标记:首次启动若为 false, AppRoot 弹一次「先看文档」提示; 无论选什么都置 true 不再打扰。
    private val DOCS_SEEN_KEY = booleanPreferencesKey("docs_seen")
    fun docsSeenFlow(ctx: Context): Flow<Boolean> =
        ctx.dataStore.data.map { it[DOCS_SEEN_KEY] ?: false }
    suspend fun setDocsSeen(ctx: Context, b: Boolean) {
        ctx.dataStore.edit { it[DOCS_SEEN_KEY] = b }
    }

    // ── 智能策略(问答调优)──
    // 最近一次问卷回答(SurveyAnswers JSON); 空 = 从未回答过(问卷提示的判定条件之一)。
    private val SMART_SURVEY_KEY = stringPreferencesKey("smart_survey_json")
    fun smartSurveyFlow(ctx: Context): Flow<String> =
        ctx.dataStore.data.map { it[SMART_SURVEY_KEY] ?: "" }
    /**
     * 保存最近一次智能问卷(评估)回答。
     * P2-19: 评估流程不应提前收口 —— 调用方须让用户走完整套问卷后再写入,
     * 不因「已答过 / 部分作答」而短路返回或拦截用户继续, 保证评估数据完整。
     */
    suspend fun setSmartSurvey(ctx: Context, json: String) {
        ctx.dataStore.edit { it[SMART_SURVEY_KEY] = json }
    }

    // 问卷历史(JSON 数组): 每完成一轮追加一条, 最多留 50 条, 超出丢最旧。
    private val SMART_SURVEY_HISTORY_KEY = stringPreferencesKey("smart_survey_history_json")
    fun smartSurveyHistoryFlow(ctx: Context): Flow<String> =
        ctx.dataStore.data.map { it[SMART_SURVEY_HISTORY_KEY] ?: "[]" }
    /** 整体写入历史(JSON 数组原文): 供从落盘副本(survey.json)恢复时用。 */
    suspend fun setSmartSurveyHistoryRaw(ctx: Context, json: String) {
        ctx.dataStore.edit { it[SMART_SURVEY_HISTORY_KEY] = json }
    }
    /**
     * 追加一条问卷(评估)历史, 上限 50 条, 超出丢最旧。
     * P2-19: 评估流程不收口 —— 不在「已答过 / 历史已满」时拦截写入, 让用户始终能完成并记录完整评估;
     * 下面的 `?: return` 仅是入参(非法 JSON)校验, 不阻断评估主流程。
     */
    suspend fun appendSmartSurveyHistory(ctx: Context, entryJson: String) {
        val entry = runCatching { org.json.JSONObject(entryJson) }.getOrNull() ?: return
        ctx.dataStore.edit { p ->
            val arr = runCatching { org.json.JSONArray(p[SMART_SURVEY_HISTORY_KEY] ?: "[]") }
                .getOrDefault(org.json.JSONArray())
            arr.put(entry)
            // 上限 50 条, 丢最旧(数组头部)。
            val out = org.json.JSONArray()
            val start = (arr.length() - 50).coerceAtLeast(0)
            for (i in start until arr.length()) out.put(arr.get(i))
            p[SMART_SURVEY_HISTORY_KEY] = out.toString()
        }
    }

    // 问卷提示「稍后再说」的截止时间(ms): 当前时间早于它时不再弹; 完成问卷后清零。
    private val SMART_SURVEY_SNOOZE_KEY = longPreferencesKey("smart_survey_snooze_ts")
    fun smartSurveySnoozeFlow(ctx: Context): Flow<Long> =
        ctx.dataStore.data.map { it[SMART_SURVEY_SNOOZE_KEY] ?: 0L }
    suspend fun setSmartSurveySnooze(ctx: Context, ts: Long) {
        ctx.dataStore.edit { it[SMART_SURVEY_SNOOZE_KEY] = ts }
    }

    // 智能调度首次开启时间(ms): 0 = 未记录。用于「运行满 24 小时后提示问卷」判据。
    private val SMART_ENABLED_SINCE_KEY = longPreferencesKey("smart_enabled_since")
    fun smartEnabledSinceFlow(ctx: Context): Flow<Long> =
        ctx.dataStore.data.map { it[SMART_ENABLED_SINCE_KEY] ?: 0L }
    suspend fun smartEnabledSince(ctx: Context): Long =
        ctx.dataStore.data.first()[SMART_ENABLED_SINCE_KEY] ?: 0L
    suspend fun setSmartEnabledSince(ctx: Context, ts: Long) {
        ctx.dataStore.edit { it[SMART_ENABLED_SINCE_KEY] = ts }
    }
}

private val BLACKLIST_KEY   = stringPreferencesKey("blacklist_json")

object PrefsExt {
    fun blacklistFlow(ctx: Context): Flow<Set<String>> =
        ctx.dataStore.data.map { p ->
            val raw = p[BLACKLIST_KEY] ?: return@map emptySet()
            runCatching {
                val arr = org.json.JSONArray(raw)
                // 逐元素容错: 之前用 arr.getString(i), 只要有一项不是字符串(手改/旧版本写坏),
                // 整张黑名单都会被 getOrDefault(emptySet()) 吞掉。
                (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotBlank() } }.toSet()
            }.getOrDefault(emptySet())
        }
    suspend fun blacklist(ctx: Context): Set<String> =
        blacklistFlow(ctx).first()
    suspend fun toggleBlacklist(ctx: Context, pkg: String) {
        ctx.dataStore.edit { p ->
            val cur = (p[BLACKLIST_KEY]?.let {
                runCatching { org.json.JSONArray(it) }.getOrNull()
            }) ?: org.json.JSONArray()
            val list = (0 until cur.length()).mapNotNull { i -> cur.optString(i).takeIf { it.isNotBlank() } }.toMutableSet()
            if (!list.add(pkg)) list.remove(pkg)
            val out = org.json.JSONArray()
            list.sorted().forEach { out.put(it) }
            p[BLACKLIST_KEY] = out.toString()
        }
    }
}

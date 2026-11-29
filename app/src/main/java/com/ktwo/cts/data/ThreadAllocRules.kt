// 线程分配(M5+) per-app 规则模型与持久化: AppOpt 式「包名{线程名通配}=核范围」规则。
// 设计要点:
//  1. 数据类 TaRule(线程名 glob 模式 → 核范围字符串), 按包名分组存放;
//  2. 持久化直接用 AppOpt applist.conf 兼容的纯文本格式(filesDir/thread_alloc_rules.conf),
//     这样导入/导出与 AppOpt 生态互通, 解析器同时就是导入器;
//  3. 注释行(#)与 USER_ 前缀行在解析时跳过(与 AppOpt WebUI 的保护约定一致), 导出时重新生成区块注释;
//  4. 内置常用预设(摘自 AppOpt 预设库), 核区间按本机 CPU 簇拓扑自适应(clusterPlan);
//  5. 全部 IO 走 Dispatchers.IO + Mutex 串行化, runCatching 兜底, 永不抛出。
package com.ktwo.cts.data

import android.content.Context
import com.ktwo.cts.root.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 一条线程分配规则。
 * thread = 线程名匹配模式(shell glob 语义: * ? [..] [!..]), 匹配 /proc/<pid>/task/<tid>/comm;
 *          空串表示「包默认兜底」(该包所有未被其它规则命中的线程), 对应 AppOpt 无花括号行。
 * cpus   = 核范围字符串, taskset/cpuset 风格: "7"、"4-6"、"0-2,7"。
 */
data class TaRule(
    val thread: String,
    val cpus: String,
)

/** 本机 CPU 簇布局(按 cpuinfo_max_freq 升序归档), 预设套用时把逻辑档位换算成实际核号。 */
data class TaClusterPlan(
    val small: List<Int>,   // 小核(最低频簇)
    val mid: List<Int>,     // 中核(次低频; 不足三簇时与大核共用)
    val big: List<Int>,     // 大核(次高频簇)
    val prime: List<Int>,   // 超大核(最高频簇)
    val all: List<Int>,     // 全部核心
    // 真实频率簇(按 cpuinfo_max_freq 升序, 低→高), 去重后每个只出现一次。
    // 用于「本机核心」展示与选核对话框: 2 簇设备只显示 2 组, 不再造重复的小/中/大/超大。
    val tiers: List<List<Int>> = listOf(small, mid, big, prime).distinct(),
) {
    /** 除超大核以外的核(游戏模板的默认兜底常用)。 */
    val nonPrime: List<Int>
        get() = all.filter { it !in prime }.ifEmpty { all }

    /**
     * 真实簇 → 展示标签对: 按簇数给中文名。
     *  2 簇: 小核/大核; 3 簇: 小核/中核/大核; 4 簇: 小核/中核/大核/超大核; 其它: 簇N。
     */
    fun tierLabels(): List<Pair<String, List<Int>>> {
        val t = tiers.filter { it.isNotEmpty() }
        val names = when (t.size) {
            1 -> listOf("全部核心")
            2 -> listOf("小核", "大核")
            3 -> listOf("小核", "中核", "大核")
            4 -> listOf("小核", "中核", "大核", "超大核")
            else -> t.indices.map { "簇${it + 1}" }
        }
        return t.mapIndexed { i, cpus -> names[i] to cpus }
    }
}

/** 内置预设: 一键生成一套规则(核区间按 TaClusterPlan 自适应)。摘自 AppOpt 预设库代表条目。 */
data class TaPreset(
    val id: String,
    val name: String,
    val desc: String,
    val game: Boolean,                                          // 展示「游戏/应用」标签用
    val shortDesc: String = "",                                 // 一行简述(UI 列表用, 空则回退 desc 首句)
    val build: (pkg: String, plan: TaClusterPlan) -> List<TaRule>,
) {
    /** UI 一行简述: 优先 shortDesc, 否则取 desc 冒号/句号前首句。 */
    val brief: String
        get() = shortDesc.ifBlank { desc.substringBefore(":").substringBefore("。").take(24) }
}

/**
 * 规则的解析/序列化/匹配工具 + 预设库(纯函数, 无状态)。
 * 文本格式与 AppOpt applist.conf 兼容:
 *   # 注释行
 *   com.example.app{Thread-*}=0-3      ← 线程级规则
 *   com.example.app=0-2                ← 包默认兜底
 *   com.example.app:push=0-1           ← 子进程规则(完整进程名作为独立键)
 */
object ThreadAllocRules {

    /** 包名/进程名合法形态: 字母开头 + [字母数字._], 可带一个 :子进程 后缀。 */
    // 允许连字符 '-': 厂商 HAL 进程名(如 vendor.qti.hardware.display.composer-service)常带 '-'。
    private val PKG_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9._-]*(:[a-zA-Z0-9._-]+)?$")

    /** 游戏规则识别关键词(与 AppOpt WebUI identifyRuleType 同步)。 */
    private val GAME_KEYS = listOf("UnityMain", "Unity[!M]", "Job.Worker", "GameThread", "TaskGraphNP")

    /** comm 上限 16 字节(含结尾符), 模式串按 AppOpt 约定限制在 31 字符内。 */
    private const val MAX_THREAD_LEN = 31

    /** 该包的规则集是否像游戏规则(任一模式串含游戏引擎关键词)。 */
    fun isGameRules(rules: List<TaRule>): Boolean =
        rules.any { r -> GAME_KEYS.any { r.thread.contains(it) } }

    /**
     * 解析 AppOpt 格式文本 → 包名(含 :子进程) → 规则列表。
     * 跳过空行、# 注释、USER_ 全局变量行; 核范围非法(解析不出任何核号)的行丢弃;
     * 每包规范化为「线程规则在前(同模式后者覆盖前者) + 至多一条默认兜底在最后」。
     */
    fun parse(text: String): LinkedHashMap<String, List<TaRule>> {
        val grouped = LinkedHashMap<String, MutableList<TaRule>>()
        text.lineSequence().forEach { raw ->
            var line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("USER_")) return@forEach
            // 行内注释要剥掉再切分: AppOpt 导出常见 `pkg{thread}=0-3  # 游戏渲染`,
            // 不剥时右侧变成 "0-3  # 游戏渲染" → parseCpuList 解析失败 → 整条规则静默丢弃。
            // 与 ThreadPrioRules.parse 保持同一套行为。
            // 只有 '#' 前面是空白才当行内注释: `pkg{Thread#1}=0-3` 里 '#' 属于线程名,
            // 无条件切会把这类规则截断成非法行而整条丢弃。
            val hash = line.indexOf('#')
            if (hash >= 0 && (hash == 0 || line[hash - 1].isWhitespace()))
                line = line.substring(0, hash).trim()
            if (line.isEmpty()) return@forEach
            // 左侧可能是 `pkg{thread}`: 线程名里带 '=' 时(如 "UnityMain=Render")用 lastIndexOf
            // 会把左半截断。有 '}' 就从 '}' 之后找第一个 '=', 没有才退回最后一个。
            val braceEnd = line.lastIndexOf('}')
            val eq = if (braceEnd >= 0) line.indexOf('=', braceEnd + 1) else line.lastIndexOf('=')
            if (eq <= 0 || eq == line.length - 1) return@forEach
            val left = line.substring(0, eq).trim()
            val cpus = line.substring(eq + 1).trim()
            if (ThreadAllocator.parseCpuList(cpus).isEmpty()) return@forEach

            val brace = left.indexOf('{')
            val pkg: String
            val thread: String
            if (brace >= 0) {
                if (!left.endsWith("}")) return@forEach
                pkg = left.substring(0, brace).trim()
                thread = left.substring(brace + 1, left.length - 1).trim()
                if (thread.isEmpty()) return@forEach
            } else {
                pkg = left
                thread = ""
            }
            if (!PKG_REGEX.matches(pkg)) return@forEach
            grouped.getOrPut(pkg) { mutableListOf() }.add(TaRule(thread, cpus))
        }
        val out = LinkedHashMap<String, List<TaRule>>()
        grouped.forEach { (k, v) ->
            val norm = normalize(v)
            if (norm.isNotEmpty()) out[k] = norm
        }
        return out
    }

    /** 规范化一包规则: 剔除非法核范围/超长模式, 同模式后者覆盖, 默认兜底只留一条且放最后。 */
    fun normalize(rules: List<TaRule>): List<TaRule> {
        val threads = LinkedHashMap<String, String>()
        var def: String? = null
        rules.forEach { r ->
            val t = r.thread.trim()
            val c = r.cpus.trim()
            if (ThreadAllocator.parseCpuList(c).isEmpty()) return@forEach
            if (t.isEmpty()) def = c
            else if (t.length <= MAX_THREAD_LEN) threads[t] = c
        }
        val out = threads.map { TaRule(it.key, it.value) }.toMutableList()
        def?.let { out += TaRule("", it) }
        return out
    }

    /**
     * 序列化为 AppOpt 兼容文本(导出/落盘共用)。
     * labelOf 提供包名 → 应用名(区块注释里更可读), 取不到时用包名。
     */
    fun serialize(
        rules: Map<String, List<TaRule>>,
        labelOf: (String) -> String? = { null },
    ): String {
        val sb = StringBuilder()
        sb.append("# OnePlus V Pro 线程分配规则 (兼容 AppOpt applist.conf 语法)\n")
        sb.append("# 格式: 包名{线程名通配}=核范围 | 包名=核范围(默认兜底)\n")
        rules.forEach { (pkg, list) ->
            if (list.isEmpty()) return@forEach
            sb.append('\n')
            sb.append("# ====================")
                .append(labelOf(pkg) ?: pkg)
                .append("====================\n")
            list.filter { it.thread.isNotEmpty() }.forEach { r ->
                sb.append(pkg).append('{').append(r.thread).append("}=").append(r.cpus).append('\n')
            }
            list.firstOrNull { it.thread.isEmpty() }?.let { r ->
                sb.append(pkg).append('=').append(r.cpus).append('\n')
            }
        }
        return sb.toString()
    }

    /**
     * shell glob → Regex(与 AppOpt 的 fnmatch 语义对齐):
     * '*' 任意串、'?' 单字符、'[..]' 字符类、'[!..]' 取反字符类; 其余字符按字面匹配。
     * 编译失败(用户输入畸形字符类)时退化为整串字面匹配, 永不抛出。
     */
    fun globToRegex(glob: String): Regex {
        val sb = StringBuilder("^")
        var i = 0
        while (i < glob.length) {
            when (val c = glob[i]) {
                '*' -> sb.append(".*")
                '?' -> sb.append('.')
                '[' -> {
                    val end = glob.indexOf(']', i + 1)
                    if (end > i + 1) {
                        var body = glob.substring(i + 1, end)
                        if (body.startsWith("!")) body = "^" + body.substring(1)
                        sb.append('[').append(body.replace("\\", "\\\\")).append(']')
                        i = end
                    } else {
                        sb.append("\\[")
                    }
                }
                else -> sb.append(Regex.escape(c.toString()))
            }
            i++
        }
        sb.append('$')
        return runCatching { Regex(sb.toString()) }
            .getOrElse { Regex("^" + Regex.escape(glob) + "$") }
    }

    /** glob 是否命中线程名(一次性匹配的便捷入口; 批量匹配请先 globToRegex 预编译)。 */
    fun globMatch(glob: String, name: String): Boolean =
        runCatching { globToRegex(glob).matches(name) }.getOrDefault(false)

    /** 核号列表 → 紧凑范围串: [0,1,2,7] → "0-2,7"。空列表返回空串。 */
    fun cpusToSpec(cpus: List<Int>): String {
        val s = cpus.distinct().sorted()
        if (s.isEmpty()) return ""
        val sb = StringBuilder()
        var start = s[0]
        var prev = s[0]
        fun flush() {
            if (sb.isNotEmpty()) sb.append(',')
            if (start == prev) sb.append(start) else sb.append(start).append('-').append(prev)
        }
        for (i in 1 until s.size) {
            val v = s[i]
            if (v == prev + 1) prev = v
            else { flush(); start = v; prev = v }
        }
        flush()
        return sb.toString()
    }

    /**
     * 主线程 comm: 内核把 comm 截断到 15 字符, 主线程名 = 包名尾部 15 字符
     * (AppOpt 官方预置的 "m.taobao.taobao" 写法即由此来)。
     */
    fun mainThreadComm(pkg: String): String = pkg.substringBefore(':').takeLast(15)

    /**
     * 按 cpufreq 拓扑归档簇布局: policy 按 cpuinfo_max_freq 升序 → 小/中/大/超大。
     * sysfs 读不到时按核数对半兜底(前半小核、后半大核、最后一个当超大核)。
     */
    fun clusterPlan(): TaClusterPlan = runCatching {
        val groups = SysfsReader.discoverPolicies().mapNotNull { p ->
            val cpus = SysfsReader.relatedCpus(p).filter { it in 0..30 }.sorted()
            if (cpus.isEmpty()) null else cpus to SysfsReader.minMaxFreqMhz(p).second
        }.sortedBy { it.second }
        if (groups.isEmpty()) return@runCatching fallbackPlan()
        val c = groups.map { it.first }   // 真实频率簇(升序), 每簇一个频率域
        val all = c.flatten().distinct().sorted()
        // 逻辑档位: 小=最低簇, 超大=最高簇; 中/大按簇数映射(不足三簇时与相邻档共用, 仅供预设核映射)。
        val (small, mid, big, prime) = when (c.size) {
            1 -> listOf(c[0], c[0], c[0], c[0])
            2 -> listOf(c[0], c[0], c[1], c[1])
            3 -> listOf(c[0], c[1], c[1], c[2])
            else -> listOf(c[0], c[1], c[c.size - 2], c[c.size - 1])
        }
        // tiers = 真实簇本身(用于诚实展示; 2 簇设备就 2 组, 不重复)
        TaClusterPlan(small, mid, big, prime, all, tiers = c)
    }.getOrElse { fallbackPlan() }

    /** 纯按核数推断的兜底拓扑(不读 sysfs/root, 可在主线程/组合期安全用作初值)。 */
    fun fallbackPlan(): TaClusterPlan {
        val n = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
        val all = (0 until n).toList()
        val small = all.take((n / 2).coerceAtLeast(1))
        val big = all.drop(small.size).ifEmpty { all }
        val prime = listOf(all.last())
        val mid = big.filter { it !in prime }.ifEmpty { big }
        // 兜底无法读真实频率, 保守按「小核簇 + 大核簇」两组展示(超大核并入大核簇避免造重复)。
        val tiers = listOf(small, big).filter { it.isNotEmpty() }.distinct()
        return TaClusterPlan(small, mid, big, prime, all, tiers = tiers)
    }

    // JZzz「自动线程分配」的三套模板核区间用的是 0-2(小)/3-5(中)/6-7(大+超大)/0-5(小+中)。
    // 这里把这四个语义档换算成本机簇布局: 小=small、中=mid、大档=big+prime(顶端两簇)、低中=small+mid。
    private fun littleOf(p: TaClusterPlan) = cpusToSpec(p.small)
    private fun midOf(p: TaClusterPlan) = cpusToSpec(p.mid)
    private fun topOf(p: TaClusterPlan) = cpusToSpec((p.big + p.prime).distinct())        // JZzz 6-7
    private fun lowMidOf(p: TaClusterPlan) = cpusToSpec((p.small + p.mid).distinct())      // JZzz 0-5

    /**
     * 常用预设库。前三条 game_unity/game_ue/app_balanced 忠实移植 JZzz 真完全体v14 的三套模板
     * (有UnityMain游戏 / 无UnityMain游戏 / 普通APP), 线程名 glob 与分档一字不差, 核区间按本机簇自适应,
     * 使「自动分配」的生成结果与 JZzz 一致(GPL-3.0, 署名见下)。后几条为轻量/省电补充预设。
     */
    fun presets(): List<TaPreset> = listOf(
        TaPreset(
            id = "game_unity",
            name = "Unity 游戏 (有 UnityMain)",
            desc = "JZzz 有UnityMain模板: UnityMain/Unity*/渲染线程绑大档, Native/Job.Worker绑中核",
            game = true,
            shortDesc = "UnityMain/渲染线程→大核, 工作线程→中核",
        ) { _, p ->
            listOf(
                TaRule("UnityMain", topOf(p)),
                TaRule("Unity[!M]*", topOf(p)),
                TaRule("RenderThread*", topOf(p)),
                TaRule("NativeThread", midOf(p)),
                TaRule("*[!e!r]Thread", lowMidOf(p)),
                TaRule("Thread-*", lowMidOf(p)),
                TaRule("Job.worker*", midOf(p)),
                TaRule("Job.Worker*", midOf(p)),   // 大小写各一条(JZzz 修的 Job.worker 大小写坑)
                TaRule("", lowMidOf(p)),
            )
        },
        TaPreset(
            id = "game_ue",
            name = "UE/自研引擎游戏 (无 UnityMain)",
            desc = "JZzz 无UnityMain模板: Main/Game/Render/*Thread绑大档, Native绑中核",
            game = true,
            shortDesc = "主/渲染/游戏线程→大核, Native→中核",
        ) { _, p ->
            listOf(
                TaRule("Render Thread", topOf(p)),
                TaRule("RenderThread*", topOf(p)),
                TaRule("*GameThread", topOf(p)),
                TaRule("MainThread", topOf(p)),
                TaRule("*[!e!r]Thread", topOf(p)),
                TaRule("NativeThread", midOf(p)),
                TaRule("Thread-*", lowMidOf(p)),
                TaRule("Job.worker*", midOf(p)),
                TaRule("", lowMidOf(p)),
            )
        },
        TaPreset(
            id = "app_balanced",
            name = "普通应用 · 均衡",
            desc = "JZzz 普通APP模板: 主线程/媒体解码放中核, binder与默认放小核",
            game = false,
            shortDesc = "主线程/解码→中核, binder→小核",
        ) { pkg, p ->
            listOf(
                TaRule(mainThreadComm(pkg), midOf(p)),
                TaRule("*[!e!r]Thread", midOf(p)),
                TaRule("Thread-*", midOf(p)),
                TaRule("Thread*", midOf(p)),
                TaRule("binder:*", littleOf(p)),
                TaRule("MediaCodec_*", midOf(p)),
                TaRule("VDecod2-*", midOf(p)),
                TaRule("", littleOf(p)),
            )
        },
        TaPreset(
            id = "engine_metric",
            name = "多引擎自适应 (Metric)",
            desc = "覆盖 Unity/UE/Roblox/Minecraft/迷你世界/DAVA/SDL 等引擎的渲染主线程 → 大档, " +
                "任务/工作线程 → 中核 (Metric 引擎签名整理)",
            game = true,
            shortDesc = "多引擎渲染线程→大核 (Metric)",
        ) { _, p ->
            listOf(
                // 渲染/游戏主线程 → 顶端(大核+超大核)
                TaRule("UnityMain", topOf(p)),
                TaRule("UnityGfx*", topOf(p)),
                TaRule("GameThread", topOf(p)),          // UE
                TaRule("*RenderThread*", topOf(p)),      // UE / 通用渲染主线程
                TaRule("RHIThread*", topOf(p)),          // UE RHI
                TaRule("MainThread", topOf(p)),
                TaRule("RBX Worker", topOf(p)),          // Roblox
                TaRule("MINECRAFT MAIN", topOf(p)),      // Minecraft 基岩
                TaRule("SCERender", topOf(p)),
                TaRule("MiniRender*", topOf(p)),         // 迷你世界
                TaRule("MiniRainbow*", topOf(p)),
                TaRule("DAVA::Rhi*", topOf(p)),          // 坦克世界闪击战
                TaRule("DAVA Engine*", topOf(p)),
                TaRule("SDLThread", topOf(p)),           // SDL 引擎
                TaRule("SHPD Render", topOf(p)),
                // 任务图 / 工作线程 → 中核
                TaRule("TaskGraphNP*", midOf(p)),        // UE 任务图
                TaRule("Job.worker*", midOf(p)),         // Unity 作业系统
                TaRule("Job.Worker*", midOf(p)),
                TaRule("Rendering Pool", midOf(p)),      // Minecraft 渲染池
                TaRule("NativeThread", midOf(p)),
                // 其余杂项线程 → 低中核; 包默认 → 低中核
                TaRule("Thread-*", lowMidOf(p)),
                TaRule("", lowMidOf(p)),
            )
        },
        TaPreset(
            id = "unity_prime",
            name = "UnityMain+GLThread 绑超大核 (轻量)",
            desc = "只把 UnityMain 与 GLThread 固定到超大核, 其余线程不干预",
            game = true,
            shortDesc = "仅 UnityMain/GLThread→超大核",
        ) { _, p ->
            listOf(
                TaRule("UnityMain", cpusToSpec(p.prime)),
                TaRule("GLThread*", cpusToSpec(p.prime)),
            )
        },
        TaPreset(
            id = "app_powersave",
            name = "普通应用 · 省电",
            desc = "全部线程压到小核, 优先省电(可能影响流畅度)",
            game = false,
            shortDesc = "全部线程→小核, 省电",
        ) { _, p ->
            listOf(TaRule("", cpusToSpec(p.small)))
        },
    )

    /** 按 id 取预设(找不到返回 null)。 */
    fun presetById(id: String): TaPreset? = presets().firstOrNull { it.id == id }

    /**
     * 把预设 applist.conf 里的【基线核号】(0-2 小 / 3-5 中 / 6-7 大档)重映射到本机簇布局:
     * 规则里出现哪个基线档的核, 就并入本机对应簇的核(小→small、中→mid、大档→big+prime)。
     * 空/解析不出核 → 返回空串(调用方丢弃该行)。这样内置预设在任意核心布局机型上都能落到合适的核。
     */
    fun remapBaselineCpus(spec: String, plan: TaClusterPlan): String {
        val cores = ThreadAllocator.parseCpuList(spec)
        if (cores.isEmpty()) return ""
        var small = false; var mid = false; var top = false
        cores.forEach { c ->
            when {
                c in 0..2 -> small = true
                c in 3..5 -> mid = true
                else -> top = true
            }
        }
        val out = sortedSetOf<Int>()
        if (small) out += plan.small
        if (mid) out += plan.mid
        if (top) { out += plan.big; out += plan.prime }
        return cpusToSpec(out.toList())
    }

    /** 把整份(基线核号)规则重映射到本机簇布局; 逐条 remap 核区间, 丢弃映射不出核的行, 每包规范化。 */
    fun remapBaseline(rules: Map<String, List<TaRule>>, plan: TaClusterPlan): LinkedHashMap<String, List<TaRule>> {
        val out = LinkedHashMap<String, List<TaRule>>()
        rules.forEach { (pkg, list) ->
            val mapped = list.mapNotNull { r ->
                val cpus = remapBaselineCpus(r.cpus, plan)
                if (cpus.isEmpty()) null else TaRule(r.thread, cpus)
            }
            val norm = normalize(mapped)
            if (norm.isNotEmpty()) out[pkg] = norm
        }
        return out
    }

    // ── 自动分配(参考 JZzz「自动线程分配」的分桶思路: 按引擎类型套模板) ──

    /**
     * 各引擎的判定关键字(comm 子串, 不区分大小写)。
     * 注意: 只收【游戏引擎特有】的线程名 —— 像 RenderThread / GLThread / NativeThread 几乎每个
     * 安卓应用都有(硬件渲染线程等), 不能当游戏标志, 否则会把微信/抖音等普通应用误判成游戏。
     */
    private val UNITY_KEYS = listOf("UnityMain", "UnityGfx", "UnityMulti")   // Unity 引擎特征
    private val ENGINE_KEYS = listOf(   // 非 Unity 但明确是游戏引擎(UE/Cocos/自研)的主线程标志
        "GameThread", "UnrealMain", "RHIThread", "Cocos", "GameMain", "GfxThread",
        // ── Metric 补充的各引擎特征线程(仅收游戏引擎特有名, 普通应用不会有) ──
        "TaskGraphNP",                   // UE 任务图
        "RBX Worker",                    // Roblox
        "MINECRAFT MAIN", "SCERender",   // Minecraft 基岩版
        "MiniRender", "MiniRainbow",     // 迷你世界
        "DAVA::Rhi", "DAVA Engine",      // DAVA(坦克世界闪击战)
        "SHPD Render",                   // 破碎的像素地牢
    )

    /**
     * JZzz「自动获取包名」用的游戏关键字(对 包名+应用名 小写匹配), 命中即判为游戏。移植自 JZzz v14。
     * 这是 JZzz 唯一的自动"游戏 vs 应用"判据(不读线程)。
     */
    val GAME_KEYWORDS = listOf(
        "game", "games", "play", "王者", "荣耀", "和平", "精英", "原神", "崩坏", "阴阳师", "决战",
        "平安京", "火影", "忍者", "cf", "穿越火线", "lol", "英雄联盟", "dnf", "地下城", "冒险岛",
        "梦幻西游", "大话西游", "魔兽", "炉石", "传说", "刀塔", "自走棋", "金铲铲", "三国杀",
        "第五人格", "明日之后", "明日方舟", "少女前线", "碧蓝航线", "战舰", "少女", "崩坏3",
        "崩坏星穹铁道", "绝区零", "鸣潮", "战双", "帕弥什", "幻塔", "天涯明月刀", "完美世界",
        "诛仙", "问道",
    )

    /** 按 包名+应用名 关键字判定是否游戏(JZzz 式, 不读线程)。 */
    fun isGameByName(pkg: String, label: String): Boolean {
        val hay = (pkg + " " + label).lowercase()
        return GAME_KEYWORDS.any { hay.contains(it) }
    }

    /**
     * 自动判定最合适的预设 id(对齐 JZzz 效果):
     *  - 读到 Unity 引擎线程(UnityMain 等)     → Unity 游戏模板(game_unity);
     *  - 读到 UE/自研引擎主线程(GameThread 等)  → 非 Unity 游戏模板(game_ue);
     *  - 否则判定为游戏(关键字/系统类别)         → 默认 Unity 模板(game_unity), 与 JZzz RULE_TYPE 默认=1 一致;
     *  - 其余                                    → 普通应用模板(app_balanced)。
     * threadNames 非空时优先靠实时线程精确区分 Unity/UE(比 JZzz 更准); 读不到线程时退回 JZzz 的默认 Unity。
     */
    // Metric 新增引擎(UE 任务图 / Roblox / Minecraft / 迷你世界 / DAVA / SDL / SHPD)的特征线程:
    // 命中这些用「多引擎自适应(Metric)」预设(覆盖更全), 经典 UE(GameThread 等)仍走 JZzz game_ue。
    private val METRIC_ENGINE_KEYS = listOf(
        "TaskGraphNP", "RBX Worker", "MINECRAFT MAIN", "SCERender",
        "MiniRender", "MiniRainbow", "DAVA::Rhi", "DAVA Engine", "SDLThread", "SHPD Render",
    )

    fun detectPresetId(threadNames: List<String>, isGame: Boolean): String {
        fun hasAny(keys: List<String>): Boolean =
            threadNames.any { n -> keys.any { k -> n.contains(k, ignoreCase = true) } }
        return when {
            hasAny(UNITY_KEYS)         -> "game_unity"
            hasAny(METRIC_ENGINE_KEYS) -> "engine_metric"   // Metric 覆盖的多引擎 → 综合预设
            hasAny(ENGINE_KEYS)        -> "game_ue"
            isGame                     -> "game_unity"   // JZzz 默认按 Unity 处理
            else                       -> "app_balanced"
        }
    }

    /**
     * 自动识别的判定来源(供 UI 如实告知, 别把兜底猜测说成"已识别"):
     *  - LIVE     : 读到应用实时线程后判定(命中引擎线程, 或据实况判为普通应用) —— 可靠;
     *  - CATEGORY : 没读到线程, 但系统把应用标为游戏 —— 中等可靠;
     *  - FALLBACK : 既没读到线程也不是游戏类别(应用没运行/无 Root), 只能按普通应用兜底 —— 不可靠。
     */
    enum class Source { LIVE, CATEGORY, FALLBACK }

    /** 自动识别结果: 预设 + 生成的规则 + 判定来源 + 实际读到的线程数(0 = 没读到)。 */
    data class AutoResult(
        val preset: TaPreset,
        val rules: List<TaRule>,
        val source: Source,
        val threadsRead: Int,
    )

    /**
     * 一步到位: 自动判定类型并生成一套规则(核区间按本机簇布局自适应)。
     * 判不出预设时退回普通应用均衡预设; source 如实反映判定依据(见 Source)。
     */
    fun autoGenerate(
        pkg: String,
        plan: TaClusterPlan,
        threadNames: List<String>,
        isGame: Boolean,
    ): AutoResult {
        val id = detectPresetId(threadNames, isGame)
        val preset = presetById(id) ?: presets().first { it.id == "app_balanced" }
        val source = when {
            threadNames.isNotEmpty() -> Source.LIVE       // 读到线程 → 基于实况(命中引擎或判为普通应用)
            isGame                   -> Source.CATEGORY   // 没线程但系统标为游戏
            else                     -> Source.FALLBACK   // 既没线程也非游戏类别 → 纯兜底猜测
        }
        return AutoResult(preset, normalize(preset.build(pkg, plan)), source, threadNames.size)
    }
}

/**
 * per-app 规则的持久化仓库: filesDir/thread_alloc_rules.conf(AppOpt 兼容文本)。
 * 内存缓存 MutableStateFlow 供 UI collectAsState; 所有写操作 Mutex 串行化后整文件覆写,
 * 与 AppOpt WebUI「整文件文本变换 + 覆写」同一模型。修改后由调用方负责 syncRules 下发守护。
 */
object ThreadAllocRuleStore {

    private const val FILE_NAME = "thread_alloc_rules.conf"
    private val mutex = Mutex()
    private val cache = MutableStateFlow<Map<String, List<TaRule>>?>(null)

    private fun file(ctx: Context): File = File(ctx.filesDir, FILE_NAME)

    /** 全量规则流(首次订阅时懒加载文件); UI 用 collectAsState(initial = emptyMap())。 */
    fun flow(ctx: Context): Flow<Map<String, List<TaRule>>> {
        val app = ctx.applicationContext
        return cache.onStart { all(app) }.filterNotNull()
    }

    /** 读全量规则(带缓存)。任何异常都返回空表, 不抛出。 */
    suspend fun all(ctx: Context): Map<String, List<TaRule>> = withContext(Dispatchers.IO) {
        mutex.withLock { loadLocked(ctx) }
    }

    /** 写入/覆盖某包(或 pkg:子进程 键)的规则; rules 为空视为删除该键。 */
    suspend fun put(ctx: Context, pkg: String, rules: List<TaRule>): Unit =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val cur = LinkedHashMap(loadLocked(ctx))
                val norm = ThreadAllocRules.normalize(rules)
                if (norm.isEmpty()) cur.remove(pkg) else cur[pkg] = norm
                persistLocked(ctx, cur)
            }
        }

    /** 删除若干键(主进程 + 子进程一起删时传全部键)。 */
    suspend fun remove(ctx: Context, pkgs: Collection<String>): Unit =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val cur = LinkedHashMap(loadLocked(ctx))
                pkgs.forEach { cur.remove(it) }
                persistLocked(ctx, cur)
            }
        }

    /**
     * 合并导入(剪贴板导入用): parsed 覆盖同名键, 其余保留。返回导入的键数。
     * 调用方先用 ThreadAllocRules.parse 解析并向用户确认, 再调本方法落盘。
     */
    suspend fun importRules(ctx: Context, parsed: Map<String, List<TaRule>>): Int =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (parsed.isEmpty()) return@withLock 0
                val cur = LinkedHashMap(loadLocked(ctx))
                cur.putAll(parsed)
                persistLocked(ctx, cur)
                parsed.size
            }
        }

    /**
     * 一键导入内置预设(assets/thread_alloc_presets/applist.prop): 解析 → 按本机簇布局重映射基线核号
     * → 合并进现有规则(同名覆盖) → 落盘并推守护。返回导入的应用数; 读不到/解析空返回 0。
     */
    suspend fun importBundledPreset(ctx: Context): Int = withContext(Dispatchers.IO) {
        val text = runCatching {
            ctx.assets.open("thread_alloc_presets/applist.prop")
                .bufferedReader().use { it.readText() }
        }.getOrNull().orEmpty()
        if (text.isBlank()) return@withContext 0
        val parsed = ThreadAllocRules.parse(text)
        if (parsed.isEmpty()) return@withContext 0
        val remapped = ThreadAllocRules.remapBaseline(parsed, ThreadAllocRules.clusterPlan())
        importRules(ctx, remapped)
    }

    // 内置预设覆盖的主包名集合(游戏库里绿色名字 = 有预设配置)。asset 只读, 解析一次缓存。
    @Volatile private var presetPkgsCache: Set<String>? = null

    /** 返回内置预设(applist.conf)覆盖的主包名集合; 读取/解析失败返回空集。 */
    suspend fun bundledPresetPkgs(ctx: Context): Set<String> = withContext(Dispatchers.IO) {
        presetPkgsCache ?: run {
            val text = runCatching {
                ctx.assets.open("thread_alloc_presets/applist.prop")
                    .bufferedReader().use { it.readText() }
            }.getOrNull().orEmpty()
            ThreadAllocRules.parse(text).keys
                .map { it.substringBefore(':') }
                .toSet()
                .also { presetPkgsCache = it }
        }
    }

    /** 导出为 AppOpt 兼容文本(labelOf 提供应用名注释)。 */
    suspend fun exportText(ctx: Context, labelOf: (String) -> String? = { null }): String =
        withContext(Dispatchers.IO) {
            mutex.withLock { ThreadAllocRules.serialize(loadLocked(ctx), labelOf) }
        }

    /**
     * 把当前全量规则下发给 Kin 守护(写 /sdcard/Android/Kin/thread_alloc_rules.conf, 守护热重载后按规则绑核)。
     * 每次规则增删改都会自动下发一次(见 persistLocked); 这里额外提供显式入口,
     * 供「启用线程分配」开关打开时补推一次(用户可能先建了规则、后开开关)。
     * 无 root / 写失败静默(不抛出), 返回是否写成功。
     */
    suspend fun syncToDaemon(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching { RootShell.writeThreadRules(ThreadAllocRules.serialize(loadLocked(ctx))) }
                .getOrDefault(false)
        }
    }

    // ── 内部: 以下两个方法假定已持有 mutex ──

    private fun loadLocked(ctx: Context): Map<String, List<TaRule>> {
        cache.value?.let { return it }
        val text = runCatching {
            file(ctx).takeIf { it.exists() }?.readText()
        }.getOrNull().orEmpty()
        val parsed: Map<String, List<TaRule>> = ThreadAllocRules.parse(text)
        cache.value = parsed
        return parsed
    }


    // 本地规则文件同目录 tmp + rename: 直接 writeText 覆盖时若进程被杀, 会留下半截规则,
    // 下次启动解析失败 → 整份规则丢失(而缓存里还显示有)。
    private fun writeAtomic(target: java.io.File, text: String) {
        val tmp = java.io.File(target.absolutePath + ".tmp")
        runCatching {
            tmp.writeText(text)
            if (tmp.renameTo(target)) return
        }
        runCatching { target.writeText(text) }   // rename 失败(个别目录)退回直写
        runCatching { tmp.delete() }
    }

    private fun persistLocked(ctx: Context, map: Map<String, List<TaRule>>) {
        val text = ThreadAllocRules.serialize(map)
        runCatching { writeAtomic(file(ctx), text) }
        cache.value = LinkedHashMap(map)
        // 规则一改就下发守护: 守护读 thread_alloc_rules.conf(mtime 变即热重载)后按新规则绑核。
        // 无 root 时静默失败, 不影响 App 内规则的保存与展示。
        runCatching { RootShell.writeThreadRules(text) }
    }
}

package com.ktwo.cts.data

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.ParcelFileDescriptor
import android.os.SharedMemory
import android.system.Os
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.FileDescriptor
import java.io.InputStream
import java.io.InputStreamReader
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Kin 守护指标推流【客户端】(Scene 式 native daemon + 本地 Socket; Phase 2 追加 Metric 式共享内存零拷贝)。
 *
 * 守护进程(root、常驻)通过抽象命名空间 unix socket "kin_metrics" 把每秒采好的快照送给 App。
 * 两级取数(能力协商, 全程可降级):
 *   ① 文本(Phase 1): 每秒读一行 `key=value`。纯 Kotlin [LocalSocket], 不需 NDK。
 *   ② 共享内存零拷贝(Phase 2, Metric 式): 连上后先发 "K1\n" 声明支持; 守护回 "KIN1 shm=1\n" 并经
 *      SCM_RIGHTS 把 memfd 从同一条 socket 发来; App 把 fd map 成只读 [ByteBuffer], 之后守护每帧只发
 *      8 字节序号(门铃), App 按序号从共享内存【直接读】payload —— payload 不再逐字节过 socket。
 *
 * 【全程可降级】: 守护未装/未运行、SELinux 拦截 socket 或 fd 映射、数据过期 —— 任一情况 [fresh] 返回 null,
 * 调用方(SysfsReader/MetricReader)自动回退到原有 File / root 读取链路, 与接入前完全一致, 绝不因此坏功能。
 *
 * 线程模型: 单后台线程「连接→(协商)→读→断开重连」, 只更新一个 @Volatile 帧引用, 读侧无锁。
 */
object KinDaemon {

    /** 守护推来的一帧解析结果(key=value 映射 + 本地接收时刻)。 */
    class Frame(private val fields: Map<String, String>, val atMs: Long) {
        fun str(k: String): String? = fields[k]
        fun int(k: String): Int? = fields[k]?.toIntOrNull()
        fun long(k: String): Long? = fields[k]?.toLongOrNull()
    }

    private const val SOCK_NAME = "kin_metrics"   // 与守护 MetricsServer::kSockName 一致
    private const val FRESH_MS = 3000L
    private const val RECONNECT_MIN_MS = 2000L
    private const val RECONNECT_MAX_MS = 30000L

    // ── 共享内存环形缓冲区布局(与守护 RingShm 一致)──
    private const val SHM_MAGIC = 0x4B494E31        // "KIN1"
    private const val SHM_VERSION = 1
    private const val SHM_HEADER = 0x40             // 头部字节数
    private const val SHM_STRIDE = 512             // 每槽字节数
    private const val SHM_SLOTS = 256
    private const val SHM_PAYLOAD_OFF = 0x10        // 槽内 payload 偏移
    private const val SHM_PAYLOAD_MAX = SHM_STRIDE - SHM_PAYLOAD_OFF

    @Volatile private var frame: Frame? = null
    @Volatile private var started = false
    // 共享内存路径若在本机(SELinux/ROM)行不通, 置位后本次会话不再请求, 只走文本, 省得反复失败重连。
    @Volatile private var shmDisabled = false

    private fun ensureStarted() {
        if (started) return
        synchronized(this) {
            if (started) return
            started = true
            Thread({ loop() }, "kin-daemon-sock").apply { isDaemon = true }.start()
        }
    }

    /** 3 秒内的最新推流帧; 无连接/已过期返回 null(调用方据此回退自采)。首次调用惰性拉起后台线程。 */
    fun fresh(): Frame? {
        ensureStarted()
        val f = frame ?: return null
        return if (System.currentTimeMillis() - f.atMs <= FRESH_MS) f else null
    }

    /** 当前是否有守护在经 socket 实时供数(供诊断/状态展示用)。 */
    fun connected(): Boolean = fresh() != null

    private fun loop() {
        var backoff = RECONNECT_MIN_MS
        while (true) {
            var sock: LocalSocket? = null
            var shm: SharedMemory? = null
            var ancillary: Array<FileDescriptor>? = null
            try {
                val s = LocalSocket()
                sock = s
                s.connect(LocalSocketAddress(SOCK_NAME, LocalSocketAddress.Namespace.ABSTRACT))
                backoff = RECONNECT_MIN_MS
                // 声明支持共享内存(旧守护无视此行, 只会发文本, 自动走文本分支)
                if (!shmDisabled) runCatching { s.outputStream.write("K1\n".toByteArray()); s.outputStream.flush() }
                // 第一次 read 必须是单次批量读, 并立刻取 ancillary fd。
                // 逐字节 read 时, 后续 recvmsg 会清掉上一次带来的 SCM_RIGHTS, 共享内存协商会永远失败。
                val hello = readHandshake(s.inputStream) {
                    ancillary = runCatching { s.ancillaryFileDescriptors }.getOrNull()
                }
                val fd0 = ancillary?.firstOrNull()

                if (!shmDisabled && fd0 != null && hello.line != null && hello.line.startsWith("KIN1 shm=1")) {
                    // ── ② 共享内存零拷贝分支 ──
                    val buf = try {
                        // dup 一份交给 SharedMemory; 原 ancillary fd 由调用方关闭(不随 socket 释放)。
                        val pfd = ParcelFileDescriptor.dup(fd0)
                        val mapped = SharedMemory.fromFileDescriptor(pfd).also { shm = it }
                        val b = mapped.mapReadOnly().order(ByteOrder.LITTLE_ENDIAN)
                        require(b.getInt(0x00) == SHM_MAGIC && b.getInt(0x04) == SHM_VERSION) { "shm header mismatch" }
                        b
                    } catch (t: Throwable) {
                        // fd 映射被 SELinux 拦 / 校验失败 → 本会话起停用共享内存, 断开后重连走文本
                        shmDisabled = true
                        throw t
                    }
                    closeAncillary(ancillary)
                    ancillary = null
                    doorbellLoop(hello.stream, buf)
                } else {
                    // ── ① 文本分支(旧守护 / 未启用共享内存 / 无 fd)──
                    closeAncillary(ancillary)
                    ancillary = null
                    // 握手行可能仍是守护的 "KIN1 shm=1" 应答(声明了 shm 但 fd 被 SELinux 拦下)。
                    // 那不是指标帧, 当成帧会把一个只有 shm=1 的假帧留在 frame 里 3 秒(connected() 误报)。
                    hello.line?.takeIf { !it.startsWith("KIN1") }?.let { parseLine(it)?.let { fr -> frame = fr } }
                    val br = BufferedReader(InputStreamReader(hello.stream))
                    while (true) {
                        val line = br.readLine() ?: break
                        parseLine(line)?.let { frame = it }
                    }
                }
            } catch (_: Throwable) {
                backoff = (backoff * 2).coerceAtMost(RECONNECT_MAX_MS)
            } finally {
                closeAncillary(ancillary)
                runCatching { sock?.close() }
                runCatching { shm?.close() }
            }
            // 不断开/读空时不覆写为 null, 保留上一帧由 fresh() 的 FRESH_MS 兜底过期, 避免 UI 抖动
            try { Thread.sleep(backoff) } catch (_: InterruptedException) { return }
        }
    }

    /** getAncillaryFileDescriptors 返回的 fd 由调用方关闭, 漏关会在每次重连泄漏一个 fd。 */
    private fun closeAncillary(fds: Array<FileDescriptor>?) {
        fds?.forEach { fd -> runCatching { Os.close(fd) } }
    }

    private class Handshake(val line: String?, val stream: InputStream)

    /**
     * 读握手行。第一次 [InputStream.read] 之后立刻 [onFirstRead](取 SCM_RIGHTS),
     * 若这次读越过了换行(门铃字节已进缓冲区), 把剩余字节推回给后续读取。
     */
    private fun readHandshake(ins: InputStream, onFirstRead: () -> Unit): Handshake {
        val buf = ByteArray(4096)
        val n = ins.read(buf)
        onFirstRead()
        if (n <= 0) return Handshake(null, ins)
        val acc = ByteArrayOutputStream(n.coerceAtLeast(64))
        acc.write(buf, 0, n)
        while (indexOfNl(acc) < 0 && acc.size() < 4096) {
            val b = ins.read()
            if (b < 0) break
            acc.write(b)
        }
        val raw = acc.toByteArray()
        val nl = indexOfNl(raw)
        val lineEnd = if (nl >= 0) nl else raw.size
        val line = String(raw, 0, lineEnd, Charsets.UTF_8).trimEnd('\r').ifBlank { null }
        val rest = if (nl >= 0 && nl + 1 < raw.size) raw.copyOfRange(nl + 1, raw.size) else ByteArray(0)
        return Handshake(line, streamWithPrefix(ins, rest))
    }

    private fun indexOfNl(raw: ByteArray): Int {
        for (i in raw.indices) if (raw[i] == '\n'.code.toByte()) return i
        return -1
    }

    private fun indexOfNl(acc: ByteArrayOutputStream): Int = indexOfNl(acc.toByteArray())

    private fun streamWithPrefix(base: InputStream, prefix: ByteArray): InputStream {
        if (prefix.isEmpty()) return base
        return PushbackInputStream(base, prefix.size).also { it.unread(prefix) }
    }

    /** 门铃循环: 每收到 8 字节 LE 序号, 从共享内存对应槽零拷贝读出 payload 并解析。 */
    private fun doorbellLoop(ins: InputStream, buf: ByteBuffer) {
        val bell = ByteArray(8)
        val payload = ByteArray(SHM_PAYLOAD_MAX)
        while (true) {
            if (!readFully(ins, bell, 8)) break             // 对端关闭
            var seq = 0L
            for (i in 0 until 8) seq = seq or ((bell[i].toLong() and 0xFF) shl (i * 8))   // LE
            // 只排除 0: 序号是 8 字节小端, 超过 2^63 会变成负数, 用 `<= 0` 判断会让之后所有帧
            // 被永久丢弃。槽位用 floorMod, 负序号也能落到 0..255(Java 的 % 对负数返回负)。
            if (seq == 0L) continue
            val slot = SHM_HEADER +
                Math.floorMod(seq - 1, SHM_SLOTS.toLong()).toInt() * SHM_STRIDE
            // acquire 近似: 读前后各校验槽序号 == 门铃序号(256 槽 @1Hz 不会追尾, 双校验足够防撕裂)
            if (buf.getLong(slot) != seq) continue
            val size = buf.getInt(slot + 0x08)
            if (size <= 0 || size > SHM_PAYLOAD_MAX) continue
            val dup = buf.duplicate()
            dup.position(slot + SHM_PAYLOAD_OFF)
            dup.get(payload, 0, size)
            if (buf.getLong(slot) != seq) continue          // 读中途被覆盖 → 丢弃, 等下一帧
            parseLine(String(payload, 0, size, Charsets.UTF_8))?.let { frame = it }
        }
    }

    private fun readFully(ins: InputStream, dst: ByteArray, n: Int): Boolean {
        var off = 0
        while (off < n) {
            val r = ins.read(dst, off, n - off)
            if (r < 0) return false
            off += r
        }
        return true
    }

    private fun parseLine(line: String): Frame? {
        val t = line.trim()
        if (t.isEmpty()) return null
        val map = HashMap<String, String>()
        for (tok in t.split(' ')) {
            val i = tok.indexOf('=')
            if (i > 0 && i < tok.length - 1) map[tok.substring(0, i)] = tok.substring(i + 1)
        }
        return if (map.isEmpty()) null else Frame(map, System.currentTimeMillis())
    }
}

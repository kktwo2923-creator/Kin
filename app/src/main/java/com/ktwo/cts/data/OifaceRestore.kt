package com.ktwo.cts.data

/**
 * 与 Daemon [OifaceRestore.hpp] 同一套决策：从 build.prop 取首个
 * persist.sys.oiface.enable 数字原值，再按当前属性/服务态决定是否 setprop / start。
 * 不得把某机原值写死为开启目标。JVM 可单测，不依赖 Android / RootShell。
 */
object OifaceRestore {
    const val BUILD_PROP_PATH = "/system_ext/etc/build.prop"
    const val ENABLE_PROP = "persist.sys.oiface.enable"
    const val ENABLE_PREFIX = "persist.sys.oiface.enable="

    enum class ServiceState { Running, Stopped, Unknown }

    enum class Action {
        HoldInvalidOrig,
        HoldPropUnknown,
        SkipAlreadyOk,
        SkipServiceUnknown,
        StartOnce,
        WriteOrig,
    }

    data class Plan(
        val action: Action,
        val doSetprop: Boolean = false,
        val startNow: Boolean = false,
        val rereadThenMaybeStart: Boolean = false,
        val hold: Boolean = false,
        val orig: String = "",
    )

    fun trimCopy(s: String): String = s.trim()

    fun isPureDigits(s: String): Boolean = s.isNotEmpty() && s.all { it in '0'..'9' }

    /** 与参考脚本口径一致：首个行首键，等号后只留十进制数字。 */
    fun parseOrig(text: String): String? {
        for (raw in text.split('\n')) {
            val line = raw.trimEnd('\r')
            if (!line.startsWith(ENABLE_PREFIX)) continue
            val digits = line.substring(ENABLE_PREFIX.length).filter { it in '0'..'9' }
            return digits.ifEmpty { null }
        }
        return null
    }

    fun classifyService(
        initSvcOk: Boolean,
        initSvcTrimmed: String,
        pidofOk: Boolean,
        pidAlive: Boolean,
    ): ServiceState {
        if (pidofOk && pidAlive) return ServiceState.Running
        if (initSvcOk && initSvcTrimmed == "running") return ServiceState.Running
        if (!pidofOk || !initSvcOk) return ServiceState.Unknown
        if (initSvcTrimmed == "stopped" || initSvcTrimmed.isEmpty()) return ServiceState.Stopped
        return ServiceState.Unknown
    }

    fun decide(orig: String?, propKnown: Boolean, curTrimmed: String, svc: ServiceState): Plan {
        if (orig == null || !isPureDigits(orig)) {
            return Plan(Action.HoldInvalidOrig, hold = true)
        }
        if (!propKnown) {
            return Plan(Action.HoldPropUnknown, hold = true, orig = orig)
        }
        if (curTrimmed == orig) {
            return when (svc) {
                ServiceState.Running -> Plan(Action.SkipAlreadyOk, orig = orig)
                ServiceState.Unknown -> Plan(Action.SkipServiceUnknown, orig = orig)
                ServiceState.Stopped -> Plan(Action.StartOnce, startNow = true, orig = orig)
            }
        }
        return Plan(Action.WriteOrig, doSetprop = true, rereadThenMaybeStart = true, orig = orig)
    }

    fun shouldStartAfterReread(after: ServiceState): Boolean = after == ServiceState.Stopped

    /** 拼进 shell 前必须已是纯数字。命令模板不含写死的 1 或 2。 */
    fun makeSetpropCmd(orig: String): String? {
        if (!isPureDigits(orig)) return null
        return "timeout -k 1 1 setprop $ENABLE_PROP $orig"
    }
}

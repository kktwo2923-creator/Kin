package com.ktwo.cts.data

import org.json.JSONObject
import kotlin.math.abs

/** The user selects a single target. Only directions cross the model boundary, never writable paths. */
internal object KinAiStrategy {
    private val states = listOf("deep_idle", "light_idle", "moderate", "heavy", "sustained")
    private val categories = listOf("video", "social", "news", "audio")
    private val baseModes = listOf("balance", "performance", "powersave", "fast")
    private val profiles = baseModes + listOf("video", "social", "reading", "music")
    private val axes = listOf("little", "big", "gpu")
    private val field = mapOf("little" to "maxL", "big" to "maxB", "gpu" to "gpu")
    private val capField = mapOf("little" to "freq_max_c0", "big" to "freq_max_c1", "gpu" to "gpu_max_mhz")
    private val names = mapOf("little" to "CPU 簇 0", "big" to "CPU 簇 1", "gpu" to "GPU")
    private val keyError = "目标配置不完整或含异常数值，请先在原设置页核对。"
    data class Target(val kind: String, val id: String) {
        val label: String get() = when (kind) {
            "state" -> SmartPolicyCfg.STATE_CN.getValue(id)
            "category" -> AppCatPolicyCfg.CAT_CN.getValue(id)
            else -> Mode.fromKey(id).label
        }
        val profile: Boolean get() = kind == "profile"
    }
    val targets = states.map { Target("state",it) } + categories.map { Target("category",it) } +
        profiles.map { Target("profile",it) }

    data class Hardware(val p0: Int, val p1: Int, val maxL: Int, val maxB: Int,
                        val little: List<Int>, val big: List<Int>, val gpu: List<Int>) {
        fun table(axis: String) = when (axis) { "little" -> little; "big" -> big; else -> gpu }
        fun max(axis: String) = when (axis) { "little" -> maxL; "big" -> maxB; else -> gpu.lastOrNull() ?: 0 }
    }
    data class Input(val target: Target, val hardware: Hardware, val current: Map<String,Int>,
                     val baseline: Map<String,Int>, val inherited: Set<String>, val generation: Long,
                     val allowRaise: Boolean, val warnings: List<String>,
                     // Local-only compare token. Never included in wire or sent to the model.
                     val sourceStamp: String = "") {
        val wire: String get() = JSONObject().put("version",3).put("kind",target.kind).put("target",target.id)
            .put("current",JSONObject().apply { for ((k,v) in current) put(k,v) }).toString()
    }
    data class Advice(val summary: String, val steps: Map<String,Int>)

    private fun number(obj: JSONObject, key: String): Int? {
        if (!obj.has(key)) return null
        val x = obj.get(key)
        if (x == "") return null
        require(x is Int || x is String) { keyError }
        return requireNotNull(x.toString().toIntOrNull()) { keyError }
    }
    private fun flag(obj: JSONObject, key: String, fallback: Boolean): Boolean {
        if (!obj.has(key)) return fallback
        return when (obj.get(key).toString().trim().lowercase()) {
            "1", "true", "yes", "on" -> true
            "0", "false", "no", "off" -> false
            else -> throw IllegalArgumentException(keyError)
        }
    }
    private fun child(obj: JSONObject, key: String, create: Boolean): JSONObject {
        if (obj.has(key)) return requireNotNull(obj.optJSONObject(key)) { keyError }
        return JSONObject().also { if (create) obj.put(key,it) }
    }
    private fun row(doc: JSONObject, t: Target, create: Boolean): JSONObject {
        require(t in targets) { "仅能调整已支持的非游戏目标。" }
        if (!t.profile) {
            val a = SmartPlanPatch.auto(doc)
            return child(child(a, if (t.kind=="state") "fsm_policy" else "app_policy", create), t.id, create)
        }
        val list = requireNotNull(doc.optJSONArray("models")) { keyError }
        require(list.length() in 1..32) { keyError }
        val rows = (0 until list.length()).map { requireNotNull(list.optJSONObject(it)) { keyError } }
        require(rows.all { (it.opt("model_name") as? String)?.isNotBlank() == true }) { keyError }
        val x = requireNotNull(rows.singleOrNull { it.opt("model_name") == t.id }) { "此画像不存在或重名，请核对性能配置。" }
        require(!flag(x,"is_game",false)) { "游戏由系统接管，不参与调整。" }
        if (t.id in baseModes) require(x.opt("mode") == t.id && rows.count { it.opt("mode")==t.id }==1) { keyError }
        else require(x.optString("mode", "").isBlank()) { keyError }
        return x
    }

    // Mirrors 261214 AutoFsm::scaleWeighted. Do not use the legacy UI's unweighted estimate.
    private fun curve(idx: Int, axis: String, alpha: Int, hw: Hardware): Int {
        if (axis=="gpu") return FsmCurve.GPU_BUILTIN[idx]
        val t = floatArrayOf(0f,.15f,.45f,.72f,.62f)[idx]
        fun mix(bal:Int,bat:Int) = bal + ((bat-bal).toLong()*alpha.coerceIn(-100000,100000)/1000).toInt()
        val l=axis=="little"
        val f=if (l) mix(1190400,921600) else mix(1881600,921600)
        val c=if (l) mix(2611200,1670400) else mix(3974400,1632000)
        val raw=(f+(c-f)*t+.5f).toInt()
        val weight=if (idx==4) .45f else t
        val mx=hw.max(axis); val mn=hw.table(axis).first()
        val scaled=(raw.toLong()*mx/(if (l) 2035200 else 3302400)).coerceIn(mn.toLong(),mx.toLong()).toInt()
        val cap=(raw+((scaled-raw)*weight).toInt()).coerceIn(mn,mx)
        return (cap.toLong()*100/mx).toInt().coerceIn(10,100)
    }

    fun prepare(t: Target, raw: String, status: String, hw: Hardware): Input {
        require(t in targets) { "该调节目标不受支持。" }
        val doc=JSONObject(raw); val fn=doc.getJSONObject("Function"); val a=SmartPlanPatch.auto(doc)
        val x=row(doc,t,false)
        val r=KinAiTuning.statusFields(status)
        require(r["resolved"]=="fsm" && r["fsm"] in setOf("DEEP_IDLE","LIGHT_IDLE","MODERATE","HEAVY","SUSTAINED","SMART") &&
            r["resolved_policy"] in setOf("fsm","app","camera","thermal","power","battery","balance","powersave","performance") &&
            r["policy_reason"]!="fengchi_takeover" && r["foreground_category"]!="0" && flag(a,"enable",true)) {
            "请在 Kin 接管的非游戏智能档中调节。"
        }
        if (!t.profile) require(flag(a,"fsm_enable",true) && r["fsm"]!="SMART") { "智能整档未运行六状态策略，请改选性能配置或学习参数。" }
        if (t.kind=="category" || (t.profile && t.id !in baseModes)) {
            require(flag(child(fn,"AppProfile",false),"enable",true)) { "第三方接管中，无法确认应用画像。" }
            if (!t.profile) require(flag(a,"app_policy_enable",true)) { "应用分类封顶尚未开启。" }
        }
        val pm=doc.getJSONObject("Policy")
        require(hw.p0 in 0..254 && hw.p1 in 0..254 && hw.p0!=hw.p1 && number(pm,"c0")==hw.p0 && number(pm,"c1")==hw.p1 &&
            listOf("c2","c3").all { number(pm,it) in listOf(null,-1,255) }) { "当前仅支持已确认映射的双簇设备。" }
        val gen=requireNotNull(r["model_generation"]?.toLongOrNull()?.takeIf { it>=0 }) { "缺少学习代次，请更新配套模块。" }
        val alpha=requireNotNull(r["alpha"]?.toIntOrNull()) { "未取得智能曲线读数。" }
        val raise = t.id!="sustained" && r["fsm"]!="SUSTAINED" && r["thermal_state"]=="normal" &&
            r["battery_state"] in setOf("normal","charging") && r["lowbat"]=="0" && r["temp"]?.toIntOrNull() in 1..53 &&
            r["batt"]?.toIntOrNull() in 21..100 && r["resolved_policy"] !in setOf("battery","power","thermal") &&
            listOf("hard_clamp","soft_clamp","vendor_clamp").none { r[it]=="1" }
        val w=mutableListOf<String>()
        if (!raise) w+="持续高载、温电保护或读数不足时不提高上限。"
        if (alpha>1000 || SmartTuningValues.from(a).batteryBias>500) w+="当前省电倾向偏高。如已卡顿，请先核对学习参数和充电偏好。"
        if (t.profile) w+="仅改所选性能画像，等该画像被调用时生效；不切档、不立即锁频。"
        else if (t.kind=="state") w+="改动项将固定为百分比，不再跟随动态曲线；可能触发学习换代。分类与温控仍可继续收紧。"
        else w+="分类只进一步限制智能上限。GPU 为 0 表示不额外限制；不会改关核掩码。"
        val cur=linkedMapOf<String,Int>(); val defaults=linkedMapOf<String,Int>(); val inherited=mutableSetOf<String>()
        for (axis in axes) {
            val gpu=axis=="gpu"; val table=hw.table(axis); val mx=hw.max(axis)
            val range=if(gpu) 1..4000 else 100000..8000000
            if (table.size !in 3..256 || mx !in range || table.any { it !in range || it>mx } ||
                table.zipWithNext().any { (lo,hi)->lo>=hi } || (gpu && !flag(child(fn,"GpuFreq",false),"enable",true))) {
                w+="${names[axis]} 无完整可用频点或未启用，已跳过。"; continue
            }
            if(t.profile) {
                val key=capField.getValue(axis)
                val lo=number(x,key.replace("max","min")); val hi=number(x,key)
                if(lo==null || hi==null || lo !in range || hi !in range || lo>=hi || hi !in table || lo>table.last()) {
                    w+="${names[axis]} 上下限缺失或当前上限不是可用频点，已跳过。"; continue
                }
                cur[axis]=hi; defaults[axis]=lo
            } else {
                val key=field.getValue(axis); val v=number(x,key)
                require(!x.has(key) || (v!=null && v in (if (gpu) 0..100 else 10..100))) { keyError }
                val baseline = if(t.kind=="state") curve(states.indexOf(t.id),axis,alpha,hw) else {
                    val cat=AppCatPolicyCfg.DEFAULTS.getValue(t.id)
                    when(axis) { "little"->cat.maxL; "big"->cat.maxB; else->cat.gpu }
                }
                defaults[axis]=baseline
                if(v==null || (t.kind=="state" && v==0)) { cur[axis]=baseline; inherited+=axis } else cur[axis]=v
            }
        }
        require(cur.isNotEmpty()) { "没有可确认的 CPU 或 GPU 上限，请检查画像与设备频点表。" }
        return Input(t,hw,cur,defaults,inherited,gen,raise,w)
    }

    fun validWire(wire: JSONObject): Boolean = runCatching {
        require(wire.keys().asSequence().toSet()==setOf("version","kind","target","current") && wire.get("version")==3)
        val t=Target(wire.get("kind") as String,wire.get("target") as String)
        require(t in targets)
        val m=wire.getJSONObject("current")
        require(m.length()>0)
        m.keys().asSequence().all { k ->
            val range=if(t.profile) { if(k=="gpu") 1..4000 else 100000..8000000 } else if(k=="gpu") 0..100 else 10..100
            k in axes && (m.get(k) as Int) in range
        }
    }.getOrDefault(false)

    fun parse(response: JSONObject, input: Input): Advice? = runCatching {
        val r=response.getJSONObject("recommendation")
        require(r.keys().asSequence().toSet()==setOf("summary","steps"))
        val s=r.get("summary") as String
        require(s.isNotBlank() && s.length<=240 && s==s.trim() &&
            s.none { it.isISOControl() || Character.getType(it)==Character.FORMAT.toInt() })
        val steps=r.getJSONObject("steps")
        require(steps.keys().asSequence().toSet()==input.current.keys)
        Advice(s,input.current.mapValues { (k,_)->(steps.get(k) as Int).also { require(it in -1..1) } })
    }.getOrNull()

    private fun next(i:Input, axis:String, d:Int):Int {
        val old=i.current.getValue(axis)
        if(d==0 || (d>0 && !i.allowRaise)) return old
        val gpu=axis=="gpu"; val points=i.hardware.table(axis)
        val base=i.baseline.getValue(axis); val mx=i.hardware.max(axis)
        if(i.target.profile) {
            val at=points.indexOf(old)
            require(at>=0)
            val dest=points.getOrNull(at+d) ?: return old
            // Never pack min and max onto a single point or dive into the idle floor.
            if(dest<=base || abs(dest-old)*100L>old*20L) return old
            if(d<0 && (dest < mx*(if(gpu) 24L else 32L)/100L || dest<=points[1])) return old
            return dest
        }
        // Category GPU 0 means no additional cap, not zero percent of GPU frequency.
        if(old==0) return old
        val gap=if(i.target.kind=="category") 15 else 20
        val floor=if (gpu) 20 else if (i.target.id=="deep_idle") 25 else 32
        val wanted=if(d>0) minOf(100,old+5,base+gap) else maxOf(floor,old-5,base-gap)
        if ((wanted-old)*d<=0) return old
        val cap=mx.toLong()*wanted/100
        // Even a positive step must not pin a transient, extrapolated low curve to a persistent floor.
        if (cap<=points[1] || (!gpu && i.target.kind=="state" && axis in i.inherited &&
            (wanted < floor || (mx>=3_000_000 && cap<1_000_000)))) return old
        return wanted
    }

    fun plan(raw:String, input:Input, advice:Advice): SurveyPlan {
        val i=input; val t=i.target
        require(advice.steps.keys==i.current.keys && advice.steps.values.all { it in -1..1 })
        val doc=JSONObject(raw); val edits=mutableListOf<SurveyChange>(); val w=i.warnings.toMutableList()
        for ((axis,old) in i.current) {
            val direction=advice.steps.getValue(axis)
            if(direction==0) continue
            val v=next(i,axis,direction)
            val name="${t.label} · ${names.getValue(axis)} 上限"
            if (v==old) { w+="$name：受保护、跟随系统或没有安全相邻档，保持不变。"; continue }
            val key=if(t.profile) capField.getValue(axis) else field.getValue(axis)
            row(doc,t,true).put(key,v.toString())
            fun fmt(n:Int):String = when {
                !t.profile -> "$n%"
                axis=="gpu" -> "$n MHz"
                else -> "${n/1000.0} MHz"
            }
            val from=if(axis !in i.inherited) fmt(old) else if(t.kind=="state") "动态约 ${fmt(old)}" else "默认 ${fmt(old)}"
            edits+=SurveyChange(name,from,fmt(v),"",t.id,axis)
        }
        return SurveyPlan(doc.toStableString(),edits,w)
    }

    /** Never copy the merged Function tree to config.json. Reproduce just this model's changed leaves. */
    fun profilePatch(config:String, merged:String, desired:String, target:Target):String {
        require(target.profile)
        val doc=JSONObject(config); val x=row(doc,target,false); val from=JSONObject(merged)
        val y=row(from,target,false); val z=row(JSONObject(desired),target,false)
        for (key in capField.values) {
            if(y.opt(key)==z.opt(key)) continue
            require(y.opt(key)==x.opt(key) && z.has(key))
            x.put(key,z.get(key)); y.put(key,z.get(key))
        }
        require(from.toStableString()==desired)
        return doc.toStableString()
    }
}

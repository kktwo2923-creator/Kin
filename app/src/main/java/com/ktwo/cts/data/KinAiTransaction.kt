package com.ktwo.cts.data

import android.content.Context
import android.util.AtomicFile
import com.ktwo.cts.root.RootShell
import java.io.File
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** One confirmation owns one file. Compare both layers before committing or undoing. */
internal object KinAiTransaction {
    private const val CHANGED="配置、频点、守护或保护状态已变，未写入。请重新预览。"
    private data class Files(val config:String,val settings:String) {
        fun text(profile:Boolean)=if(profile) config else settings
        fun stamp():String = java.security.MessageDigest.getInstance("SHA-256")
            .digest((config+"\u0000"+settings).toByteArray()).joinToString("") { "%02x".format(it) }
        fun merged():String {
            val doc=JSONObject(config)
            SmartPlanPatch.merge(doc,JSONObject(settings))
            return doc.toStableString()
        }
    }

    // An empty/missing overlay can be a transient failed write. Never reconstruct one from defaults here.
    private fun read():Files {
        val config=JSONObject(RootShell.readConfigForEdit()).toStableString()
        val settings=JSONObject(requireNotNull(RootShell.readSettingsForEdit()))
        require(settings.optJSONObject("Function")!=null)
        val fs=Files(config,settings.toStableString())
        check(JSONObject(RootShell.readConfigRaw()).toStableString()==fs.config &&
            JSONObject(RootShell.readSettingsRaw()).toStableString()==fs.settings)
        return fs
    }

    private fun hardware(s:KinAiTuning.Snapshot):KinAiStrategy.Hardware {
        val pm=PolicyMap.parse(JSONObject(s.raw))
        val p0=pm.policyOf(0); val p1=pm.policyOf(1)
        require(p0 in 0..254 && p1 in 0..254 && p0!=p1 && pm.activeClusters==listOf(0,1) &&
            SysfsReader.discoverPolicies()==listOf(p0,p1)) { "未取得双簇拓扑，请在两簇在线时重试。" }
        val r=KinAiTuning.statusFields(s.runtime)
        fun points(policy:Int, idx:Int):List<Int> {
            val name="policy${policy}_"
            if(r[name+"cluster"]!=idx.toString() || r[name+"offline"]!="0" || r[name+"pending"]!="0" ||
                r[name+"external"]!="0" || r[name+"floor_conflict"]!="0") return emptyList()
            val base="/sys/devices/system/cpu/cpufreq/policy$policy"
            val tokens=RootShell.exec("cat $base/scaling_available_frequencies 2>/dev/null").trim().split(Regex("\\s+"))
            val values=tokens.map { it.toIntOrNull() ?: return emptyList() }.distinct().sorted()
            if(values.firstOrNull()!=RootShell.exec("cat $base/cpuinfo_min_freq 2>/dev/null").trim().toIntOrNull()) return emptyList()
            return values
        }
        return KinAiStrategy.Hardware(p0,p1,s.ctx.hwMaxL.toInt(),s.ctx.hwMaxB.toInt(),
            points(p0,0),points(p1,1),SysfsReader.availableGpuFreqsMhz())
    }

    private fun ready(s:KinAiTuning.Snapshot) = s.mode=="auto" && s.supported && s.fresh &&
        (s.version?.toIntOrNull() ?: 0)>=261214 && KinAiFreshness.current(s.runtime,System.currentTimeMillis()/1000) &&
        KinAiCurrentConfig.matchesLoaded(s.values,s.runtime)

    fun prepare(s:KinAiTuning.Snapshot,target:KinAiStrategy.Target):KinAiStrategy.Input {
        require(ready(s)) { "需要 261214 或更新模块，并确认已加载当前参数。" }
        val pair=try { read() } catch (_:Exception) { throw IllegalArgumentException("无法确认配置与设置文件一致，未发送。") }
        require(pair.merged()==s.raw) { CHANGED }
        return KinAiStrategy.prepare(target,s.raw,s.runtime,hardware(s)).copy(sourceStamp=pair.stamp())
    }

    private fun fresh(files:Files,version:String,hw:KinAiStrategy.Hardware):KinAiTuning.Snapshot {
        val live=RootShell.readAutoStatusSnapshot()
        check(live.alive==true && live.mode=="auto")
        val s=checkNotNull(KinAiTuning.snapshot(files.merged(),live.mode,live.raw,RootShell.readInstalledKinModuleProp(),
            hw.maxL.toLong(),hw.maxB.toLong()))
        check(s.version==version && ready(s))
        for ((p,mx) in listOf(hw.p0 to hw.maxL,hw.p1 to hw.maxB)) {
            check(p in 0..254 && RootShell.exec("cat /sys/devices/system/cpu/cpufreq/policy$p/cpuinfo_max_freq 2>/dev/null")
                .trim().toIntOrNull()==mx)
        }
        check(hardware(s)==hw)
        return s
    }

    internal fun backup(ctx:Context,profile:Boolean,text:String) {
        val f=AtomicFile(File(ctx.filesDir,if(profile) "config_backup.json" else "settings_backup.json"))
        val out=f.startWrite()
        try { out.write(text.toByteArray()); f.finishWrite(out) }
        catch (e:Exception) { f.failWrite(out); throw e }
        check(f.readFully().contentEquals(text.toByteArray()))
    }

    suspend fun commit(ctx:Context, request:KinAiTuning.Preview?, undo:KinAiTuning.Undo?,
                       allowed:()->Boolean):KinAiTuning.ApplyResult = KinSettings.lockedConfig {
        var attempted=false
        try {
            check((request==null)!=(undo==null) && allowed())
            val old=read()
            val profile:Boolean
            val next:String
            val reverse:KinAiTuning.Undo?
            if(request!=null) {
                val i=checkNotNull(request.strategy); val a=checkNotNull(request.advice)
                val version=checkNotNull(request.before.version)
                val s=fresh(old,version,i.hardware)
                check(request.before.mode=="auto" && request.before.raw==s.raw && request.before.fresh && request.before.supported)
                check(request.answers==null && !request.hasNightSeed && request.changes.isNotEmpty())
                check(KinAiStrategy.prepare(i.target,s.raw,s.runtime,i.hardware).copy(sourceStamp=old.stamp())==i)
                val p=KinAiStrategy.plan(s.raw,i,a)
                check(p.json==request.final && p.changes==request.changes)
                profile=i.target.profile
                next=if(profile) KinAiStrategy.profilePatch(old.config,s.raw,p.json,i.target) else {
                    val overlay=JSONObject(old.settings)
                    check(SmartPlanPatch.patch(overlay,JSONObject(s.raw),JSONObject(p.json))==
                        setOf(if(i.target.kind=="state") "fsm_policy" else "app_policy"))
                    overlay.toStableString()
                }
                reverse=KinAiTuning.Undo(version,profile,old.text(profile),next,old.text(!profile),i.hardware)
            } else {
                val u=checkNotNull(undo); profile=u.profile
                check(old.text(profile)==u.saved && old.text(!profile)==u.otherFile)
                val s=fresh(old,u.version,u.hardware)
                val r=KinAiTuning.statusFields(s.runtime)
                check(r["resolved_policy"]!="rom_managed" && r["fsm"]!="GAMING" && r["policy_reason"]!="fengchi_takeover")
                next=u.previous; reverse=null
            }
            check(old.text(profile)!=next)
            val expected=if(profile) old.copy(config=next) else old.copy(settings=next)
            if(request!=null) check(expected.merged()==request.final)
            check(read()==old && allowed())
            val latest=RootShell.readAutoStatusSnapshot()
            check(latest.alive==true && latest.mode=="auto" &&
                KinAiFreshness.current(latest.raw,System.currentTimeMillis()/1000))
            if (request!=null) {
                val i=checkNotNull(request.strategy)
                check(KinAiCurrentConfig.matchesLoaded(request.before.values,latest.raw))
                check(KinAiStrategy.prepare(i.target,request.before.raw,latest.raw,i.hardware)
                    .copy(sourceStamp=old.stamp())==i)
            } else {
                val fields=KinAiTuning.statusFields(latest.raw)
                check(fields["fsm"]!="GAMING" && fields["resolved_policy"]!="rom_managed" && fields["foreground_category"]!="0")
            }
            check(allowed())
            attempted=true
            val signalled=if(profile) RootShell.writeConfigRaw(next) else RootShell.writeSettingsRaw(next)
            check(read()==expected)
            val backed=runCatching { backup(ctx,profile,next) }.isSuccess
            check(read()==expected)
            val action=if(request!=null) "已保存" else "已撤销"
            val msg=action+"并回读本机配置。" + (if(!backed) "开机备份未确认，重启前请核对。" else "") +
                if(signalled) "等待守护重载，不代表硬件已生效。" else "重载通知未确认，请核对守护状态。"
            KinAiTuning.ApplyResult(true,msg,reverse)
        } catch (e:CancellationException) { throw e }
        catch (_:Exception) { KinAiTuning.ApplyResult(false,if(attempted) "写入后未能一致回读，请重新核对文件，勿重复应用。" else CHANGED) }
    }
}

package com.ktwo.cts.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class KinAiTuningTest {
    private val before = """{"Function":{"AutoMode":{"learn_rate":"80","learn_progress":"700","battery_bias":"350","unknown":"keep"},"TouchBoost":{"enable":"false"}},"other":42}"""
    private val runtime = "timestamp=10000\ntakeover_phase=active\ntakeover_owner=fsm\nscreen=1\nsmart_tuning_protocol=2\nalpha=1500\ncpu_busy=37\ngpu=42\ntemp=49\nbatt=31\nforeground_package=com.secret.app\n"
    private val prop="versionCode=261210\nsmartTuningProtocol=2\n"
    private fun snap()=KinAiTuning.snapshot(before,"auto",runtime,prop,3628800,4396800,10000)!!
    private fun advice(keys:String)=JSONObject("""{"recommendation":{"summary":"建议调整。","changes":$keys}}""")

    @Test fun `only allowlisted answers are sent to model`() {
        val s=snap(); val a=SurveyAnswers(sleepStart=2,sleepEnd=11,nightTouched=true,powerPref="saver",learnProgress=300)
        val request=JSONObject(KinAiTuning.makeRequest(s,"battery","kin_request_123",a))
        assertTrue(s.supported && s.fresh)
        assertEquals(setOf("requestId","preference","telemetry","answers"),request.keys().asSequence().toSet())
        val t=request.getJSONObject("telemetry")
        assertEquals(37,t.getInt("cpuLoadPct")); assertEquals("350",t.getJSONObject("current").getString("battery_bias"))
        assertEquals(setOf("powerPref","dailyLag","heavyLag","heat"),request.getJSONObject("answers").keys().asSequence().toSet())
        assertFalse(request.toString().contains("secret.app")); assertFalse(request.toString().contains("sleep"))
    }

    @Test fun `explicit generation sends exact normalized goal while blank defaults to balanced`() {
        val custom = " \u3000视频流畅\r\n尽量降温 \u3000"
        val a = JSONObject(KinAiTuning.makeRequest(snap(), "balanced", "kin_prompt_req1", null, custom))
        assertEquals("视频流畅\n尽量降温", a.getString("goal"))
        assertFalse(a.toString().contains("secret.app"))
        val b = JSONObject(KinAiTuning.makeRequest(snap(), "balanced", "kin_prompt_req2", null, " \u3000\n"))
        assertEquals(KinAiPrompts.default.text, b.getString("goal"))
        val id = "ab".repeat(16)
        assertEquals(a.getString("goal"), JSONObject(KinAiGuestProtocol.attach(a.toString(),id)).getString("goal"))
        assertThrows(IllegalArgumentException::class.java) {
            KinAiGuestProtocol.attach(a.put("goal","甲".repeat(161)).toString(),id)
        }
    }

    @Test fun `three valid fields merged with user override in one plan`() {
        val s=snap()
        val a=SurveyAnswers(nightOk=true,powerPref="saver",learnProgress=400)
        val ai=KinAiPolicy.parseRecommendation(advice("""{"battery_bias":"600","learn_progress":900,"learn_rate":60}"""),s.values)!!
        val p=KinAiTuning.preview(s,a,ai)
        assertEquals(SmartTuningValues(450,400,60),SmartTuningValues.fromConfig(p.final))
        assertEquals(3,p.changes.size)
        val overlay=JSONObject("""{"future":42,"Function":{"TouchBoost":{"custom":true},"AutoMode":{"user":1}}}""")
        val changed=SmartPlanPatch.patch(overlay,JSONObject(p.before.raw),JSONObject(p.final))
        assertEquals(setOf("battery_bias","learn_progress","learn_rate"),changed)
        assertEquals(42,overlay.getInt("future"))
        assertEquals(1,SmartPlanPatch.auto(overlay).getInt("user"))
        assertFalse(SmartPlanPatch.auto(overlay).has("unknown"))
        assertTrue(overlay.getJSONObject("Function").getJSONObject("TouchBoost").getBoolean("custom"))
        assertFalse(overlay.getJSONObject("Function").getJSONObject("TouchBoost").has("enable"))
    }

    @Test fun `legacy or stale runtime cannot start cloud request`() {
        for(s in listOf(KinAiTuning.snapshot(before,"auto",runtime,"versionCode=261209",0,0,10000)!!,
            KinAiTuning.snapshot(before,"auto",runtime,prop,0,0,10031)!!,
            KinAiTuning.snapshot(before,"balance",runtime,prop,0,0,10000)!!))
            assertThrows(IllegalArgumentException::class.java) { KinAiTuning.makeRequest(s,"balanced","kin_request_123",null) }
    }

    @Test fun `only edited FSM leaves enter the overlay`() {
        val existing=JSONObject("""{"Function":{"AutoMode":{"fsm_policy":{"light_idle":{"maxB":"51"},"deep_idle":{"maxL":"30"}}}}}""")
        val base=JSONObject("""{"Function":{"AutoMode":{"fsm_policy":{"light_idle":{"maxL":"60","maxB":"51","gpu":"36"},"deep_idle":{"maxL":"30","gpu":"50"}}}}}""")
        val result=JSONObject(base.toString())
        SmartPlanPatch.auto(result).getJSONObject("fsm_policy").getJSONObject("light_idle").put("maxL","70")
        SmartPlanPatch.patch(existing,base,result)
        val fsm=SmartPlanPatch.auto(existing).getJSONObject("fsm_policy")
        val light=fsm.getJSONObject("light_idle")
        assertEquals("70",light.getString("maxL")); assertEquals("51",light.getString("maxB"))
        assertFalse(light.has("gpu")); assertFalse(fsm.getJSONObject("deep_idle").has("gpu"))
    }

    @Test fun `smart whole profile skips inactive state overrides`() {
        val raw=before.replace("\"learn_rate\"", "\"fsm_enable\":false,\"learn_rate\"")
        val s=KinAiTuning.snapshot(raw,"auto",runtime,prop,3600000,4400000,10000)!!
        val a=SurveyAnswers(nightOk=true,learnProgress=300,dailyLag="lag_bad",heavyLag="lag",heat="hotter")
        val p=KinAiTuning.preview(s,a)
        assertTrue(p.warnings.any { it.contains("智能整档") })
        assertFalse(SmartPlanPatch.auto(JSONObject(p.final)).has("fsm_policy"))
        assertFalse(SmartPlanPatch.auto(JSONObject(p.final)).has("power_boost_jank_psi"))
        assertEquals(300,SmartTuningValues.fromConfig(p.final).learnProgress)
    }

    @Test fun `local keep does not introduce defaults or alter other trees`() {
        val s=snap()
        val p=KinAiTuning.preview(s,SurveyAnswers(nightOk=true))
        assertTrue(p.changes.isEmpty())
        assertEquals(s.raw,p.final)
    }
}

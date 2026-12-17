package com.ktwo.cts.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class KinAiStrategyTest {
    private val raw = """{"Policy":{"c0":"0","c1":"6","c2":"-1","c3":"-1"},
      "Function":{"AutoMode":{"enable":"true","fsm_enable":"true","learn_rate":"80",
      "app_policy":{"video":{"maxL":"44","maxB":"40","gpu":"0","cores":"11111100"}},
      "fsm_policy":{"moderate":{"maxL":"60","future":12},"gaming":{"gpu":"45"}}}},
      "models":[{"model_name":"performance","mode":"performance","is_game":false,
        "freq_min_c0":"787200","freq_max_c0":"2496000","freq_min_c1":"883200","freq_max_c1":"3129600",
        "gpu_min_mhz":"160","gpu_max_mhz":"1100","gov_c1":{"params":{"opaque":true}},"packages":["not.public"]},
        {"model_name":"video","is_game":false,"freq_min_c0":"384000","freq_max_c0":"1555200"},
        {"model_name":"game_heavy","is_game":true,"gpu_max_mhz":"1200"}],"keep":42}"""
    private val hw = KinAiStrategy.Hardware(0,6,3628800,4608000,
        listOf(384000,537600,787200,883200,1228800,1440000,1555200,1670400,2227200,2361600,2496000,2611200,3628800),
        listOf(768000,883200,1017600,1267200,1382400,1747200,1862400,1977600,2880000,3129600,3398400,4396800),
        listOf(160,222,422,500,826,902,1000,1050,1100,1200))
    private val frame = """resolved=fsm
fsm=MODERATE
alpha=500
resolved_policy=fsm
policy_reason=state
thermal_state=normal
battery_state=normal
lowbat=0
screen=1
batt=69
temp=39
model_generation=5
smart_tuning_protocol=2
battery_bias=0
learn_progress=-1
learn_rate=80
takeover_phase=active
takeover_owner=fsm
timestamp=10000"""
    private fun input(kind:String="profile", id:String="performance", json:String=raw, status:String=frame,
                      table:KinAiStrategy.Hardware=hw) = KinAiStrategy.prepare(KinAiStrategy.Target(kind,id),json,status,table)
    private fun response(steps:String) = JSONObject("""{"recommendation":{"summary":"保持温控。","steps":$steps}}""")
    private fun plan(i:KinAiStrategy.Input, steps:String, json:String=raw) =
        KinAiStrategy.plan(json,i,requireNotNull(KinAiStrategy.parse(response(steps),i)))
    private fun reject(f:()->Unit) { assertThrows(IllegalArgumentException::class.java) { f() } }

    @Test fun `explicit profile shifts exact hardware points without touching anything else`() {
        val i=input()
        val p=plan(i,"""{"little":1,"big":0,"gpu":-1}""")
        assertEquals(2,p.changes.size)
        val expected=JSONObject(raw)
        expected.getJSONArray("models").getJSONObject(0).put("freq_max_c0","2611200").put("gpu_max_mhz","1050")
        assertEquals(expected.toStableString(),p.json)
        assertFalse(i.wire.contains("not.public"))
        assertFalse(i.wire.contains("gov_c1"))
        assertEquals(3129600,JSONObject(i.wire).getJSONObject("current").getInt("big"))
    }

    @Test fun `category changes one cap without touching core mask or gpu zero`() {
        val i=input("category","video")
        val r=plan(i,"""{"little":-1,"big":0,"gpu":1}""")
        assertEquals(1,r.changes.size)
        val expected=JSONObject(raw)
        SmartPlanPatch.auto(expected).getJSONObject("app_policy").getJSONObject("video").put("maxL","39")
        assertEquals(expected.toStableString(),r.json)
    }

    @Test fun `only real active states and uniquely matched non game models are eligible`() {
        reject { input("state","gaming") };reject { input("profile","game_heavy") }
        reject { input("category","game") };reject { input("category","undefined") }
        reject { input("state","moderate",status=frame.replace("fsm=MODERATE","fsm=SMART")) }
        reject { input("category","audio",json=raw.replace("\"learn_rate\"","\"app_policy_enable\":false,\"learn_rate\"")) }
        reject { input(status=frame.replace("resolved_policy=fsm","resolved_policy=rom_managed")) }
        reject { input(json=raw.replace("\"video\",\"is_game\"","\"performance\",\"is_game\"")) }
        reject { input(table=hw.copy(p1=0)) }
        reject { input(table=hw.copy(little=listOf(1,2),big=emptyList(),gpu=emptyList())) }
    }

    @Test fun `hardware and missing fields fail closed per axis`() {
        val i=input("profile","video");assertEquals(setOf("little"),i.current.keys)
        assertNull(KinAiStrategy.parse(response("""{"little":1,"gpu":1}"""),i))
        val one=plan(i,"""{"little":1}""")
        assertEquals(1,one.changes.size);assertTrue(one.json.contains("1670400"))
        val limited=input(json=raw.replace("3129600","3100000"),table=hw.copy(gpu=emptyList()))
        assertEquals(setOf("little"),limited.current.keys)
    }

    @Test fun `no raising under heat battery protection or sustained load`() {
        for (s in listOf(frame.replace("normal","critical"),frame.replace("39","54"),frame.replace("69","15"),
            frame.replace("MODERATE","SUSTAINED"),frame+"\nvendor_clamp=1")) {
            val i=input(status=s)
            assertTrue(plan(i,"""{"little":1,"big":1,"gpu":1}""").changes.isEmpty())
        }
        assertTrue(plan(input("state","sustained"),"""{"little":1,"big":1,"gpu":1}""").changes.isEmpty())
    }

    @Test fun `direction envelope has exact keys and integer types`() {
        val i=input()
        for(x in listOf("2","-2","1.5","true","null","\"1\"")) assertNull(KinAiStrategy.parse(response("""{"little":$x,"big":0,"gpu":1}"""),i))
        for(s in listOf("{}","""{"big":0,"gpu":1}""","""{"little":1,"big":0,"gpu":1,"mode":0}"""))
            assertNull(KinAiStrategy.parse(response(s),i))
        assertNull(KinAiStrategy.parse(JSONObject("""{"recommendation":{"summary":"旧响应","changes":{"learn_rate":90}}}"""),i))
        assertNull(KinAiPolicy.parseRecommendation(response("""{"little":1}"""),SmartTuningValues()))
    }

    @Test fun `extreme bias and dynamic low caps cannot be driven lower`() {
        val s=frame.replace("alpha=500","alpha=1606")
        val i=input("state","light_idle",status=s)
        assertTrue(plan(i,"""{"little":-1,"big":-1,"gpu":0}""").changes.isEmpty())
        assertTrue(plan(i,"""{"little":1,"big":1,"gpu":0}""").changes.isEmpty())
        val snap=KinAiTuning.snapshot(raw,"auto",s,"versionCode=261214\nsmartTuningProtocol=2",3628800,4608000,10000)!!
        val suggest=KinAiPolicy.Plan("再省电",SmartTuningValues(80),setOf("battery_bias"))
        val p=KinAiTuning.preview(snap,null,suggest)
        assertTrue(p.changes.isEmpty());assertTrue(p.warnings.any { it.contains("未采纳") })
    }

    @Test fun `state patch keeps other leaves and unselected dynamic values`() {
        val i=input("state","moderate")
        val p=plan(i,"""{"little":-1,"big":0,"gpu":1}""")
        val a=SmartPlanPatch.auto(JSONObject(p.json)).getJSONObject("fsm_policy")
        val m=a.getJSONObject("moderate")
        assertEquals("55",m.getString("maxL"));assertEquals("55",m.getString("gpu"))
        assertFalse(m.has("maxB"));assertEquals(12,m.getInt("future"));assertEquals("45",a.getJSONObject("gaming").getString("gpu"))
    }

    @Test fun `request contains no local identity or settings and requires matching protocol`() {
        val snap=KinAiTuning.snapshot(raw,"auto",frame,"versionCode=261214\nsmartTuningProtocol=2",3628800,4608000,10000)!!
        val i=input().copy(sourceStamp="local-only-stamp")
        val body=KinAiTuning.makeRequest(snap,"smooth","strategy-123",null,"大核保持，优先滑动流畅",i)
        val signed=KinAiGuestProtocol.attach(body,"a".repeat(32))
        for (hidden in listOf("packages","not.public","cores","opaque","local-only-stamp","freq_min_c0","policy0")) assertFalse(signed.contains(hidden))
        assertTrue(KinAiStrategy.validWire(JSONObject(signed).getJSONObject("strategy")))
        reject { KinAiTuning.makeRequest(snap,"smooth","strategy-123",SurveyAnswers(),"保持",i) }
        reject { KinAiGuestProtocol.attach(JSONObject(body).put("answers",JSONObject()).toString(),"a".repeat(32)) }
        fun key(m:KinAiStrategy.Input)=KinAiGuestProtocol.retryKey(raw,"auto","261214","smooth",null,"保持",m.wire)
        assertNotEquals(key(i),key(input("category","video")))
    }
}

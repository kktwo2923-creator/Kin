package com.ktwo.cts.data

import org.json.JSONObject

/** Copy only changes under AutoMode; retain unknown overlay data and do not freeze factory defaults. */
internal object SmartPlanPatch {
    private fun equal(a: Any?, b: Any?): Boolean = when {
        a is JSONObject && b is JSONObject -> a.toStableString() == b.toStableString()
        else -> a == b
    }
    fun auto(doc: JSONObject): JSONObject = doc.getJSONObject("Function").getJSONObject("AutoMode")

    fun changed(before: JSONObject, target: JSONObject): Set<String> =
        target.keys().asSequence().filter { !equal(before.opt(it), target.opt(it)) }.toSet()

    fun merge(doc: JSONObject, overlay: JSONObject) {
        val source = overlay.optJSONObject("Function") ?: return
        val dest = doc.optJSONObject("Function") ?: JSONObject().also { doc.put("Function", it) }
        fun combine(target: JSONObject, delta: JSONObject) {
            for (key in delta.keys()) {
                val a = target.optJSONObject(key)
                val b = delta.optJSONObject(key)
                if (a != null && b != null) combine(a,b) else target.put(key,delta.get(key))
            }
        }
        combine(dest, source)
    }

    fun patch(overlay: JSONObject, before: JSONObject, proposed: JSONObject): Set<String> {
        val prev = auto(before)
        val next = auto(proposed)
        val diff = changed(prev, next)
        if (diff.isEmpty()) return diff
        val fn = overlay.optJSONObject("Function") ?: JSONObject().also { overlay.put("Function", it) }
        val out = fn.optJSONObject("AutoMode") ?: JSONObject().also { fn.put("AutoMode", it) }
        // Recurse into FSM state objects. Copying the whole fsm_policy block would
        // freeze unrelated factory caps into settings.json, even if the preview
        // only changed one CPU cluster or GPU limit.
        fun putChanges(dst: JSONObject, old: JSONObject?, desired: JSONObject) {
            for (key in desired.keys()) {
                val a = old?.opt(key)
                val b = desired.get(key)
                if (equal(a, b)) continue
                if (b is JSONObject && (a == null || a is JSONObject)) {
                    val child = dst.optJSONObject(key) ?: JSONObject()
                    putChanges(child, a as? JSONObject, b)
                    if (child.length() > 0) dst.put(key, child)
                } else dst.put(key, b)
            }
        }
        putChanges(out, prev, next)
        return diff
    }
}

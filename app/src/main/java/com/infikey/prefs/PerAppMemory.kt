package com.infikey.prefs

import android.content.Context
import org.json.JSONObject

/** Per-app AI tone memory (the language memory was removed — one language everywhere). */
class PerAppMemory(context: Context) {

    data class Memory(val tone: String)

    private val prefs = context.getSharedPreferences("infikey", Context.MODE_PRIVATE)

    /**
     * Self-healing read: a corrupted JSON blob (interrupted write, bad sync)
     * used to throw here on every call — and remember() runs from the typing
     * hot path, so it crashed the whole IME mid-word. Now the bad value is
     * wiped once and an empty map is returned instead.
     */
    private fun map(): MutableMap<String, Memory> {
        val raw = prefs.getString("per_app_memory", "{}") ?: "{}"
        val m = runCatching {
            val o = JSONObject(raw)
            val parsed = mutableMapOf<String, Memory>()
            o.keys().asSequence().forEach { pkg ->
                val e = o.getJSONObject(pkg)
                parsed[pkg] = Memory(e.optString("tone", ""))
            }
            parsed
        }.getOrElse {
            android.util.Log.w("PerAppMemory", "corrupt per-app memory reset", it)
            prefs.edit().putString("per_app_memory", "{}").apply()
            mutableMapOf()
        }
        return m
    }

    private fun save(m: Map<String, Memory>) {
        val o = JSONObject()
        m.forEach { (pkg, mem) ->
            o.put(pkg, JSONObject().put("tone", mem.tone))
        }
        prefs.edit().putString("per_app_memory", o.toString()).apply()
    }

    fun get(pkg: String): Memory? = map()[pkg]

    fun rememberTone(pkg: String, tone: String) {
        val m = map()
        m[pkg] = Memory(tone)
        save(m)
    }

    fun clear(pkg: String) {
        save(map().filterKeys { it != pkg })
    }
}

package com.mandobt

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray

object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(c: Context) {
        if (!::sp.isInitialized) {
            sp = c.applicationContext.getSharedPreferences("mando", Context.MODE_PRIVATE)
        }
    }

    var mouseSens: Int
        get() = sp.getInt("ms", 50)
        set(v) { sp.edit().putInt("ms", v).apply() }

    var stickSens: Int
        get() = sp.getInt("ss", 50)
        set(v) { sp.edit().putInt("ss", v).apply() }

    var deadzone: Int
        get() = sp.getInt("dz", 20)
        set(v) { sp.edit().putInt("dz", v).apply() }

    var scrollSpeed: Int
        get() = sp.getInt("sc", 50)
        set(v) { sp.edit().putInt("sc", v).apply() }

    var haptics: Boolean
        get() = sp.getBoolean("hp", true)
        set(v) { sp.edit().putBoolean("hp", v).apply() }

    var lastMac: String?
        get() = sp.getString("mac", null)
        set(v) { sp.edit().putString("mac", v).apply() }

    /** 0 = solo mando, 1 = teclado + mouse, 2 = todo junto */
    var mode: Int
        get() = sp.getInt("mode", 0)
        set(v) { sp.edit().putInt("mode", v).apply() }

    /** 0 = numeración Android, 1 = secuencial (PC / emuladores) */
    var btnMap: Int
        get() = sp.getInt("btnmap", 0)
        set(v) { sp.edit().putInt("btnmap", v).apply() }

    /** Gatillos: 0 = botón + eje, 1 = solo botón, 2 = solo eje */
    var trigMode: Int
        get() = sp.getInt("trig", 0)
        set(v) { sp.edit().putInt("trig", v).apply() }

    /** En perfiles Switch: cada botón manda la letra que dice (A=A, B=B, X=X, Y=Y) */
    var switchLabels: Boolean
        get() = sp.getBoolean("swlabels", true)
        set(v) { sp.edit().putBoolean("swlabels", v).apply() }

    /** Perfil actual (nombre) */
    var preset: String
        get() = sp.getString("preset", "Xbox") ?: "Xbox"
        set(v) { sp.edit().putString("preset", v).apply() }

    // ---------- Perfiles ----------
    fun profiles(): MutableList<String> {
        val s = sp.getString("profiles", null) ?: return mutableListOf("Xbox", "PlayStation", "Switch", "Genérico")
        return try {
            val a = JSONArray(s)
            MutableList(a.length()) { a.getString(it) }
        } catch (e: Exception) {
            mutableListOf("Xbox")
        }
    }

    fun saveProfiles(l: List<String>) {
        sp.edit().putString("profiles", JSONArray(l).toString()).apply()
    }

    fun base(name: String): String = sp.getString("base_$name", name) ?: name

    fun setBase(name: String, base: String) {
        sp.edit().putString("base_$name", base).apply()
    }

    fun deleteProfile(name: String) {
        sp.edit().remove("base_$name").remove("layout_$name").remove("layout2_$name").remove("layout3_$name").remove("layout4_$name").remove("layout5_$name").remove("layout6_$name").apply()
    }

    fun renameProfile(old: String, new: String) {
        val all = profiles()
        val i = all.indexOf(old)
        if (i >= 0) all[i] = new
        saveProfiles(all)
        val e = sp.edit()
        e.putString("base_$new", base(old))
        layout(old)?.let { e.putString("layout6_$new", it) }
        e.remove("base_$old")
        e.remove("layout_$old")
        e.remove("layout2_$old")
        e.remove("layout3_$old")
        e.remove("layout4_$old")
        e.remove("layout5_$old")
        e.remove("layout6_$old")
        e.apply()
    }

    fun layout(name: String): String? = sp.getString("layout6_$name", null)

    fun saveLayout(name: String, json: String?) {
        val e = sp.edit()
        if (json == null) e.remove("layout6_$name") else e.putString("layout6_$name", json)
        e.apply()
    }
}

/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.wenxin

import android.content.Context

internal class InputSettings(context: Context) {
    private val prefs = context.getSharedPreferences("wenxin_input", Context.MODE_PRIVATE)

    var chinese by choice("chinese", "luna_pinyin_simp")
    var language by choice("language", "en")
    var traditional by toggle("traditional", false)
    var correction by toggle("correction", true)
    var prediction by toggle("prediction", true)
    var autoCaps by toggle("auto_caps", false)

    val chineseSchema: String
        get() = if (chinese == "luna_pinyin_simp" && !correction) "wenxin_pinyin_exact" else chinese

    val latinSchema: String?
        get() = if (language == "en" && !prediction) null else "wenxin_$language"

    companion object {
        val latinSchemas = setOf("wenxin_en", "wenxin_fr", "wenxin_es")
    }

    private fun choice(key: String, default: String) = object : kotlin.properties.ReadWriteProperty<Any?, String> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) =
            prefs.getString(key, default) ?: default

        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: String) {
            prefs.edit().putString(key, value).apply()
        }
    }

    private fun toggle(key: String, default: Boolean) = object : kotlin.properties.ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) =
            prefs.getBoolean(key, default)

        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Boolean) {
            prefs.edit().putBoolean(key, value).apply()
        }
    }
}

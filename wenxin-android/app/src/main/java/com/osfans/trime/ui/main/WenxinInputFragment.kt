/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.ui.main

import android.os.Bundle
import androidx.preference.ListPreference
import androidx.preference.PreferenceCategory
import androidx.preference.SwitchPreferenceCompat
import com.osfans.trime.ui.common.PaddingPreferenceFragment
import com.osfans.trime.wenxin.InputSettings

class WenxinInputFragment : PaddingPreferenceFragment() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val settings = InputSettings(requireContext())
        preferenceScreen = preferenceManager.createPreferenceScreen(requireContext())

        section("中文与多语言").apply {
            choices("中文输入", listOf(
                "全拼" to "luna_pinyin_simp",
                "双拼 · 自然码" to "double_pinyin",
                "双拼 · 小鹤" to "double_pinyin_flypy",
                "五笔 · 86 版" to "wubi86",
            ), settings.chinese) { settings.chinese = it }
            choices("多语言输入", listOf(
                "英语" to "en",
                "法语" to "fr",
                "西班牙语" to "es",
            ), settings.language) { settings.language = it }
            switch("繁体输入", "中文候选以繁体呈现", settings.traditional) { settings.traditional = it }
        }

        section("拼音").apply {
            switch("拼音拼写纠错", "为全拼输入提供纠错候选", settings.correction) { settings.correction = it }
        }

        section("字母输入").apply {
            switch("英文预测", "输入英文时显示离线单词补全", settings.prediction) { settings.prediction = it }
            switch("首字母自动大写", "在普通文本字段的句首自动使用大写", settings.autoCaps) { settings.autoCaps = it }
        }
    }

    private fun section(name: String) = PreferenceCategory(requireContext()).apply {
        title = name
        isIconSpaceReserved = false
        preferenceScreen.addPreference(this)
    }

    private fun PreferenceCategory.choices(
        name: String,
        options: List<Pair<String, String>>,
        current: String,
        update: (String) -> Unit,
    ) {
        addPreference(ListPreference(context).apply {
            title = name
            key = "wenxin_input_" + name
            dialogTitle = name
            isPersistent = false
            isIconSpaceReserved = false
            entries = options.map { it.first }.toTypedArray()
            entryValues = options.map { it.second }.toTypedArray()
            value = current
            summaryProvider = ListPreference.SimpleSummaryProvider.getInstance()
            setOnPreferenceChangeListener { _, value -> update(value as String); true }
        })
    }

    private fun PreferenceCategory.switch(name: String, detail: String, enabled: Boolean, update: (Boolean) -> Unit) {
        addPreference(SwitchPreferenceCompat(context).apply {
            title = name
            key = "wenxin_input_" + name
            summary = detail
            isPersistent = false
            isIconSpaceReserved = false
            isChecked = enabled
            setOnPreferenceChangeListener { _, value -> update(value as Boolean); true }
        })
    }
}

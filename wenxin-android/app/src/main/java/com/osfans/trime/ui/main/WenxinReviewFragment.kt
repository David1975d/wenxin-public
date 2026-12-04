/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.ui.main

import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceViewHolder
import com.osfans.trime.R
import com.osfans.trime.ui.common.PaddingPreferenceFragment
import com.osfans.trime.wenxin.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WenxinReviewFragment : PaddingPreferenceFragment() {
    private val store by lazy { ReviewStore(requireContext()) }
    private var date = ReviewContract.yesterday()
    private var busy = false
    private var dateDialog: AlertDialog? = null
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) { render(null) }
    override fun onResume() {
        super.onResume()
        requireActivity().window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        load()
    }
    override fun onPause() {
        requireActivity().window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onPause()
    }
    override fun onDestroyView() {
        dateDialog?.dismiss()
        dateDialog = null
        super.onDestroyView()
    }
    private fun row(title: String, summary: String, action: (() -> Unit)? = null) = Preference(requireContext()).apply {
        this.title = title; this.summary = summary; isPersistent = false
        if (action != null) setOnPreferenceClickListener { action(); true }
    }
    private fun load() { lifecycleScope.launch {
        val selected = date
        val day = withContext(Dispatchers.IO) { runCatching { store.load(selected) }.getOrNull() }
        if (isAdded && selected == date) render(day)
    } }
    private fun render(day: ReviewDay?) {
        preferenceScreen = preferenceManager.createPreferenceScreen(requireContext()).apply {
            addPreference(object : Preference(requireContext()) {
                init {
                    layoutResource = R.layout.wenxin_review_header
                    isSelectable = false
                    isPersistent = false
                }

                override fun onBindViewHolder(holder: PreferenceViewHolder) {
                    super.onBindViewHolder(holder)
                    (holder.findViewById(R.id.review_date) as TextView).apply {
                        text = "$date  ▾"
                        contentDescription = "选择回顾日期，当前为 $date"
                        isEnabled = !busy
                        setOnClickListener { chooseDate() }
                    }
                }
            })
            val review = day?.review
            if (review == null) {
                addPreference(row(if (busy) "正在整理这一天……" else "这一天还没有回顾", when {
                    busy -> "可离开此页，输入体验不受影响。"
                    day == null -> "正在读取本机记录。若一直未显示，请检查记录与隐私。"
                    day.fragments.isEmpty() -> "没有可用的输入片段。没有记录，不代表这一天没有收获。开启记录后，内容会从此后开始积累。"
                    day.error.isNotEmpty() -> day.error
                    else -> "已记录 ${day.fragments.size} 个片段。授权云端分析并配置密钥后，可整理这一天。"
                }))
                if (day != null && day.fragments.isNotEmpty()) addPreference(row("生成这一天的回顾", "只处理所选日期；可在“记录与隐私”中先核对原文。") { generate() }.apply { isEnabled = !busy })
            } else {
                fun section(title: String, items: List<ReviewItem>, empty: String) {
                    val category = PreferenceCategory(context).apply { this.title = title }
                    addPreference(category)
                    if (items.isEmpty()) category.addPreference(row("暂时没有足够依据", empty))
                    items.forEach { item -> category.addPreference(row(item.text, "查看 ${item.evidence.size} 处原文依据") {
                        val sources = day.fragments.associateBy { it.id }
                        val text = item.evidence.joinToString("\n\n") {
                            val source = sources.getValue(it.id)
                            java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date(source.time)) + "\n“${it.quote}”"
                        }
                        AlertDialog.Builder(context).setTitle("原文依据").setMessage(text).setPositiveButton("关闭", null).show()
                    }) }
                }
                section("今天做了什么", review.activities, "片段不足以确认已发生的活动，计划和愿望不会算作完成。")
                section("持续关注什么", review.focuses, "还没有发现由不同片段共同支持的反复关注。")
                addPreference(row("留给今晚的你", review.encouragement))
            }
            addPreference(row("回顾只是一扇窗口", "依据已记录的输入片段生成，可能包含草稿，也可能遗漏或理解有误；它不代表你完整的一天。\n\n本机记录${if (store.recording) "已开启" else "已暂停"} · 云端分析${if (store.cloud) "已授权" else "未授权"}。在“记录与隐私”管理。"))
        }
    }
    private fun generate() {
        if (busy) return
        busy = true; load()
        val context = requireContext().applicationContext
        val selected = date
        lifecycleScope.launch {
            val result = runCatching { ReviewGenerator.generate(context, selected) }
            busy = false
            if (isAdded) {
                if (result.isFailure) AlertDialog.Builder(requireContext()).setTitle("回顾暂未生成")
                    .setMessage("请确认已授权云端分析、填写有效密钥且网络可用。如果设置无误，稍后重试；已有片段仍保留在本机。")
                    .setPositiveButton("知道了", null).show()
                load()
            }
        }
    }
    private fun chooseDate() = viewLifecycleOwner.lifecycleScope.launch {
        val dates = withContext(Dispatchers.IO) {
            val today = ReviewContract.day()
            (store.dates().filter { it < today } + ReviewContract.yesterday()).distinct().sorted()
        }
        if (busy || dateDialog?.isShowing == true) return@launch

        val builder = AlertDialog.Builder(requireContext()).setTitle("选择回顾日期")
        val context = builder.context
        fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

        fun wheel(label: String) = NumberPicker(context).apply {
            contentDescription = label
            descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
            wrapSelectorWheel = false
        }

        fun NumberPicker.showValues(values: List<String>, selected: String, unit: String) {
            displayedValues = null
            minValue = 0
            maxValue = values.lastIndex
            displayedValues = values.map { "${it}${unit}" }.toTypedArray()
            value = values.indexOf(selected).coerceAtLeast(0)
            wrapSelectorWheel = false
        }

        val year = wheel("年")
        val month = wheel("月")
        val day = wheel("日")
        val byYear = dates.groupBy { it.substring(0, 4) }
        val years = byYear.keys.toList()
        var months = emptyList<String>()
        var days = emptyList<String>()

        fun updateDays(selectedDay: String) {
            days = byYear.getValue(years[year.value])
                .filter { it.substring(5, 7) == months[month.value] }
                .map { it.substring(8, 10) }
            day.showValues(days, selectedDay, "日")
        }

        fun updateMonths(selectedMonth: String, selectedDay: String) {
            months = byYear.getValue(years[year.value]).map { it.substring(5, 7) }.distinct()
            month.showValues(months, selectedMonth, "月")
            updateDays(selectedDay)
        }

        val (selectedYear, selectedMonth, selectedDay) = (date.takeIf { it in dates } ?: dates.last()).split('-')
        year.showValues(years, selectedYear, "年")
        updateMonths(selectedMonth, selectedDay)
        year.setOnValueChangedListener { _, _, _ -> updateMonths(months[month.value], days[day.value]) }
        month.setOnValueChangedListener { _, _, _ -> updateDays(days[day.value]) }

        val wheels = LinearLayout(context).apply {
            layoutDirection = LinearLayout.LAYOUT_DIRECTION_LTR
            listOf(year, month, day).forEach { addView(it, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f)) }
        }
        val panel = FrameLayout(context).apply {
            setPadding(dp(18), dp(4), dp(18), dp(4))
            addView(View(context).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(ColorUtils.setAlphaComponent(ContextCompat.getColor(context, R.color.colorAccent), 30))
                }
            }, FrameLayout.LayoutParams(MATCH_PARENT, dp(48), Gravity.CENTER))
            addView(wheels, FrameLayout.LayoutParams(MATCH_PARENT, dp(144)))
        }
        dateDialog = builder.setView(panel)
            .setNegativeButton("取消", null)
            .setPositiveButton("查看回顾") { _, _ ->
                date = "${years[year.value]}-${months[month.value]}-${days[day.value]}"
                load()
            }
            .show()
    }
}

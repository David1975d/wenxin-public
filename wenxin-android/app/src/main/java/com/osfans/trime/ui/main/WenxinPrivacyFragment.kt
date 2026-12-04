/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.ui.main

import android.os.Bundle
import com.osfans.trime.ui.common.PaddingPreferenceFragment
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import com.osfans.trime.wenxin.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

open class WenxinPrivacyFragment(private val module: Module = Module.Overview) : PaddingPreferenceFragment() {
    enum class Module { Overview, Local, Cloud }

    private val store by lazy { ReviewStore(requireContext()) }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) = render()

    override fun onResume() {
        super.onResume()
        if (module == Module.Overview || module == Module.Local) render()
        requireActivity().window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    override fun onPause() {
        requireActivity().window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onPause()
    }
    private fun row(title: String, summary: String, action: (() -> Unit)? = null) = Preference(requireContext()).apply {
        this.title = title; this.summary = summary; isPersistent = false
        isIconSpaceReserved = false
        isSelectable = action != null
        if (action != null) setOnPreferenceClickListener { action(); true }
    }
    private val localExplanation =
        "问心会把你用这把键盘输入的文字加密保存在手机上。密码不会记录。已经输入、后来删除或改写的文字也可能保留。暂停后，已有记录仍可查看和删除。"

    private val cloudExplanation =
        "问心会把本机保存的输入片段发送给回顾服务，生成每日回顾。打开「问心」时，也会发送该日入选的片段或已保存的删改版本，整理表达的变化。关闭后会停止发送，已有记录和回顾仍保留。"

    private fun render() {
        preferenceScreen = preferenceManager.createPreferenceScreen(requireContext()).apply {
            when (module) {
                Module.Overview -> {
                    addPreference(row("本机记录", if (store.recording) "已开启" else "已暂停") {
                        findNavController().navigate(NavigationRoute.WenxinLocalRecords)
                    })
                    addPreference(row("云端保存", if (store.cloud) "已授权云端回顾" else "未授权云端回顾") {
                        findNavController().navigate(NavigationRoute.WenxinCloudStorage)
                    })
                }
                Module.Local -> addLocalSettings()
                Module.Cloud -> addCloudSettings()
            }
        }
    }

    private fun PreferenceScreen.addLocalSettings() {
        val options = PreferenceCategory(context).apply {
            title = "记录选项"
            isIconSpaceReserved = false
        }
        addPreference(options)
        options.addCaptureSettings()
        options.addRevisionSettings()

        val management = PreferenceCategory(context).apply {
            title = "记录管理"
            isIconSpaceReserved = false
        }
        addPreference(management)
        management.addPreference(row("查看聊天记录", "按日期查看问心保存的输入片段") { chooseDay() })
        management.addPreference(row("删除记录与回顾", "选择要删除的日期") { chooseDeletionDates() })
    }

    private fun PreferenceGroup.addCaptureSettings() {
        addPreference(SwitchPreferenceCompat(context).apply {
            title = "保存输入记录"
            summary = "加密保存在这台手机上"
            isPersistent = false
            isIconSpaceReserved = false
            isChecked = store.recording
            setOnPreferenceChangeListener { _, value ->
                if (value == true) {
                    confirm("开启本机记录", localExplanation) {
                        store.changeConsent("recording", true)
                        render()
                    }
                } else {
                    confirm("暂停保存输入记录", localExplanation) {
                        store.changeConsent("recording", false)
                        render()
                    }
                }
                false
            }
        })
    }

    private fun PreferenceGroup.addRevisionSettings() {
        addPreference(SwitchPreferenceCompat(context).apply {
            title = "保留反复修改的版本"
            summary = if (store.recording) null else "开启本机记录后可用"
            isPersistent = false
            isIconSpaceReserved = false
            isEnabled = store.recording
            isChecked = store.recording && store.prefs.getBoolean("revisions", false)
            setOnPreferenceChangeListener { _, value ->
                val enable = value == true
                val heading = if (enable) "保留反复修改的版本" else "停止保留修改版本"
                confirm(heading,
                    "同一段文字反复删除、重写时，问心会把检测到的版本加密保留在手机上，方便你回看措辞变化。关闭后停止保留新版本，已有版本仍可回看。") {
                    store.changeConsent("revisions", enable)
                    render()
                }
                false
            }
        })
    }

    private fun chooseDeletionDates() = viewLifecycleOwner.lifecycleScope.launch {
        val dates = withContext(Dispatchers.IO) { store.dates() }
        if (dates.isEmpty()) {
            AlertDialog.Builder(requireContext()).setTitle("还没有可删除的记录")
                .setPositiveButton("关闭", null).show()
            return@launch
        }
        val selected = BooleanArray(dates.size)
        val picker = AlertDialog.Builder(requireContext()).setTitle("选择要删除的日期")
            .setMultiChoiceItems(dates.toTypedArray(), selected) { dialog, index, checked ->
                selected[index] = checked
                (dialog as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = selected.any { it }
            }
            .setNegativeButton("取消", null)
            .setPositiveButton("下一步") { _, _ ->
                val chosen = dates.filterIndexed { index, _ -> selected[index] }
                confirm("删除所选日期的记录与回顾？",
                    chosen.joinToString("、") + "\n\n所选日期的本机记录与回顾会永久删除。已发送给回顾服务的内容无法撤回。") {
                    viewLifecycleOwner.lifecycleScope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { store.deleteDates(chosen) }
                        }
                        android.widget.Toast.makeText(requireContext(),
                            if (result.isSuccess) "已删除所选日期" else "未能完成删除，请重新查看记录",
                            android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }.show()
        picker.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
    }

    private fun PreferenceScreen.addCloudSettings() {
        addPreference(row("回顾如何生成",
            "经你授权后，问心会把保存的输入片段发送给你配置的回顾服务。一天结束后才会生成回顾，也可能补生成最近几天的回顾。"))
        addPreference(row("回顾供你参考",
            "回顾从零散的文字里整理线索，给你多一个看待这一天的角度。片段可能只是草稿，回顾也可能有遗漏或理解偏差。"))
        addPreference(row("关闭后的影响",
            "关闭后，问心会停止后续发送，已有记录和回顾仍保留在手机上。已发送的内容由服务方按其规则处理。"))

        addPreference(SwitchPreferenceCompat(context).apply {
            title = "生成每日回顾"
            summary = "把保存的输入片段发送给回顾服务"
            isPersistent = false
            isIconSpaceReserved = false
            isChecked = store.cloud
            setOnPreferenceChangeListener { _, value ->
                if (value == true) {
                    val host = android.net.Uri.parse(store.endpoint).host
                    val recipient = if (host.isNullOrBlank()) "" else "\n\n接收方：$host"
                    confirm("开启云端回顾", "$cloudExplanation\n\n已发送的内容无法撤回，服务方按自己的规则处理。$recipient") {
                        store.changeConsent("cloud", true)
                        DailyReviewWorker.schedule(context)
                        render()
                    }
                } else {
                    store.changeConsent("cloud", false)
                    DailyReviewWorker.schedule(context)
                    render()
                }
                false
            }
        })
        addPreference(row("回顾服务设置", "") { modelSettings() })
    }

    private fun clearKey() {
        confirm("清除服务密钥", "云端回顾会同时关闭。再次使用时需要重新填写密钥。") {
            store.changeConsent("cloud", false)
            DailyReviewWorker.schedule(requireContext())
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { store.setApiKey("") }
                render()
            }
        }
    }

    private fun confirm(title: String, message: String, action: () -> Unit) {
        AlertDialog.Builder(requireContext()).setTitle(title).setMessage(message)
            .setNegativeButton("取消", null).setPositiveButton("确认") { _, _ -> action() }.show()
    }
    private fun modelSettings() {
        val context = requireContext()
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (20 * resources.displayMetrics.density).toInt(); setPadding(padding, 0, padding, 0)
        }
        fun field(hint: String, value: String = "", password: Boolean = false) = EditText(context).apply {
            this.hint = hint; setText(value); setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or if (password) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            if (android.os.Build.VERSION.SDK_INT >= 26) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            layout.addView(this)
        }
        val endpoint = field("服务地址", store.endpoint)
        val model = field("模型名称", store.model)
        val key = field("服务密钥（留空沿用原密钥）", password = true)
        val dialog = AlertDialog.Builder(context).setTitle("回顾服务设置").setView(layout)
            .setNeutralButton("清除密钥") { _, _ -> clearKey() }
            .setNegativeButton("取消", null).setPositiveButton("保存", null).create()
        dialog.setOnShowListener {
            dialog.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    ReviewClient.validateEndpoint(endpoint.text.toString().trim())
                    require(model.text.isNotBlank() && key.text.none { it.isWhitespace() })
                } catch (_: Exception) { endpoint.error = "请检查服务地址、模型名称和密钥"; return@setOnClickListener }
                val url = endpoint.text.toString().trim(); val name = model.text.toString().trim(); val secret = key.text.toString()
                store.changeConsent("cloud", false)
                store.prefs.edit().putString("endpoint", url).putString("model", name).apply()
                DailyReviewWorker.schedule(context)
                lifecycleScope.launch {
                    val ok = withContext(Dispatchers.IO) { runCatching { if (secret.isNotEmpty()) store.setApiKey(secret) }.isSuccess }
                    if (ok) { dialog.dismiss(); render() } else key.error = "密钥未能加密保存，请重试"
                }
            }
        }
        dialog.show()
    }
    private fun chooseDay() { lifecycleScope.launch {
        val dates = withContext(Dispatchers.IO) { store.dates() }
        if (dates.isEmpty()) {
            AlertDialog.Builder(requireContext()).setTitle("还没有记录")
                .setMessage("开启本机记录后，用问心键盘输入的文字会保存在这里。")
                .setPositiveButton("关闭", null).show()
            return@launch
        }
        AlertDialog.Builder(requireContext()).setTitle("选择查看日期").setNegativeButton("取消", null).setItems(dates.toTypedArray()) { _, index -> showDay(dates[index]) }.show()
    } }
    private fun showDay(date: String) { lifecycleScope.launch {
        val day = withContext(Dispatchers.IO) { runCatching { store.load(date) }.getOrNull() }
        val message = day?.fragments?.joinToString("\n\n") {
            java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date(it.time)) + "  " + it.text
        } ?: "记录无法读取，请删除后重新记录。"
        AlertDialog.Builder(requireContext()).setTitle("$date · ${day?.fragments?.size ?: 0} 个片段")
            .setMessage(message.ifEmpty { "没有输入片段" }).setPositiveButton("关闭", null)
            .show()
    } }
}

class WenxinLocalRecordsFragment : WenxinPrivacyFragment(Module.Local)

class WenxinCloudStorageFragment : WenxinPrivacyFragment(Module.Cloud)

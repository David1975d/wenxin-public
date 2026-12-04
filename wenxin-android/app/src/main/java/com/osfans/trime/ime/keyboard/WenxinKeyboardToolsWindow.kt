/* SPDX-License-Identifier: GPL-3.0-or-later */

package com.osfans.trime.ime.keyboard

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.osfans.trime.R
import com.osfans.trime.data.theme.Theme
import com.osfans.trime.ime.switches.SwitchOptionEntryUi
import com.osfans.trime.ime.window.BoardWindow
import org.kodein.di.instance
import splitties.dimensions.dp

class WenxinKeyboardToolsWindow(
    private val onNumber: () -> Unit,
    private val onSymbols: () -> Unit,
    private val onEditor: () -> Unit,
    private val onSettings: () -> Unit,
) : BoardWindow.BarBoardWindow() {
    override val title = "键盘功能"
    private val theme: Theme by di.instance()

    override fun onCreateView(): View = LinearLayout(context).apply {
        gravity = Gravity.TOP
        setPadding(dp(8), dp(12), dp(8), 0)
        addTool("数字键盘", R.drawable.ic_baseline_keyboard_24, onNumber)
        addTool("符号", 0, onSymbols)
        addTool("文字编辑", R.drawable.ic_baseline_edit_24, onEditor)
        addTool("键盘设置", R.drawable.ic_baseline_settings_24, onSettings)
    }

    private fun LinearLayout.addTool(label: String, icon: Int, action: () -> Unit) {
        val item = SwitchOptionEntryUi(context, theme)
        item.setEntry(label, icon)
        item.bkg.background = null
        item.root.contentDescription = label
        item.root.setOnClickListener { action() }
        addView(item.root, LinearLayout.LayoutParams(0, dp(86), 1f))
    }

    override fun onAttached() = Unit

    override fun onDetached() = Unit
}

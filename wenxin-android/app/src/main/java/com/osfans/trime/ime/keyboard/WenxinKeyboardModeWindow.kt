/* SPDX-License-Identifier: GPL-3.0-or-later */

package com.osfans.trime.ime.keyboard

import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.osfans.trime.data.theme.ColorManager
import com.osfans.trime.ime.window.BoardWindow
import splitties.dimensions.dp

class WenxinKeyboardModeWindow(
    override val title: String,
    private val onQwerty: (() -> Unit)? = null,
    private val onNineKey: (() -> Unit)? = null,
    private val onHandwriting: (() -> Unit)? = null,
) : BoardWindow.BarBoardWindow() {
    override fun onCreateView(): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(20), dp(8), dp(20), dp(8))
        val selectQwerty = onQwerty
        if (selectQwerty == null) {
            addView(ImageView(context).apply {
                setImageResource(android.R.drawable.ic_btn_speak_now)
                setColorFilter(ColorManager.getColor("hilited_candidate_text_color"))
            }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { bottomMargin = dp(10) })
            addView(label("语音输入暂未开放").apply {
                gravity = Gravity.CENTER
                setTextColor(ColorManager.getColor("comment_text_color"))
            })
        } else {
            addChoice("26 键", selectQwerty)
            onNineKey?.let { addChoice("9 键", it) }
            onHandwriting?.let { addChoice("手写", it) }
        }
    }

    private fun LinearLayout.addChoice(name: String, action: () -> Unit) {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), 0, dp(18), 0)
            background = ColorManager.getDecorDrawable("key_back_color", "key_border_color", dp(1), dp(9f))
            addView(label(name), LinearLayout.LayoutParams(0, -2, 1f))
            setOnClickListener { action() }
        }
        addView(row, LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(8) })
    }

    private fun label(text: String) = TextView(context).apply {
        this.text = text
        textSize = 16f
        setTextColor(ColorManager.getColor("key_text_color"))
    }

    override fun onAttached() = Unit

    override fun onDetached() = Unit
}

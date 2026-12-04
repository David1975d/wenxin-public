/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.composition

import android.content.Context
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.text.buildSpannedString
import com.osfans.trime.core.CompositionProto
import com.osfans.trime.data.theme.ColorManager
import com.osfans.trime.data.theme.FontManager
import com.osfans.trime.data.theme.Theme
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.view

open class PreeditUi(
    final override val ctx: Context,
    private val theme: Theme,
    private val setupPreeditView: (TextView.() -> Unit)? = null,
    private val onMoveCursor: ((Int) -> Unit)? = null,
) : Ui {
    private val textColor = ColorManager.getColor("text_color")
    private val highlightTextColor = ColorManager.getColor("hilited_text_color")

    val preedit =
        view(::PreeditTextView) {
            setTextColor(textColor)
            textSize = theme.preedit.foreground.fontSize
            typeface = FontManager.getTypeface("text_font")
            setupPreeditView?.invoke(this)
            onMoveCursor = this@PreeditUi.onMoveCursor
            cursorColor = highlightTextColor
            val density = resources.displayMetrics.density
            minimumHeight = (34 * density).toInt()
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(paddingLeft, paddingTop, paddingRight + (4 * density).toInt(), paddingBottom)
        }

    override val root =
        object : LinearLayout(ctx) {
            override fun onInterceptTouchEvent(ev: MotionEvent?): Boolean = false

            init {
                orientation = HORIZONTAL
                add(preedit, lParams())
            }
        }

    var visible = false
        private set

    fun update(composition: CompositionProto) {
        val original = composition.preedit.orEmpty()
        val caret = composition.cursorPos.coerceIn(0, original.length)
        val hasSoftCursor = original.getOrNull(caret) == '‸'
        val display = if (hasSoftCursor) original.removeRange(caret, caret + 1) else original
        val offsets = if (composition.rawInput.isEmpty()) IntArray(0) else cursorOffsets(display, caret, composition)
        val selectionStart = displayOffset(composition.selStart, caret, hasSoftCursor, display.length)
        val selectionEnd = displayOffset(composition.selEnd, caret, hasSoftCursor, display.length)
        val styled = buildSpannedString {
            append(display)
            if (offsets.isNotEmpty() && selectionStart < selectionEnd) {
                val flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                val tint = ColorUtils.setAlphaComponent(highlightTextColor, 36)
                setSpan(BackgroundColorSpan(tint), selectionStart, selectionEnd, flags)
                setSpan(ForegroundColorSpan(highlightTextColor), selectionStart, selectionEnd, flags)
            }
        }
        visible = display.isNotEmpty()
        preedit.updateComposition(styled, if (offsets.isEmpty()) -1 else caret, offsets, composition.rawCaret)
        preedit.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun displayOffset(offset: Int, caret: Int, hasSoftCursor: Boolean, length: Int): Int =
        (if (hasSoftCursor && offset > caret) offset - 1 else offset).coerceIn(0, length)

    private fun cursorOffsets(display: String, caret: Int, composition: CompositionProto): IntArray {
        // Anchor at Rime's raw caret. Display spaces and already converted Hanzi do not consume raw bytes.
        val raw = composition.rawInput.toByteArray()
        val offsets = IntArray(display.length + 1)
        var position = composition.rawCaret.coerceIn(0, raw.size)
        offsets[caret] = position
        for (index in caret - 1 downTo 0) {
            if (position > 0 && display[index].code == raw[position - 1].toInt()) position--
            offsets[index] = position
        }
        position = offsets[caret]
        for (index in caret until display.length) {
            if (position < raw.size && display[index].code == raw[position].toInt()) position++
            offsets[index + 1] = position
        }
        return offsets
    }
}

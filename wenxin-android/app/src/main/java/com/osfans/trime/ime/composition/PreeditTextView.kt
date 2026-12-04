/*
 * SPDX-FileCopyrightText: 2015 - 2024 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.composition

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.TextView

@SuppressLint("AppCompatCustomView")
class PreeditTextView
@JvmOverloads
constructor(
    context: Context,
    attributeSet: AttributeSet? = null,
) : TextView(context, attributeSet) {
    var onMoveCursor: ((Int) -> Unit)? = null
    var cursorColor: Int = 0
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var cursor = -1
    private var rawOffsets = IntArray(0)
    private var gestureOffsets: IntArray? = null
    private var gestureXs = FloatArray(0)
    private var lastPosition = -1

    fun updateComposition(
        display: CharSequence,
        cursor: Int,
        offsets: IntArray,
        rawCaret: Int,
    ) {
        text = display
        this.cursor = cursor
        rawOffsets = offsets
        if (gestureOffsets == null) lastPosition = rawCaret
        if (offsets.isEmpty()) gestureOffsets = null
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val textLayout = layout ?: return
        if (cursor < 0) return
        val line = textLayout.getLineForOffset(cursor)
        val x = totalPaddingLeft + textLayout.getPrimaryHorizontal(cursor)
        val top = totalPaddingTop + textLayout.getLineTop(line)
        val bottom = totalPaddingTop + textLayout.getLineBottom(line)
        val density = resources.displayMetrics.density
        cursorPaint.color = cursorColor
        canvas.drawRoundRect(x - density, top.toFloat(), x + density, bottom.toFloat(), density, density, cursorPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val textLayout = layout ?: return false
                if (rawOffsets.isEmpty()) return false
                val line = textLayout.getLineForVertical(
                    (event.y - totalPaddingTop + scrollY).toInt(),
                )
                val start = textLayout.getLineStart(line)
                val end = textLayout.getLineVisibleEnd(line)
                gestureOffsets = rawOffsets.copyOfRange(start, end + 1)
                gestureXs = FloatArray(end - start + 1) { index ->
                    totalPaddingLeft - scrollX + textLayout.getPrimaryHorizontal(start + index)
                }
                parent?.requestDisallowInterceptTouchEvent(true)
                moveCursor(event.x)
            }
            MotionEvent.ACTION_MOVE -> moveCursor(event.x)
            MotionEvent.ACTION_UP -> {
                moveCursor(event.x)
                gestureOffsets = null
            }
            MotionEvent.ACTION_CANCEL -> gestureOffsets = null
            else -> return gestureOffsets != null
        }
        return true
    }

    private fun moveCursor(x: Float) {
        val offsets = gestureOffsets ?: return
        val nearest = gestureXs.indices.minByOrNull { kotlin.math.abs(gestureXs[it] - x) } ?: return
        val position = offsets[nearest]
        if (position == lastPosition) return
        lastPosition = position
        onMoveCursor?.invoke(position)
    }
}

/* SPDX-License-Identifier: GPL-3.0-or-later */

package com.osfans.trime.ime.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.osfans.trime.data.theme.ColorManager
import com.osfans.trime.ime.core.AutoScaleTextView
import com.osfans.trime.ime.window.BoardWindow
import splitties.dimensions.dp

class WenxinHandwritingWindow(
    private val onCommit: (String) -> Unit,
    private val onDelete: () -> Unit,
    private val onNumbers: () -> Unit,
    private val onLanguage: () -> Unit,
    private val onEnter: () -> Unit,
    private val onSymbols: (WenxinHandwritingWindow) -> Unit,
    private val onResize: () -> Unit,
    private val toolbarHeight: Int,
    private val onSelectSuggestion: (String) -> Unit,
    private val currentSuggestions: () -> List<String>,
) : BoardWindow.BarBoardWindow() {
    override var expandedHeight = false
        private set
    private lateinit var pad: InkPad
    private lateinit var candidates: LinearLayout
    private lateinit var clearInk: TextView
    private var recognizer: DigitalInkRecognizer? = null
    private var active = false
    private var revision = 0
    private var attachmentGeneration = 0
    private val recognizeAfterPause = Runnable { recognize() }

    override fun onCreateView(): View = panel

    private val panel: View by lazy { buildPanel() }

    private fun buildPanel(): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(7), dp(4), dp(7), dp(panelBottomPadding))
        candidates = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }

        val writingArea = FrameLayout(context).apply {
            background = ColorManager.getDecorDrawable("key_back_color", "key_border_color", dp(1), dp(12f))
        }
        pad = InkPad(context, ::onInkChanged).apply {
            contentDescription = "手写区"
            isEnabled = false
        }
        writingArea.addView(pad, FrameLayout.LayoutParams(-1, -1))
        candidates.background = ColorManager.getDecorDrawable("keyboard_back_color", "key_border_color", dp(1), dp(8f))
        writingArea.addView(candidates, FrameLayout.LayoutParams(-1, dp(35), Gravity.TOP).apply {
            topMargin = dp(4)
            marginStart = dp(50)
            marginEnd = dp(50)
        })
        val resize = button("全屏").apply {
            textSize = 12f
            setTextColor(ColorManager.getColor("hilited_candidate_text_color"))
        }
        writingArea.addView(resize, FrameLayout.LayoutParams(dp(50), dp(44), Gravity.TOP or Gravity.START))
        clearInk = button("清空") { pad.clear() }.apply {
            textSize = 12f
            visibility = if (pad.hasInk) View.VISIBLE else View.GONE
        }
        writingArea.addView(clearInk, FrameLayout.LayoutParams(dp(50), dp(44), Gravity.TOP or Gravity.END))

        val rail = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = ColorManager.getDecorDrawable("function_back_color", "key_border_color", dp(1), dp(12f))
            addView(deleteKey(), LinearLayout.LayoutParams(-1, 0, 1f))
            for (symbol in punctuation) addView(punctuationKey(symbol), LinearLayout.LayoutParams(-1, 0, 1f))
        }
        addView(LinearLayout(context).apply {
            addView(writingArea, LinearLayout.LayoutParams(0, -1, 1f))
            addView(rail, LinearLayout.LayoutParams(dp(49), -1).apply { marginStart = dp(7) })
        }, LinearLayout.LayoutParams(-1, 0, 1f))

        val compactControls = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ColorManager.getColor("keyboard_back_color"))
            addView(View(context), LinearLayout.LayoutParams(-1, toolbarHeight))
            addView(LinearLayout(context).apply {
                addView(button("半屏").apply {
                    textSize = 12f
                    setOnClickListener { resize.performClick() }
                }, LinearLayout.LayoutParams(0, -1, 1f))
                for (symbol in punctuation) addView(punctuationKey(symbol), LinearLayout.LayoutParams(0, -1, 1f))
                addView(deleteKey(), LinearLayout.LayoutParams(0, -1, 1f))
            }, LinearLayout.LayoutParams(-1, dp(fullscreenPunctuationHeight)))
            visibility = View.GONE
        }
        addView(compactControls, LinearLayout.LayoutParams(-1, -2))
        resize.setOnClickListener {
            expandedHeight = !expandedHeight
            rail.visibility = if (expandedHeight) View.GONE else View.VISIBLE
            resize.visibility = if (expandedHeight) View.GONE else View.VISIBLE
            compactControls.visibility = if (expandedHeight) View.VISIBLE else View.GONE
            writingArea.background = if (expandedHeight) null else
                ColorManager.getDecorDrawable("key_back_color", "key_border_color", dp(1), dp(12f))
            clearInk.background = if (expandedHeight)
                ColorManager.getDecorDrawable("key_back_color", "key_border_color", dp(1), dp(8f)) else null
            candidates.layoutParams = (candidates.layoutParams as FrameLayout.LayoutParams).apply {
                gravity = if (expandedHeight) Gravity.BOTTOM else Gravity.TOP
                bottomMargin = if (expandedHeight) dp(4) else 0
            }
            pad.outlineInk = expandedHeight
            onResize()
        }

        addView(LinearLayout(context).apply {
            addFooterKey("符", 1f) { onSymbols(this@WenxinHandwritingWindow) }
            addFooterKey("123", 1f, onNumbers)
            addFooterKey("␣", 1.7f) { onCommit(" ") }
            addFooterKey("中/英", 1.15f, onLanguage)
            addFooterKey("↵", 1f, onEnter)
        }, LinearLayout.LayoutParams(-1, dp(footerHeight)).apply { topMargin = dp(footerTopMargin) })
    }

    private val punctuation = listOf("，", "。", "？", "！", "～")

    private fun deleteKey() = button("⌫") { if (pad.hasInk) pad.undo() else onDelete() }.apply {
        contentDescription = "退格"
    }

    private fun punctuationKey(symbol: String) = AutoScaleTextView(context).apply {
        text = symbol
        contentDescription = when (symbol) {
            "，" -> "逗号"
            "。" -> "句号"
            "？" -> "问号"
            "！" -> "感叹号"
            else -> "波浪号"
        }
        gravity = Gravity.CENTER
        textSize = 18f
        centerTextInk = true
        scaleMode = AutoScaleTextView.Mode.Proportional
        setTextColor(ColorManager.getColor("key_text_color"))
        setOnClickListener { onCommit(symbol) }
    }

    companion object {
        const val fullscreenPunctuationHeight = 42
        const val footerHeight = 44
        const val footerTopMargin = 5
        const val panelBottomPadding = 5
    }

    private fun LinearLayout.addFooterKey(label: String, weight: Float, action: () -> Unit) {
        addView(button(label, action).apply {
            textSize = 15f
            contentDescription = when (label) {
                "␣" -> "空格"
                "↵" -> "回车"
                "符" -> "符号"
                "123" -> "数字键盘"
                "中/英" -> "切换到英文输入"
                else -> label
            }
            background = ColorManager.getDecorDrawable("function_back_color", "key_border_color", dp(1), dp(9f))
        }, LinearLayout.LayoutParams(0, -1, weight).apply {
            marginStart = dp(2)
            marginEnd = dp(2)
        })
    }

    override fun onAttached() {
        active = true
        val generation = ++attachmentGeneration
        pad.isEnabled = false
        showMessage("正在检查手写模型…")
        val identifier = DigitalInkRecognitionModelIdentifier.fromLanguageTag("zh-Hani-CN")
        if (identifier == null) {
            showMessage("无法加载中文手写模型")
            return
        }
        val model = DigitalInkRecognitionModel.builder(identifier).build()
        val manager = RemoteModelManager.getInstance()
        fun enable() {
            if (!active || generation != attachmentGeneration) return
            recognizer = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build())
            pad.isEnabled = true
            if (pad.hasInk) onInkChanged(true) else showSuggestions(currentSuggestions())
        }
        fun offerDownload() {
            if (!active || generation != attachmentGeneration) return
            showMessage("下载中文手写模型") {
                showMessage("正在下载手写模型…")
                manager.download(model, DownloadConditions.Builder().build())
                    .addOnSuccessListener { enable() }
                    .addOnFailureListener { if (active && generation == attachmentGeneration) showMessage("下载失败，点此重试") { offerDownload() } }
            }
        }
        manager.isModelDownloaded(model)
            .addOnSuccessListener { downloaded -> if (downloaded) enable() else offerDownload() }
            .addOnFailureListener { offerDownload() }
    }

    override fun onDetached() {
        active = false
        revision++
        pad.removeCallbacks(recognizeAfterPause)
        recognizer?.close()
        recognizer = null
    }

    private fun onInkChanged(strokeFinished: Boolean) {
        revision++
        pad.removeCallbacks(recognizeAfterPause)
        clearInk.visibility = if (pad.hasInk) View.VISIBLE else View.GONE
        candidates.removeAllViews()
        candidates.visibility = View.INVISIBLE
        if (strokeFinished && pad.hasInk) {
            pad.postDelayed(recognizeAfterPause, 350)
        } else if (strokeFinished) {
            showSuggestions(currentSuggestions())
        }
    }

    private fun recognize() {
        val request = revision
        recognizer?.recognize(pad.toInk())
            ?.addOnSuccessListener { result ->
                if (!active || request != revision) return@addOnSuccessListener
                val texts = result.candidates.map { it.text }.filter { it.isNotBlank() }.distinct().take(6)
                if (texts.isEmpty()) showMessage("未识别，可继续写或清空重写")
                texts.forEach { text -> addCandidate(text) }
            }
            ?.addOnFailureListener {
                if (active && request == revision) showMessage("识别失败，点此重试") { recognize() }
            }
    }

    fun showSuggestions(suggestions: List<String>) {
        if (!active || !pad.isEnabled || pad.hasInk) return
        candidates.removeAllViews()
        if (suggestions.isEmpty()) {
            candidates.visibility = View.INVISIBLE
            return
        }
        candidates.visibility = View.VISIBLE
        suggestions.forEach { suggestion ->
            candidates.addView(button(suggestion) { onSelectSuggestion(suggestion) }, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    private fun addCandidate(text: String) {
        candidates.visibility = View.VISIBLE
        candidates.addView(button(text) {
            onCommit(text)
            pad.clear()
        }, LinearLayout.LayoutParams(0, -1, 1f))
    }

    private fun showMessage(text: String, action: (() -> Unit)? = null) {
        candidates.visibility = View.VISIBLE
        candidates.removeAllViews()
        candidates.addView(button(text, action), LinearLayout.LayoutParams(-1, -1))
    }

    private fun button(text: String, action: (() -> Unit)? = null) = TextView(context).apply {
        this.text = text
        gravity = Gravity.CENTER
        textSize = if (text.length <= 2) 19f else 15f
        setTextColor(ColorManager.getColor("key_text_color"))
        action?.let { setOnClickListener { it() } }
    }

    private class InkPad(context: Context, private val onChange: (Boolean) -> Unit) : View(context) {
        var outlineInk = false
            set(value) {
                field = value
                invalidate()
            }

        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            strokeWidth = resources.displayMetrics.density * 5f
            strokeCap = Paint.Cap.ROUND
        }
        private val strokes = mutableListOf<List<Ink.Point>>()
        private var current: MutableList<Ink.Point>? = null
        val hasInk get() = strokes.isNotEmpty()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorManager.getColor("key_text_color")
            strokeWidth = resources.displayMetrics.density * 3f
            strokeCap = Paint.Cap.ROUND
        }

        fun toInk(): Ink = Ink.builder().apply {
            strokes.forEach { points ->
                addStroke(Ink.Stroke.builder().apply { points.forEach { addPoint(it) } }.build())
            }
        }.build()

        fun clear() {
            strokes.clear()
            current = null
            invalidate()
            if (isEnabled) onChange(true)
        }

        fun undo() {
            if (hasInk) strokes.removeAt(strokes.lastIndex)
            invalidate()
            onChange(true)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (outlineInk) {
                strokes.forEach { drawStroke(canvas, it, outline) }
                current?.let { drawStroke(canvas, it, outline) }
            }
            strokes.forEach { drawStroke(canvas, it, paint) }
            current?.let { drawStroke(canvas, it, paint) }
        }

        private fun drawStroke(canvas: Canvas, points: List<Ink.Point>, paint: Paint) {
            val first = points.firstOrNull() ?: return
            canvas.drawPoint(first.x, first.y, paint)
            for (index in 1 until points.size) {
                val from = points[index - 1]
                val to = points[index]
                canvas.drawLine(from.x, from.y, to.x, to.y, paint)
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!isEnabled) return false
            val point = Ink.Point.create(event.x, event.y, event.eventTime)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    current = mutableListOf(point)
                    onChange(false)
                }
                MotionEvent.ACTION_MOVE -> current?.apply {
                    for (index in 0 until event.historySize) {
                        add(Ink.Point.create(event.getHistoricalX(index), event.getHistoricalY(index), event.getHistoricalEventTime(index)))
                    }
                    add(point)
                }
                MotionEvent.ACTION_UP -> {
                    current?.let {
                        it.add(point)
                        strokes.add(it)
                    }
                    current = null
                    onChange(true)
                }
                MotionEvent.ACTION_CANCEL -> {
                    current = null
                    onChange(true)
                }
            }
            invalidate()
            return true
        }
    }
}

/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.ime.core

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.Toast

class VoicePermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "已授权，请再次点按麦克风", Toast.LENGTH_SHORT).show()
        }
        finish()
    }
}

internal class VoiceInput(private val context: Context) {
    private var popup: PopupWindow? = null
    private var recognizer: SpeechRecognizer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable {
        close()
        toast("识别超时，请重试")
    }

    fun close() {
        val old = popup
        popup = null
        releaseRecognizer()
        old?.dismiss()
    }

    private fun releaseRecognizer() {
        handler.removeCallbacks(timeout)
        val old = recognizer
        recognizer = null
        old?.destroy()
    }

    private fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    fun open(anchor: View, commit: (String) -> Unit) {
        if (popup != null) {
            close()
            return
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            runCatching {
                context.startActivity(Intent(context, VoicePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { toast("请在系统设置中允许问心使用麦克风") }
            return
        }
        val local = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        if (!local && !SpeechRecognizer.isRecognitionAvailable(context)) {
            toast("此设备没有可用的语音识别服务")
            return
        }

        val wave = VoiceWave(context).apply {
            contentDescription = if (local) "正在连接语音服务" else "正在连接系统语音服务，可能联网处理音频"
        }
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(10), dp(18), dp(10))
            addView(wave, LinearLayout.LayoutParams(dp(84), dp(38)))
            addView(Button(context).apply {
                text = "取消"
                textSize = 14f
                isAllCaps = false
                setTextColor(Color.rgb(135, 87, 93))
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(Color.rgb(234, 218, 214)),
                    GradientDrawable().apply {
                        setColor(Color.rgb(244, 236, 228))
                        cornerRadius = dp(20).toFloat()
                    },
                    null,
                )
                minimumHeight = 0
                minHeight = 0
                setOnClickListener { close() }
            }, LinearLayout.LayoutParams(dp(96), dp(48)).apply { topMargin = dp(4) })
        }
        val window = PopupWindow(panel, dp(176), dp(110), false).apply {
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(Color.rgb(251, 248, 241))
                setStroke(dp(1), Color.rgb(232, 223, 213))
                cornerRadius = dp(20).toFloat()
            })
            elevation = dp(4).toFloat()
            isOutsideTouchable = true
        }
        popup = window
        window.setOnDismissListener { if (popup === window) close() }

        runCatching {
            val offsetX = (anchor.width - window.width) / 2
            // Drop-down offsets start at the anchor's bottom edge.
            val offsetY = -(anchor.height + window.height) / 2
            window.showAsDropDown(anchor, offsetX, offsetY, Gravity.LEFT)
            val engine = if (local && Build.VERSION.SDK_INT >= 31) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
            recognizer = engine
            engine.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (recognizer === engine) wave.contentDescription = "正在听"
                }

                override fun onBeginningOfSpeech() = Unit

                override fun onRmsChanged(rmsdB: Float) {
                    if (recognizer === engine) wave.updateLevel(rmsdB)
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    if (recognizer === engine) {
                        wave.contentDescription = "正在识别"
                        wave.updateLevel(0f)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) = Unit

                override fun onEvent(eventType: Int, params: Bundle?) = Unit

                override fun onError(error: Int) {
                    if (recognizer !== engine) return
                    timber.log.Timber.d("Voice recognition failed, error=%d, onDevice=%b", error, local)
                    close()
                    toast(when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "没有听清，请再说一次"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "请允许问心使用麦克风"
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                            "当前语音服务无法识别普通话"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "语音服务连接失败，请检查网络"
                        else -> "语音识别暂不可用，请重试"
                    })
                }

                override fun onResults(results: Bundle?) {
                    if (recognizer !== engine) return
                    val text = transcript(results)
                    close()
                    if (text == null) toast("没有识别到文字") else commit(text)
                }
            })
            handler.postDelayed(timeout, 30_000)
            engine.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            })
        }.onFailure {
            close()
            toast("无法启动语音识别，请重试")
        }
    }

    private fun transcript(results: Bundle?): String? =
        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstNotNullOfOrNull { it.trim().takeIf(String::isNotEmpty) }
}


private class VoiceWave(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(182, 129, 131)
        strokeCap = Paint.Cap.ROUND
    }
    private val shape = floatArrayOf(0.33f, 0.62f, 1f, 0.73f, 0.40f)
    private var level = 0f

    fun updateLevel(rms: Float) {
        level = (rms / 12f).coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val step = width / 7f
        paint.strokeWidth = step * 0.46f
        for (i in shape.indices) {
            val x = width / 2f + (i - 2) * step
            val halfHeight = height * shape[i] * (0.24f + 0.20f * level)
            canvas.drawLine(x, height / 2f - halfHeight, x, height / 2f + halfHeight, paint)
        }
    }
}

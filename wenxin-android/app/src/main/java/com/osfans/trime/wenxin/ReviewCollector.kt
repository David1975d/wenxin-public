/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.wenxin

import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.util.UUID

/** Saves only text submitted by Wenxin; never reads the host editor or its existing content. */
class ReviewCollector(context: Context) {
    private val store = ReviewStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private data class Write(val fragment: InputFragment, val epoch: Long, val speed: InputSpeed)
    private val pending = LinkedHashMap<Pair<Long, String>, Write>()
    private val wakeWriter = Channel<Unit>(Channel.CONFLATED)
    private var id = ""
    private var text = ""
    private var lastTime = 0L
    private var epoch = -1L
    private var field: Pair<String?, Int>? = null
    private var speedField: Pair<String?, Int>? = null
    private var speedEpoch = -1L
    private var speedDay = ""
    private var lastCommitTick = 0L

    init {
        scope.launch {
            for (signal in wakeWriter) {
                while (true) {
                    val write = synchronized(pending) {
                        pending.keys.firstOrNull()?.let(pending::remove)
                    } ?: break
                    try {
                        store.append(write.fragment, write.epoch, write.speed)
                    } catch (_: Exception) {
                        store.markWriteFailure(write.fragment.time)
                    }
                }
            }
        }
    }

    private fun enqueue(write: Write) {
        val key = write.epoch to write.fragment.id
        synchronized(pending) {
            val speed = pending[key]?.speed
            pending[key] = if (speed == null) write else write.copy(speed = InputSpeed(
                speed.characters + write.speed.characters,
                speed.activeMillis + write.speed.activeMillis,
            ))
        }
        wakeWriter.trySend(Unit)
    }

    @Synchronized
    fun boundary() {
        resetFragment()
        speedField = null
    }

    private fun resetFragment() { id = ""; text = ""; field = null; lastTime = 0L }

    @Synchronized
    fun committed(value: String, info: EditorInfo?, now: Long = System.currentTimeMillis()) {
        if (!store.recording || info == null || !allowed(info.inputType, info.imeOptions)) { boundary(); return }
        if (value.isEmpty()) return
        val currentField = info.packageName to info.fieldId
        val token = store.epoch
        if (id.isEmpty() || field != currentField || token != epoch || now - lastTime > 90000 ||
            ReviewContract.day(now) != ReviewContract.day(lastTime) || text.length + value.length > 1000) {
            resetFragment(); id = UUID.randomUUID().toString(); field = currentField; epoch = token
        }
        text += value
        lastTime = now
        val longCommit = value.length > 1000
        if (longCommit || text.any { it.isLetter() }) {
            val day = ReviewContract.day(now)
            val tick = android.os.SystemClock.elapsedRealtime()
            val interval = (tick - lastCommitTick).takeIf {
                speedField == currentField && speedEpoch == token && speedDay == day && it in 1L..15000L
            } ?: 0L
            speedField = currentField
            speedEpoch = token
            speedDay = day
            lastCommitTick = tick
            val characters = java.text.BreakIterator.getCharacterInstance(java.util.Locale.CHINESE).run {
                setText(value)
                var count = 0L
                var start = first()
                var end = next()
                while (end != java.text.BreakIterator.DONE) {
                    if (value.substring(start, end).isNotBlank()) count++
                    start = end
                    end = next()
                }
                count
            }
            if (longCommit) {
                splitLongCommit(value).forEachIndexed { index, chunk ->
                    val speed = if (index == 0) InputSpeed(characters, interval) else InputSpeed()
                    enqueue(Write(InputFragment(UUID.randomUUID().toString(), now, chunk), token, speed))
                }
            } else {
                enqueue(Write(InputFragment(id, now, text), token, InputSpeed(characters, interval)))
            }
        }
        if (longCommit || value.any { it == '\n' || it in "。！？!?" }) resetFragment()
    }

    fun keyDown(event: KeyEvent, info: EditorInfo?) {
        if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return
        val unicode = event.unicodeChar
        if (unicode > 0 && unicode and Int.MIN_VALUE == 0 && !Character.isISOControl(unicode)) {
            committed(String(Character.toChars(unicode)), info)
        } else if (event.keyCode == KeyEvent.KEYCODE_ENTER) boundary()
    }

    companion object {
        fun allowed(type: Int, options: Int): Boolean {
            if (options and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return false
            if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
            return type and InputType.TYPE_MASK_VARIATION in setOf(
                InputType.TYPE_TEXT_VARIATION_NORMAL,
                InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
                InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE,
                InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT,
                InputType.TYPE_TEXT_VARIATION_FILTER,
            )
        }
    }
}


/** Keep the original text byte-for-byte, preferring paragraph breaks within the chunk. */
internal fun splitLongCommit(value: String): List<String> = buildList {
    var start = 0
    while (value.length - start > 1000) {
        var end = start + 1000
        val paragraphEnd = value.lastIndexOf('\n', end - 1) + 1
        if (paragraphEnd >= start + 500) {
            end = paragraphEnd
        } else if (Character.isHighSurrogate(value[end - 1]) && Character.isLowSurrogate(value[end])) {
            end--
        }
        add(value.substring(start, end))
        start = end
    }
    if (start < value.length) add(value.substring(start))
}

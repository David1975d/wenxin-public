package com.osfans.trime.wenxin

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

internal class RevisionTracker(
    private val store: ReviewStore,
    private val save: (RevisionDraft, Long) -> Unit,
) {
    private var current = ""
    private var versions = mutableListOf<String>()
    private var deleting = false
    private var time = 0L
    private var last = 0L
    private var epoch = -1L

    fun reset() {
        current = ""
        versions.clear()
        deleting = false
        time = 0
    }

    fun beforeEdit(connection: InputConnection, info: EditorInfo?, composition: String = ""): Boolean {
        if (!store.recording || !store.prefs.getBoolean("revisions", false) ||
            info == null || !ReviewCollector.allowed(info.inputType, info.imeOptions)
        ) {
            reset()
            return false
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - last > 30_000 || epoch != store.epoch) reset()
        last = now
        epoch = store.epoch
        val suffix = current + composition
        if (current.isNotEmpty() && connection.getTextBeforeCursor(suffix.length, 0)?.toString() != suffix) reset()
        return true
    }

    fun deleted(connection: InputConnection, previous: String?) {
        if (previous.isNullOrEmpty() || current.isEmpty() || !current.endsWith(previous)) return
        val remaining = current.dropLast(previous.length)
        if (connection.getTextBeforeCursor(remaining.length + previous.length, 0)?.toString()?.endsWith(current) != false ||
            (remaining.isNotEmpty() && connection.getTextBeforeCursor(remaining.length, 0)?.toString() != remaining)
        ) {
            reset()
            return
        }
        if (!deleting && current.trim().length >= 6) {
            if (time == 0L) time = System.currentTimeMillis()
            if (versions.lastOrNull() != current && versions.size < 6) versions.add(current)
        }
        current = remaining
        deleting = true
    }

    fun committed(connection: InputConnection, value: String) {
        val updated = current + value
        if (updated.length > 400 || '\n' in value ||
            connection.getTextBeforeCursor(updated.length, 0)?.toString() != updated
        ) {
            reset()
            return
        }
        current = updated
        deleting = false
        if (time != 0L && ReviewContract.day(time) != ReviewContract.day()) {
            reset()
        } else if (current.trim().length >= 6 && versions.size >= 2 && current !in versions) {
            save(RevisionDraft(time, versions.toList() + current), epoch)
        }
    }
}

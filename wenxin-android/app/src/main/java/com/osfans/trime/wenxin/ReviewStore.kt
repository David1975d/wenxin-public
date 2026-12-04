/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.wenxin

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.encodeToString

/** All calls touching files run on Dispatchers.IO; no input text in logs or external storage. */
class ReviewStore(context: Context) {
    private val context = context.applicationContext
    val prefs = this.context.getSharedPreferences("wenxin_review", Context.MODE_PRIVATE)
    private val directory get() = File(context.noBackupFilesDir, "wenxin-review").apply { mkdirs() }
    val recording get() = prefs.getBoolean("recording", false) && Build.VERSION.SDK_INT >= 23
    val cloud get() = prefs.getBoolean("cloud", false)
    val epoch get() = prefs.getLong("epoch", 0)
    val endpoint get() = prefs.getString("endpoint", "")!!
    val model get() = prefs.getString("model", "")!!

    init {
        synchronized(lock) {
            if (prefs.contains("storage_error")) prefs.edit().remove("storage_error").apply()
            // The previous consent covered final snapshots only. Commit recording includes later edits.
            if (prefs.getInt("capture_revision", 0) < 2) {
                check(prefs.edit().putBoolean("recording", false).putBoolean("cloud", false)
                    .putInt("capture_revision", 2).putLong("epoch", epoch + 1).commit())
            }
        }
    }

    fun changeConsent(key: String, value: Boolean) = synchronized(lock) {
        check(prefs.edit().putBoolean(key, value).putLong("epoch", epoch + 1).commit())
    }

    private fun cipher(mode: Int, iv: ByteArray? = null): Cipher {
        check(Build.VERSION.SDK_INT >= 23) { "本地加密记录需要 Android 6 或更新版本" }
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "wenxin_review_v1"
        val key = (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore",
        ).apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            if (iv == null) init(mode, key) else init(mode, key, GCMParameterSpec(128, iv))
        }
    }

    private fun write(file: File, value: String) {
        val cipher = cipher(Cipher.ENCRYPT_MODE)
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write(cipher.iv.size)
            stream.write(cipher.iv)
            stream.write(encrypted)
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            atomic.failWrite(stream)
            throw e
        }
    }

    private fun read(file: File): String? {
        val atomic = AtomicFile(file)
        if (!file.exists() && !File(file.path + ".bak").exists()) return null
        val bytes = atomic.readFully()
        val size = bytes[0].toInt() and 0xff
        require(size in 12..16 && bytes.size > size + 17)
        return cipher(Cipher.DECRYPT_MODE, bytes.copyOfRange(1, size + 1))
            .doFinal(bytes.copyOfRange(size + 1, bytes.size)).toString(Charsets.UTF_8)
    }

    fun apiKey(): String = synchronized(lock) { read(File(directory, "credential.enc")) ?: "" }
    fun notes(): String = synchronized(lock) { read(File(directory, "notes.enc")) ?: "[]" }
    fun saveNotes(value: String) = synchronized(lock) {
        require(value.length <= 200000) { "备忘录内容过多" }
        write(File(directory, "notes.enc"), value)
    }
    fun setApiKey(value: String) = synchronized(lock) {
        if (value.isEmpty()) AtomicFile(File(directory, "credential.enc")).delete()
        else write(File(directory, "credential.enc"), value)
        check(prefs.edit().putLong("epoch", epoch + 1).commit())
    }

    private fun file(date: String): File {
        require(Regex("\\d{4}-\\d{2}-\\d{2}").matches(date))
        return File(directory, "$date.enc")
    }

    fun load(date: String): ReviewDay = synchronized(lock) {
        read(file(date))?.let { ReviewContract.json.decodeFromString<ReviewDay>(it) } ?: ReviewDay(date)
    }

    fun dates(): List<String> = synchronized(lock) {
        directory.listFiles().orEmpty().map { it.name }.filter { Regex("\\d{4}-\\d{2}-\\d{2}\\.enc").matches(it) }
            .map { it.take(10) }.sortedDescending()
    }

    fun append(fragment: InputFragment, expectedEpoch: Long, speed: InputSpeed? = null) = synchronized(lock) {
        if (!recording || epoch != expectedEpoch) return@synchronized
        val date = ReviewContract.day(fragment.time)
        val old = load(date)
        val total = speed?.let {
            val previous = old.inputSpeed ?: InputSpeed()
            InputSpeed(previous.characters + it.characters, previous.activeMillis + it.activeMillis)
        } ?: old.inputSpeed
        val index = old.fragments.indexOfFirst { it.id == fragment.id }
        val updated = old.fragments.toMutableList().apply { if (index < 0) add(fragment) else set(index, fragment) }
        write(file(date), ReviewContract.json.encodeToString(old.copy(fragments = updated, review = null, inputSpeed = total)))
    }

    internal fun markWriteFailure(time: Long) {
        prefs.edit().putBoolean("record_failure_${ReviewContract.day(time)}", true).apply()
    }

    fun recordingNotice(date: String): String? {
        val limitReached = prefs.getBoolean("record_limit_$date", false)
        val writeFailed = prefs.getBoolean("record_failure_$date", false)
        return listOfNotNull(
            "这一天曾受旧版保存上限影响，部分输入当时未保存。".takeIf { limitReached },
            "这一天有部分输入未能写入手机。已保存的记录仍可查看。".takeIf { writeFailed },
        ).joinToString("\n\n").ifEmpty { null }
    }

    fun saveResult(day: ReviewDay, expectedEpoch: Long): Boolean = synchronized(lock) {
        if (!cloud || epoch != expectedEpoch) return@synchronized false
        val current = load(day.date)
        if (current.fragments != day.fragments) return@synchronized false
        write(file(day.date), ReviewContract.json.encodeToString(day.copy(
            inputSpeed = current.inputSpeed, revisions = current.revisions, revisionReflections = current.revisionReflections,
        )))
        true
    }

    fun saveRevisionReflection(date: String, key: String, value: RevisionReflection, expectedEpoch: Long) = synchronized(lock) {
        if (!cloud || epoch != expectedEpoch) return@synchronized
        val day = load(date)
        val reflections = (day.revisionReflections + (key to value)).toList().takeLast(40).toMap()
        write(file(date), ReviewContract.json.encodeToString(day.copy(revisionReflections = reflections)))
    }

    fun saveRevision(draft: RevisionDraft, expectedEpoch: Long) = synchronized(lock) {
        if (!recording || !prefs.getBoolean("revisions", false) || epoch != expectedEpoch) return@synchronized
        val date = ReviewContract.day(draft.time)
        val day = load(date)
        val revisions = (day.revisions.filterNot { it.time == draft.time } + draft).takeLast(20)
        write(file(date), ReviewContract.json.encodeToString(day.copy(revisions = revisions)))
    }

    fun deleteFragments(date: String, ids: Set<String>) = synchronized(lock) {
        val old = load(date)
        val remaining = old.fragments.filterNot { it.id in ids }
        if (remaining.size == old.fragments.size) return@synchronized
        // Invalidate pending captures and model responses before changing the source.
        check(prefs.edit().putLong("epoch", epoch + 1).commit())
        write(file(date), ReviewContract.json.encodeToString(
            old.copy(fragments = remaining, review = null, error = "", revisions = emptyList(), revisionReflections = emptyMap()),
        ))
    }

    fun deleteDates(dates: Collection<String>) = synchronized(lock) {
        val files = dates.distinct().associateWith(::file)
        if (files.isEmpty()) return@synchronized
        check(prefs.edit().putLong("epoch", epoch + 1).commit())
        val status = prefs.edit()
        for ((date, target) in files) {
            AtomicFile(target).delete()
            if (target.exists() || File(target.path + ".bak").exists() || File(target.path + ".new").exists()) {
                throw java.io.IOException("Record could not be deleted")
            }
            status.remove("record_limit_$date").remove("record_failure_$date").apply()
        }
    }

    fun delete(date: String? = null) = synchronized(lock) {
        check(prefs.edit().putLong("epoch", epoch + 1).commit())
        val status = prefs.edit()
        if (date != null) {
            status.remove("record_limit_$date").remove("record_failure_$date").apply()
            AtomicFile(file(date)).delete()
        }
        else {
            prefs.all.keys.filter { it.startsWith("record_limit_") || it.startsWith("record_failure_") }
                .forEach { status.remove(it) }
            status.apply()
            directory.listFiles().orEmpty()
                .filter { it.name != "credential.enc" && it.name != "credential.enc.bak" && !it.name.startsWith("notes.enc") }
                .forEach { it.delete() }
        }
    }

    companion object { private val lock = Any() }
}

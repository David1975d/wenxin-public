/* SPDX-License-Identifier: GPL-3.0-or-later */

package com.osfans.trime.wenxin

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import com.osfans.trime.data.base.DataManager

internal class Continuations {
    private val transitions = linkedMapOf<String, MutableMap<String, Int>>()

    private var corpus: SQLiteDatabase? = null

    fun clear() = transitions.clear()

    fun close() {
        corpus?.close()
        corpus = null
    }

    fun learn(before: String, committed: String) {
        val word = committed.takeIf { it.length in 1..8 && it.all(::isHan) } ?: return
        val prefix = before.takeLastWhile(::isHan).takeLast(6)
        for (length in 2..prefix.length) {
            val context = prefix.takeLast(length)
            if (context !in transitions && transitions.size >= 256) transitions.remove(transitions.keys.first())
            val frequency = transitions.getOrPut(context) { linkedMapOf() }
            if (word !in frequency && frequency.size >= 12) frequency.remove(frequency.keys.first())
            frequency[word] = frequency.getOrDefault(word, 0) + 1
        }
    }

    fun suggest(context: String, traditional: Boolean): List<String> {
        val suffix = context.takeLastWhile(::isHan).takeLast(6)
        val prefixes = (suffix.length downTo 2).map(suffix::takeLast)
        if (prefixes.isEmpty()) return emptyList()
        val mode = if (traditional) "t:" else "s:"
        val corpusWords = frequentTails(prefixes.map { mode + it })
        val result = linkedSetOf<String>()
        for (key in prefixes) {
            transitions[key]?.entries?.sortedByDescending { it.value }?.forEach { result.add(it.key) }
            if (!traditional) defaults[key]?.let(result::addAll)
            corpusWords[mode + key]?.let(result::addAll)
            if (result.size >= 3) break
        }
        return result.take(3)
    }

    private fun frequentTails(prefixes: List<String>): Map<String, List<String>> {
        val file = DataManager.sharedDataDir.resolve("wenxin-continuations.db")
        if (!file.isFile) return emptyMap()
        return try {
            val db = corpus ?: SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
                .also { corpus = it }
            val placeholders = prefixes.joinToString(",") { "?" }
            db.rawQuery("SELECT prefix, words FROM tails WHERE prefix IN ($placeholders)", prefixes.toTypedArray())
                .use { rows ->
                    buildMap {
                        while (rows.moveToNext()) put(rows.getString(0), rows.getString(1).split(' '))
                    }
                }
        } catch (_: SQLiteException) {
            emptyMap()
        }
    }

    companion object {
        private fun isHan(char: Char) = char in '一'..'龯'

        private val defaults = mapOf(
            "我今天" to listOf("没吃饭", "没出门", "有点累", "想休息"),
            "今天" to listOf("晚上", "下午", "有什么安排"),
            "明天" to listOf("见", "早上", "再说", "一起去"),
            "你好" to listOf("请问", "在吗", "很高兴认识你"),
            "今天晚上" to listOf("一起吃饭", "有空吗", "早点休息"),
            "我觉得" to listOf("可以", "挺好的", "有道理"),
            "我现在" to listOf("有空", "在路上", "有点忙"),
            "不好意思" to listOf("让你久等了", "刚看到", "打扰了"),
            "谢谢" to listOf("你", "帮忙", "关心"),
            "回到家" to listOf("再说", "就休息", "给你发消息"),
            "要不要" to listOf("一起去", "喝点水", "休息一下"),
            "等一下" to listOf("就到", "再说", "我看看"),
            "吃完饭" to listOf("一起走", "再聊", "去散步"),
            "辛苦了" to listOf("早点休息", "谢谢你", "明天见"),
        )
    }
}

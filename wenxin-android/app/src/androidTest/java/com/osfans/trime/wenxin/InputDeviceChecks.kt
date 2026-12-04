/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.wenxin

import com.osfans.trime.daemon.RimeDaemon
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Exercises the installed native engine using synthetic codes without committing any candidates. */
internal fun checkInputSchemes(): String = runBlocking {
    val name = "wenxin-input-checks"
    val session = RimeDaemon.createSession(name)
    try {
        withTimeout(45_000) {
            session.runOnReady {
                val previous = selectedSchemaId()
                val options = listOf("ascii_mode", "zh_simp", "simplification", "wenxin_traditional")
                val previousOptions = options.associateWith { getRuntimeOption(it) }
                val samples = listOf(
                    Triple("luna_pinyin_simp", "nihao", "你好"),
                    Triple("wenxin_pinyin_exact", "nihao", "你好"),
                    Triple("double_pinyin", "nihk", "你好"),
                    Triple("double_pinyin_flypy", "nihc", "你好"),
                    Triple("wubi86", "wq", "你"),
                    Triple("wenxin_en", "hel", "hello"),
                    Triple("wenxin_fr", "ecol", "école"),
                    Triple("wenxin_es", "nino", "niño"),
                )
                try {
                    for ((schema, keys, expected) in samples) {
                        clearComposition()
                        check(selectSchema(schema)) { "Schema unavailable: $schema" }
                        setRuntimeOption("ascii_mode", false)
                        setRuntimeOption("zh_simp", true)
                        setRuntimeOption("simplification", true)
                        check(simulateKeySequence(keys)) { "Keys rejected: $schema" }
                        val candidates = getCandidates(0, 40).map { it.text }
                        check(expected in candidates) { "$schema: $keys → $candidates (expected $expected)" }
                    }
                    clearComposition()
                    check(selectSchema("luna_pinyin_simp"))
                    setRuntimeOption("ascii_mode", false)
                    setRuntimeOption("zh_simp", false)
                    check(simulateKeySequence("hanyu"))
                    check(getCandidates(0, 25).any { it.text == "漢語" }) { "Traditional conversion unavailable" }
                    "${samples.size} schemas and traditional output"
                } finally {
                    clearComposition()
                    if (previous.isNotEmpty()) selectSchema(previous)
                    previousOptions.forEach { (option, enabled) -> setRuntimeOption(option, enabled) }
                }
            }
        }
    } finally {
        RimeDaemon.destroySession(name)
    }
}

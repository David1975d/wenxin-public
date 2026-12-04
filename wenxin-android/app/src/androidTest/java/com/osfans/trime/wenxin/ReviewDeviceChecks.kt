/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.wenxin

import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.view.inputmethod.EditorInfo
import java.io.File

/** Explicit adb-only checks with synthetic text, isolated from the user's real records and preferences. */
class ReviewDeviceChecks : Instrumentation() {
    private var generateRealReview = false
    private var uiChecks = false
    private var inputChecks = false
    private var scanRevisions = false
    private var refreshDate: String? = null
    override fun onCreate(arguments: Bundle?) {
        generateRealReview = arguments?.getString("generate_review") == "true"
        inputChecks = arguments?.getString("input_checks") == "true"
        scanRevisions = arguments?.getString("scan_revisions") == "true"
        uiChecks = arguments?.getString("ui_checks") == "true"
        refreshDate = arguments?.getString("refresh_date")
        super.onCreate(arguments); start()
    }
    override fun onStart() {
        if (scanRevisions) {
            val result = runCatching {
                val store = ReviewStore(targetContext)
                val dates = store.dates().filter { it < ReviewContract.day() }
                val matches = dates.flatMap { date ->
                    revisionCandidates(store.load(date).fragments).map { draft ->
                        val format = java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT)
                        val start = format.format(java.util.Date(draft.time))
                        val end = format.format(java.util.Date(draft.sourceTimes.last()))
                        "$date $start–$end: ${draft.versions.size}"
                    }
                }
                (listOf("Scanned ${dates.size} dates; ${matches.size} groups") + matches).joinToString("\n")
            }
            finish(if (result.isSuccess) -1 else 0, Bundle().apply {
                putString("stream", result.getOrDefault("Revision scan failed"))
            })
            return
        }
        if (inputChecks) {
            val result = runCatching { checkInputSchemes() }
            finish(if (result.isSuccess) -1 else 0, Bundle().apply {
                putString("stream", result.fold({ "PASS: $it" }, { "FAIL: ${it.message}" }))
            })
            return
        }
        if(uiChecks) {
            var passed=0
            try {
                val activity=startActivitySync(android.content.Intent(targetContext,com.osfans.trime.ui.main.MainActivity::class.java).apply {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
                })
                waitForIdleSync();Thread.sleep(800)
                runOnMainSync {
                    fun labels(view: android.view.View): List<android.widget.TextView> {
                        val result=mutableListOf<android.widget.TextView>()
                        if(view is android.widget.TextView)result.add(view)
                        if(view is android.view.ViewGroup)for(i in 0 until view.childCount)result.addAll(labels(view.getChildAt(i)))
                        return result
                    }
                    val root=activity.window.decorView
                    listOf("每日回顾","问心","备忘录","我的").forEach { label -> check(labels(root).any { it.text.toString()==label });passed++ }
                    labels(root).last { it.text.toString()=="问心" }.performClick()
                    check(labels(root).any { it.text.toString().startsWith("近7天 · ") });passed++
                    labels(root).last { it.text.toString()=="备忘录" }.performClick()
                    check(labels(root).any { it.text.toString().contains("新建备忘录") });passed++
                    labels(root).last { it.text.toString()=="我的" }.performClick()
                    check(labels(root).any { it.text.toString()=="本机记录与云端分析" });passed++
                    labels(root).last { it.text.toString()=="每日回顾" }.performClick()
                    check(labels(root).any { it.text.toString()=="输入回顾  ›" });passed++
                    activity.finish()
                }
                finish(-1,Bundle().apply { putString("stream","PASS $passed native UI checks; no input text exported") })
            } catch(e: Throwable) { finish(0,Bundle().apply { putString("stream","FAIL after $passed UI checks: ${e.javaClass.simpleName}") }) }
            return
        }
        if (generateRealReview) {
            try {
                val store = ReviewStore(targetContext)
                check(store.cloud) { "cloud_not_authorized" }
                check(store.apiKey().isNotBlank()) { "key_missing" }
                val results = kotlinx.coroutines.runBlocking {
                    store.dates().filter { it < ReviewContract.day() && (refreshDate==null || it==refreshDate) }.map { date ->
                        val result = ReviewGenerator.generate(targetContext, date, if (refreshDate != null) ReviewMode.SUPPLEMENT else ReviewMode.FIRST)
                        "$date: saved=${result.review != null}, fragments=${result.fragments.size}, activities=${result.review?.activities?.size ?: 0}, focuses=${result.review?.focuses?.size ?: 0}, paragraphs=${result.review?.summaryParagraphs?.size ?: 0}"
                    }
                }
                finish(-1, Bundle().apply { putString("stream", results.joinToString("\n")) })
            } catch (e: Throwable) {
                finish(0, Bundle().apply { putString("stream", "Review generation failed: ${e.javaClass.simpleName}; check model configuration and network") })
            }
            return
        }
        val isolated = object : ContextWrapper(targetContext) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir() = File(baseContext.cacheDir, "wenxin-review-device-checks").apply { mkdirs() }
            override fun getSharedPreferences(name: String, mode: Int) = baseContext.getSharedPreferences("device_checks_$name", mode)
        }
        val store = ReviewStore(isolated)
        val checks = mutableListOf<String>()
        fun checkCase(name: String, action: () -> Unit) { action(); checks.add(name) }
        try {
            store.prefs.edit().clear().putInt("capture_revision", 2).commit(); store.delete()
            checkCase("default_off") { check(!store.recording && !store.cloud) }
            checkCase("legacy_snapshot_consent_not_reused") {
                store.prefs.edit().putBoolean("recording",true).putBoolean("cloud",true).putInt("capture_revision",1).commit()
                ReviewStore(isolated)
                check(!store.recording && !store.cloud)
            }
            val today = ReviewContract.day()
            val fragment = InputFragment("synthetic", System.currentTimeMillis(), "今天整理了虚构测试材料。")
            checkCase("off_does_not_record") {
                store.append(fragment, store.epoch); check(store.load(today).fragments.isEmpty())
            }
            store.changeConsent("recording", true)
            checkCase("encrypted_round_trip") {
                store.append(fragment, store.epoch)
                check(store.load(today).fragments == listOf(fragment))
                val bytes = File(isolated.noBackupFilesDir, "wenxin-review/$today.enc").readBytes()
                check(!bytes.toString(Charsets.UTF_8).contains(fragment.text))
            }
            checkCase("encrypted_credential_round_trip") {
                store.setApiKey("synthetic-not-a-real-secret"); check(store.apiKey() == "synthetic-not-a-real-secret")
                val bytes = File(isolated.noBackupFilesDir, "wenxin-review/credential.enc").readBytes()
                check(!bytes.toString(Charsets.UTF_8).contains("synthetic-not-a-real-secret"))
            }
            checkCase("encrypted_notes_survive_record_deletion") {
                val value="[{\"body\":\"synthetic-note-only\"}]"
                store.saveNotes(value)
                check(store.notes()==value)
                val bytes=File(isolated.noBackupFilesDir,"wenxin-review/notes.enc").readBytes()
                check(!bytes.toString(Charsets.UTF_8).contains("synthetic-note-only"))
                store.delete()
                check(store.notes()==value)
            }
            checkCase("delete_blocks_stale_append") {
                val stale = store.epoch; store.delete(); store.append(fragment, stale)
                check(store.load(today).fragments.isEmpty())
            }
            checkCase("selected_deletion_preserves_other_fragments_and_blocks_stale_writes") {
                val retained = fragment.copy(id = "retained", text = "保留的虚构片段")
                store.append(fragment, store.epoch)
                store.append(retained, store.epoch)
                store.changeConsent("cloud", true)
                val stale = store.epoch
                val snapshot = store.load(today)
                check(store.saveResult(snapshot.copy(review = DailyReview(today, emptyList(), emptyList(), "测试回应")), stale))
                store.deleteFragments(today, setOf(fragment.id))
                check(store.load(today).fragments == listOf(retained))
                check(store.load(today).review == null)
                store.append(fragment, stale)
                check(!store.saveResult(snapshot, stale))
                check(store.load(today).fragments == listOf(retained))
                store.deleteFragments(today, setOf(retained.id))
                check(store.load(today).fragments.isEmpty())
                store.changeConsent("cloud", false)
            }
            checkCase("cloud_off_blocks_result_save") {
                check(!store.saveResult(ReviewDay(today), store.epoch))
            }
            checkCase("revoke_blocks_inflight_result") {
                store.changeConsent("cloud", true); val stale = store.epoch
                store.changeConsent("cloud", false); check(!store.saveResult(ReviewDay(today), stale))
            }
            val collector = ReviewCollector(isolated)
            val editor = EditorInfo().apply { inputType = 1; packageName = "example.external.editor"; fieldId = 7 }
            fun awaitText(expected: String) {
                repeat(40) {
                    if (store.load(today).fragments.lastOrNull()?.text != expected) Thread.sleep(50)
                }
                check(store.load(today).fragments.lastOrNull()?.text == expected)
            }
            checkCase("short_commit_saved_without_finish") {
                collector.committed("今天", editor); awaitText("今天")
            }
            checkCase("consecutive_commits_upsert_one_fragment") {
                collector.committed("整理了", editor); collector.committed("需求", editor)
                awaitText("今天整理了需求"); check(store.load(today).fragments.size == 1)
            }
            checkCase("field_boundary_keeps_sent_text") {
                collector.boundary(); collector.committed("测试", editor)
                awaitText("测试"); check(store.load(today).fragments.size == 2)
            }
            checkCase("pause_blocks_new_commits") {
                store.changeConsent("recording", false); collector.committed("不应记录", editor)
                Thread.sleep(150); check(store.load(today).fragments.size == 2)
                store.changeConsent("recording", true)
            }
            checkCase("password_commit_excluded") {
                collector.committed("synthetic-password", EditorInfo().apply { inputType = 0x81 })
                Thread.sleep(100); check(store.load(today).fragments.size == 2)
            }
            checkCase("numeric_and_no_learning_commits_excluded") {
                collector.committed("123456", EditorInfo().apply { inputType = 2 })
                collector.committed("private", EditorInfo().apply { inputType = 1; imeOptions = 0x1000000 })
                Thread.sleep(100); check(store.load(today).fragments.size == 2)
            }
            checkCase("english_key_events_collected_once") {
                collector.boundary()
                collector.keyDown(android.view.KeyEvent(0,0,android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_H,0),editor)
                collector.keyDown(android.view.KeyEvent(0,0,android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_I,0),editor)
                awaitText("hi")
            }
            checkCase("midnight_splits_fragment") {
                store.delete(); collector.boundary()
                val midnight = java.util.Calendar.getInstance().apply {
                    set(java.util.Calendar.HOUR_OF_DAY,0); set(java.util.Calendar.MINUTE,0); set(java.util.Calendar.SECOND,0); set(java.util.Calendar.MILLISECOND,0)
                }.timeInMillis
                collector.committed("昨天",editor,midnight-1000)
                collector.committed("今天",editor,midnight+1000)
                awaitText("今天")
                check(store.load(ReviewContract.day(midnight-1000)).fragments.single().text == "昨天")
                check(store.load(today).fragments.single().text == "今天")
            }
            finish(-1, Bundle().apply { putString("stream", "PASS ${checks.size}: ${checks.joinToString()}") })
        } catch (e: Throwable) {
            finish(0, Bundle().apply { putString("stream", "FAIL after ${checks.size} checks: ${e.javaClass.simpleName}") })
        } finally {
            store.delete(); store.setApiKey(""); store.saveNotes("[]"); store.prefs.edit().clear().commit()
        }
    }

}

/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.wenxin

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.TimeUnit

enum class ReviewMode { FIRST, SUPPLEMENT, REGENERATE }

object ReviewGenerator {
    private val mutex = Mutex()
    suspend fun generate(context: Context, date: String, mode: ReviewMode = ReviewMode.FIRST): ReviewDay = mutex.withLock {
        withContext(Dispatchers.IO) {
            val store = ReviewStore(context)
            require(date < ReviewContract.day()) { "一天结束后再回顾，今天的输入会继续积累" }
            check(store.cloud) { "请先在记录与隐私中授权云端分析" }
            val token = store.epoch
            val day = store.load(date)
            if ((mode == ReviewMode.FIRST && day.review != null) || day.fragments.isEmpty()) return@withContext day
            if (mode == ReviewMode.SUPPLEMENT) checkNotNull(day.review)
            try {
                val key = store.apiKey()
                check(store.cloud && store.epoch == token) { "授权已改变，本次回顾已取消" }
                val result = ReviewClient.request(date, day.fragments, store.endpoint, store.model, key, existing = day.review.takeIf { mode == ReviewMode.SUPPLEMENT })
                val updated = day.copy(review = result, error = "")
                check(store.saveResult(updated, token)) { "授权或记录已改变，本次回顾未保存" }
                updated
            } catch (e: Exception) {
                // Never persist provider response/error text, which may contain a key or input text.
                if (day.review == null) store.saveResult(day.copy(error = "回顾暂未生成。请检查网络、模型设置后重试，原文仍在本机。"), token)
                throw e
            }
        }
    }
}

class DailyReviewWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val store = ReviewStore(applicationContext)
        if (!store.cloud) return@withContext Result.success()
        try {
            if (store.apiKey().isBlank()) return@withContext Result.success()
            val oldest = ReviewContract.day(Calendar.getInstance().apply { add(Calendar.DATE, -6) }.timeInMillis)
            store.dates().filter { it >= oldest && it < ReviewContract.day() }.forEach { date ->
                if (!store.cloud) return@withContext Result.success()
                ReviewGenerator.generate(applicationContext, date)
            }
            Result.success()
        } catch (_: Exception) {
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }

    companion object {
        fun schedule(context: Context) {
            val manager = WorkManager.getInstance(context)
            val midnight = Calendar.getInstance().apply {
                add(Calendar.DATE, 1)
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val work = PeriodicWorkRequestBuilder<DailyReviewWorker>(6, TimeUnit.HOURS)
                .setInitialDelay(midnight - System.currentTimeMillis(), TimeUnit.MILLISECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()
            // KEEP preserves the pending midnight work when the app is reopened.
            manager.enqueueUniquePeriodicWork("wenxin_daily_review", ExistingPeriodicWorkPolicy.KEEP, work)
        }
    }
}

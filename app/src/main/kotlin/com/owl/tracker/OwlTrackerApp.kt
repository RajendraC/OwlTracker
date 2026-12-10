package com.owl.tracker

import android.app.Application
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

open class OwlTrackerApp : Application() {

    /** Built on first use. Tests replace it by overriding [createContainer]. */
    val container: AppContainer by lazy { createContainer() }

    protected open fun createContainer(): AppContainer = AppContainer.production(this)

    protected open val scheduleBackgroundSync: Boolean = true

    override fun onCreate() {
        super.onCreate()
        // The language, before anything shows or a notification is written
        runCatching { com.owl.tracker.i18n.I18n.load(this) }
        if (scheduleBackgroundSync) {
            runCatching { SyncWorker.schedule(this) }
            runCatching { com.owl.tracker.nudge.NudgeWorker.schedule(this) }
            runCatching { com.owl.tracker.nudge.SmallPaysWorker.schedule(this) }
            runCatching { com.owl.tracker.nudge.SmsWatchWorker.watch(this) }
        }
    }
}

/** Picks up new bank SMS every 6 hours. It only reads; it never sends anything anywhere. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? OwlTrackerApp ?: return Result.success()
        // After the free trial, nothing new is imported until the unlock is bought (read-only mode).
        if (!app.container.licence.current().canEdit) return Result.success()
        return try {
            app.container.importEngine.syncNew()
            // New payments may cross a budget line, and the widgets should show them
            runCatching { com.owl.tracker.nudge.Nudges.run(applicationContext) }
            runCatching { com.owl.tracker.nudge.PaymentChecks.run(applicationContext) }
            runCatching { com.owl.tracker.nudge.OwlWidgets.refresh(applicationContext) }
            Result.success()
        } catch (e: Exception) {
            Result.success() // try again at the next scheduled run rather than looping
        }
    }

    companion object {
        private const val NAME = "sms-sync"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            runCatching { WorkManager.getInstance(context).cancelUniqueWork(NAME) }
        }
    }
}

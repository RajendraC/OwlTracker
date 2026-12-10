package com.owl.tracker.nudge

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.owl.tracker.OwlTrackerApp
import com.owl.tracker.R
import com.owl.tracker.core.BalanceGap
import com.owl.tracker.core.Direction
import com.owl.tracker.core.Money
import com.owl.tracker.core.SmsParser
import com.owl.tracker.data.Source
import com.owl.tracker.i18n.tr
import com.owl.tracker.sms.NoSmsGap
import com.owl.tracker.sms.PayNotifs
import com.owl.tracker.ui.MainActivity
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/**
 * 2.15 (the user, 10 Dec): with notification reading turned off, only SMS are read, so in the evening (8, 9 or 10 pm,
 * picked by the user) the owl asks about small payments the bank didn't text about: Add opens quick add, Not today
 * puts it away. Not on a day something was already added by hand. Its own switch (Nudges.SMALL).
 */
object SmallPays {
    const val ID = 200_001

    /** Wanted: reading turned off in the app, and this question switched on. */
    fun wanted(c: Context): Boolean = PayNotifs.turnedOff(c) && Nudges.isOn(c, Nudges.SMALL)

    /** The words: today's gap, if the SMS balances show one. */
    fun words(gapPaise: Long): Pair<String, String> = tr("Any small payments today without an SMS?") to
        if (gapPaise > 0) tr("{0} went without a message today. Add them so the month adds up.", Money.formatInr(gapPaise))
        else tr("Add the ones your bank didn't text about, so the month adds up.")

    /** Today's money gone from an account with no message for it, from the balances its SMS show (see [BalanceGap]). */
    suspend fun gapToday(app: OwlTrackerApp): Long {
        val zone = app.container.clock.zone
        val from = java.time.LocalDate.now(app.container.clock).atStartOfDay(zone).toInstant().toEpochMilli()
        val txns = app.container.repo.transactions(from, app.container.clock.millis() + 60_000).filter { !it.isPortion }.distinctBy { it.id }
        val seen = txns.filter { it.source == Source.SMS && !it.excluded && it.accountLabel != null && !it.accountLabel.contains("card", ignoreCase = true) && it.accountLabel != "Cash" }
            .map { BalanceGap.Seen(it.accountLabel!!, it.occurredAt, it.amountPaise, it.direction, it.smsBody?.let(SmsParser::balanceOf)) }
        val otherwise = txns.filter { it.direction == Direction.DEBIT && (it.source == Source.NOTIFICATION || it.source == Source.MANUAL || it.merchantKey == NoSmsGap.KEY) }.sumOf { it.amountPaise }
        return BalanceGap.total(seen, otherwise)
    }

    /** Something added by hand today: the user is already keeping up. */
    private suspend fun addedByHandToday(app: OwlTrackerApp): Boolean {
        val zone = app.container.clock.zone
        val from = java.time.LocalDate.now(app.container.clock).atStartOfDay(zone).toInstant().toEpochMilli()
        return app.container.repo.transactions(from, app.container.clock.millis() + 60_000).any { it.source == Source.MANUAL }
    }

    /** Asks, if wanted and not already asked today. Returns whether it did. */
    suspend fun run(c: Context): Boolean {
        val app = c.applicationContext as? OwlTrackerApp ?: return false
        if (!wanted(c) || !Nudges.allowed(c) || !app.container.repo.settings().onboarded) return false
        val today = java.time.LocalDate.now(app.container.clock).toString()
        val p = Nudges.prefs(c)
        if (p.getBoolean("shown_small_$today", false) || addedByHandToday(app)) return false
        val (title, text) = words(runCatching { gapToday(app) }.getOrDefault(0))
        Nudges.channels(c)
        val add = PendingIntent.getActivity(c, ID, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(Nudges.EXTRA_OPEN, Nudges.OPEN_ADD), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notToday = PendingIntent.getBroadcast(c, ID + 1, Intent(c, CheckReceiver::class.java).setAction(Nudges.ACTION_SMALL_NOT_TODAY),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val public = NotificationCompat.Builder(c, Nudges.SMALL).setSmallIcon(R.drawable.ic_notify_owl).setContentTitle(tr("Owl Tracker")).setContentText(tr("Small payments today")).build()
        val n = NotificationCompat.Builder(c, Nudges.SMALL).setSmallIcon(R.drawable.ic_notify_owl).setColor(0xFFFFB21A.toInt())
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(add).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public)
            .addAction(0, tr("Add"), add).addAction(0, tr("Not today"), notToday)
            .build()
        try { NotificationManagerCompat.from(c).notify(ID, n) } catch (_: SecurityException) { return false }
        p.edit().putBoolean("shown_small_$today", true).apply()
        return true
    }
}

/** 2.15: runs at the hour picked, then sets up the next evening. */
class SmallPaysWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { SmallPays.run(applicationContext) }
        schedule(applicationContext, after = LocalDateTime.now().plusMinutes(5), policy = ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val NAME = "small-pays"

        /** The next evening at the hour picked, if wanted; otherwise nothing waiting. */
        fun schedule(c: Context, replace: Boolean = false, after: LocalDateTime = LocalDateTime.now(), policy: ExistingWorkPolicy? = null) {
            runCatching {
                val wm = WorkManager.getInstance(c)
                if (!SmallPays.wanted(c)) { wm.cancelUniqueWork(NAME); return }
                var next = after.toLocalDate().atTime(PayNotifs.askHour(c), 0)
                if (!next.isAfter(after)) next = next.plusDays(1)
                val req = OneTimeWorkRequestBuilder<SmallPaysWorker>().setInitialDelay(Duration.between(LocalDateTime.now(), next).toMinutes().coerceAtLeast(1), TimeUnit.MINUTES).build()
                wm.enqueueUniqueWork(NAME, policy ?: if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, req)
            }
        }
    }
}

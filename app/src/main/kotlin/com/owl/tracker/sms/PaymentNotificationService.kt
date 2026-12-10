package com.owl.tracker.sms

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.owl.tracker.OwlTrackerApp
import com.owl.tracker.core.NotificationCheck
import com.owl.tracker.core.PaymentNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 2.14: reads the payment notifications of UPI and bank apps ([PaymentNotifications.APPS]) for payments banks no longer
 * send an SMS for (₹500 or less, from 1 Jan 2027). Every other app's notifications are ignored unread; of a payment
 * app's, only the amount, payee and time are kept, on the phone. Android lists it under Notification access; the user
 * turns it on there and can turn it off in the app.
 */
class PaymentNotificationService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn ?: return
        if (PaymentNotifications.app(n.packageName) == null) return
        val app = applicationContext as? OwlTrackerApp ?: return
        if (!PayNotifs.isOn(this)) return
        if (n.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (n.isOngoing) return
        val x = n.notification.extras
        val title = x.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = (x.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x.getCharSequence(Notification.EXTRA_TEXT))?.toString()
        // 2.15: a notification listing several payments (PhonePe's "7 new completed transaction updates") has a line each
        val lines = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() }
        scope.launch { runCatching { PayNotifs.handle(app, n.packageName, title, text, lines, n.postTime) } }
    }
}

/** 2.14: the switch, what's been read, and the way to Android's Notification access screen. */
object PayNotifs {
    private const val PREFS = "pay_notifs"
    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Android lets this app read notifications (the user turned it on in Settings). */
    fun granted(c: Context): Boolean = c.packageName in NotificationManagerCompat.getEnabledListenerPackages(c)

    /** Granted, and not turned off in the app. */
    fun isOn(c: Context): Boolean = granted(c) && prefs(c).getBoolean("on", true)
    fun setOn(c: Context, on: Boolean) = prefs(c).edit().putBoolean("on", on).apply()

    /** Home asked once; "Not now" keeps it away. */
    fun asked(c: Context): Boolean = prefs(c).getBoolean("asked", false)
    fun setAsked(c: Context) = prefs(c).edit().putBoolean("asked", true).apply()

    fun count(c: Context): Int = prefs(c).getInt("count", 0)
    fun noteRead(c: Context) = prefs(c).edit().putInt("count", count(c) + 1).apply()

    /**
     * 2.15: what a notification said, each payment on its own line: every one is noted for the check against SMS
     * ([NotificationCheck]); only those of ₹500 or less are added ([PaymentNotifications.small]); above that the bank's
     * SMS is the payment. Returns how many were added.
     */
    suspend fun handle(app: OwlTrackerApp, pkg: String, title: String?, text: String?, lines: List<String>?, postedAt: Long): Int {
        if (PaymentNotifications.app(pkg) == null || !isOn(app)) return 0
        var added = 0
        for (p in PaymentNotifications.parseAll(pkg, title, text, lines, postedAt)) {
            val key = "$pkg|${p.amountPaise}|${p.direction}|${p.merchantRaw ?: p.vpa}|${postedAt / 120_000}"
            if (!firstTime(app, key)) continue
            noteForCheck(app, NotificationCheck.Read(postedAt, p.amountPaise, p.direction, p.body))
            if (!PaymentNotifications.small(p)) continue
            if (!app.container.licence.current().canEdit) continue
            if (app.container.importEngine.addFromNotification(p) != null) { noteRead(app); added++ }
        }
        if (added > 0) runCatching { com.owl.tracker.nudge.OwlWidgets.refresh(app) }
        return added
    }

    /** 2.15: payments read, for the check against their SMS: the last 30 days, 400 at most. On this phone only. */
    @Synchronized
    fun noteForCheck(c: Context, r: NotificationCheck.Read) {
        val keep = reads(c).filter { it.at >= r.at - 30L * 86_400_000 }.takeLast(399) + r
        val a = org.json.JSONArray()
        keep.forEach { a.put(org.json.JSONObject().put("at", it.at).put("p", it.paise).put("d", it.direction.name).put("t", it.text.take(200))) }
        prefs(c).edit().putString("reads", a.toString()).putLong("since", prefs(c).getLong("since", 0).takeIf { it > 0 }?.let { minOf(it, r.at) } ?: r.at).apply()
    }

    fun reads(c: Context): List<NotificationCheck.Read> = runCatching {
        val a = org.json.JSONArray(prefs(c).getString("reads", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            NotificationCheck.Read(it.getLong("at"), it.getLong("p"), com.owl.tracker.core.Direction.valueOf(it.getString("d")), it.optString("t"))
        }
    }.getOrDefault(emptyList())

    /** 2.15: how the notifications read compare with the SMS for the same UPI payments, since reading began. */
    suspend fun check(app: OwlTrackerApp): NotificationCheck.Score? {
        val since = prefs(app).getLong("since", 0).takeIf { it > 0 } ?: return null
        val now = app.container.clock.millis()
        val sms = app.container.repo.transactions(maxOf(since, now - 30L * 86_400_000), now + 60_000)
            .filter { !it.isPortion && it.source == com.owl.tracker.data.Source.SMS && it.vpa != null }.distinctBy { it.id }
            .map { NotificationCheck.Sms(it.occurredAt, it.amountPaise, it.direction) }
        return NotificationCheck.score(reads(app), sms, since, now)
    }

    /** 2.15: turned off here (not just never allowed): then the evening asks about small payments instead. */
    fun turnedOff(c: Context): Boolean = !prefs(c).getBoolean("on", true)

    /** 2.15: the hour of that evening question (20, 21 or 22). */
    fun askHour(c: Context): Int = prefs(c).getInt("ask_hour", 21)
    fun setAskHour(c: Context, h: Int) = prefs(c).edit().putInt("ask_hour", h).apply()

    /** The same notification is often posted again (updated); each payment once. */
    @Synchronized
    fun firstTime(c: Context, key: String): Boolean {
        val seen = prefs(c).getStringSet("seen", emptySet()).orEmpty()
        if (key in seen) return false
        prefs(c).edit().putStringSet("seen", (seen.toList() + key).takeLast(200).toSet()).apply()
        return true
    }

    /** Android's Notification access screen, at this app where Android allows. */
    fun openSettings(c: Context) {
        val detail = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(c, PaymentNotificationService::class.java).flattenToString()) else null
        val list = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        for (i in listOfNotNull(detail, list)) {
            if (runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }
}

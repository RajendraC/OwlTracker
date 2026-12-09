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
        val p = PaymentNotifications.parse(n.packageName, title, text, n.postTime) ?: return
        val key = "${n.packageName}|${p.amountPaise}|${p.direction}|${p.merchantRaw ?: p.vpa}|${n.postTime / 120_000}"
        if (!PayNotifs.firstTime(this, key)) return
        scope.launch {
            runCatching {
                if (!app.container.licence.current().canEdit) return@runCatching
                if (app.container.importEngine.addFromNotification(p) != null) {
                    PayNotifs.noteRead(this@PaymentNotificationService)
                    runCatching { com.owl.tracker.nudge.OwlWidgets.refresh(this@PaymentNotificationService) }
                }
            }
        }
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

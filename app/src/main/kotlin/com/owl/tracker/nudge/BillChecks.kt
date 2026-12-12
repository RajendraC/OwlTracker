package com.owl.tracker.nudge

import com.owl.tracker.data.pickedUp
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.owl.tracker.OwlTrackerApp
import com.owl.tracker.R
import com.owl.tracker.core.Direction
import com.owl.tracker.core.Money
import com.owl.tracker.core.PaidSeen
import com.owl.tracker.core.Planned
import com.owl.tracker.core.PlannedPay
import com.owl.tracker.data.PlannedStore
import com.owl.tracker.data.Source
import com.owl.tracker.data.Txn
import com.owl.tracker.i18n.tr
import com.owl.tracker.ui.MainActivity
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 2.12: the bills you added, against the payments that come in.
 * - A clear match (its payee, its amount): a quiet "paid ✓", nothing to answer.
 * - The amount, close to a due date, but a payee that can't tell (a UPI ID, an ACH code): "Was it your … bill?". Yes
 *   remembers that payee, so next time it's a clear match.
 * - A few days past a due date with nothing seen: "I didn't see it paid." Paid another way · Not yet.
 */
object BillChecks {
    private const val PREFS = "bill_checks"
    private const val TOLD = "told"
    private const val ASKED = "asked"
    private const val DONE = "missed_done"
    private const val SNOOZE = "missed_snooze"
    const val MISSED_AFTER_DAYS = 3L
    const val MISSED_UNTIL_DAYS = 12L
    const val ASK_AGAIN_DAYS = 2L
    const val ASK_TIMES = 2

    const val PAID_BASE = 170_000
    const val ASK_BASE = 180_000
    const val MISSED_BASE = 190_000

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun set(c: Context, key: String) = prefs(c).getStringSet(key, emptySet()).orEmpty()
    private fun add(c: Context, key: String, v: String) {
        prefs(c).edit().putStringSet(key, (set(c, key).toList() + v).takeLast(300).toSet()).apply()
    }

    private fun day(app: OwlTrackerApp, ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(app.container.clock.zone).toLocalDate()
    private fun today(app: OwlTrackerApp): LocalDate = LocalDate.now(app.container.clock)
    /** "5 Dec", in the app's language ("5 दिस॰"), as the Bills list shows it. */
    fun dayWords(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("d MMM", com.owl.tracker.i18n.I18n.locale))

    /** The bills you added that are counted (not ones inside another plan). */
    suspend fun bills(app: OwlTrackerApp): List<PlannedPay> =
        PlannedStore.fromJson(app.container.repo.settings().planned).items.filter { it.bill && it.counted }

    private fun seen(app: OwlTrackerApp, t: Txn) = PaidSeen(t.merchantKey, t.merchantName, day(app, t.occurredAt), t.amountPaise, t.fx)

    /** A bank payment that clearly paid one of [bills]: its payee and amount, near a due date. */
    fun paidBill(app: OwlTrackerApp, bills: List<PlannedPay>, t: Txn): PlannedPay? {
        if (t.direction != Direction.DEBIT || t.excluded) return null
        val p = seen(app, t)
        return bills.firstOrNull { Planned.matches(it, p) && Planned.dueNear(it, p.date) != null }
    }

    /** A bank payment that may be one of [bills]: close amount near a due date, a payee that can't tell. */
    fun maybeBill(app: OwlTrackerApp, bills: List<PlannedPay>, t: Txn): PlannedPay? {
        if (t.direction != Direction.DEBIT || t.excluded || !t.source.pickedUp) return null
        val p = seen(app, t)
        if (bills.any { Planned.matches(it, p) }) return null
        return bills.firstOrNull { Planned.mayBe(it, p) }
    }

    fun asked(c: Context, txId: Long) = txId.toString() in set(c, ASKED)
    fun markAsked(c: Context, txId: Long) = add(c, ASKED, txId.toString())
    private fun told(c: Context, txId: Long) = txId.toString() in set(c, TOLD)

    data class Ask(val bill: PlannedPay, val txn: Txn)
    data class Missed(val bill: PlannedPay, val due: LocalDate) { val key get() = "${bill.id}|$due" }

    /** Payments of the last [days] days still to ask about (the Home note), newest first. */
    suspend fun asks(c: Context, days: Long = Planned.EARLY_DAYS): List<Ask> {
        val app = c.applicationContext as? OwlTrackerApp ?: return emptyList()
        if (!Nudges.isOn(c, Nudges.BILLS_PAID)) return emptyList()
        val bills = bills(app).takeIf { it.isNotEmpty() } ?: return emptyList()
        val now = app.container.clock.millis()
        return app.container.repo.transactions(now - days * 86_400_000L, now + 86_400_000L)
            .filter { !asked(c, it.id) }
            .sortedByDescending { it.occurredAt }
            .mapNotNull { t -> maybeBill(app, bills, t)?.let { Ask(it, t) } }
    }

    /**
     * Bills [MISSED_AFTER_DAYS] to [MISSED_UNTIL_DAYS] days past a due date with no payment seen for it, not answered
     * (or "Not yet" long enough ago, at most [ASK_TIMES] times).
     */
    suspend fun missed(c: Context, forNotification: Boolean = false): List<Missed> {
        val app = c.applicationContext as? OwlTrackerApp ?: return emptyList()
        if (!Nudges.isOn(c, Nudges.BILLS_PAID)) return emptyList()
        val bills = bills(app).takeIf { it.isNotEmpty() } ?: return emptyList()
        val today = today(app)
        val now = app.container.clock.millis()
        val txns = app.container.repo.transactions(now - 45L * 86_400_000L, now + 86_400_000L)
        val cats = app.container.repo.categories().associateBy { it.id }
        val paid = txns.filter { it.direction == Direction.DEBIT && it.isSpending(cats[it.categoryId]) }.map { seen(app, it) }
        val done = set(c, DONE)
        return bills.mapNotNull { b ->
            val due = Planned.lastDueOnOrBefore(b, today.minusDays(MISSED_AFTER_DAYS))
            val late = ChronoUnit.DAYS.between(due, today)
            if (late < MISSED_AFTER_DAYS || late > MISSED_UNTIL_DAYS) return@mapNotNull null
            // Only renewals from the date it was saved with: one added today isn't "missed" last month
            if (due.isBefore(b.next)) return@mapNotNull null
            val m = Missed(b, due)
            if (m.key in done) return@mapNotNull null
            if (paid.any { Planned.matches(b, it) && !it.date.isBefore(due.minusDays(Planned.EARLY_DAYS)) }) return@mapNotNull null
            val (times, last) = snooze(c, m.key)
            if (times >= ASK_TIMES) return@mapNotNull null
            if (times > 0 && now - last < ASK_AGAIN_DAYS * 86_400_000L) return@mapNotNull null
            if (forNotification && last > 0 && now - last < ASK_AGAIN_DAYS * 86_400_000L) return@mapNotNull null
            m
        }
    }

    private fun snooze(c: Context, key: String): Pair<Int, Long> {
        val v = prefs(c).getString("$SNOOZE|$key", null)?.split(',') ?: return 0 to 0L
        return (v.getOrNull(0)?.toIntOrNull() ?: 0) to (v.getOrNull(1)?.toLongOrNull() ?: 0L)
    }
    private fun noteAsked(c: Context, key: String, now: Long, count: Boolean) {
        val (t, _) = snooze(c, key)
        prefs(c).edit().putString("$SNOOZE|$key", "${if (count) t + 1 else t},$now").apply()
    }

    // ---- answers ----

    /** "Yes, it's the bill": that payee is this bill's from now on, and the payment goes in its category. */
    suspend fun confirm(c: Context, billId: String, txId: Long) {
        val app = c.applicationContext as? OwlTrackerApp ?: return
        val repo = app.container.repo
        val t = repo.transaction(txId) ?: return
        markAsked(c, txId)
        var cat: String? = null
        repo.updateSettings { s ->
            val st = PlannedStore.fromJson(s.planned)
            s.copy(planned = PlannedStore.toJson(st.copy(items = st.items.map { if (it.id == billId) it.copy(match = t.merchantKey).also { b -> cat = b.categoryId } else it })))
        }
        cat?.let { if (t.categoryId != it && !t.isSplit) repo.setCategory(txId, it, rememberForMerchant = false) }
        NotificationManagerCompat.from(c).cancel(ASK_BASE + (txId % 9_999).toInt())
    }

    /** "No": not asked about this payment again. */
    fun notThisBill(c: Context, txId: Long) {
        markAsked(c, txId)
        NotificationManagerCompat.from(c).cancel(ASK_BASE + (txId % 9_999).toInt())
    }

    /** "Paid another way": that renewal is done. */
    fun paidElsewhere(c: Context, key: String) {
        add(c, DONE, key)
        NotificationManagerCompat.from(c).cancel(MISSED_BASE + (key.hashCode() and 0x1fff))
    }

    /** "Not yet": asked again in two days, twice at most. */
    fun notYet(c: Context, key: String) {
        val app = c.applicationContext as? OwlTrackerApp
        noteAsked(c, key, app?.container?.clock?.millis() ?: System.currentTimeMillis(), count = true)
        NotificationManagerCompat.from(c).cancel(MISSED_BASE + (key.hashCode() and 0x1fff))
    }

    // ---- the background check, after new payments come in ----

    /** New bank payments [news] against your bills; then any bill gone past its date unpaid. Returns ids asked about. */
    suspend fun check(c: Context, news: List<Txn>): Set<Long> {
        val app = c.applicationContext as? OwlTrackerApp ?: return emptySet()
        if (!Nudges.isOn(c, Nudges.BILLS_PAID)) return emptySet()
        val bills = bills(app)
        val askedNow = mutableSetOf<Long>()
        if (bills.isNotEmpty()) for (t in news) {
            val paid = paidBill(app, bills, t)
            if (paid != null) {
                if (!told(c, t.id)) { add(c, TOLD, t.id.toString()); notifyPaid(c, paid, t, Planned.advance(Planned.dueNear(paid, day(app, t.occurredAt)) ?: paid.next, paid.every)) }
                continue
            }
            val maybe = maybeBill(app, bills, t) ?: continue
            if (asked(c, t.id)) continue
            notifyAsk(c, maybe, t)
            askedNow += t.id
        }
        return askedNow
    }

    /** Bills gone past their date unpaid (the evening check): told once, then again after "Not yet". */
    suspend fun checkMissed(c: Context) {
        val app = c.applicationContext as? OwlTrackerApp ?: return
        val now = app.container.clock.millis()
        missed(c, forNotification = true).take(3).forEach { m -> noteAsked(c, m.key, now, count = false); notifyMissed(c, m) }
    }

    // ---- notifications ----

    private fun open(c: Context, code: Int) = PendingIntent.getActivity(
        c, code, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(Nudges.EXTRA_OPEN, Nudges.OPEN_HOME),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    private fun act(c: Context, action: String, code: Int, fill: Intent.() -> Unit) = PendingIntent.getBroadcast(
        c, code, Intent(c, CheckReceiver::class.java).setAction(action).apply(fill), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    private fun public(c: Context, text: String) = NotificationCompat.Builder(c, Nudges.BILLS_PAID).setSmallIcon(R.drawable.ic_notify_owl)
        .setContentTitle(tr("Owl Tracker")).setContentText(text).build()

    /** "Icici Prudential Life ₹1,489 paid ✓" · "Next on 5 Jan": quiet, nothing to answer. */
    fun notifyPaid(c: Context, b: PlannedPay, t: Txn, next: LocalDate) {
        Nudges.channels(c)
        val n = NotificationCompat.Builder(c, Nudges.BILLS_PAID).setSmallIcon(R.drawable.ic_notify_owl).setColor(0xFF28965A.toInt())
            .setContentTitle(tr("{0} {1} paid ✓", b.name, Money.formatInr(t.amountPaise)))
            .setContentText(tr("Next on {0}", dayWords(next)))
            .setContentIntent(open(c, (t.id % 100_000).toInt() * 4)).setAutoCancel(true).setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public(c, tr("A bill was paid"))).setGroup("bills").build()
        try { NotificationManagerCompat.from(c).notify(PAID_BASE + (t.id % 9_999).toInt(), n) } catch (_: SecurityException) {}
    }

    /** "₹1,489 paid on 5 Dec. Was it your Icici Prudential Life bill?" Yes, it's the bill · No. */
    fun notifyAsk(c: Context, b: PlannedPay, t: Txn) {
        Nudges.channels(c)
        val app = c.applicationContext as OwlTrackerApp
        val code = (t.id % 100_000).toInt() * 4 + 1
        val n = NotificationCompat.Builder(c, Nudges.BILL_ASK).setSmallIcon(R.drawable.ic_notify_owl).setColor(0xFFFFB21A.toInt())
            .setContentTitle(tr("{0} paid on {1}. Was it your {2} bill?", Money.formatInr(t.amountPaise), dayWords(day(app, t.occurredAt)), b.name))
            .setContentText(tr("Paid to {0}. Yes, and I'll know it next time.", t.merchantName))
            .setContentIntent(open(c, code)).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public(c, tr("Was this a bill?"))).setGroup("bills")
            .addAction(0, tr("Yes, it's the bill"), act(c, Nudges.ACTION_BILL_YES, code + 1) { putExtra(Nudges.EXTRA_TX, t.id); putExtra(Nudges.EXTRA_BILL_ID, b.id) })
            .addAction(0, tr("No"), act(c, Nudges.ACTION_BILL_NO, code + 2) { putExtra(Nudges.EXTRA_TX, t.id) })
            .build()
        try { NotificationManagerCompat.from(c).notify(ASK_BASE + (t.id % 9_999).toInt(), n) } catch (_: SecurityException) {}
    }

    /** "Icici Prudential Life ₹1,489 was due on 5 Dec" · "I didn't see it paid." Paid another way · Not yet. */
    fun notifyMissed(c: Context, m: Missed) {
        Nudges.channels(c)
        val code = (m.key.hashCode() and 0x1fff) * 4 + 2
        val n = NotificationCompat.Builder(c, Nudges.BILL_ASK).setSmallIcon(R.drawable.ic_notify_owl).setColor(0xFFFFB21A.toInt())
            .setContentTitle(tr("{0} {1} was due on {2}", m.bill.name, Money.formatInr(m.bill.paise), dayWords(m.due)))
            .setContentText(tr("I didn't see it paid."))
            .setContentIntent(open(c, code)).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public(c, tr("A bill may be unpaid"))).setGroup("bills")
            .addAction(0, tr("Paid another way"), act(c, Nudges.ACTION_BILL_ELSEWHERE, code + 1) { putExtra(Nudges.EXTRA_KEY, m.key) })
            .addAction(0, tr("Not yet"), act(c, Nudges.ACTION_BILL_NOT_YET, code + 2) { putExtra(Nudges.EXTRA_KEY, m.key) })
            .build()
        try { NotificationManagerCompat.from(c).notify(MISSED_BASE + (m.key.hashCode() and 0x1fff), n) } catch (_: SecurityException) {}
    }
}

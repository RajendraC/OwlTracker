package com.owl.tracker.sms

import android.content.Context
import com.owl.tracker.OwlTrackerApp
import com.owl.tracker.core.BalanceGap
import com.owl.tracker.core.Direction
import com.owl.tracker.core.SmsParser
import com.owl.tracker.data.Source
import java.time.YearMonth

/**
 * 2.14: this month's money that left a bank account with no message for it, from the balances its SMS show (see
 * [BalanceGap]), less payments read from notifications and what was already added for it.
 */
object NoSmsGap {
    const val KEY = "nosms_small"
    const val MIN = 100_00L
    const val GROWS_BY = 200_00L
    private const val PREFS = "nosms_gap"

    data class Gap(val paise: Long, val account: String, val month: YearMonth)

    /** This month: the total gone without a message (less what was seen otherwise), and each account's part. */
    data class Measure(val total: Long, val accounts: List<BalanceGap.Gap>, val month: YearMonth)

    suspend fun measure(c: Context): Measure? {
        val app = c.applicationContext as? OwlTrackerApp ?: return null
        val zone = app.container.clock.zone
        val month = YearMonth.now(app.container.clock)
        val from = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val txns = app.container.repo.transactions(from, app.container.clock.millis() + 60_000).filter { !it.isPortion }.distinctBy { it.id }
        val seen = txns.filter { it.source == Source.SMS && !it.excluded && it.accountLabel != null && !it.accountLabel.contains("card", ignoreCase = true) && it.accountLabel != "Cash" }
            .map { BalanceGap.Seen(it.accountLabel!!, it.occurredAt, it.amountPaise, it.direction, it.smsBody?.let(SmsParser::balanceOf)) }
        val otherwise = txns.filter { it.direction == Direction.DEBIT && (it.source == Source.NOTIFICATION || it.merchantKey == KEY) }.sumOf { it.amountPaise }
        return Measure(BalanceGap.total(seen, otherwise), BalanceGap.perAccount(seen), month)
    }

    /** What Home shows, if anything: ₹100 or more, not put off with "Not now" (unless it grew since). */
    suspend fun now(c: Context): Gap? {
        val m = measure(c) ?: return null
        val total = m.total
        val month = m.month
        if (total < MIN) return null
        val account = m.accounts.maxByOrNull { it.paise }?.account ?: return null
        val gap = Gap(total, account, month)
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // "Not now" keeps it away this month unless it grows by ₹200 or more
        if (p.getString("month", null) == month.toString() && total < p.getLong("paise", 0) + GROWS_BY) return null
        return gap
    }

    fun notNow(c: Context, g: Gap) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("month", g.month.toString()).putLong("paise", g.paise).apply()
    }
}

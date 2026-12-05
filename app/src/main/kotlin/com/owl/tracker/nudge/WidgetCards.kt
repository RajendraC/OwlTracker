package com.owl.tracker.nudge

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.owl.tracker.OwlTrackerApp
import com.owl.tracker.core.Money
import com.owl.tracker.i18n.tr
import com.owl.tracker.ui.FIXED_CATEGORIES
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * 1.9.53: the month widget's cards, one at a time; the arrow goes to the next (the user's option B of 3 Dec).
 * A card with nothing to say is skipped.
 */
enum class WidgetCard(val key: String) {
    MONTH("month"), TODAY("today"), COMING("coming"), MOVES("moves");

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } }
}

/** Which cards each widget shows (all four unless the person chose), and the one on show now. */
object WidgetCards {
    private fun prefs(context: Context) = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    fun chosen(context: Context, id: Int): List<WidgetCard> {
        val saved = prefs(context).getString("cards_$id", null) ?: return WidgetCard.entries
        return saved.split(',').mapNotNull { WidgetCard.of(it) }.ifEmpty { listOf(WidgetCard.MONTH) }
    }

    fun choose(context: Context, id: Int, cards: Collection<WidgetCard>) {
        val list = WidgetCard.entries.filter { it in cards }.ifEmpty { listOf(WidgetCard.MONTH) }
        prefs(context).edit().putString("cards_$id", list.joinToString(",") { it.key }).putInt("page_$id", 0).apply()
    }

    /** The cards that have something to say right now, in order. */
    fun showing(context: Context, id: Int, s: MonthSnapshot?, x: WidgetExtras?): List<WidgetCard> =
        chosen(context, id).filter { has(it, s, x) }.ifEmpty { listOf(WidgetCard.MONTH) }

    fun has(card: WidgetCard, s: MonthSnapshot?, x: WidgetExtras?): Boolean = when (card) {
        WidgetCard.MONTH -> true
        WidgetCard.TODAY -> s != null
        WidgetCard.COMING -> s != null && x != null && x.coming.isNotEmpty()
        WidgetCard.MOVES -> s != null && x != null && (x.streakDays >= 1 || x.invested > 0)
    }

    fun page(context: Context, id: Int) = prefs(context).getInt("page_$id", 0)

    /** On to the next card (back to the first after the last); amounts hide again. */
    fun next(context: Context, id: Int) {
        prefs(context).edit().putInt("page_$id", page(context, id) + 1).apply()
        WidgetPrivacy.hide(context, id)
    }

    fun forget(context: Context, ids: IntArray) = prefs(context).edit().apply { ids.forEach { remove("cards_$it"); remove("page_$it") } }.apply()
}

/** What the cards past the month need: the payments coming up in the next 30 days, the streak, what was invested. */
data class WidgetExtras(
    /** Name, day due and amount, soonest first. */
    val coming: List<Triple<String, LocalDate, Long>>,
    /** Days in a row within today's share (up to yesterday), as on Streaks. */
    val streakDays: Int,
    /** Put into investments this budget month. */
    val invested: Long,
) {
    companion object {
        suspend fun load(app: OwlTrackerApp, s: MonthSnapshot): WidgetExtras {
            val repo = app.container.repo
            val zone = app.container.clock.zone
            val today = s.today
            val settings = repo.settings()
            val cats = repo.categories().associateBy { it.id }
            val txns = repo.transactions(today.minusDays(400).atStartOfDay(zone).toInstant().toEpochMilli(), today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
            val spends = txns.filter { it.isSpending(cats[it.categoryId]) }
            // Coming up: what the person added on Bills, and the repeating payments found (the same rules as the Bills tab)
            val coming = runCatching {
                val ignored = runCatching { org.json.JSONArray(settings.ignoredBills ?: "[]").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } }.getOrDefault(emptySet())
                val planned = com.owl.tracker.data.PlannedStore.fromJson(settings.planned)
                val seen = spends.filter { it.parts.isEmpty() }.map { com.owl.tracker.core.Seen(it.merchantKey, it.merchantName, day(it.occurredAt), it.amountPaise, it.categoryId) }
                val paid = spends.map { com.owl.tracker.core.PaidSeen(it.merchantKey, it.merchantName, day(it.occurredAt), it.amountPaise) }
                val pic = com.owl.tracker.ui.BillsPicture.of(planned.items, planned.notSubs, com.owl.tracker.core.Recurring.detect(seen, today).filter { it.key !in ignored }, paid, today)
                val mine = com.owl.tracker.core.Planned.dueBetween(planned.items, pic.nexts, today, today.plusDays(31)).map { (p, d) -> Triple(p.name, d, p.paise) }
                val found = com.owl.tracker.core.Recurring.upcoming(pic.found, today, 30).map { (b, d) -> Triple(b.name, d, b.paise) }
                (mine + found).sortedBy { it.second }.distinctBy { it.first.lowercase() to it.second }
            }.getOrDefault(emptyList())
            // The streak: everyday spending (no EMIs, rent or investments) against today's share
            val portions = spends.flatMap { it.portions() }.filter { it.isSpending(cats[it.categoryId]) }
            val everyday = portions.filter { it.categoryId !in FIXED_CATEGORIES && cats[it.categoryId]?.isInvestment != true }
                .groupBy { day(it.occurredAt) }.mapValues { (_, l) -> l.sumOf { it.amountPaise } }
            val first = txns.minOfOrNull { it.occurredAt }?.let { day(it) }
            val streak = if (s.dayShare > 0) runCatching { com.owl.tracker.core.Streaks.compute(everyday, s.dayShare, first, today, s.period).days }.getOrDefault(0) else 0
            val invested = portions.filter { cats[it.categoryId]?.isInvestment == true && s.period.contains(day(it.occurredAt)) && !day(it.occurredAt).isAfter(today) }.sumOf { it.amountPaise }
            return WidgetExtras(coming, streak, invested)
        }
    }
}

/**
 * The owl on the month widget, alive (1.9.53): it blinks now and then, dozes through the day and wakes in the
 * evening (owls are night birds), and hops and waves after you add an expense. The frames are the app's own owl
 * (tools/make_widget_owl.py); the home screen plays them, so the app needn't run.
 */
object WidgetOwl {
    enum class Mode { BLINK, SLEEP, HOP, WAKE }

    private const val WAKE_HOUR = 18
    private const val SLEEP_HOUR = 7
    private fun prefs(context: Context) = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    /** An expense was just added: the next drawing of the widgets has the owl hop. */
    fun cheer(context: Context) = prefs(context).edit().putBoolean("cheer", true).apply()

    fun asleep(now: LocalDateTime) = now.hour in SLEEP_HOUR until WAKE_HOUR

    /** What the owl does on this drawing; a hop or a wake-up plays once. */
    fun mode(context: Context, now: LocalDateTime): Mode {
        val p = prefs(context)
        // The hop waits until the app is in the background, so it plays when the home screen shows
        val away = runCatching { !androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) }.getOrDefault(true)
        if (away && p.getBoolean("cheer", false)) { p.edit().remove("cheer").apply(); return Mode.HOP }
        if (asleep(now)) return Mode.SLEEP
        val day = now.toLocalDate().let { if (now.hour < SLEEP_HOUR) it.minusDays(1) else it }.toString()
        if (p.getString("woke", null) != day) { p.edit().putString("woke", day).apply(); return Mode.WAKE }
        return Mode.BLINK
    }

    /** The evening's first line from the owl, while it's just woken. */
    fun justWoke(now: LocalDateTime) = now.hour in WAKE_HOUR until WAKE_HOUR + 2

    /**
     * Draws the widgets again when the owl's hours change (7 am, 6 pm), and a minute after a hop or a wake-up, so the
     * owl goes back to blinking. Inexact: Android may run it a little late.
     */
    fun schedule(context: Context, now: LocalDateTime, mode: Mode) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val zone = java.time.ZoneId.systemDefault()
        val next = listOf(now.toLocalDate().atTime(SLEEP_HOUR, 0), now.toLocalDate().atTime(WAKE_HOUR, 0), now.toLocalDate().plusDays(1).atTime(SLEEP_HOUR, 0))
            .first { it.isAfter(now) }
        val soon = if (mode == Mode.HOP || mode == Mode.WAKE) now.plusSeconds(60) else null
        val at = listOfNotNull(next, soon).minOrNull() ?: next
        val i = Intent(context, WidgetPeekReceiver::class.java).setAction(WidgetPeekReceiver.REFRESH)
        val pi = PendingIntent.getBroadcast(context, 7390, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        runCatching { am.set(AlarmManager.RTC, at.atZone(zone).toInstant().toEpochMilli(), pi) }
    }
}

/** The words on each card past the month (1.9.53). Amounts never go in the owl's line unless they show. */
object CardWords {
    data class Card(val header: String, val big: String, val sub: String, val say: String)

    private fun dayName(d: LocalDate) = d.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, com.owl.tracker.i18n.I18n.locale)
    private fun short(d: LocalDate) = d.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", com.owl.tracker.i18n.I18n.locale))

    fun today(s: MonthSnapshot, show: Boolean, m: (String) -> String): Card {
        val big = m(tr("{0} spent", Money.formatInr(s.todaySpent)))
        val sub = when {
            s.dayShare <= 0 -> ""
            s.dayShare > s.todaySpent -> m(tr("{0} left of today's share", Money.formatInr(s.dayShare - s.todaySpent)))
            else -> tr("Today's share is used up")
        }
        return Card(tr("Today · {0}", dayName(s.today)), big, sub, WidgetWords.today(s, show))
    }

    fun coming(s: MonthSnapshot, x: WidgetExtras, show: Boolean, m: (String) -> String): Card {
        val (name, due, paise) = x.coming.first()
        val days = ChronoUnit.DAYS.between(s.today, due).toInt()
        val week = x.coming.count { ChronoUnit.DAYS.between(s.today, it.second) < 7 }
        val big = when (days) {
            0 -> tr("{0} today", name)
            1 -> tr("{0} tomorrow", name)
            else -> tr("{0} in {1} days", name, days)
        }
        val then = x.coming.getOrNull(1)
        val say = when {
            then == null -> tr("Nothing else coming up")
            show -> tr("Then {0} {1}", then.first, Money.formatInr(then.third))
            else -> tr("Then {0}", then.first)
        }
        return Card(if (week > 0) tr("Coming up · {0} this week", week) else tr("Coming up"), big, tr("{0} on {1}", m(Money.formatInr(paise)), short(due)), say)
    }

    fun moves(x: WidgetExtras, m: (String) -> String): Card {
        // 2.3: the invested amount is always hidden on a widget (it's on the home screen for anyone to see)
        val money = tr("{0} invested this month", "₹••,•••")
        val (big, sub) = when {
            x.streakDays >= 2 -> tr("{0} days in a row", x.streakDays) to if (x.invested > 0) money else tr("Within today's share, day after day")
            x.invested > 0 -> tr("{0} invested", "₹••,•••") to tr("Put to work this month")
            else -> tr("1 day in a row") to tr("Within today's share")
        }
        return Card(tr("Good money moves"), big, sub, if (x.invested > 0) tr("Your money is growing") else tr("Keep it going!"))
    }
}

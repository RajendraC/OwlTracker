package com.owl.tracker.nudge

import com.owl.tracker.data.pickedUp
import com.owl.tracker.i18n.tr
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.owl.tracker.OwlTrackerApp
import com.owl.tracker.R
import com.owl.tracker.core.Money
import com.owl.tracker.ui.MainActivity
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * The owl's nudges: worked out on the phone and shown as notifications; nothing is sent anywhere. Four kinds, each
 * with its own switch (More → Owl nudges) and Android channel: the evening line about today, budget alerts (80% and
 * 100% of the month, a category going over), Sunday's week, and the month's recap on its first days. Each is shown at
 * most once (per day, week or month); amounts are hidden on the lock screen.
 */
object Nudges {
    const val PREFS = "nudges"
    const val DAILY = "daily"
    const val ALERTS = "alerts"
    const val WEEKLY = "weekly"
    const val RECAP = "recap"
    const val CHECK = "check"
    const val REPORT = "report"
    const val SALARY = "salary"
    /** 1.9.47: Sunday evening, "send your household update", only to people in a household (the user's rule). */
    const val HOUSE = "house"
    /** 1.9.55: a goal behind this month: with the salary, and on the 20th if it's still behind. */
    const val GOALS = "goals"
    /** 2.5: a new payment the owl couldn't put in a category, asked about straight away (the user, 5 Dec). */
    const val SORT = "sort"
    /** 2.11: a bigger restaurant or food-app bill: shared? And a friend's share paid back. */
    const val SHARED = "shared"
    /** 2.12: a bill you added: paid ✓, "was it your … bill?", and one gone past its date unpaid. */
    const val BILLS_PAID = "bills_paid"
    /** The questions about bills (the "paid ✓" ones go quietly on [BILLS_PAID]). */
    const val BILL_ASK = "bill_ask"
    /** 2.15: with notification reading off, the evening question about small payments without an SMS. */
    const val SMALL = "small_pays"
    val KINDS = listOf(DAILY, ALERTS, WEEKLY, RECAP, SORT, SHARED, BILLS_PAID, CHECK, REPORT, SALARY, HOUSE, GOALS)

    /** A goal behind this budget month: its name, what's still to put in, and its date. */
    data class GoalBehind(val name: String, val stillPaise: Long, val by: LocalDate?)

    /** The monthly report's kind: an interactive page for any browser, or an Excel workbook. */
    fun reportExcel(context: Context): Boolean = prefs(context).getBoolean("report_excel", false)
    fun setReportExcel(context: Context, excel: Boolean) = prefs(context).edit().putBoolean("report_excel", excel).apply()

    /** Opened from a notification: what to show (EXTRA_OPEN values). */
    const val EXTRA_OPEN = "owl_open"
    const val OPEN_HOME = "home"
    const val OPEN_BUDGETS = "budgets"
    const val OPEN_RECAP = "recap"
    const val OPEN_ADD = "add"
    const val OPEN_BILLS = "bills"
    const val OPEN_SUBS = "subs"
    const val OPEN_REPORT = "report"
    const val OPEN_REPORT_SHARE = "report_share"
    const val OPEN_ACTIVITY = "activity"
    const val OPEN_GOALS = "goals"
    const val OPEN_HOUSE = "house"
    const val ACTION_CHECK_YES = "com.owl.tracker.CHECK_YES"
    const val ACTION_SORT_INTO = "com.owl.tracker.SORT_INTO"
    const val ACTION_SHARE_SPLIT = "com.owl.tracker.SHARE_SPLIT"
    const val ACTION_BILL_YES = "com.owl.tracker.BILL_YES"
    const val ACTION_BILL_NO = "com.owl.tracker.BILL_NO"
    const val ACTION_BILL_ELSEWHERE = "com.owl.tracker.BILL_ELSEWHERE"
    const val ACTION_BILL_NOT_YET = "com.owl.tracker.BILL_NOT_YET"
    const val ACTION_SMALL_NOT_TODAY = "com.owl.tracker.SMALL_NOT_TODAY"
    const val EXTRA_BILL_ID = "bill_id"
    const val EXTRA_KEY = "key"
    const val ACTION_SHARE_JUST_ME = "com.owl.tracker.SHARE_JUST_ME"
    const val ACTION_PAYBACK_YES = "com.owl.tracker.PAYBACK_YES"
    const val ACTION_PAYBACK_NO = "com.owl.tracker.PAYBACK_NO"
    const val EXTRA_PEOPLE = "people"
    const val EXTRA_BILL = "bill"
    const val EXTRA_SHARE = "share"
    const val EXTRA_CAT = "cat"
    const val EXTRA_TX = "tx"

    fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun isOn(context: Context, kind: String) = prefs(context).getBoolean("on_$kind", true)
    fun setOn(context: Context, kind: String, on: Boolean) = prefs(context).edit().putBoolean("on_$kind", on).apply()

    /** Android 13+ asks before an app may notify. */
    fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun channels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        listOf(
            NotificationChannel(DAILY, "Evening: today's spending", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(ALERTS, "Budget alerts", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(WEEKLY, "Sunday: your week", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(RECAP, "Month recap", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(SORT, "New payments with no category", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(SHARED, "Shared bills", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(BILLS_PAID, "Bills paid", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(BILL_ASK, "Bills to check", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CHECK, "New payments: was the category right?", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(REPORT, "Monthly report", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(SALARY, "Salary day", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(HOUSE, "Household: send your update", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(GOALS, "Goals: this month's share", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(SMALL, "Evening: small payments without an SMS", NotificationManager.IMPORTANCE_DEFAULT),
        ).forEach { nm.createNotificationChannel(it) }
    }

    /** One nudge: its kind, a key so it's only shown once, and the words. */
    data class Nudge(val kind: String, val key: String, val title: String, val text: String, val open: String)

    /**
     * What the owl would say now, given the month: at most one evening line (after 7 pm), one week line on Sunday
     * evenings, budget alerts at any time, and the recap in the first three days of a new month.
     */
    fun due(
        s: MonthSnapshot, now: LocalDateTime, previous: MonthSnapshot?, bills: List<Pair<com.owl.tracker.core.RecurringBill, LocalDate>> = emptyList(),
        excel: Boolean = false, salary: com.owl.tracker.core.SalarySeen? = null, goalName: String? = null,
        planned: List<Pair<com.owl.tracker.core.PlannedPay, LocalDate>> = emptyList(),
        mandates: List<com.owl.tracker.core.MandateState> = emptyList(),
        house: com.owl.tracker.data.Household? = null,
        goalsBehind: List<GoalBehind> = emptyList(),
    ): List<Nudge> = buildList {
        houseNudge(house, now)?.let(::add)
        addAll(plannedNudges(planned, now.toLocalDate(), now.hour))
        addAll(mandateNudges(mandates, planned.map { it.first }, now))
        // Salary day: the morning it lands (or the day after), a nudge to set some aside before the month takes it
        if (salary != null && !salary.date.isAfter(now.toLocalDate()) && !salary.date.isBefore(now.toLocalDate().minusDays(1)) && now.hour >= 9) {
            val part = Money.formatInr(com.owl.tracker.core.Salary.setAside(salary.paise))
            val behind = goalsBehind.firstOrNull()
            // 1.9.55: a goal behind this month: its share, the amount that keeps it on track
            if (behind != null) add(Nudge(SALARY, "salary_${salary.date}", tr("Salary's in. {0} for {1}?", Money.formatInr(behind.stillPaise), behind.name),
                behind.by?.let { tr("That keeps it on track for {0}. It comes off this month's budget.", it.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", com.owl.tracker.i18n.I18n.locale))) }
                    ?: tr("It comes off this month's budget."), OPEN_GOALS))
            else add(Nudge(SALARY, "salary_${salary.date}", tr("Salary's in 💰 {0}", Money.formatInr(salary.paise)),
                if (goalName != null) tr("A good moment to put {0} into {1}.", part, goalName) else tr("A good moment to set some aside before the month starts."), OPEN_GOALS))
        }
        // 1.9.55: on the 20th of the budget month (to the 22nd), once, if a goal is still behind
        goalsBehind.firstOrNull()?.takeIf { s.dayNumber in 20..22 && now.hour >= 9 }?.let { g ->
            add(Nudge(GOALS, "goal_${g.name.hashCode()}_${s.period.start}", tr("{0} is behind this month", g.name),
                tr("{0} keeps it on track. Put it in from Goals.", Money.formatInr(g.stillPaise)), OPEN_GOALS))
        }
        // The month's report, to look through on a computer, from the 2nd (the recap comes on the 1st)
        if (previous != null && previous.spent > 0 && s.dayNumber in 2..4 && now.hour >= 9) {
            val p = previous
            val result = when {
                p.overall > 0 && p.spent <= p.overall -> tr(" · saved {0}", Money.formatInr(p.overall - p.spent))
                p.overall > 0 -> tr(" · {0} over", Money.formatInr(p.spent - p.overall))
                else -> ""
            }
            add(Nudge(REPORT, "report_${p.period.start}", tr("Your {0} report is ready 📊", month(p)),
                tr("Spent {0}{1}. Dig into it on a computer: ", Money.formatInr(p.spent), result) +
                    (if (excel) tr("an Excel workbook for your own sums.") else tr("an interactive page that opens in any browser.")), OPEN_REPORT))
        }
        // A bill due in the next two days (once per bill and date)
        bills.filter { java.time.temporal.ChronoUnit.DAYS.between(now.toLocalDate(), it.second) in 0..2 }.forEach { (b, d) ->
            val n = java.time.temporal.ChronoUnit.DAYS.between(now.toLocalDate(), d).toInt()
            val whenText = when (n) { 0 -> "today"; 1 -> "tomorrow"; else -> tr("in {0} days", n) }
            add(Nudge(ALERTS, "bill_${b.key}_$d", tr("{0}: {1}{2} due {3}", b.name, if (b.steady) "" else tr("about "), Money.formatInr(b.paise), whenText),
                tr("It's {0}. Keep it in mind before spending what's left.", b.cadence), OPEN_BILLS))
        }
        val ps = s.period.start
        if (s.overall > 0) {
            val over = s.spent - s.overall
            when {
                over > 0 -> add(Nudge(ALERTS, "100_$ps", tr("You've gone past {0}'s budget", month(s)),
                    tr("{0} over, with {1} left.", Money.formatInr(over), days(s.daysLeft)) + (s.biggestCategory?.let { tr(" {0} is the biggest.", it) } ?: ""), OPEN_HOME))
                s.used >= 0.8 -> add(Nudge(ALERTS, "80_$ps", tr("{0}% of {1}'s budget used", (s.used * 100).toInt(), month(s)),
                    tr("{0} left for {1}, about {2} a day.", Money.formatInr(s.left), days(s.daysLeft + 1), Money.formatInr(s.perDayLeft)) + (s.biggestCategory?.let { tr(" {0} is the biggest.", it) } ?: ""), OPEN_HOME))
            }
        }
        s.overCategories.forEach { (name, sp, lim) ->
            add(Nudge(ALERTS, "cat_${name}_$ps", tr("{0} went over its budget", name), tr("{0} of {1}. Tap to see where it went.", Money.formatInr(sp), Money.formatInr(lim)), OPEN_BUDGETS))
        }
        if (now.hour >= 19) {
            if (now.dayOfWeek == DayOfWeek.SUNDAY) {
                val diff = s.weekSpent - s.lastWeekSpent
                val compare = when {
                    s.lastWeekSpent <= 0 -> ""
                    diff < 0 -> tr("{0} less than last week.", Money.formatInr(-diff))
                    diff > 0 -> tr("{0} more than last week.", Money.formatInr(diff))
                    else -> tr("The same as last week.")
                }
                add(Nudge(WEEKLY, "week_${now.toLocalDate()}", tr("Your week: {0}", Money.formatInr(s.weekSpent)), tr("{0} Tap for the details.", compare).trim(), OPEN_HOME))
            } else {
                val text = when {
                    s.dayShare <= 0 -> tr("Set a monthly budget and the owl will say how each day went.")
                    s.todaySpent == 0L -> tr("Nothing went out today. A no-spend day!")
                    s.todaySpent <= s.dayShare -> tr("Within today's {0} share.", Money.formatInr(s.dayShare)) + if (s.overall > 0 && s.left > 0) tr(" {0} left for {1}.", Money.formatInr(s.left), days(s.daysLeft)) else ""
                    else -> tr("{0} over today's {1} share.", Money.formatInr(s.todaySpent - s.dayShare), Money.formatInr(s.dayShare))
                }
                val mark = when { s.dayShare <= 0 -> ""; s.todaySpent <= s.dayShare -> " 👍"; else -> "" }
                add(Nudge(DAILY, "day_${now.toLocalDate()}", tr("Today: {0}{1}", Money.formatInr(s.todaySpent), mark), text, OPEN_HOME))
            }
        }
        if (previous != null && s.dayNumber <= 3 && previous.spent > 0) {
            val p = previous
            val line = when {
                p.overall > 0 && p.spent <= p.overall -> tr("You came in {0} under budget. See the highlights.", Money.formatInr(p.overall - p.spent))
                p.overall > 0 -> tr("Spent {0}. See the highlights and what to watch.", Money.formatInr(p.spent))
                else -> tr("Spent {0}. See your biggest day, top merchant and more.", Money.formatInr(p.spent))
            }
            add(Nudge(RECAP, "recap_${p.period.start}", tr("Your {0} recap is ready", month(p)), line, OPEN_RECAP))
        }
    }

    /**
     * Subscriptions and bills the user added (1.9.41), from 9 am: a renewal 0–2 days away; a yearly (or 3- or
     * 6-monthly) one 8–10 days away, saying how much tighter its month is; a free trial ending in 0–2 days; and
     * "Still using it?" 3–5 days before a renewal (each one that isn't monthly, and every third month otherwise).
     */
    fun plannedNudges(planned: List<Pair<com.owl.tracker.core.PlannedPay, LocalDate>>, today: LocalDate, hour: Int): List<Nudge> = buildList {
        if (hour < 9) return@buildList
        fun whenText(d: LocalDate) = when (val n = java.time.temporal.ChronoUnit.DAYS.between(today, d).toInt()) { 0 -> tr("today"); 1 -> tr("tomorrow"); else -> tr("in {0} days", n) }
        val dayFmt = java.time.format.DateTimeFormatter.ofPattern("d MMM", com.owl.tracker.i18n.I18n.locale)
        planned.forEach { (p, due) ->
            val n = java.time.temporal.ChronoUnit.DAYS.between(today, due).toInt()
            val amount = Money.formatInr(p.paise)
            val every = com.owl.tracker.ui.screens.everyWords(p.every)
            p.trialEnds?.let { t ->
                val tn = java.time.temporal.ChronoUnit.DAYS.between(today, t).toInt()
                if (tn in 0..2) add(Nudge(ALERTS, "trial_${p.id}_$t", tr("{0}: free trial ends {1}", p.name, whenText(t)),
                    if (p.paise > 0) tr("After that it's {0}, {1}. Keep it, or cancel before then.", amount, every) else tr("Keep it, or cancel before then."), OPEN_SUBS))
                // 2.18: a week before too, for a free plan that came with a phone plan or an offer
                if (tn == 7) add(Nudge(ALERTS, "trialweek_${p.id}_$t", tr("{0} stops being free in a week", p.name),
                    if (p.paise > 0) tr("From {0} it's {1}, {2}. Keep it, or cancel before then.", t.format(dayFmt), amount, every) else tr("Keep it, or cancel before then."), OPEN_SUBS))
            }
            if (!p.counted || p.trialEnds?.isAfter(today) == true) return@forEach
            if (p.remind && !p.monthly && n in 8..10) {
                val m = due.month.getDisplayName(TextStyle.FULL, com.owl.tracker.i18n.I18n.locale)
                add(Nudge(ALERTS, "planbig_${p.id}_$due", tr("A {0} bill is coming: {1} {2}", every, p.name, amount),
                    tr("Due {0}. {1} has {2} less to spend: about {3} a day less.", due.format(dayFmt), m, amount, Money.formatInr(p.paise / due.lengthOfMonth())), OPEN_BILLS))
            }
            if (p.remind && n in 0..2) add(Nudge(ALERTS, "plan_${p.id}_$due",
                if (p.bill) tr("{0}: {1} due {2}", p.name, amount, whenText(due)) else tr("{0} renews {1}: {2}", p.name, whenText(due), amount),
                if (p.monthly) tr("Keep it in mind before spending what's left.") else tr("It's {0}: it comes out of this month's budget.", every), if (p.bill) OPEN_BILLS else OPEN_SUBS))
            if (p.askUse && !p.bill && n in 3..5 && (!p.monthly || due.monthValue % 3 == 1)) add(Nudge(ALERTS, "ask_${p.id}_$due", tr("Still using {0}?", p.name),
                tr("It renews on {0} for {1}. If you don't use it, cancel before then.", due.format(dayFmt), amount), OPEN_SUBS))
        }
    }

    /**
     * AutoPay messages (1.9.42), from 9 am: one set up in the last 3 days; a debit the bank announced 0–2 days away
     * that nothing on the user's list covers; one cancelled in the last 3 days that still pays something on the list.
     */
    fun mandateNudges(mandates: List<com.owl.tracker.core.MandateState>, planned: List<com.owl.tracker.core.PlannedPay>, now: LocalDateTime): List<Nudge> = buildList {
        if (now.hour < 9) return@buildList
        val today = now.toLocalDate()
        val zone = java.time.ZoneId.systemDefault()
        val recent = { at: Long? -> at != null && at >= now.minusDays(3).atZone(zone).toInstant().toEpochMilli() }
        val dayFmt = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", com.owl.tracker.i18n.I18n.locale)
        mandates.forEach { m ->
            val mine = planned.firstOrNull { com.owl.tracker.ui.BillsPicture.covers(it, m) }
            val every = com.owl.tracker.ui.screens.mandateEvery(m.every)
            when {
                m.active && mine == null && recent(m.setUpAt) -> add(Nudge(ALERTS, "mset_${m.key}_${m.setUpAt}",
                    if (m.investment) tr("New SIP: {0}", m.payee) else tr("New AutoPay: {0}", m.payee),
                    (m.bank?.let { "$it · " } ?: "") + tr("Up to {0}", Money.formatInr(m.maxPaise)) + (every?.let { ", $it" } ?: "") + ". " +
                        if (m.investment) tr("It shows as an investment, not a bill.") else tr("Add it to your bills or subscriptions?"), OPEN_SUBS))
                m.active && mine == null && m.nextOn != null && java.time.temporal.ChronoUnit.DAYS.between(today, m.nextOn).toInt() in 0..2 ->
                    add(Nudge(ALERTS, "mdue_${m.key}_${m.nextOn}", tr("{0} goes out on {1}", Money.formatInr(m.nextPaise ?: m.maxPaise), m.nextOn?.format(dayFmt) ?: ""),
                        tr("AutoPay to {0}. Keep the money in your account.", m.payee), OPEN_BILLS))
                !m.active && mine != null && recent(m.cancelledAt) -> add(Nudge(ALERTS, "mrev_${m.key}_${m.cancelledAt}", tr("{0} AutoPay cancelled", m.payee),
                    tr("Remove {0} from your list?", mine.name), OPEN_SUBS))
            }
        }
    }

    /**
     * Sunday from 6 pm: "send your household update", only when the person is in a household (started or joined:
     * leaving stops it) and hasn't sent one in the last 7 days. Once a week; says who has already sent theirs.
     */
    fun houseNudge(h: com.owl.tracker.data.Household?, now: LocalDateTime): Nudge? {
        if (h == null || now.dayOfWeek != DayOfWeek.SUNDAY || now.hour < 18) return null
        val zone = java.time.ZoneId.systemDefault()
        val ms = now.atZone(zone).toInstant().toEpochMilli()
        val week = 7L * 24 * 60 * 60 * 1000
        if (h.lastSentAt > 0 && ms - h.lastSentAt < week) return null
        val sent = h.others.filter { it.updatedAt > 0 && ms - it.updatedAt < week }.map { it.name }
        val text = when (sent.size) {
            0 -> tr("Send yours so everyone sees the week. Quick Share and Bluetooth work without internet.")
            1 -> tr("{0} sent theirs this week. Send yours so everyone sees the week.", sent[0])
            else -> tr("{0} and {1} sent theirs this week. Send yours so everyone sees the week.", sent.dropLast(1).joinToString(", "), sent.last())
        }
        return Nudge(HOUSE, "house_${now.toLocalDate()}", tr("{0}: time to send your update", h.name), text, OPEN_HOUSE)
    }

    private fun month(s: MonthSnapshot): String = monthName(s.period)

    /** A month that starts on a later day (salary day) is named after the month most of it falls in. */
    fun monthName(p: com.owl.tracker.core.BudgetPeriod): String =
        p.start.plusDays((p.days / 2).toLong()).month.getDisplayName(TextStyle.FULL, com.owl.tracker.i18n.I18n.locale)

    private fun days(n: Int) = if (n == 1) tr("1 day") else tr("{0} days", n)

    /** Works out what's due and shows what hasn't been shown yet, if allowed and switched on. */
    suspend fun run(context: Context, now: LocalDateTime = LocalDateTime.now()) {
        val app = context.applicationContext as? OwlTrackerApp ?: return
        val settings = app.container.repo.settings()
        if (!settings.onboarded) return
        val s = MonthSnapshot.load(app.container.repo, app.container.clock, now.toLocalDate())
        val previous = if (s.dayNumber <= 4) MonthSnapshot.load(app.container.repo, app.container.clock, s.period.start.minusDays(1)) else null
        val p = prefs(context)
        val plannedState = com.owl.tracker.data.PlannedStore.fromJson(settings.planned)
        val (bills, planned) = runCatching { upcomingBills(app, now.toLocalDate(), settings.ignoredBills, plannedState) }.getOrDefault(emptyList<Pair<com.owl.tracker.core.RecurringBill, LocalDate>>() to emptyList())
        // The latest salary credit of the last two days, and the first goal not yet full
        val salary = runCatching {
            val zone = app.container.clock.zone
            app.container.repo.transactions(now.toLocalDate().minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), now.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
                .filter { it.kind == com.owl.tracker.core.TxKind.SALARY && it.direction == com.owl.tracker.core.Direction.CREDIT }
                .maxByOrNull { it.occurredAt }
                ?.let { com.owl.tracker.core.SalarySeen(java.time.Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate(), it.amountPaise) }
        }.getOrNull()
        val allGoals = com.owl.tracker.data.Goals.fromJson(settings.goals)
        val goalName = allGoals.firstOrNull { !it.done }?.name
        val behind = allGoals.filter { it.onTrack(s.period.start, s.period.endExclusive) == false }
            .map { GoalBehind(it.name, it.stillThisMonth(s.period.start, s.period.endExclusive), it.by) }.filter { it.stillPaise > 0 }
        val todo = due(s, now, previous, bills, reportExcel(context), salary.takeUnless { settings.sampleData }, goalName, planned,
            runCatching { com.owl.tracker.core.MandateState.fold(com.owl.tracker.data.MandateStore.fromJson(settings.mandates), now.toLocalDate()) }.getOrDefault(emptyList()),
            com.owl.tracker.data.Households.fromJson(settings.household).takeUnless { settings.sampleData }, behind.takeUnless { settings.sampleData }.orEmpty()).filter { isOn(context, it.kind) && !p.getBoolean("shown_${it.key}", false) }
        if (todo.isEmpty() || !allowed(context)) return
        channels(context)
        val nm = NotificationManagerCompat.from(context)
        todo.forEach { n ->
            val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(EXTRA_OPEN, n.open)
            val pi = PendingIntent.getActivity(context, n.key.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            // On the lock screen: only that there's a nudge, never the amounts
            val public = NotificationCompat.Builder(context, n.kind).setSmallIcon(R.drawable.ic_notify_owl)
                .setContentTitle(tr("Owl Tracker")).setContentText(publicLine(n.kind)).build()
            val share = if (n.kind == REPORT) PendingIntent.getActivity(
                context, n.key.hashCode() + 1,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(EXTRA_OPEN, OPEN_REPORT_SHARE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ) else null
            val notification = NotificationCompat.Builder(context, n.kind)
                .setSmallIcon(R.drawable.ic_notify_owl)
                .setColor(0xFFFFB21A.toInt())
                .setContentTitle(n.title)
                .setContentText(n.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(n.text))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(public)
                .apply { if (share != null) addAction(0, tr("Get the report"), share) }
                .build()
            // allowed() was checked above; the permission can still be taken away in between
            try { nm.notify(n.kind.hashCode() + if (n.kind == ALERTS) n.key.hashCode() else 0, notification) } catch (_: SecurityException) { return }
            p.edit().putBoolean("shown_${n.key}", true).apply()
        }
        prune(p, now.toLocalDate())
    }

    /**
     * Repeating payments (the same rules as the Bills tab) due in the next few days, leaving out any the user added
     * themselves; and each one the user added, with its next renewal.
     */
    private suspend fun upcomingBills(
        app: OwlTrackerApp, today: LocalDate, ignoredJson: String, planned: com.owl.tracker.data.PlannedState,
    ): Pair<List<Pair<com.owl.tracker.core.RecurringBill, LocalDate>>, List<Pair<com.owl.tracker.core.PlannedPay, LocalDate>>> {
        val zone = app.container.clock.zone
        val repo = app.container.repo
        val cats = repo.categories().associateBy { it.id }
        val ignored = runCatching { org.json.JSONArray(ignoredJson).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } }.getOrDefault(emptySet())
        val txns = repo.transactions(today.minusDays(400).atStartOfDay(zone).toInstant().toEpochMilli(), today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
        val spends = txns.filter { it.isSpending(cats[it.categoryId]) }
        val seen = spends.filter { it.parts.isEmpty() }
            .map { com.owl.tracker.core.Seen(it.merchantKey, it.merchantName, java.time.Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate(), it.amountPaise, it.categoryId) }
        val paid = spends.map { com.owl.tracker.core.PaidSeen(it.merchantKey, it.merchantName, java.time.Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate(), it.amountPaise, it.fx) }
        val pic = com.owl.tracker.ui.BillsPicture.of(planned.items, planned.notSubs, com.owl.tracker.core.Recurring.detect(seen, today).filter { it.key !in ignored }, paid, today)
        return com.owl.tracker.core.Recurring.upcoming(pic.found, today, 3) to planned.items.map { it to (pic.nexts[it.id] ?: it.next) }
    }

    private fun publicLine(kind: String) = when (kind) {
        DAILY -> tr("Today's summary")
        REPORT -> tr("Your monthly report is ready")
        SALARY -> tr("Salary day")
        ALERTS -> tr("A budget alert")
        WEEKLY -> tr("Your week")
        HOUSE -> tr("Your household")
        GOALS -> tr("Your goals")
        else -> tr("Your month's recap is ready")
    }

    /** Forget "shown" marks older than three months, so the file stays small. */
    private fun prune(p: SharedPreferences, today: LocalDate) {
        val cutoff = today.minusMonths(3)
        val old = p.all.keys.filter { k ->
            k.startsWith("shown_") && Regex("""\d{4}-\d{2}-\d{2}""").find(k)?.value?.let { runCatching { LocalDate.parse(it).isBefore(cutoff) }.getOrNull() } == true
        }
        if (old.isNotEmpty()) p.edit().apply { old.forEach { remove(it) } }.apply()
    }
}

/**
 * "Was this right?": after an SMS sync, each new payment (up to three; more become one summary) as a nudge with
 * ✓ Yes (keeps the category, marks it checked) and Change (opens a quick picker). The first run after updating
 * only notes where it's up to, so nothing old is asked about.
 */
object PaymentChecks {
    private const val LAST = "check_last_id"

    suspend fun run(context: android.content.Context) {
        val app = context.applicationContext as? OwlTrackerApp ?: return
        val repo = app.container.repo
        val p = Nudges.prefs(context)
        val maxId = repo.maxTransactionId()
        if (!p.contains(LAST)) { p.edit().putLong(LAST, maxId).apply(); return }
        val last = p.getLong(LAST, maxId)
        if (maxId <= last) return
        p.edit().putLong(LAST, maxId).apply()
        if (!Nudges.allowed(context)) return
        val all = repo.categories()
        val cats = all.associateBy { it.id }
        val tree = com.owl.tracker.data.CategoryTree(all)
        val news = repo.transactionsAfter(last).filter { it.source.pickedUp && it.isSpending(cats[it.categoryId]) }
        // 2.5: one the owl couldn't sort (no category, Others, or only a group like Shopping) is asked about right away
        fun unsorted(t: com.owl.tracker.data.Txn) = t.categoryId == com.owl.tracker.core.Cat.OTHERS || cats[t.categoryId] == null || tree.isGroup(t.categoryId)
        val (toSort, sorted) = news.partition { unsorted(it) }
        // 2.12: bills you added: paid ✓, "was it your … bill?" (then not asked to sort too), one gone past its date unpaid
        val billAsked = runCatching { BillChecks.check(context, news) }.getOrDefault(emptySet())
        val toSortNow = toSort.filterNot { it.id in billAsked }
        if (toSortNow.isNotEmpty() && Nudges.isOn(context, Nudges.SORT)) askToSort(context, app, toSortNow, all, cats, tree)
        // 2.11: a bigger restaurant or food-app bill: shared? And money in that looks like a friend's share paid back.
        if (Nudges.isOn(context, Nudges.SHARED)) {
            sorted.filter { SharedBills.shouldAsk(context, it, cats) }.take(3).forEach { askShared(context, it) }
            repo.transactionsAfter(last).filter { it.direction == com.owl.tracker.core.Direction.CREDIT && it.source.pickedUp }
                .mapNotNull { SharedBills.matchPayback(context, it) }.distinctBy { it.bill.txId to it.index }.take(3).forEach { askPayback(context, it) }
        }
        if (!Nudges.isOn(context, Nudges.CHECK)) return
        val fresh = sorted
        if (fresh.isEmpty()) return
        Nudges.channels(context)
        val nm = NotificationManagerCompat.from(context)
        fun open(what: String, code: Int) = PendingIntent.getActivity(
            context, code, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(Nudges.EXTRA_OPEN, what),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val public = NotificationCompat.Builder(context, Nudges.CHECK).setSmallIcon(R.drawable.ic_notify_owl).setContentTitle(tr("Owl Tracker")).setContentText(tr("A new payment to check")).build()
        val posts = if (fresh.size <= 3) fresh.map { t ->
            val cat = cats[t.categoryId]?.name ?: tr("Not sorted yet")
            val time = java.time.Instant.ofEpochMilli(t.occurredAt).atZone(app.container.clock.zone).toLocalTime().format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", com.owl.tracker.i18n.I18n.locale))
            val yes = PendingIntent.getBroadcast(context, t.id.toInt(), Intent(context, CheckReceiver::class.java).setAction(Nudges.ACTION_CHECK_YES).putExtra(Nudges.EXTRA_TX, t.id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            (CHECK_BASE + (t.id % 100_000).toInt()) to NotificationCompat.Builder(context, Nudges.CHECK)
                .setSmallIcon(R.drawable.ic_notify_owl).setColor(0xFFFFB21A.toInt())
                .setContentTitle("${t.merchantName} · ${Money.formatInr(t.amountPaise)} → $cat?")
                .setContentText((t.accountLabel?.let { "$it · " } ?: "") + tr("{0}. Was that right?", time))
                .setContentIntent(open("check:${t.id}", t.id.toInt()))
                .addAction(0, tr("✓ Yes, {0}", cat), yes)
                .addAction(0, tr("Change"), open("check:${t.id}", t.id.toInt() + 1))
                .setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public).setGroup("checks")
                .build()
        } else listOf(
            CHECK_BASE to NotificationCompat.Builder(context, Nudges.CHECK)
                .setSmallIcon(R.drawable.ic_notify_owl).setColor(0xFFFFB21A.toInt())
                .setContentTitle(tr("{0} new payments", fresh.size))
                .setContentText(tr("{0} in all. Tap to check their categories.", Money.formatInr(fresh.sumOf { it.amountPaise })))
                .setContentIntent(open(Nudges.OPEN_ACTIVITY, 7201))
                .setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public)
                .build()
        )
        posts.forEach { (id, n) -> try { nm.notify(id, n) } catch (_: SecurityException) { return } }
    }

    /**
     * 2.5: "Which category?" for new payments the owl couldn't sort, straight away: two likely categories as buttons
     * (a group's own categories first, else the ones used most lately) and More… for the full picker.
     */
    private suspend fun askToSort(
        context: android.content.Context, app: OwlTrackerApp, list: List<com.owl.tracker.data.Txn>, all: List<com.owl.tracker.data.Category>,
        cats: Map<String, com.owl.tracker.data.Category>, tree: com.owl.tracker.data.CategoryTree,
    ) {
        Nudges.channels(context)
        val nm = NotificationManagerCompat.from(context)
        val pick = picker(app, all, tree)
        fun open(what: String, code: Int) = PendingIntent.getActivity(
            context, code, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(Nudges.EXTRA_OPEN, what),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val public = NotificationCompat.Builder(context, Nudges.SORT).setSmallIcon(R.drawable.ic_notify_owl).setContentTitle(tr("Owl Tracker")).setContentText(tr("A new payment needs a category")).build()
        if (list.size > 3) {
            val n = NotificationCompat.Builder(context, Nudges.SORT).setSmallIcon(R.drawable.ic_notify_owl).setColor(0xFFFFB21A.toInt())
                .setContentTitle(tr("{0} new payments need a category", list.size))
                .setContentText(tr("The owl couldn't tell where they go. Tap to sort them."))
                .setContentIntent(open(Nudges.OPEN_ACTIVITY, 7202))
                .setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public).build()
            try { nm.notify(SORT_BASE, n) } catch (_: SecurityException) {}
            return
        }
        for (t in list) {
            val picks = pick(t)
            val id = SORT_BASE + 1 + (t.id % 100_000).toInt()
            val b = NotificationCompat.Builder(context, Nudges.SORT).setSmallIcon(R.drawable.ic_notify_owl).setColor(0xFFFFB21A.toInt())
                .setContentTitle(tr("{0} · {1}: which category?", t.merchantName, Money.formatInr(t.amountPaise)))
                .setContentText(tr("The owl couldn't tell. Pick one so it's counted right."))
                .setContentIntent(open("check:${t.id}", t.id.toInt() + 2))
                .setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public).setGroup("sort")
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
            picks.forEachIndexed { i, c ->
                val pi = PendingIntent.getBroadcast(context, (t.id * 4 + i).toInt(), Intent(context, CheckReceiver::class.java).setAction(Nudges.ACTION_SORT_INTO)
                    .putExtra(Nudges.EXTRA_TX, t.id).putExtra(Nudges.EXTRA_CAT, c.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                b.addAction(0, c.name, pi)
            }
            b.addAction(0, tr("More…"), open("check:${t.id}", t.id.toInt() + 3))
            try { nm.notify(id, b.build()) } catch (_: SecurityException) { return }
        }
    }

    const val SHARE_BASE = 150_000
    const val PAYBACK_BASE = 160_000
    fun shareId(txId: Long) = SHARE_BASE + (txId % 9_999).toInt()
    fun paybackId(txId: Long) = PAYBACK_BASE + (txId % 9_999).toInt()

    private fun openApp(context: android.content.Context, what: String, code: Int) = PendingIntent.getActivity(
        context, code, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(Nudges.EXTRA_OPEN, what),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun broadcast(context: android.content.Context, action: String, code: Int, fill: Intent.() -> Unit) = PendingIntent.getBroadcast(
        context, code, Intent(context, CheckReceiver::class.java).setAction(action).apply(fill), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** 2.11: "₹3,200 at Truffles: shared?" Split 2 · Split 3 · Just me; a tap opens the split for more people or names. */
    fun askShared(context: android.content.Context, t: com.owl.tracker.data.Txn) {
        Nudges.channels(context)
        val public = NotificationCompat.Builder(context, Nudges.SHARED).setSmallIcon(R.drawable.ic_notify_owl).setContentTitle(tr("Owl Tracker")).setContentText(tr("Was a bill shared?")).build()
        val code = (t.id % 100_000).toInt() * 8
        val b = NotificationCompat.Builder(context, Nudges.SHARED).setSmallIcon(R.drawable.ic_notify_owl).setColor(0xFFFFB21A.toInt())
            .setContentTitle(tr("{0} at {1}: shared?", Money.formatInr(t.amountPaise), t.merchantName))
            .setContentText(tr("Only your share counts. The rest waits in To get back till friends pay you."))
            .setStyle(NotificationCompat.BigTextStyle().bigText(tr("Only your share counts. The rest waits in To get back till friends pay you.") + " " + tr("Tap for more people or names.")))
            .setContentIntent(openApp(context, "share:${t.id}", code))
            .setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public).setGroup("shared")
        for (n in 2..3) b.addAction(0, tr("Split {0}", n), broadcast(context, Nudges.ACTION_SHARE_SPLIT, code + n) { putExtra(Nudges.EXTRA_TX, t.id); putExtra(Nudges.EXTRA_PEOPLE, n) })
        b.addAction(0, tr("Just me"), broadcast(context, Nudges.ACTION_SHARE_JUST_ME, code + 4) { putExtra(Nudges.EXTRA_TX, t.id) })
        try { NotificationManagerCompat.from(context).notify(shareId(t.id), b.build()) } catch (_: SecurityException) {}
    }

    /** 2.11: "₹1,067 from Rahul: for Truffles?" Yes marks that share paid back. */
    fun askPayback(context: android.content.Context, m: SharedBills.Match) {
        Nudges.channels(context)
        val t = m.credit
        val public = NotificationCompat.Builder(context, Nudges.SHARED).setSmallIcon(R.drawable.ic_notify_owl).setContentTitle(tr("Owl Tracker")).setContentText(tr("Money back for a shared bill?")).build()
        val code = (t.id % 100_000).toInt() * 8 + 5
        val who = t.merchantName.ifBlank { tr("a friend") }
        val b = NotificationCompat.Builder(context, Nudges.SHARED).setSmallIcon(R.drawable.ic_notify_owl).setColor(0xFFFFB21A.toInt())
            .setContentTitle(tr("{0} from {1}: for {2}?", Money.formatInr(t.amountPaise), who, m.bill.merchant))
            .setContentText(tr("Yes marks that share paid back. It isn't counted as income."))
            .setContentIntent(openApp(context, Nudges.OPEN_HOME, code))
            .setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public).setGroup("shared")
        b.addAction(0, tr("Yes, paid back"), broadcast(context, Nudges.ACTION_PAYBACK_YES, code + 1) {
            putExtra(Nudges.EXTRA_TX, t.id); putExtra(Nudges.EXTRA_BILL, m.bill.txId); putExtra(Nudges.EXTRA_SHARE, m.index)
        })
        b.addAction(0, tr("No"), broadcast(context, Nudges.ACTION_PAYBACK_NO, code + 2) { putExtra(Nudges.EXTRA_TX, t.id) })
        try { NotificationManagerCompat.from(context).notify(paybackId(t.id), b.build()) } catch (_: SecurityException) {}
    }

    /** Two likely categories for an unsorted payment: a group's own categories first, else the ones used most lately. */
    private suspend fun picker(app: OwlTrackerApp, all: List<com.owl.tracker.data.Category>, tree: com.owl.tracker.data.CategoryTree): (com.owl.tracker.data.Txn) -> List<com.owl.tracker.data.Category> {
        val now = app.container.clock.millis()
        val used = app.container.repo.transactions(now - 90L * 86_400_000L, now).filter { it.direction == com.owl.tracker.core.Direction.DEBIT }
            .groupingBy { it.categoryId }.eachCount()
        fun leaf(c: com.owl.tracker.data.Category) = c.countsAsSpend && !c.archived && !tree.isGroup(c.id) && c.id != com.owl.tracker.core.Cat.OTHERS && c.id != com.owl.tracker.core.Cat.INCOME
        val popular = all.filter { leaf(it) }.sortedByDescending { used[it.id] ?: 0 }
        return { t ->
            val inGroup = t.categoryId.takeIf { tree.isGroup(it) }?.let { g -> tree.children(g).filter { leaf(it) }.sortedByDescending { used[it.id] ?: 0 } }.orEmpty()
            (inGroup + popular).distinctBy { it.id }.take(2)
        }
    }

    private const val KEPT = "sort_kept"

    /**
     * 2.9: bank-SMS payments of the last [days] days the owl couldn't sort (Others, no category, or only a group), newest
     * first, each with two likely categories. Ones the user chose to keep in Others aren't brought up again.
     */
    suspend fun waiting(context: android.content.Context, days: Int = 7): List<Pair<com.owl.tracker.data.Txn, List<com.owl.tracker.data.Category>>> {
        val app = context.applicationContext as? OwlTrackerApp ?: return emptyList()
        val repo = app.container.repo
        val all = repo.categories()
        val cats = all.associateBy { it.id }
        val tree = com.owl.tracker.data.CategoryTree(all)
        val kept = Nudges.prefs(context).getStringSet(KEPT, emptySet()).orEmpty()
        val now = app.container.clock.millis()
        val list = repo.transactions(now - days * 86_400_000L, now + 86_400_000L)
            .filter { it.source.pickedUp && it.isSpending(cats[it.categoryId]) && it.id.toString() !in kept }
            .filter { it.categoryId == com.owl.tracker.core.Cat.OTHERS || cats[it.categoryId] == null || tree.isGroup(it.categoryId) }
            .sortedByDescending { it.occurredAt }
        if (list.isEmpty()) return emptyList()
        val pick = picker(app, all, tree)
        return list.map { it to pick(it) }
    }

    /** "Keep it in Others": the owl stops asking about this payment (the last 200 kept). */
    fun keep(context: android.content.Context, txId: Long) {
        val p = Nudges.prefs(context)
        val kept = (p.getStringSet(KEPT, emptySet()).orEmpty().toList() + txId.toString()).takeLast(200).toSet()
        p.edit().putStringSet(KEPT, kept).apply()
    }

    enum class Example { SENT, NOTHING_TO_SORT, NOT_ALLOWED, OFF }

    /** 2.9, Settings → "Show me an example": the sort-it-now notification for the newest unsorted payment (last 60 days). */
    suspend fun showExample(context: android.content.Context): Example {
        val app = context.applicationContext as? OwlTrackerApp ?: return Example.NOTHING_TO_SORT
        if (!Nudges.allowed(context)) return Example.NOT_ALLOWED
        if (!Nudges.isOn(context, Nudges.SORT)) return Example.OFF
        val t = waiting(context, 60).firstOrNull()?.first ?: return Example.NOTHING_TO_SORT
        val all = app.container.repo.categories()
        askToSort(context, app, listOf(t), all, all.associateBy { it.id }, com.owl.tracker.data.CategoryTree(all))
        return Example.SENT
    }

    /** Everything stored so far has been seen (the app was open): only later payments get a nudge. */
    suspend fun markSeen(context: android.content.Context) {
        val app = context.applicationContext as? OwlTrackerApp ?: return
        Nudges.prefs(context).edit().putLong(LAST, app.container.repo.maxTransactionId()).apply()
    }

    const val CHECK_BASE = 40_000
    const val SORT_BASE = 140_000
}

/** ✓ Yes on a new payment's nudge: keeps its category and marks it checked, without opening the app. */
class CheckReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: android.content.Context, intent: Intent) {
        if (intent.action in setOf(Nudges.ACTION_SHARE_SPLIT, Nudges.ACTION_SHARE_JUST_ME, Nudges.ACTION_PAYBACK_YES, Nudges.ACTION_PAYBACK_NO)) { shared(context, intent); return }
        if (intent.action == Nudges.ACTION_SMALL_NOT_TODAY) { NotificationManagerCompat.from(context).cancel(SmallPays.ID); return }
        if (intent.action in setOf(Nudges.ACTION_BILL_YES, Nudges.ACTION_BILL_NO, Nudges.ACTION_BILL_ELSEWHERE, Nudges.ACTION_BILL_NOT_YET)) { bills(context, intent); return }
        if (intent.action != Nudges.ACTION_CHECK_YES && intent.action != Nudges.ACTION_SORT_INTO) return
        val id = intent.getLongExtra(Nudges.EXTRA_TX, -1).takeIf { it > 0 } ?: return
        val cat = intent.getStringExtra(Nudges.EXTRA_CAT)
        val pending = goAsync()
        val app = context.applicationContext as? OwlTrackerApp ?: run { pending.finish(); return }
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            try {
                val canEdit = app.container.licence.current().canEdit
                if (intent.action == Nudges.ACTION_SORT_INTO) {
                    // 2.5: sorted from the notification (this payment only; the app's picker can make it a rule)
                    if (canEdit && cat != null) app.container.repo.setCategory(id, cat, rememberForMerchant = false)
                    NotificationManagerCompat.from(context).cancel(PaymentChecks.SORT_BASE + 1 + (id % 100_000).toInt())
                    runCatching { OwlWidgets.refresh(context) }
                    return@launch
                }
                if (canEdit) app.container.repo.confirmReview(id)
                NotificationManagerCompat.from(context).cancel(PaymentChecks.CHECK_BASE + (id % 100_000).toInt())
            } finally { pending.finish() }
        }
    }

    /** 2.12: Yes / No on "was it your … bill?"; Paid another way / Not yet on a bill gone past its date. */
    private fun bills(context: android.content.Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext as? OwlTrackerApp ?: run { pending.finish(); return }
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            try {
                val tx = intent.getLongExtra(Nudges.EXTRA_TX, -1)
                val key = intent.getStringExtra(Nudges.EXTRA_KEY).orEmpty()
                when (intent.action) {
                    Nudges.ACTION_BILL_YES -> if (tx > 0 && app.container.licence.current().canEdit) BillChecks.confirm(context, intent.getStringExtra(Nudges.EXTRA_BILL_ID).orEmpty(), tx) else if (tx > 0) BillChecks.notThisBill(context, tx)
                    Nudges.ACTION_BILL_NO -> if (tx > 0) BillChecks.notThisBill(context, tx)
                    Nudges.ACTION_BILL_ELSEWHERE -> if (key.isNotEmpty()) BillChecks.paidElsewhere(context, key)
                    Nudges.ACTION_BILL_NOT_YET -> if (key.isNotEmpty()) BillChecks.notYet(context, key)
                }
            } finally { pending.finish() }
        }
    }

    /** 2.11: Split 2 / Split 3 / Just me on a shared-bill nudge; Yes / No on a payback. */
    private fun shared(context: android.content.Context, intent: Intent) {
        val id = intent.getLongExtra(Nudges.EXTRA_TX, -1).takeIf { it > 0 } ?: return
        val pending = goAsync()
        val app = context.applicationContext as? OwlTrackerApp ?: run { pending.finish(); return }
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            try {
                val canEdit = app.container.licence.current().canEdit
                val nm = NotificationManagerCompat.from(context)
                when (intent.action) {
                    Nudges.ACTION_SHARE_SPLIT -> {
                        if (canEdit) SharedBills.split(context, id, intent.getIntExtra(Nudges.EXTRA_PEOPLE, 2))
                        nm.cancel(PaymentChecks.shareId(id))
                    }
                    Nudges.ACTION_SHARE_JUST_ME -> {
                        app.container.repo.transaction(id)?.let { SharedBills.justMe(context, it) }
                        nm.cancel(PaymentChecks.shareId(id))
                    }
                    Nudges.ACTION_PAYBACK_YES -> {
                        val bill = intent.getLongExtra(Nudges.EXTRA_BILL, -1)
                        val credit = app.container.repo.transaction(id)
                        if (canEdit) SharedBills.markPaid(context, bill, intent.getIntExtra(Nudges.EXTRA_SHARE, 0), true, id, credit?.merchantName)
                        nm.cancel(PaymentChecks.paybackId(id))
                    }
                    Nudges.ACTION_PAYBACK_NO -> {
                        SharedBills.notPayback(context, id)
                        nm.cancel(PaymentChecks.paybackId(id))
                    }
                }
                runCatching { OwlWidgets.refresh(context) }
            } finally { pending.finish() }
        }
    }
}

/** Every evening around 9 pm: the owl's nudges, and the home-screen widgets brought up to date. */
class NudgeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { Nudges.run(applicationContext) }
        // 2.12: a bill gone a few days past its date with no payment seen
        runCatching { if (Nudges.allowed(applicationContext)) BillChecks.checkMissed(applicationContext) }
        runCatching { OwlWidgets.refresh(applicationContext) }
        return Result.success()
    }

    companion object {
        private const val NAME = "owl-nudges"

        fun schedule(context: Context) {
            val now = LocalDateTime.now()
            var next = now.toLocalDate().atTime(21, 0)
            if (!next.isAfter(now)) next = next.plusDays(1)
            val delay = Duration.between(now, next).toMinutes()
            val request = PeriodicWorkRequestBuilder<NudgeWorker>(24, TimeUnit.HOURS, 2, TimeUnit.HOURS)
                .setInitialDelay(delay, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}

/**
 * 2.5: picks up a new bank SMS within a minute or so, not at the next 6-hourly sync, so a payment the owl can't
 * sort is asked about straight away. Android runs it when the SMS store changes (READ_SMS only, nothing new asked
 * for); each run sets up the next.
 */
class SmsWatchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? OwlTrackerApp ?: return Result.success()
        try {
            if (app.container.licence.current().canEdit && app.container.importEngine.syncNew() > 0) {
                runCatching { PaymentChecks.run(applicationContext) }
                runCatching { Nudges.run(applicationContext) }
                runCatching { OwlWidgets.refresh(applicationContext) }
            }
        } catch (_: Exception) { }
        watch(applicationContext, androidx.work.ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val NAME = "sms-watch"

        fun watch(context: Context, policy: androidx.work.ExistingWorkPolicy = androidx.work.ExistingWorkPolicy.KEEP) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
            runCatching {
                val c = androidx.work.Constraints.Builder()
                    .addContentUriTrigger(android.net.Uri.parse("content://sms"), true)
                    .setTriggerContentUpdateDelay(3, java.util.concurrent.TimeUnit.SECONDS)
                    .setTriggerContentMaxDelay(30, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
                val req = androidx.work.OneTimeWorkRequestBuilder<SmsWatchWorker>().setConstraints(c).build()
                androidx.work.WorkManager.getInstance(context).enqueueUniqueWork(NAME, policy, req)
            }
        }
    }
}

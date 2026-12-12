package com.owl.tracker.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** How often a subscription or bill the user added comes round. */
enum class Every(val key: String, val months: Int) {
    MONTH("month", 1), QUARTER("quarter", 3), HALF("half", 6), YEAR("year", 12);

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: MONTH }
}

/** How it's paid: by UPI AutoPay, on a card, some other way, or inside another plan (then it's never counted). */
enum class PaidHow(val key: String) {
    AUTOPAY("autopay"), CARD("card"), OTHER("other"), PLAN("plan");

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: OTHER }
}

/**
 * A subscription or bill the user added (1.9.41), for what payments alone can't show: yearly plans, ones paid on a
 * family card or inside a phone plan, free trials. [next] is the next renewal as last saved; [match] is the merchant
 * key its payments come in under ("" when unknown: then they're matched by [name]).
 */
data class PlannedPay(
    val id: String,
    val name: String,
    val paise: Long,
    val every: Every,
    val next: LocalDate,
    val bill: Boolean = false,
    val how: PaidHow = PaidHow.OTHER,
    val categoryId: String = Cat.SUBSCRIPTIONS,
    val match: String = "",
    val trialEnds: LocalDate? = null,
    val remind: Boolean = true,
    val askUse: Boolean = true,
    /** 2.18: billed in another currency ("$20 a month"); [paise] is then its ₹ amount at the user's rate. */
    val fx: Foreign? = null,
) {
    /** Inside another plan: listed, never added to what goes out. */
    val counted: Boolean get() = how != PaidHow.PLAN
    val monthly: Boolean get() = every == Every.MONTH
    /** What it costs over a year. */
    val perYear: Long get() = if (counted) paise * (12 / every.months) else 0
}

/** One payment seen, to match against what the user added. */
data class PaidSeen(val key: String, val name: String, val date: LocalDate, val paise: Long, val fx: Foreign? = null)

/**
 * A popular service to fill the form in with one tap: its name, the merchant key payments come under, its category.
 * [ai]: 2.18, listed under "AI tools".
 */
data class PopularService(val name: String, val match: String, val categoryId: String, val every: Every = Every.MONTH, val ai: Boolean = false)

object Planned {
    /** A payment this many days before the due date (or any day after it) counts as that renewal paid. */
    const val EARLY_DAYS = 10L

    val POPULAR = listOf(
        PopularService("Netflix", "netflix", Cat.SUBSCRIPTIONS),
        PopularService("JioHotstar", "hotstar", Cat.SUBSCRIPTIONS),
        PopularService("Amazon Prime", "primevideo", Cat.SUBSCRIPTIONS, Every.YEAR),
        PopularService("YouTube Premium", "youtube", Cat.SUBSCRIPTIONS),
        PopularService("Spotify", "spotify", Cat.SUBSCRIPTIONS),
        PopularService("Google One", "googleone", Cat.SUBSCRIPTIONS),
        PopularService("iCloud", "applemedia", Cat.SUBSCRIPTIONS),
        PopularService("SonyLIV", "sonyliv", Cat.SUBSCRIPTIONS, Every.YEAR),
        PopularService("ZEE5", "zee5", Cat.SUBSCRIPTIONS, Every.YEAR),
        PopularService("Swiggy One", "", Cat.FOOD_DELIVERY, Every.QUARTER),
        PopularService("Zomato Gold", "", Cat.FOOD_DELIVERY, Every.QUARTER),
        PopularService("cult.fit", "cultfit", Cat.SPORTS),
        PopularService("Gym", "", Cat.SPORTS),
        PopularService("LinkedIn Premium", "linkedin", Cat.SUBSCRIPTIONS),
        // 2.18 (the user, 12 Dec): AI tools
        PopularService("ChatGPT", "chatgpt", Cat.SUBSCRIPTIONS, ai = true),
        PopularService("Claude", "claude", Cat.SUBSCRIPTIONS, ai = true),
        PopularService("Gemini", "gemini", Cat.SUBSCRIPTIONS, ai = true),
        PopularService("Perplexity", "perplexity", Cat.SUBSCRIPTIONS, ai = true),
        PopularService("Sarvam Indus", "sarvam", Cat.SUBSCRIPTIONS, ai = true),
        PopularService("Microsoft Copilot", "microsoft", Cat.SUBSCRIPTIONS, ai = true),
        PopularService("Grok", "grok", Cat.SUBSCRIPTIONS, ai = true),
        PopularService("GitHub Copilot", "githubcopilot", Cat.SUBSCRIPTIONS, ai = true),
        PopularService("Cursor", "cursor", Cat.SUBSCRIPTIONS, ai = true),
        PopularService("Midjourney", "midjourney", Cat.SUBSCRIPTIONS, ai = true),
        PopularService("Canva", "canva", Cat.SUBSCRIPTIONS, ai = true),
        PopularService("Notion", "notion", Cat.SUBSCRIPTIONS, ai = true),
    )

    fun advance(d: LocalDate, every: Every): LocalDate = d.plusMonths(every.months.toLong())

    /** Bills whose amount changes month to month (electricity, phone, "other bill"): matched within 40%, as before. */
    val VARIES = setOf(Cat.UTILITIES, Cat.RECHARGE, Cat.BILLS)

    /** 2.12: a fixed bill (rent, EMI, insurance, fees…) has a fixed amount: within 2% (at least ₹2). */
    fun fixed(item: PlannedPay): Boolean = item.bill && item.categoryId !in VARIES

    /** Whether [paise] is this item's amount: within 2% for a fixed bill, 40% for anything else. */
    fun amountFits(item: PlannedPay, paise: Long, fx: Foreign? = null): Boolean {
        // 2.18: billed in another currency: the same currency's amount, or the ₹ amount allowing for the bank's rate
        if (item.fx != null && fx != null && fx.code == item.fx.code) return abs(fx.cents - item.fx.cents) * 50 <= maxOf(item.fx.cents, 100L)
        if (item.fx != null) return item.paise <= 0 || abs(paise - item.paise) * 10 <= item.paise
        if (item.paise <= 0) return true
        val diff = abs(paise - item.paise)
        return if (fixed(item)) diff <= maxOf(2_00L, item.paise / 50) else diff * 10 <= item.paise * 4
    }

    /** Just the amount, closely (within 2%, at least ₹2): enough to ask, never enough to decide alone. */
    fun amountClose(item: PlannedPay, paise: Long): Boolean = item.paise > 0 && abs(paise - item.paise) <= maxOf(2_00L, item.paise / 50)

    /** Whether the payee is this item's: its saved merchant key, or its name in the payee's name. */
    fun payeeFits(item: PlannedPay, p: PaidSeen): Boolean {
        if (item.match.isNotBlank() && p.key == item.match) return true
        val n = item.name.trim().lowercase()
        return n.length >= 4 && p.name.lowercase().contains(n)
    }

    /** The renewal of [item] within [EARLY_DAYS] of [date] (before or after), or null. */
    fun dueNear(item: PlannedPay, date: LocalDate): LocalDate? {
        var d = item.next
        var guard = 0
        while (d.isAfter(date.plusDays(EARLY_DAYS)) && guard++ < 600) d = d.minusMonths(item.every.months.toLong())
        while (d.isBefore(date.minusDays(EARLY_DAYS)) && guard++ < 1200) d = advance(d, item.every)
        return d.takeIf { abs(ChronoUnit.DAYS.between(d, date)) <= EARLY_DAYS }
    }

    /**
     * 2.12: a payment that may be [item] but can't be told by its payee (only a UPI ID, an ACH code): the amount is
     * close and it came within ten days of a renewal. Worth asking, once.
     */
    fun mayBe(item: PlannedPay, p: PaidSeen): Boolean =
        item.counted && !matches(item, p) && amountClose(item, p.paise) && dueNear(item, p.date) != null

    /** The latest renewal of [item] on or before [day]. */
    fun lastDueOnOrBefore(item: PlannedPay, day: LocalDate): LocalDate {
        var d = item.next
        var guard = 0
        while (d.isAfter(day) && guard++ < 600) d = d.minusMonths(item.every.months.toLong())
        while (!advance(d, item.every).isAfter(day) && guard++ < 1200) d = advance(d, item.every)
        return d
    }

    /** Whether [p] is a payment of [item]: its payee, and its amount (within 2% for a fixed bill, else 40%). */
    fun matches(item: PlannedPay, p: PaidSeen): Boolean {
        if (!amountFits(item, p.paise, p.fx)) return false
        return payeeFits(item, p)
    }

    /**
     * The renewal still to come: the saved [PlannedPay.next], moved on a cycle for each renewal that has passed, and
     * once more when its payment already came in (up to [EARLY_DAYS] early). Never before [today].
     */
    fun nextDue(item: PlannedPay, today: LocalDate, paid: List<PaidSeen>): LocalDate {
        val mine = paid.filter { matches(item, it) }.map { it.date }
        var due = item.next
        var guard = 0
        while (guard++ < 600) {
            val paidNow = mine.any { !it.isBefore(due.minusDays(EARLY_DAYS)) && !it.isAfter(today) && !it.isAfter(due.plusDays(EARLY_DAYS)) }
            if (due.isBefore(today) || paidNow) due = advance(due, item.every) else break
        }
        return due
    }

    /** The day a matched payment paid the renewal before [due] (to say "Paid on…"), or null. */
    fun lastPaid(item: PlannedPay, due: LocalDate, paid: List<PaidSeen>): LocalDate? {
        val prev = due.minusMonths(item.every.months.toLong())
        return paid.filter { matches(item, it) && !it.date.isBefore(prev.minusDays(EARLY_DAYS)) && it.date.isBefore(due.minusDays(EARLY_DAYS)) }
            .maxOfOrNull { it.date }
    }

    /** Every renewal of [items] from [from] up to (not including) [until], with its date: a month can hold several. */
    fun dueBetween(items: List<PlannedPay>, nexts: Map<String, LocalDate>, from: LocalDate, until: LocalDate): List<Pair<PlannedPay, LocalDate>> =
        items.flatMap { item ->
            var d = nexts[item.id] ?: item.next
            buildList {
                var guard = 0
                while (d.isBefore(until) && guard++ < 60) {
                    if (!d.isBefore(from)) add(item to d)
                    d = advance(d, item.every)
                }
            }
        }.sortedBy { it.second }

    /** What the monthly ones cost each month (inside other plans left out). */
    fun monthlyTotal(items: List<PlannedPay>): Long = items.filter { it.monthly && it.counted }.sumOf { it.paise }

    /** What they all cost over a year. */
    fun yearTotal(items: List<PlannedPay>): Long = items.sumOf { it.perYear }

    /**
     * The month of the coming year where yearly, half-yearly and quarterly ones pile up the most, if two or more
     * land in it: its first day and what lands then.
     */
    fun heavyMonth(items: List<PlannedPay>, nexts: Map<String, LocalDate>, today: LocalDate): Pair<LocalDate, Long>? {
        val big = items.filter { !it.monthly && it.counted }
        val byMonth = dueBetween(big, nexts, today, today.plusYears(1)).groupBy { it.second.withDayOfMonth(1) }
        val (month, list) = byMonth.maxByOrNull { (_, l) -> l.sumOf { it.first.paise } } ?: return null
        if (list.size < 2) return null
        return month to list.sumOf { it.first.paise }
    }

    /** Days from [today] to [d]. */
    fun daysTo(today: LocalDate, d: LocalDate): Int = ChronoUnit.DAYS.between(today, d).toInt()
}

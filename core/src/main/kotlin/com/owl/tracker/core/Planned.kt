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
) {
    /** Inside another plan: listed, never added to what goes out. */
    val counted: Boolean get() = how != PaidHow.PLAN
    val monthly: Boolean get() = every == Every.MONTH
    /** What it costs over a year. */
    val perYear: Long get() = if (counted) paise * (12 / every.months) else 0
}

/** One payment seen, to match against what the user added. */
data class PaidSeen(val key: String, val name: String, val date: LocalDate, val paise: Long)

/** A popular service to fill the form in with one tap: its name, the merchant key payments come under, its category. */
data class PopularService(val name: String, val match: String, val categoryId: String, val every: Every = Every.MONTH)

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
    )

    fun advance(d: LocalDate, every: Every): LocalDate = d.plusMonths(every.months.toLong())

    /** Whether [p] is a payment of [item]: its merchant (or its name in the payee) and an amount within 40%. */
    fun matches(item: PlannedPay, p: PaidSeen): Boolean {
        val near = item.paise <= 0 || abs(p.paise - item.paise) * 10 <= item.paise * 4
        if (!near) return false
        if (item.match.isNotBlank() && p.key == item.match) return true
        val n = item.name.trim().lowercase()
        return n.length >= 4 && p.name.lowercase().contains(n)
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

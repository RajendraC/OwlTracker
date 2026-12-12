package com.owl.tracker.ui

import androidx.compose.ui.graphics.Color
import com.owl.tracker.core.Money
import com.owl.tracker.data.CategoryTree
import com.owl.tracker.data.Txn
import com.owl.tracker.i18n.tr
import com.owl.tracker.ui.components.JarCard
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 2.18 (the user, 12 Dec: jars for a day or a week too, for one look across Home): "Where it went" for one week or one
 * picked day, as jars and cards. Budgets are monthly, so a jar fills against its share for the week (the month's budget
 * × 7 ÷ the month's days) or the day (÷ the month's days); a bill paid once a month ([JarNotes.MONTHLY]) against its
 * whole month's budget instead, or rent would be 30 times over on the day it goes. With no budget, a jar is weighed
 * against a usual week or day: the 8 weeks before, as far back as there are records.
 */
object ScopeJars {
    const val LOOK_BACK_DAYS = 56L
    /** Less than this many days of records before the week or day: no "usual" to go by yet. */
    const val MIN_USUAL_DAYS = 7L

    /**
     * [spending]: the scope's own spending payments (portions, investments left out), [window]: the same kind of
     * payments from [LOOK_BACK_DAYS] before the scope's [start] to its end. [shares]: each category's budget share for
     * the scope; [monthBudgets]: each one's whole month's budget. [day] is how far into the scope today is (1-based).
     */
    fun cards(
        scope: JarScope,
        start: LocalDate,
        day: Int,
        categories: List<CategorySpend>,
        children: Map<String, List<CategorySpend>>,
        spending: List<Txn>,
        window: List<Txn>,
        shares: Map<String, Long>,
        monthBudgets: Map<String, Long>,
        tree: CategoryTree,
        dateOf: (Long) -> LocalDate,
        timeOf: (Long) -> String,
        dayLabel: (LocalDate) -> String,
    ): List<JarCard> {
        val days = if (scope == JarScope.WEEK) 7 else 1
        val first = window.minOfOrNull { dateOf(it.occurredAt) }
        val from = start.minusDays(LOOK_BACK_DAYS)
        val usualDays = first?.let { ChronoUnit.DAYS.between(if (it.isAfter(from)) it else from, start) } ?: 0L
        val byTop = window.groupBy { tree.top(it.categoryId) }

        fun sumIn(id: String, a: LocalDate, b: LocalDate) = byTop[id].orEmpty().filter { val d = dateOf(it.occurredAt); !d.isBefore(a) && d.isBefore(b) }.sumOf { it.amountPaise }

        return categories.map { cs ->
            val id = cs.category.id
            val pays = spending.filter { tree.top(it.categoryId) == id }
            val monthly = id in JarNotes.MONTHLY || cs.category.isInvestment
            val budget = if (monthly) monthBudgets[id]?.takeIf { it > 0 } else shares[id]?.takeIf { it > 0 }
            val usual = if (usualDays >= MIN_USUAL_DAYS) sumIn(id, from, start) * days / usualDays else null
            val state = when {
                budget == null -> JarState.NO_BUDGET
                monthly -> if (cs.paise > budget) JarState.OVER else JarState.ON_TRACK
                else -> JarNotes.state(cs.paise, budget, day, days)
            }
            val kind = if (monthly) null else JarNotes.vsUsual(cs.paise, usual)
            val payees = pays.groupBy { it.merchantKey }
                .map { (_, l) -> l.maxBy { it.occurredAt }.merchantName to l.sumOf { it.amountPaise } }
                .sortedByDescending { it.second }
            val daily = if (scope == JarScope.WEEK) (0 until 7).map { i -> pays.filter { dateOf(it.occurredAt) == start.plusDays(i.toLong()) }.sumOf { it.amountPaise } }
                else listOf(cs.paise)
            // The 7 weeks (or 6 days) before, then this one; before the records began, nothing to show
            val past: List<Long?> = if (scope == JarScope.WEEK) (7 downTo 0).map { k ->
                val a = start.minusDays(7L * k)
                if (k == 0) cs.paise else if (first == null || !a.plusDays(7).isAfter(first)) null else sumIn(id, a, a.plusDays(7))
            } else (6 downTo 0).map { k ->
                val a = start.minusDays(k.toLong())
                if (k == 0) cs.paise else if (first == null || a.isBefore(first)) null else sumIn(id, a, a.plusDays(1))
            }
            JarCard(
                id = id, name = cs.category.name, color = Color(cs.category.color), paise = cs.paise, budget = budget, state = state,
                daily = daily, day = day, startLabel = "", endLabel = "", payees = payees.take(3),
                say = JarNotes.sayFor(scope, state, cs.paise, budget, monthly, day, days, payees.firstOrNull(), usual),
                mood = JarNotes.mood(state, cs.paise, budget, kind),
                trend = JarNotes.usualWords(scope, cs.paise, usual).takeIf { !monthly }, trendKind = kind,
                inside = children[id]?.takeIf { it.isNotEmpty() }?.let { list ->
                    list.take(3).joinToString(" · ") { ch ->
                        (if (ch.category.id == id) tr("Not sorted") else ch.category.name) + " " + Money.formatShort(ch.paise)
                    } + if (list.size > 3) tr(" · +{0} more", list.size - 3) else ""
                },
                scope = scope, monthly = monthly,
                dayLabels = if (scope == JarScope.WEEK) (0 until 7).map { dayLabel(start.plusDays(it.toLong())) } else emptyList(),
                past = past,
                usual = JarNotes.usualWords(scope, cs.paise, usual).takeIf { !monthly },
                times = if (scope == JarScope.DAY) pays.sortedBy { it.occurredAt }.map { Triple(timeOf(it.occurredAt), it.merchantName, it.amountPaise) } else emptyList(),
            )
        }.sortedWith(compareBy<JarCard>({
            when (it.state) { JarState.OVER -> 0; JarState.AHEAD -> 1; else -> 2 }
        }, { -it.paise }))
    }

    val NARROW_DAY: DateTimeFormatter get() = DateTimeFormatter.ofPattern("EEEEE", com.owl.tracker.i18n.I18n.locale)
}

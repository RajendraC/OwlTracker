package com.owl.tracker.ui

import com.owl.tracker.core.Cat
import com.owl.tracker.core.Every
import com.owl.tracker.core.PaidSeen
import com.owl.tracker.core.Planned
import com.owl.tracker.core.PlannedPay
import com.owl.tracker.core.RecurringBill
import java.time.LocalDate

/**
 * Something going out on a day (1.9.41): a renewal of a subscription or bill the user added ([planned]), or a
 * repeating payment found in their messages ([found]). Inside another plan: listed, not [counted].
 */
data class DueItem(
    val id: String,
    val name: String,
    val paise: Long,
    val date: LocalDate,
    val categoryId: String,
    val subscription: Boolean,
    /** Yearly, half-yearly or every 3 months: it lands whole in its month. */
    val big: Boolean,
    val every: Every,
    /** The amount changes (electricity and the like): shown as "about". */
    val about: Boolean,
    val counted: Boolean,
    val planned: PlannedPay? = null,
    val found: RecurringBill? = null,
)

/** What the Bills tab shows, worked out together so nothing is counted twice. */
data class BillsPicture(
    val planned: List<PlannedPay>,
    /** Each added one's next renewal. */
    val nexts: Map<String, LocalDate>,
    /** Repeating payments found, minus the ones an added item already covers. */
    val found: List<RecurringBill>,
    /** Found ones in Subscriptions that the user hasn't added or turned down: "Looks like a subscription?". */
    val suggestions: List<RecurringBill>,
) {
    /** Every payment due from [from] up to (not including) [until]. */
    fun dueBetween(from: LocalDate, until: LocalDate): List<DueItem> {
        val mine = Planned.dueBetween(planned, nexts, from, until).map { (p, d) ->
            DueItem("p_${p.id}_$d", p.name, p.paise, d, p.categoryId, !p.bill, !p.monthly, p.every, false, p.counted, planned = p)
        }
        val theirs = found.flatMap { b ->
            var d = b.next
            val step = { x: LocalDate -> if (b.everyDays in 25..35) x.plusMonths(1) else x.plusDays(b.everyDays.toLong()) }
            while (d.isBefore(from)) d = step(d)
            buildList {
                var guard = 0
                while (d.isBefore(until) && guard++ < 60) {
                    add(DueItem("f_${b.key}_$d", b.name, b.paise, d, b.categoryId, b.categoryId == Cat.SUBSCRIPTIONS, b.everyDays > 45,
                        if (b.everyDays in 85..95) Every.QUARTER else Every.MONTH, !b.steady, true, found = b))
                    d = step(d)
                }
            }
        }
        return (mine + theirs).sortedWith(compareBy({ it.date }, { -it.paise }))
    }

    companion object {
        fun of(planned: List<PlannedPay>, notSubs: Set<String>, found: List<RecurringBill>, paid: List<PaidSeen>, today: LocalDate): BillsPicture {
            val nexts = planned.associate { it.id to Planned.nextDue(it, today, paid) }
            fun covered(b: RecurringBill) = planned.any { p ->
                (p.match.isNotBlank() && p.match == b.key) || (p.name.length >= 4 && b.name.contains(p.name, ignoreCase = true))
            }
            val left = found.filterNot(::covered)
            val sugg = left.filter { it.categoryId == Cat.SUBSCRIPTIONS && it.key !in notSubs }
            return BillsPicture(planned, nexts, left, sugg)
        }
    }
}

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
    /** Goes to an investment (a SIP): listed, never a bill (1.9.42). */
    val investment: Boolean = false,
    /** A debit the bank announced in an AutoPay message ("will be debited on 5 Dec"). */
    val bankSays: Boolean = false,
)

/** What an AutoPay message brings up for the user to answer (1.9.42). [id] is what "Not now" / "Keep it" remembers. */
data class MandateNews(val kind: Kind, val mandate: com.owl.tracker.core.MandateState, val item: PlannedPay?, val id: String, val categoryId: String) {
    enum class Kind { NEW, DUE, CANCELLED }
}

/** What the Bills tab shows, worked out together so nothing is counted twice. */
data class BillsPicture(
    val planned: List<PlannedPay>,
    /** Each added one's next renewal. */
    val nexts: Map<String, LocalDate>,
    /** Repeating payments found, minus the ones an added item already covers. */
    val found: List<RecurringBill>,
    /** Found ones in Subscriptions that the user hasn't added or turned down: "Looks like a subscription?". */
    val suggestions: List<RecurringBill>,
    /** Every AutoPay the bank messages told of, active first (1.9.42). */
    val mandates: List<com.owl.tracker.core.MandateState> = emptyList(),
    /** AutoPay news waiting for an answer: new, a debit coming that nothing covers, cancelled one still on the list. */
    val news: List<MandateNews> = emptyList(),
    /** Each AutoPay payee's likely category. */
    val mandateCats: Map<String, String> = emptyMap(),
    /** 2.12: the day each added one's last renewal was seen paid ("Paid on 5 Dec"). */
    val paidOn: Map<String, LocalDate> = emptyMap(),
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
        val announced = mandates.filter { m ->
            val d = m.nextOn
            m.active && d != null && !d.isBefore(from) && d.isBefore(until) && planned.none { covers(it, m) } &&
                theirs.none { t -> Math.abs(java.time.temporal.ChronoUnit.DAYS.between(t.date, d)) <= 5 && firstWord(m.payee).let { w -> w.length >= 3 && t.name.contains(w, ignoreCase = true) } }
        }.map { m ->
            DueItem("m_${m.key}", m.payee, m.nextPaise ?: m.maxPaise, m.nextOn!!, mandateCats[m.key] ?: Cat.BILLS, false, false, Every.MONTH, false,
                !m.investment, investment = m.investment, bankSays = true)
        }
        return (mine + theirs + announced).sortedWith(compareBy({ it.date }, { -it.paise }))
    }

    companion object {
        fun firstWord(payee: String): String = payee.lowercase().split(Regex("""[^a-z0-9]+""")).firstOrNull { it.length >= 3 } ?: ""

        /** Whether the user's [p] is this AutoPay: its name, its merchant, or the payee's first word in its name. */
        fun covers(p: PlannedPay, m: com.owl.tracker.core.MandateState): Boolean {
            val name = p.name.lowercase()
            val payee = m.payee.lowercase()
            val w = firstWord(m.payee)
            return (name.length >= 4 && payee.contains(name)) || (w.length >= 4 && name.contains(w)) || (p.match.isNotBlank() && m.key.contains(p.match))
        }

        fun of(
            planned: List<PlannedPay>, notSubs: Set<String>, found: List<RecurringBill>, paid: List<PaidSeen>, today: LocalDate,
            mandates: List<com.owl.tracker.core.MandateState> = emptyList(), dismissed: Set<String> = emptySet(),
        ): BillsPicture {
            val cats = mandates.associate { m ->
                m.key to if (m.investment) Cat.INVESTMENTS else com.owl.tracker.core.Categorizer().categorize(
                    m.key, m.payee, null, com.owl.tracker.core.Direction.DEBIT, com.owl.tracker.core.TxKind.NORMAL,
                    com.owl.tracker.core.MerchantRegistry.match(m.payee, null), "",
                ).let { if (it == Cat.OTHERS || it == Cat.INCOME) Cat.BILLS else it }
            }
            val recent = { at: Long? -> at != null && at >= today.minusDays(45).atStartOfDay(java.time.ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli() }
            val news = mandates.mapNotNull { m ->
                val mine = planned.firstOrNull { covers(it, m) }
                val cat = cats[m.key] ?: Cat.BILLS
                when {
                    !m.active && recent(m.cancelledAt) && mine != null -> MandateNews(MandateNews.Kind.CANCELLED, m, mine, "${m.key}|REVOKED|${m.cancelledAt}", cat)
                    m.active && mine == null && m.nextOn != null && !m.investment -> MandateNews(MandateNews.Kind.DUE, m, null, "${m.key}|UPCOMING|${m.lastAt}", cat)
                    m.active && mine == null && recent(m.setUpAt) -> MandateNews(MandateNews.Kind.NEW, m, null, "${m.key}|SET_UP|${m.setUpAt}", cat)
                    else -> null
                }
            }.filter { it.id !in dismissed }
            val nexts = planned.associate { it.id to Planned.nextDue(it, today, paid) }
            fun covered(b: RecurringBill) = planned.any { p ->
                (p.match.isNotBlank() && p.match == b.key) || (p.name.length >= 4 && b.name.contains(p.name, ignoreCase = true))
            }
            val left = found.filterNot(::covered)
            val sugg = left.filter { it.categoryId == Cat.SUBSCRIPTIONS && it.key !in notSubs }
            val paidOn = planned.mapNotNull { p -> nexts[p.id]?.let { n -> Planned.lastPaid(p, n, paid)?.let { p.id to it } } }.toMap()
            return BillsPicture(planned, nexts, left, sugg, mandates, news, cats, paidOn)
        }
    }
}

package com.owl.tracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.owl.tracker.core.Cat
import com.owl.tracker.core.Every
import com.owl.tracker.core.Money
import com.owl.tracker.core.PaidHow
import com.owl.tracker.core.Planned
import com.owl.tracker.core.PlannedPay
import com.owl.tracker.core.RecurringBill
import com.owl.tracker.data.Category
import com.owl.tracker.i18n.tr
import com.owl.tracker.i18n.trn
import com.owl.tracker.ui.AppViewModel
import com.owl.tracker.ui.BillsPicture
import com.owl.tracker.ui.DueItem
import com.owl.tracker.ui.Screen
import com.owl.tracker.ui.Sheet
import com.owl.tracker.ui.components.CategoryBadge
import com.owl.tracker.ui.components.CategoryTile
import com.owl.tracker.ui.components.MoodOwl
import com.owl.tracker.ui.components.OwlMood
import com.owl.tracker.ui.theme.ClaySurface
import com.owl.tracker.ui.theme.Ic
import com.owl.tracker.ui.theme.LocalBrand
import com.owl.tracker.ui.theme.clay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val dayFmt get() = DateTimeFormatter.ofPattern("d MMM", com.owl.tracker.i18n.I18n.locale)
private val monFmt get() = DateTimeFormatter.ofPattern("MMM", com.owl.tracker.i18n.I18n.locale)

private fun whenWords(d: LocalDate, today: LocalDate): String = when (val n = ChronoUnit.DAYS.between(today, d).toInt()) {
    0 -> tr("today")
    1 -> tr("tomorrow")
    in 2..6 -> d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, com.owl.tracker.i18n.I18n.locale) + " " + d.dayOfMonth
    else -> d.format(dayFmt)
}

fun everyWords(e: Every): String = when (e) {
    Every.MONTH -> tr("monthly")
    Every.QUARTER -> tr("every 3 months")
    Every.HALF -> tr("every 6 months")
    Every.YEAR -> tr("yearly")
}

private fun howWords(h: PaidHow): String = when (h) {
    PaidHow.AUTOPAY -> tr("UPI AutoPay")
    PaidHow.CARD -> tr("Card")
    PaidHow.OTHER -> tr("Other")
    PaidHow.PLAN -> tr("Inside a plan")
}

/** A small label on a row: what kind of payment it is. */
@Composable
private fun Chip(text: String, bg: Color, fg: Color) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = fg, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun KindChip(i: DueItem) {
    val dark = com.owl.tracker.ui.theme.LocalDarkTheme.current
    when {
        i.investment -> Chip(tr("Investment"), if (dark) Color(0xFF23402F) else Color(0xFFE5F4EC), if (dark) Color(0xFFB6E6C8) else Color(0xFF1E6B43))
        !i.counted -> Chip(tr("In a plan"), if (dark) Color(0xFF23402F) else Color(0xFFE5F4EC), if (dark) Color(0xFFB6E6C8) else Color(0xFF1E6B43))
        i.big -> Chip(everyWords(i.every), if (dark) Color(0xFF4A2A22) else Color(0xFFFDE3DE), if (dark) Color(0xFFFFC2B4) else Color(0xFF9A2B17))
        i.subscription -> Chip(tr("Subscription"), if (dark) Color(0xFF22344A) else Color(0xFFE6F0FB), if (dark) Color(0xFFB8D4F5) else Color(0xFF1F4F86))
        else -> Chip(tr("Bill"), if (dark) Color(0xFF3A3028) else Color(0xFFF3EDE5), if (dark) Color(0xFFE6D6C6) else Color(0xFF5E4A3A))
    }
}

/** One payment due: its badge, name, when and what kind, and how much. */
@Composable
private fun DueRow(i: DueItem, cat: Category?, today: LocalDate, sub: String? = null, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 8.dp, horizontal = 4.dp).testTag("due_${i.id}"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CategoryBadge(cat?.icon ?: i.categoryId, Color(cat?.color ?: 0xFF7F8682), 40.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(i.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(sub ?: (whenWords(i.date, today) + if (i.bankSays) " · " + tr("bank says") else ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                KindChip(i)
            }
        }
        Text(
            (if (i.about) tr("about ") else "") + Money.formatInr(i.paise), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold,
            color = if (i.counted) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The owl, small, with one line beside it. */
@Composable
private fun OwlLine(text: String, warn: Boolean = false, tag: String = "bills_owl") {
    val dark = com.owl.tracker.ui.theme.LocalDarkTheme.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (warn) (if (dark) Color(0xFF4A2A22) else Color(0xFFFDE9E4)) else (if (dark) Color(0xFF3A2E24) else Color(0xFFFFF3E2)))
            .padding(horizontal = 10.dp, vertical = 8.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MoodOwl(if (warn) OwlMood.WORRIED else OwlMood.HAPPY, 36.dp, dark = dark, still = true)
        Text(
            text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
            color = if (warn) (if (dark) Color(0xFFFFC2B4) else Color(0xFF8A2A16)) else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun BillsSwitch(tab: Int, onPick: (Int) -> Unit) {
    val brand = LocalBrand.current
    Row(
        Modifier.fillMaxWidth().clay(RoundedCornerShape(24.dp), brand.clay, brand.clay.pressed, elevation = 0.dp, pressed = true).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        listOf(tr("Coming up") to "bills_tab_coming", tr("Subscriptions") to "bills_tab_subs", tr("Bills") to "bills_tab_bills").forEachIndexed { i, (label, tag) ->
            val on = i == tab
            Box(
                Modifier.weight(1f).heightIn(min = 42.dp)
                    .then(if (on) Modifier.clay(RoundedCornerShape(20.dp), brand.clay, elevation = 3.dp) else Modifier.clip(RoundedCornerShape(20.dp)))
                    .clickable { onPick(i) }
                    .semantics { selected = on; role = Role.Tab }
                    .testTag(tag).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                com.owl.tracker.ui.components.FitText(
                    label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), minScale = 0.7f, maxLines = 1,
                    color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The fourth tab (1.9.41, the user's pick "A"): bills and subscriptions; everything else that was in More is behind the gear. */
@Composable
fun BillsHubScreen(vm: AppViewModel) {
    val tab by vm.billsTab.collectAsStateWithLifecycle()
    val pic by vm.billsPicture.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val dash by vm.dashboard.collectAsStateWithLifecycle()
    val catMap = remember(cats) { cats.associateBy { it.id } }
    val today = vm.today()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 110.dp).testTag("bills_hub"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Bills & subscriptions"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).semantics { heading() })
            IconButton(onClick = { vm.go(Screen.TOOLS) }, modifier = Modifier.testTag("open_tools")) { Icon(Ic.sliders, contentDescription = tr("Settings & tools")) }
        }
        BillsSwitch(tab) { vm.billsTab.value = it }
        val periodEnd = dash?.period?.endExclusive?.takeIf { it.isAfter(today) } ?: today.plusDays(30)
        val month = dash?.period?.let { com.owl.tracker.nudge.Nudges.monthName(it) } ?: ""
        when (tab) {
            0 -> ComingUp(vm, pic, catMap, today, periodEnd, month)
            1 -> SubscriptionsPart(vm, pic, catMap, today)
            else -> BillsPart(vm, pic, catMap, today, periodEnd)
        }
    }
}

@Composable
private fun ComingUp(vm: AppViewModel, pic: BillsPicture, catMap: Map<String, Category>, today: LocalDate, until: LocalDate, month: String) {
    val items = pic.dueBetween(today, until)
    val counted = items.filter { it.counted }
    if (pic.news.isNotEmpty()) Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
            .clickable { vm.billsTab.value = 1 }.padding(horizontal = 14.dp, vertical = 12.dp).testTag("mandate_news_link"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Ic.bell, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(trn(pic.news.size, "{0} AutoPay message to look at", "{0} AutoPay messages to look at"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Icon(Ic.chevR, contentDescription = null, modifier = Modifier.size(18.dp))
    }
    ClaySurface(RoundedCornerShape(26.dp), Modifier.fillMaxWidth().testTag("coming_up"), elevation = 10.dp) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Still to go out in {0}", month), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(Money.formatInr(counted.sumOf { it.paise }), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.testTag("coming_up_total"))
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(trn(counted.count { !it.subscription }, "{0} bill", "{0} bills"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(trn(counted.count { it.subscription }, "{0} subscription", "{0} subscriptions"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val big = counted.filter { it.big }
            when {
                big.size == 1 -> OwlLine(tr("A {0} bill this month: {1} {2} on {3}. {4} is {2} tighter than usual.", everyWords(big[0].every), big[0].name, Money.formatInr(big[0].paise), whenWords(big[0].date, today), month), warn = true)
                big.size > 1 -> OwlLine(tr("{0} bills that aren't monthly land this month: {1}. {2} is tighter than usual.", big.size, Money.formatInr(big.sumOf { it.paise }), month), warn = true)
                counted.isNotEmpty() -> OwlLine(tr("Keep {0} aside for these before spending what's left.", Money.formatInr(counted.sumOf { it.paise })))
            }
        }
    }
    if (items.isEmpty()) {
        val next = pic.dueBetween(until, until.plusDays(60)).firstOrNull { it.counted }
        Text(
            if (next != null) tr("Nothing more due this month. Next: {0}, {1} on {2}.", next.name, Money.formatInr(next.paise), next.date.format(dayFmt))
            else tr("Nothing coming up yet. Add your subscriptions and bills, or they appear here once a payment has repeated."),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 4.dp).testTag("coming_up_empty"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.openSheet(Sheet.PlannedEdit(null, false)) }, modifier = Modifier.weight(1f)) { Text(tr("Add a subscription")) }
            OutlinedButton(onClick = { vm.openSheet(Sheet.PlannedEdit(null, true)) }, modifier = Modifier.weight(1f)) { Text(tr("Add a bill")) }
        }
        return
    }
    val week = items.filter { ChronoUnit.DAYS.between(today, it.date) < 7 }
    val later = items - week.toSet()
    @Composable
    fun group(title: String, list: List<DueItem>) {
        if (list.isEmpty()) return
        Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp, top = 4.dp))
        ClaySurface(RoundedCornerShape(24.dp), Modifier.fillMaxWidth(), elevation = 8.dp) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                list.forEach { i -> DueRow(i, catMap[i.categoryId], today) { i.planned?.let { vm.openSheet(Sheet.PlannedEdit(it.id, it.bill)) } ?: vm.billsTab.run { value = 2 } } }
            }
        }
    }
    group(tr("This week"), week)
    group(tr("Later in {0}", month), later)
}

@Composable
private fun SubscriptionsPart(vm: AppViewModel, pic: BillsPicture, catMap: Map<String, Category>, today: LocalDate) {
    val subs = pic.planned.filter { !it.bill }
    val nextOf = { p: PlannedPay -> pic.nexts[p.id] ?: p.next }
    if (pic.news.isNotEmpty()) {
        Row(Modifier.padding(start = 6.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Found in your messages"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Chip(trn(pic.news.size, "{0} new", "{0} new"), Color(0xFFFDE3DE), Color(0xFF9A2B17))
        }
        Text(tr("From your banks' AutoPay and standing-instruction messages. Nothing is added until you say so."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
        pic.news.forEach { n -> MandateNewsCard(vm, n, catMap[n.categoryId]) }
    }
    if (pic.mandates.isNotEmpty()) Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { vm.go(Screen.MANDATES) }.padding(horizontal = 8.dp, vertical = 10.dp).testTag("open_mandates"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Ic.refresh, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(tr("Your AutoPays"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Text(trn(pic.mandates.count { it.active }, "{0} active", "{0} active"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(Ic.chevR, contentDescription = null, modifier = Modifier.size(18.dp))
    }
    ClaySurface(RoundedCornerShape(26.dp), Modifier.fillMaxWidth().testTag("subs_summary"), elevation = 10.dp) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Every month"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(Money.formatInr(Planned.monthlyTotal(subs)), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.testTag("subs_monthly"))
                }
                val bigs = subs.filter { !it.monthly && it.counted }.sortedBy(nextOf)
                if (bigs.isNotEmpty()) Column(horizontalAlignment = Alignment.End, modifier = Modifier.weight(1f)) {
                    Text(tr("Plus, in their month"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    bigs.take(3).forEach { p ->
                        Text(tr("{0} {1} in {2}", p.name, Money.formatInr(p.paise), nextOf(p).format(monFmt)), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
            if (subs.isNotEmpty()) Text(
                trn(subs.size, "{0} subscription", "{0} subscriptions") + " · " + tr("{0} over a year", Money.formatInr(Planned.yearTotal(subs))) +
                    subs.count { !it.counted }.let { n -> if (n > 0) " · " + trn(n, "{0} inside another plan", "{0} inside other plans") else "" },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val soonest = subs.filter { it.counted }.minByOrNull(nextOf)
            val heavy = Planned.heavyMonth(subs, pic.nexts, today)
            when {
                subs.isEmpty() -> OwlLine(tr("Add the ones you pay for: monthly, yearly, on someone else's card or inside your phone plan. The owl reminds you before each renews."))
                heavy != null && ChronoUnit.DAYS.between(today, heavy.first) < 45 ->
                    OwlLine(tr("{0} is a heavy month: {1} of plans that aren't monthly land together.", heavy.first.format(DateTimeFormatter.ofPattern("MMMM", com.owl.tracker.i18n.I18n.locale)), Money.formatInr(heavy.second)), warn = true)
                soonest != null -> OwlLine(
                    tr("{0} renews {1}: {2}", soonest.name, whenWords(nextOf(soonest), today), Money.formatInr(soonest.paise)) +
                        if (!soonest.monthly) " " + tr("for the {0}", if (soonest.every == Every.YEAR) tr("year") else tr("{0} months", soonest.every.months)) else "",
                    warn = ChronoUnit.DAYS.between(today, nextOf(soonest)) <= 3,
                )
            }
            Button(onClick = { vm.openSheet(Sheet.PlannedEdit(null, false)) }, modifier = Modifier.fillMaxWidth().testTag("subs_add")) {
                Icon(Ic.plus, contentDescription = null, modifier = Modifier.size(18.dp)); Text("  " + tr("Add a subscription"))
            }
        }
    }
    if (subs.isNotEmpty()) {
        Text(tr("Renewing next"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 6.dp).semantics { heading() })
        ClaySurface(RoundedCornerShape(24.dp), Modifier.fillMaxWidth().testTag("subs_list"), elevation = 8.dp) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                subs.sortedWith(compareBy({ !it.counted }, { nextOf(it) })).forEach { p ->
                    val d = nextOf(p)
                    val trial = p.trialEnds?.takeIf { !it.isBefore(today) }
                    val sub = when {
                        trial != null -> tr("Free trial ends {0}", trial.format(dayFmt))
                        !p.counted -> tr("With another plan · {0}", everyWords(p.every))
                        else -> tr("Renews {0} · {1}", whenWords(d, today), everyWords(p.every)) + " · " + howWords(p.how)
                    }
                    val item = DueItem("s_${p.id}", p.name, p.paise, d, p.categoryId, true, !p.monthly, p.every, false, p.counted, planned = p)
                    DueRow(item, catMap[p.categoryId], today, sub + (p.fx?.let { " · " + it.label } ?: "")) { vm.openSheet(Sheet.PlannedEdit(p.id, false)) }
                }
            }
        }
    }
    if (pic.suggestions.isNotEmpty()) {
        Text(tr("Looks like a subscription?"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 6.dp, top = 4.dp).semantics { heading() })
        Text(tr("Found in your payments"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
        pic.suggestions.take(5).forEach { b -> Suggestion(vm, b, catMap[b.categoryId]) }
    }
}

private val mandateDay get() = DateTimeFormatter.ofPattern("d MMM yyyy", com.owl.tracker.i18n.I18n.locale)

/** What a frequency from a bank message reads as. */
fun mandateEvery(f: String?): String? = when (f) {
    null -> null
    "when billed" -> tr("charged when billed")
    "monthly" -> tr("monthly"); "yearly" -> tr("yearly"); "every 3 months" -> tr("every 3 months"); "every 6 months" -> tr("every 6 months")
    "weekly" -> tr("weekly"); "daily" -> tr("daily"); "every 2 weeks" -> tr("every 2 weeks")
    else -> f
}

/** One piece of AutoPay news: a new one, a debit coming that nothing covers, or a cancelled one still on the list. */
@Composable
private fun MandateNewsCard(vm: AppViewModel, n: com.owl.tracker.ui.MandateNews, cat: Category?) {
    val m = n.mandate
    val today = vm.today()
    val (label, bg, fg) = when (n.kind) {
        com.owl.tracker.ui.MandateNews.Kind.NEW -> Triple(if (m.investment) tr("New SIP") else tr("New AutoPay"), Color(0xFFE6F0FB), Color(0xFF1F4F86))
        com.owl.tracker.ui.MandateNews.Kind.DUE -> Triple(tr("Due soon"), Color(0xFFFFF0D6), Color(0xFF7A4E00))
        com.owl.tracker.ui.MandateNews.Kind.CANCELLED -> Triple(tr("Cancelled"), Color(0xFFF3EDE5), Color(0xFF5E4A3A))
    }
    val lines = when (n.kind) {
        com.owl.tracker.ui.MandateNews.Kind.NEW -> listOfNotNull(
            tr("Up to {0}", Money.formatInr(m.maxPaise)) + (mandateEvery(m.every)?.let { " · $it" } ?: ""),
            m.start?.let { a -> m.end?.let { b -> tr("{0} to {1}", a.format(mandateDay), b.format(mandateDay)) } },
        )
        com.owl.tracker.ui.MandateNews.Kind.DUE -> listOf(tr("{0} goes out on {1}", Money.formatInr(m.nextPaise ?: m.maxPaise), whenWords(m.nextOn ?: today, today)))
        com.owl.tracker.ui.MandateNews.Kind.CANCELLED -> listOf(
            tr("AutoPay of {0} cancelled", Money.formatInr(m.maxPaise)),
            tr("You have {0} in your list", n.item?.name ?: m.payee),
        )
    }
    val source = (m.bank ?: tr("Your bank")) + " · " + when (n.kind) {
        com.owl.tracker.ui.MandateNews.Kind.NEW -> if (m.onCard) tr("standing instruction on a card") else tr("AutoPay set up")
        com.owl.tracker.ui.MandateNews.Kind.DUE -> tr("upcoming debit")
        com.owl.tracker.ui.MandateNews.Kind.CANCELLED -> tr("AutoPay cancelled")
    }
    ClaySurface(RoundedCornerShape(22.dp), Modifier.fillMaxWidth().testTag("mandate_news_${m.key}"), elevation = 6.dp) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CategoryTile(cat, 40.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(m.payee, style = MaterialTheme.typography.titleSmall)
                        Chip(label, bg, fg)
                    }
                    lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Text(source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    n.kind == com.owl.tracker.ui.MandateNews.Kind.CANCELLED -> {
                        Button(onClick = { vm.removeForCancelledMandate(n) }, modifier = Modifier.testTag("mandate_remove")) { Text(tr("Remove it")) }
                        OutlinedButton(onClick = { vm.dismissMandateNews(n.id) }, modifier = Modifier.testTag("mandate_keep")) { Text(tr("Keep it")) }
                    }
                    m.investment -> OutlinedButton(onClick = { vm.dismissMandateNews(n.id) }, modifier = Modifier.testTag("mandate_ok")) { Text(tr("Got it")) }
                    else -> {
                        Button(onClick = { vm.addFromMandate(n, bill = true) }, modifier = Modifier.testTag("mandate_add_bill")) { Text(tr("Add as a bill")) }
                        if (n.kind == com.owl.tracker.ui.MandateNews.Kind.NEW) OutlinedButton(onClick = { vm.addFromMandate(n, bill = false) }, modifier = Modifier.testTag("mandate_add_sub")) { Text(tr("Add as subscription")) }
                        TextButton(onClick = { vm.dismissMandateNews(n.id) }, modifier = Modifier.testTag("mandate_not_now")) { Text(tr("Not now")) }
                    }
                }
            }
        }
    }
}

/** Every AutoPay and standing instruction the bank messages told of (1.9.42): read only, never started or stopped here. */
@Composable
fun MandatesScreen(vm: AppViewModel) {
    val pic by vm.billsPicture.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val catMap = remember(cats) { cats.associateBy { it.id } }
    val active = pic.mandates.filter { it.active }
    val off = pic.mandates.filter { !it.active }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 40.dp).testTag("mandates_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        com.owl.tracker.ui.components.ScreenHeader(tr("Your AutoPays"), onBack = { vm.back() })
        ClaySurface(RoundedCornerShape(26.dp), Modifier.fillMaxWidth(), elevation = 10.dp) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Active"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${active.size}", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.testTag("mandates_active"))
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(tr("Could take, at most"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Money.formatInr(active.sumOf { it.maxPaise }), style = MaterialTheme.typography.titleLarge)
                    }
                }
                OwlLine(tr("These can take money without a tap from you. Cancel the ones you don't use in your UPI app or with your bank."))
            }
        }
        @Composable
        fun group(title: String, list: List<com.owl.tracker.core.MandateState>) {
            if (list.isEmpty()) return
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp, top = 4.dp))
            ClaySurface(RoundedCornerShape(24.dp), Modifier.fillMaxWidth(), elevation = 8.dp) {
                Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                    list.forEach { m ->
                        val linked = pic.planned.firstOrNull { BillsPicture.covers(it, m) }
                        Row(Modifier.fillMaxWidth().padding(vertical = 9.dp, horizontal = 4.dp).testTag("mandate_${m.key}"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CategoryTile(catMap[pic.mandateCats[m.key]], 40.dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(m.payee, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                Text(
                                    listOfNotNull(
                                        m.bank, if (m.onCard) tr("card") else tr("UPI"), mandateEvery(m.every),
                                        when {
                                            !m.active && m.cancelledAt != null -> tr("cancelled {0}", vm.dateOf(m.cancelledAt ?: 0L).format(dayFmt))
                                            else -> m.nextOn?.let { tr("next {0}", it.format(dayFmt)) } ?: m.end?.let { tr("ends {0}", it.format(mandateDay)) }
                                        },
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (m.investment) Chip(tr("Investment"), Color(0xFFE5F4EC), Color(0xFF1E6B43))
                                    linked?.let { Chip(if (it.bill) tr("Bill") else tr("Subscription"), Color(0xFFF3EDE5), Color(0xFF5E4A3A)) }
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(tr("up to"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(Money.formatInr(m.maxPaise), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }
            }
        }
        group(tr("Active"), active)
        group(tr("Cancelled or ended"), off)
        Text(tr("Read only from your bank messages on this phone. Owl Tracker can't start, change or cancel an AutoPay."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
private fun Suggestion(vm: AppViewModel, b: RecurringBill, cat: Category?) {
    ClaySurface(RoundedCornerShape(22.dp), Modifier.fillMaxWidth().testTag("sub_suggest_${b.key}"), elevation = 6.dp) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CategoryTile(cat, 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(b.name, style = MaterialTheme.typography.titleSmall)
                    Text(tr("{0}, {1} · last on {2}", Money.formatInr(b.paise), tr(b.cadence), b.last.format(dayFmt)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.addFoundAsSubscription(b) }, modifier = Modifier.weight(1f).testTag("sub_suggest_add")) { Text(tr("Add it")) }
                OutlinedButton(onClick = { vm.notASubscription(b.key, b.name) }, modifier = Modifier.weight(1f).testTag("sub_suggest_no")) { Text(tr("Not one")) }
            }
        }
    }
}

@Composable
private fun BillsPart(vm: AppViewModel, pic: BillsPicture, catMap: Map<String, Category>, today: LocalDate, until: LocalDate) {
    var asking by remember { mutableStateOf<RecurringBill?>(null) }
    val mine = pic.planned.filter { it.bill }
    val found = com.owl.tracker.core.Recurring.upcoming(pic.found.filter { it.categoryId != Cat.SUBSCRIPTIONS || it.key in vm.plannedState.value.notSubs }, today, 400)
    val rows = (mine.map { p -> DueItem("b_${p.id}", p.name, p.paise, pic.nexts[p.id] ?: p.next, p.categoryId, false, !p.monthly, p.every, false, p.counted, planned = p) } +
        found.map { (b, d) -> DueItem("f_${b.key}", b.name, b.paise, d, b.categoryId, false, b.everyDays > 45, if (b.everyDays in 85..95) Every.QUARTER else Every.MONTH, !b.steady, true, found = b) })
        .sortedBy { it.date }
    Column(Modifier.fillMaxWidth().testTag("bills_screen"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val restOfMonth = rows.filter { it.counted && it.date.isBefore(until) }.sumOf { it.paise }
        if (restOfMonth > 0) OwlLine(tr("Still to come this month: {0} in bills. Keep it in mind before spending what's left.", Money.formatInr(restOfMonth)))
        if (rows.isEmpty()) Text(
            tr("No bills yet. Add rent, EMIs, insurance or school fees, or they show up here once a payment has repeated two or three times."),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 4.dp),
        ) else ClaySurface(RoundedCornerShape(24.dp), Modifier.fillMaxWidth(), elevation = 8.dp) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                rows.forEach { i ->
                    val paidOn = i.planned?.let { pic.paidOn[it.id] }
                    val sub = (if (i.planned != null) tr("Added by you") else tr("Found in your payments")) + " · " + whenWords(i.date, today) + " · " + everyWords(i.every) +
                        (paidOn?.let { " · " + tr("paid on {0} ✓", it.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", com.owl.tracker.i18n.I18n.locale))) } ?: "")
                    DueRow(i, catMap[i.categoryId], today, sub) { if (i.planned != null) vm.openSheet(Sheet.PlannedEdit(i.planned.id, true)) else asking = i.found }
                }
            }
        }
        Button(onClick = { vm.openSheet(Sheet.PlannedEdit(null, true)) }, modifier = Modifier.fillMaxWidth().testTag("bills_add")) { Text(tr("Add a bill")) }
        Text(tr("Tap a bill you added to change it. Tap one found in your payments to stop tracking it. Amounts that change (like electricity) are shown as \"about\"."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
    }
    asking?.let { b ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text(tr("Stop tracking {0}?", b.name)) },
            text = { Text(tr("It won't be shown as a bill any more. Its payments stay as they are.")) },
            confirmButton = { TextButton(onClick = { vm.stopTrackingBill(b.key, b.name); asking = null }, modifier = Modifier.testTag("bill_stop")) { Text(tr("Stop tracking")) } },
            dismissButton = { TextButton(onClick = { asking = null }) { Text(tr("Keep")) } },
        )
    }
}

// ---------------- Adding or changing one ----------------

private val BILL_KINDS = listOf(
    Cat.RENT to "Rent", Cat.EMI to "EMI", Cat.UTILITIES to "Electricity", Cat.INSURANCE to "Insurance", Cat.EDUCATION to "School fees", Cat.HOME_HELP to "Home help", Cat.BILLS to "Other bill",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlannedEditSheet(vm: AppViewModel, id: String?, bill: Boolean) {
    val existing = remember(id) { vm.plannedState.value.items.firstOrNull { it.id == id } }
    val cats by vm.categories.collectAsStateWithLifecycle()
    val catMap = remember(cats) { cats.associateBy { it.id } }
    val today = vm.today()
    val isBill = existing?.bill ?: bill
    var name by rememberSaveable(id) { mutableStateOf(existing?.name ?: "") }
    // 2.18: a subscription billed in another currency (Claude in USD): its amount in that currency
    var cur by rememberSaveable(id) { mutableStateOf(existing?.fx?.code ?: "INR") }
    var amount by rememberSaveable(id) {
        mutableStateOf(existing?.fx?.let { f -> if (f.cents % 100 == 0L) (f.cents / 100).toString() else "%d.%02d".format(java.util.Locale.US, f.cents / 100, f.cents % 100) }
            ?: existing?.paise?.takeIf { it > 0 }?.div(100)?.toString() ?: "")
    }
    var curMenu by remember { mutableStateOf(false) }
    val settingsNow by vm.settings.collectAsStateWithLifecycle()
    var every by rememberSaveable(id) { mutableStateOf(existing?.every?.key ?: Every.MONTH.key) }
    var next by rememberSaveable(id) { mutableStateOf((existing?.next ?: today.plusMonths(1)).toString()) }
    var how by rememberSaveable(id) { mutableStateOf(existing?.how?.key ?: (if (isBill) PaidHow.OTHER else PaidHow.AUTOPAY).key) }
    var cat by rememberSaveable(id) { mutableStateOf(existing?.categoryId ?: if (isBill) Cat.RENT else Cat.SUBSCRIPTIONS) }
    var match by rememberSaveable(id) { mutableStateOf(existing?.match ?: "") }
    var trial by rememberSaveable(id) { mutableStateOf(existing?.trialEnds != null) }
    var trialEnds by rememberSaveable(id) { mutableStateOf((existing?.trialEnds ?: today.plusDays(7)).toString()) }
    var remind by rememberSaveable(id) { mutableStateOf(existing?.remind ?: true) }
    var ask by rememberSaveable(id) { mutableStateOf(existing?.askUse ?: !isBill) }
    var picking by remember { mutableStateOf<String?>(null) }

    Text(
        when { id != null && isBill -> tr("Change bill"); id != null -> tr("Change subscription"); isBill -> tr("Add a bill"); else -> tr("Add a subscription") },
        style = MaterialTheme.typography.titleLarge,
    )
    @Composable
    fun pill(label: String, on: Boolean, tag: String, onClick: () -> Unit, lead: (@Composable () -> Unit)? = null) {
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClick = onClick).heightIn(min = 40.dp).padding(start = if (lead != null) 5.dp else 12.dp, end = 12.dp).testTag(tag),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            lead?.invoke()
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
        }
    }
    if (!isBill && id == null) {
        Text(tr("Popular · tap to fill in"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // 2.18: the usual ones, then AI tools under a heading of their own
        Planned.POPULAR.partition { !it.ai }.toList().forEachIndexed { part, list ->
            if (part == 1) Text(tr("AI tools"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("popular_ai"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                list.forEach { s ->
                    val c = catMap[s.categoryId]
                    pill(s.name, name == s.name, "popular_${s.name.filter { it.isLetterOrDigit() }.lowercase()}", {
                        name = s.name; match = s.match; every = s.every.key; cat = s.categoryId
                    }) { CategoryBadge(c?.icon ?: s.categoryId, Color(c?.color ?: 0xFF7F8682), 28.dp) }
                }
            }
        }
    }
    if (isBill) {
        Text(tr("What kind of bill?"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BILL_KINDS.forEach { (k, label) ->
                val c = catMap[k]
                pill(tr(label), cat == k, "bill_kind_$k", { cat = k; if (name.isBlank() || BILL_KINDS.any { tr(it.second) == name }) name = tr(label) }) {
                    CategoryBadge(c?.icon ?: k, Color(c?.color ?: 0xFF7F8682), 28.dp)
                }
            }
        }
    }
    OutlinedTextField(name, { name = it.take(40); match = "" }, label = { Text(tr("Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("planned_name"))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            amount,
            { v -> amount = if (cur == "INR") v.filter { it.isDigit() }.take(8) else v.filter { it.isDigit() || it == '.' }.take(9) },
            label = { Text(if (cur == "INR") tr("Amount (₹)") else tr("Amount ({0})", cur)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = if (cur == "INR") KeyboardType.Number else KeyboardType.Decimal),
            trailingIcon = {
                Box {
                    TextButton(onClick = { curMenu = true }, modifier = Modifier.testTag("planned_currency")) {
                        Text(if (cur == "INR") "₹" else cur, fontWeight = FontWeight.Bold)
                        Icon(Ic.chevDown, contentDescription = tr("Currency"), modifier = Modifier.size(16.dp))
                    }
                    androidx.compose.material3.DropdownMenu(expanded = curMenu, onDismissRequest = { curMenu = false }) {
                        (listOf("INR") + com.owl.tracker.core.Fx.CODES).forEach { c ->
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(if (c == "INR") "₹ INR" else c) },
                                onClick = { if (c != cur) amount = ""; cur = c; curMenu = false },
                                modifier = Modifier.testTag("currency_$c"),
                            )
                        }
                    }
                }
            },
            modifier = Modifier.weight(1.3f).testTag("planned_amount"),
        )
        OutlinedButton(onClick = { picking = "next" }, modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("planned_next")) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (isBill) tr("Next due") else tr("Next renewal"), style = MaterialTheme.typography.labelSmall)
                Text(LocalDate.parse(next).format(DateTimeFormatter.ofPattern("d MMM yyyy", com.owl.tracker.i18n.I18n.locale)), fontWeight = FontWeight.Bold)
            }
        }
    }
    Text(tr("How often"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Every.entries.forEach { e -> pill(everyWords(e).replaceFirstChar { it.uppercase() }, every == e.key, "every_${e.key}", { every = e.key }) }
    }
    Text(tr("Paid how"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PaidHow.entries.filter { !isBill || it != PaidHow.PLAN }.forEach { h -> pill(howWords(h), how == h.key, "how_${h.key}", { how = h.key }) }
    }
    if (how == PaidHow.PLAN.key) Text(tr("Inside a plan: it's listed, but not counted in what goes out, as your phone or card bill already pays for it."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    else Text(tr("When its payment comes in by SMS, it's matched here and the next date moves on."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    @Composable
    fun toggle(title: String, sub: String, on: Boolean, tag: String, set: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = on, onCheckedChange = set, modifier = Modifier.testTag(tag))
        }
    }
    if (!isBill) {
        // 2.18: a free trial, or free for now with a phone plan or an offer (an AI tool with Jio or Airtel, say)
        toggle(tr("Free for now"), if (trial) tr("Free until {0}. Tap the date to change it.", LocalDate.parse(trialEnds).format(dayFmt)) else tr("A trial or an offer: the owl reminds you a week before it ends, and again just before"), trial, "planned_trial") { trial = it }
        if (trial) TextButton(onClick = { picking = "trial" }, modifier = Modifier.testTag("planned_trial_date")) { Text(tr("Free until {0}", LocalDate.parse(trialEnds).format(dayFmt))) }
    }
    val e = Every.of(every)
    toggle(tr("Remind me before it's due"), if (e == Every.MONTH) tr("2 days before, with the amount") else tr("10 days before, and 2 days before"), remind, "planned_remind") { remind = it }
    if (!isBill) toggle(tr("Ask if I still use it"), tr("Every few months, a quick keep-or-cancel"), ask, "planned_ask") { ask = it }
    val foreign = cur != "INR"
    val fxRate = if (foreign) settingsNow?.rates?.get(cur) ?: com.owl.tracker.core.Fx.DEFAULT_RATES[cur] ?: 0L else 0L
    val cents = if (foreign) amount.toDoubleOrNull()?.let { kotlin.math.round(it * 100).toLong() } ?: 0L else 0L
    val paise = if (foreign) com.owl.tracker.core.Fx.toPaise(cents, fxRate) else (amount.toLongOrNull() ?: 0) * 100
    if (foreign && cents > 0) OwlLine(
        tr("{0} is about {1} at ₹{2} for 1 {3}. Change the rate in Settings → Currency rates.",
            com.owl.tracker.core.Fx.label(cur, cents), Money.formatInr(paise), com.owl.tracker.core.Fx.rateText(fxRate), cur),
        tag = "planned_fx",
    )
    if (paise > 0 && how != PaidHow.PLAN.key && e != Every.YEAR) OwlLine(tr("That's {0} a year.", Money.formatInr(paise * (12 / e.months))), tag = "planned_year")
    if (paise > 0 && how != PaidHow.PLAN.key && e == Every.YEAR) OwlLine(tr("It lands whole in {0}: the owl reminds you 10 days before.", LocalDate.parse(next).format(DateTimeFormatter.ofPattern("MMMM", com.owl.tracker.i18n.I18n.locale))), tag = "planned_year")
    Button(
        onClick = {
            vm.savePlanned(
                PlannedPay(
                    id = existing?.id ?: java.util.UUID.randomUUID().toString().take(13), name = name.trim(), paise = paise, every = e, next = LocalDate.parse(next),
                    bill = isBill, how = PaidHow.of(how), categoryId = cat, match = match, trialEnds = if (trial && !isBill) LocalDate.parse(trialEnds) else null,
                    remind = remind, askUse = ask && !isBill,
                    fx = if (foreign && cents > 0) com.owl.tracker.core.Foreign(cur, cents) else null,
                ),
            )
        },
        enabled = name.isNotBlank() && (paise > 0 || how == PaidHow.PLAN.key || trial),
        modifier = Modifier.fillMaxWidth().testTag("planned_save"),
    ) { Text(if (id == null) tr("Save") else tr("Save changes")) }
    if (id != null) TextButton(onClick = { vm.deletePlanned(id) }, modifier = Modifier.fillMaxWidth().testTag("planned_delete")) {
        Text(if (isBill) tr("Remove this bill") else tr("Remove this subscription"), color = MaterialTheme.colorScheme.error)
    }
    picking?.let { which ->
        PlannedDatePicker(LocalDate.parse(if (which == "trial") trialEnds else next), today, { d -> if (which == "trial") trialEnds = d.toString() else next = d.toString(); picking = null }) { picking = null }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PlannedDatePicker(current: LocalDate, today: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    fun utc(d: LocalDate) = d.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
    val state = androidx.compose.material3.rememberDatePickerState(initialSelectedDateMillis = utc(current), yearRange = (today.year - 1)..(today.year + 3))
    androidx.compose.material3.DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { state.selectedDateMillis?.let { onPick(java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneOffset.UTC).toLocalDate()) } ?: onDismiss() },
                modifier = Modifier.testTag("planned_date_ok")) { Text(tr("OK")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    ) { androidx.compose.material3.DatePicker(state = state) }
}

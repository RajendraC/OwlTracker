package com.owl.tracker.ui.screens

import com.owl.tracker.i18n.tr
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.owl.tracker.core.Cat
import com.owl.tracker.core.Money
import com.owl.tracker.core.TrendKind
import com.owl.tracker.core.Trends
import com.owl.tracker.data.Category
import com.owl.tracker.data.Schema
import com.owl.tracker.ui.AppViewModel
import com.owl.tracker.ui.MonthHistory
import com.owl.tracker.ui.components.CategoryTile
import com.owl.tracker.ui.components.FitText
import com.owl.tracker.ui.components.Gap
import com.owl.tracker.ui.components.InfoNote
import com.owl.tracker.ui.components.Panel
import com.owl.tracker.ui.components.ScreenHeader
import com.owl.tracker.ui.components.SideOrStacked
import com.owl.tracker.ui.theme.Ic
import com.owl.tracker.ui.theme.LocalStatusColors

/*
 * Budget sliders (Round 11, design 2a): one row per category with its glossy tile, its name, the trend in words, an
 * amount you can type and a slider whose track shows the last six months as dots (older ones fainter, the latest
 * ringed and named). The month budget is the total of the rows; ₹0 means no budget for that category. Used by the
 * first-time setup and by Budgets → Adjust budgets.
 */

/** Paise per category, kept across rotation as "id=paise;id=paise". */
private val PaiseMapSaver = Saver<Map<String, Long>, String>(
    save = { m -> m.entries.joinToString(";") { "${it.key}=${it.value}" } },
    restore = { s -> s.split(';').filter { '=' in it }.associate { it.substringBefore('=') to (it.substringAfter('=').toLongOrNull() ?: 0L) } },
)

/** 1234567 → 12,34,567 as you type, with the cursor in the right place. */
private object IndianGrouping : VisualTransformation {
    fun group(digits: String): String {
        if (digits.length <= 3) return digits
        val head = digits.dropLast(3)
        val pairs = head.reversed().chunked(2).joinToString(",").reversed()
        return "$pairs,${digits.takeLast(3)}"
    }

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val out = group(raw)
        val o2t = IntArray(raw.length + 1)
        val t2o = IntArray(out.length + 1)
        var r = 0
        for (t in out.indices) {
            t2o[t] = r
            if (out[t] != ',') { o2t[r] = t; r++ }
        }
        o2t[raw.length] = out.length
        t2o[out.length] = raw.length
        return TransformedText(AnnotatedString(out), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = o2t[offset.coerceIn(0, raw.length)]
            override fun transformedToOriginal(offset: Int) = t2o[offset.coerceIn(0, out.length)]
        })
    }
}

/** One row: a category, its months, its usual month and (on Budgets) this month so far. */
class SliderCategory(val category: Category, val months: List<Long?>, val usual: Long, val now: Long?)

/** "↑ Rising · Aug ₹16.9k, Sep ₹17.5k, Oct ₹21.4k" and which way it went. */
fun trendWords(months: List<Long?>, labels: List<String>): Pair<String, TrendKind> {
    val kind = Trends.kind(months)
    val known = months.mapIndexedNotNull { i, v -> v?.let { labels.getOrElse(i) { "" } to it } }
    val last3 = known.takeLast(3).joinToString(", ") { (l, v) -> "$l ${Money.formatShort(v)}" }
    val text = when (kind) {
        TrendKind.RISING -> tr("↑ Rising · {0}", last3)
        TrendKind.FALLING -> tr("↓ Falling · {0}", last3)
        TrendKind.STEADY -> tr("→ Steady · about {0}", Money.formatShort(known.takeLast(3).map { it.second }.average().toLong()))
        TrendKind.UP_AND_DOWN -> tr("↕ Up and down · {0} to {1}", Money.formatShort(known.minOf { it.second }), Money.formatShort(known.maxOf { it.second }))
        TrendKind.TOO_EARLY -> known.lastOrNull()?.let { (l, v) -> tr("Only {0} so far · {1}", l, Money.formatShort(v)) } ?: tr("Nothing yet")
        TrendKind.NONE -> if (known.isEmpty()) tr("No months to go by yet") else tr("Nothing in the last {0} months", known.size)
    }
    return text to kind
}

@Composable
internal fun trendColor(kind: TrendKind): Color {
    val sc = LocalStatusColors.current
    return when (kind) {
        TrendKind.RISING -> sc.overFg
        TrendKind.FALLING -> sc.okFg
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

/**
 * The slider: a track filled in the category's colour up to the budget, the months as dots on it (older ones fainter,
 * the latest ringed and named above it), and a clay thumb. Moves in steps of ₹100.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MonthsSlider(
    id: String, name: String, paise: Long, maxPaise: Long, months: List<Long?>, latestLabel: String, color: Color, onChange: (Long) -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val ink = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.surface
    val trackBg = LocalStatusColors.current.track
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold, color = ink)
    val maxRupees = (maxPaise / 100).coerceAtLeast(100)
    Slider(
        value = (paise / 100).coerceIn(0, maxRupees).toFloat(),
        onValueChange = { v -> onChange(Math.round(v / 100f).toLong() * 100 * 100) },
        valueRange = 0f..maxRupees.toFloat(),
        // The thumb stops every ₹100, ₹5,00,000 included (and TalkBack's volume keys move it by ₹100); on a longer
        // slider (an amount typed past it) it slides freely, still in ₹100s
        steps = (maxRupees / 100 - 1).toInt().takeIf { it in 1..5000 } ?: 0,
        modifier = Modifier.fillMaxWidth().padding(top = if (months.any { (it ?: 0L) > 0 }) 18.dp else 0.dp).testTag("budget_slider_$id")
            .semantics { contentDescription = tr("{0} budget", name); stateDescription = Money.formatInr(paise) },
        thumb = {
            Box(Modifier.size(24.dp).shadow(3.dp, CircleShape).background(surface, CircleShape).border(3.dp, ink, CircleShape))
        },
        track = { st ->
            val range = st.valueRange.endInclusive - st.valueRange.start
            val fraction = if (range <= 0f) 0f else ((st.value - st.valueRange.start) / range).coerceIn(0f, 1f)
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                val h = 8.dp.toPx()
                val y = size.height / 2
                val r = CornerRadius(h / 2, h / 2)
                drawRoundRect(trackBg, Offset(0f, y - h / 2), Size(size.width, h), r)
                drawRoundRect(color, Offset(0f, y - h / 2), Size(size.width * fraction, h), r)
                // Nothing spent in any month: no dots to show
                if (months.none { (it ?: 0L) > 0 }) return@Canvas
                val last = months.indexOfLast { it != null }
                months.forEachIndexed { i, m ->
                    if (m == null) return@forEachIndexed
                    val x = size.width * (m.toFloat() / maxPaise).coerceIn(0f, 1f)
                    if (i == last) {
                        drawCircle(surface, 6.dp.toPx(), Offset(x, y))
                        drawCircle(ink, 6.dp.toPx(), Offset(x, y), style = Stroke(2.5.dp.toPx()))
                        val t = measurer.measure(latestLabel, labelStyle)
                        // Above the thumb, which often sits on the latest month
                        drawText(t, topLeft = Offset((x - t.size.width / 2f).coerceIn(0f, size.width - t.size.width), y - 13.dp.toPx() - t.size.height))
                    } else {
                        drawCircle(ink.copy(alpha = 0.18f + i * 0.12f), 4.5.dp.toPx(), Offset(x, y))
                        drawCircle(surface, 4.5.dp.toPx(), Offset(x, y), style = Stroke(1.2.dp.toPx()))
                    }
                }
            }
        },
    )
}

/** The amount as a box you can type in: the number keypad, any amount up to ₹99,99,99,999; empty is ₹0. */
@Composable
internal fun AmountBox(id: String, name: String, paise: Long, tag: String = "budget_amount_$id", onTyped: (Long) -> Unit) {
    var text by remember(paise) { mutableStateOf(if (paise > 0) (paise / 100).toString() else "") }
    val focus = remember { MutableInteractionSource() }
    val focused by focus.collectIsFocusedAsState()
    val style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.End)
    BasicTextField(
        value = text,
        onValueChange = { v ->
            val d = v.filter { it.isDigit() }.trimStart('0').take(9)
            text = d
            onTyped((d.toLongOrNull() ?: 0L) * 100)
        },
        singleLine = true,
        textStyle = style,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        visualTransformation = IndianGrouping,
        interactionSource = focus,
        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
        modifier = Modifier.testTag(tag).semantics { contentDescription = tr("{0} budget in rupees", name) },
        decorationBox = { inner ->
            Row(
                Modifier.widthIn(min = 100.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface)
                    .border(if (focused) 2.5.dp else 1.5.dp, if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("₹", style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
                Spacer(Modifier.size(4.dp))
                // As wide as the amount with its commas: measured without them, a lakh scrolled out of sight with big text
                val wide = com.owl.tracker.ui.components.rememberTextWidth(IndianGrouping.group(text.ifEmpty { "0" }), style)
                Box(Modifier.weight(1f).widthIn(min = wide + 2.dp), contentAlignment = Alignment.CenterEnd) {
                    if (text.isEmpty()) Text("0", style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)))
                    inner()
                }
            }
        },
    )
}

@Composable
private fun SliderRow(r: SliderCategory, labels: List<String>, paise: Long, maxPaise: Long, onValue: (Long, Boolean) -> Unit) {
    val c = r.category
    val sc = LocalStatusColors.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val (trend, kind) = trendWords(r.months, labels)
    val known = Trends.known(r.months).size
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp).testTag("slider_row_${c.id}"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CategoryTile(c, 40.dp)
            // The amount beside the name when there's room, else under it (big text)
            SideOrStacked(
                Modifier.weight(1f), stackedGap = 6.dp,
                start = {
                    Column {
                        Text(c.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold))
                        Text(trend, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = trendColor(kind))
                    }
                },
                end = { AmountBox(c.id, c.name, paise) { onValue(it, true) } },
            )
        }
        Column(Modifier.padding(start = 52.dp)) {
            MonthsSlider(c.id, c.name, paise, maxPaise, r.months, labels.getOrElse(r.months.indexOfLast { it != null }) { "" }, Color(c.color)) { onValue(it, false) }
            // On Budgets: this month so far against the amount being set
            r.now?.let { now ->
                val over = now - paise
                val line = when {
                    paise <= 0 -> tr("This month: {0} spent", Money.formatInr(now))
                    over > 0 -> tr("This month: {0} spent · {1} over", Money.formatInr(now), Money.formatInr(over))
                    else -> tr("This month: {0} spent · {1} left", Money.formatInr(now), Money.formatInr(-over))
                }
                Text(line, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = if (paise > 0 && over > 0) sc.overFg else muted)
            }
            if (known > 0) {
                val ok = Trends.enoughIn(r.months, paise)
                val (text, col) = when {
                    paise <= 0 -> tr("No budget for this category") to muted
                    ok * 10 >= known * 8 -> tr("Enough in {0} of the last {1} months", ok, known) to sc.okFg
                    ok * 2 >= known -> tr("Enough in {0} of the last {1} months", ok, known) to sc.warnFg
                    else -> tr("Enough in {0} of the last {1} months", ok, known) to sc.overFg
                }
                Text(text, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = col, modifier = Modifier.testTag("enough_${c.id}"))
            }
        }
    }
}

/** The total that moves with the sliders, the share of each category, and money in against it. */
@Composable
private fun SliderSummary(rows: List<SliderCategory>, values: Map<String, Long>, moneyIn: Long, now: Long?, daysLeft: Int?, before: Long?) {
    val sc = LocalStatusColors.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val total = values.values.filter { it > 0 }.sum()
    Panel(Modifier.testTag("slider_summary")) {
        SideOrStacked(
            Modifier.fillMaxWidth(),
            start = {
                Column {
                    Text(tr("Monthly budget"), style = MaterialTheme.typography.labelLarge, color = muted)
                    FitText(Money.formatInr(total), style = MaterialTheme.typography.headlineMedium, minScale = 0.7f, modifier = Modifier.testTag("slider_total"))
                }
            },
            end = {
                when {
                    now != null -> Column(horizontalAlignment = Alignment.End) {
                        Text(tr("Spent so far"), style = MaterialTheme.typography.labelLarge, color = muted)
                        Text(Money.formatInr(now), style = MaterialTheme.typography.titleMedium, color = if (now > total) sc.overFg else MaterialTheme.colorScheme.onSurface)
                    }
                    moneyIn > 0 -> Column(horizontalAlignment = Alignment.End) {
                        val left = moneyIn - total
                        Text(if (left >= 0) tr("Left to save") else tr("More than comes in"), style = MaterialTheme.typography.labelLarge, color = muted)
                        Text(Money.formatInr(kotlin.math.abs(left)), style = MaterialTheme.typography.titleMedium, color = if (left >= 0) sc.okFg else sc.overFg)
                    }
                    else -> Unit
                }
            },
        )
        Gap(10.dp)
        // Each category's share of the budget, in its colour
        Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).background(sc.track)) {
            if (total > 0) rows.forEach { r ->
                val v = values[r.category.id] ?: 0L
                if (v > 0) Box(Modifier.weight(v.toFloat()).height(12.dp).background(Color(r.category.color)))
            }
        }
        Gap(8.dp)
        when {
            now != null && daysLeft != null && daysLeft > 0 -> {
                val left = total - now
                Text(
                    if (left >= 0) tr("{0} a day is safe for the next {1} days", Money.formatInr(left / daysLeft), daysLeft) else tr("{0} over this budget with {1} days left", Money.formatInr(-left), daysLeft),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = if (left >= 0) sc.okFg else sc.overFg,
                )
            }
            moneyIn > 0 -> Text(tr("Money in, usual month: {0}", Money.formatInr(moneyIn)), style = MaterialTheme.typography.bodySmall, color = muted)
            else -> Unit
        }
        if (before != null && before > 0 && before != total) {
            Gap(4.dp)
            Text(tr("Your monthly budget now: {0}. Saving makes it the total of these.", Money.formatInr(before)), style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
}

/** The categories to show: groups and expense categories on their own, by their starting amount; those with nothing at all wait behind "More". */
private fun sliderRows(h: MonthHistory, cats: List<Category>, start: Map<String, Long>, withNow: Boolean): Pair<List<SliderCategory>, List<SliderCategory>> {
    // Budgets are per group (and per category on its own)
    val all = cats.filter { it.countsAsSpend && !it.archived && it.parent == null && it.id != Cat.TRANSFERS }
        .map { SliderCategory(it, h.of(it.id), h.usual(it.id), if (withNow) h.now[it.id] ?: 0L else null) }
        .sortedByDescending { start[it.category.id] ?: 0L }
    return all.partition { (start[it.category.id] ?: 0L) > 0 || Trends.known(it.months).any { m -> m > 0 } }
}

/** The list both screens share: summary, rows, then "More categories". Returns nothing; [values] and [maxes] are the state. */
@Composable
private fun SliderList(
    h: MonthHistory, shown: List<SliderCategory>, more: List<SliderCategory>, values: Map<String, Long>, maxes: Map<String, Long>,
    onValue: (String, Long, Boolean) -> Unit, now: Long?, daysLeft: Int?, before: Long?, note: String, modifier: Modifier,
    header: (@Composable () -> Unit)? = null,
) {
    var showMore by rememberSaveable { mutableStateOf(false) }
    LazyColumn(modifier.testTag("slider_list"), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (header != null) item(key = "header") { header() }
        item(key = "summary") { SliderSummary(shown + more, values, h.usualMoneyIn, now, daysLeft, before) }
        item(key = "note") {
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp))
        }
        items(shown, key = { it.category.id }) { r ->
            SliderRow(r, h.labels, values[r.category.id] ?: 0L, maxes[r.category.id] ?: Trends.sliderMax(r.usual)) { v, typed -> onValue(r.category.id, v, typed) }
        }
        if (more.isNotEmpty()) {
            item(key = "more") {
                TextButton(onClick = { showMore = !showMore }, modifier = Modifier.testTag("more_categories")) {
                    Text(if (showMore) tr("Fewer categories") else tr("More categories ({0})", more.size))
                }
            }
            if (showMore) items(more, key = { it.category.id }) { r ->
                SliderRow(r, h.labels, values[r.category.id] ?: 0L, maxes[r.category.id] ?: Trends.sliderMax(r.usual)) { v, typed -> onValue(r.category.id, v, typed) }
            }
        }
    }
}

private fun note(h: MonthHistory): String =
    tr("Dots: what you spent {0} to {1}, older ones fainter. ", h.labels.getOrElse(h.firstKnown) { "" }, h.labels.lastOrNull() ?: "") +
        tr("Drag, or type any amount. ₹0 means no budget.")

/**
 * First-time setup with the sliders, once the SMS history has at least one month: every category starts at its usual
 * month. "Just one monthly total" goes back to the single amount.
 */
@Composable
fun BudgetSlidersSetup(vm: AppViewModel, h: MonthHistory, onOneTotal: () -> Unit) {
    val cats by vm.categories.collectAsStateWithLifecycle()
    var values by rememberSaveable(stateSaver = PaiseMapSaver) { mutableStateOf(emptyMap<String, Long>()) }
    var maxes by rememberSaveable(stateSaver = PaiseMapSaver) { mutableStateOf(emptyMap<String, Long>()) }
    val start = remember(h, cats) { cats.associate { it.id to h.usual(it.id) } }
    LaunchedEffect(start) { if (values.isEmpty()) values = start.filterValues { it > 0 } }
    val (shown, more) = remember(h, cats, start) { sliderRows(h, cats, start, withNow = false) }
    val total = values.values.filter { it > 0 }.sum()
    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 24.dp, bottom = 8.dp)) {
            Text(tr("Set your budgets"), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
            Text(
                tr("From your last {0} {1} of SMS. Change any of them later in Budgets.", h.knownCount, if (h.knownCount == 1) tr("month") else tr("months")),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SliderList(
            h, shown, more, values, maxes,
            onValue = { id, v, typed ->
                values = values + (id to v)
                val usual = (shown + more).firstOrNull { it.category.id == id }?.usual ?: 0L
                if (typed && v > (maxes[id] ?: Trends.sliderMax(usual))) maxes = maxes + (id to Trends.sliderMax(usual, v))
            },
            now = null, daysLeft = null, before = null, note = note(h), modifier = Modifier.weight(1f),
            header = { KidsQuestion(vm) },
        )
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Button(
                onClick = { vm.finishOnboardingWithBudgets((shown + more).associate { it.category.id to (values[it.category.id] ?: 0L) }) },
                enabled = total > 0,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("save_budgets"),
            ) { FitText(tr("Save budgets · {0} a month", Money.formatInr(total)), minScale = 0.8f, maxLines = 2, textAlign = TextAlign.Center) }
            TextButton(onClick = onOneTotal, modifier = Modifier.fillMaxWidth().testTag("one_total")) { Text(tr("Just one monthly total instead")) }
        }
    }
}

/** Budgets → Adjust budgets: the same sliders, starting from the budgets set (or the usual month), with this month so far. */
@Composable
fun AdjustBudgetsScreen(vm: AppViewModel) {
    val hist by vm.monthHistory.collectAsStateWithLifecycle()
    val h = hist
    val days = h?.current?.let { it.days - it.dayNumber(vm.today()) }
    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenHeader(
            tr("Adjust budgets"),
            h?.let { tr("{0} · {1} {2} left", MonthHistory.label(it.current), days, if (days == 1) tr("day") else tr("days")) },
            onBack = { vm.back() },
        )
        if (h == null) {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            AdjustBudgetsBody(vm, h, days)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.AdjustBudgetsBody(vm: AppViewModel, h: MonthHistory, days: Int?) {
    val cats by vm.categories.collectAsStateWithLifecycle()
    val budgets by vm.budgets.collectAsStateWithLifecycle()
    run {
        // (one block, so the state below lives and dies with this body)
        var values by rememberSaveable(stateSaver = PaiseMapSaver) { mutableStateOf(emptyMap<String, Long>()) }
        var maxes by rememberSaveable(stateSaver = PaiseMapSaver) { mutableStateOf(emptyMap<String, Long>()) }
        val start = remember(h, cats, budgets) { cats.associate { it.id to (budgets[it.id] ?: h.usual(it.id)) } }
        LaunchedEffect(start) {
            if (values.isEmpty()) {
                values = start.filterValues { it > 0 }
                maxes = cats.associate { it.id to Trends.sliderMax(maxOf(h.usual(it.id), h.now[it.id] ?: 0L), start[it.id] ?: 0L) }
            }
        }
        val (shown, more) = remember(h, cats, start) { sliderRows(h, cats, start, withNow = true) }
        val total = values.values.filter { it > 0 }.sum()
        SliderList(
            h, shown, more, values, maxes,
            onValue = { id, v, typed ->
                values = values + (id to v)
                val cap = maxes[id] ?: 0L
                if (typed && v > cap) maxes = maxes + (id to Trends.sliderMax((shown + more).firstOrNull { it.category.id == id }?.usual ?: 0L, v))
            },
            now = h.now.values.sum(), daysLeft = days, before = budgets[Schema.OVERALL], note = note(h), modifier = Modifier.weight(1f),
        )
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Button(
                onClick = { vm.saveBudgets((shown + more).associate { it.category.id to (values[it.category.id] ?: 0L) }) },
                enabled = total > 0,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("save_budgets"),
            ) { FitText(tr("Save · {0} a month", Money.formatInr(total)), minScale = 0.8f, maxLines = 2, textAlign = TextAlign.Center) }
        }
    }
}

/** Shown when there's no month to go by yet: a note under the single amount. */
@Composable
fun SlidersComingNote() {
    InfoNote(tr("A budget for each category? In Budgets, tap any category to set one with a slider."), Ic.info)
}

/**
 * Budgets → a category (with a budget or not): its budget with the same slider as setup (₹100 steps, the months as
 * dots when there are any) and a box to type any amount, this month so far and how often the amount would have been
 * enough. Works right after the first import too: with no past month the slider has no dots.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CategoryBudgetSheet(vm: AppViewModel, key: String) {
    val hist by vm.monthHistory.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val budgets by vm.budgets.collectAsStateWithLifecycle()
    val d by vm.dashboard.collectAsStateWithLifecycle()
    val c = cats.firstOrNull { it.id == key } ?: return
    val h = hist
    val sc = LocalStatusColors.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val months = h?.of(key) ?: emptyList()
    val labels = h?.labels ?: emptyList()
    val usual = h?.usual(key) ?: 0L
    val now = if (h != null) h.now[key] ?: 0L else d?.byCategory?.firstOrNull { it.category.id == key }?.paise ?: 0L
    val current = budgets[key]
    // Until the user moves it: the budget set, else the usual month, else this month so far rounded up to ₹100
    val start = current ?: usual.takeIf { it > 0 } ?: ((now + 99_99) / 100_00 * 100_00)
    var picked by rememberSaveable(key) { mutableStateOf<Long?>(null) }
    var stretched by rememberSaveable(key) { mutableStateOf(0L) }
    val value = picked ?: start
    val base = Trends.sliderMax(maxOf(usual, now, current ?: 0L), value)
    val cap = maxOf(base, stretched)
    val lastIdx = months.indexOfLast { it != null }
    val known = Trends.known(months).size
    val (trend, kind) = when {
        known > 0 -> trendWords(months, labels)
        now > 0 -> tr("This month so far: {0}", Money.formatInr(now)) to TrendKind.TOO_EARLY
        else -> tr("Nothing spent on it yet") to TrendKind.NONE
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CategoryTile(c, 48.dp)
        Column(Modifier.weight(1f)) {
            Text(c.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(trend, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = trendColor(kind))
        }
    }
    SideOrStacked(
        Modifier.fillMaxWidth(), stackedGap = 6.dp,
        start = { Text(tr("Budget a month"), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold)) },
        end = {
            AmountBox(key, c.name, value) { v ->
                picked = v
                if (v > cap) stretched = Trends.sliderMax(maxOf(usual, now), v)
            }
        },
    )
    Column {
        MonthsSlider(key, c.name, value, cap, months, labels.getOrElse(lastIdx) { "" }, Color(c.color)) { picked = it }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("₹0", style = MaterialTheme.typography.labelSmall, color = muted)
            Text(Money.formatInr(cap), style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.testTag("budget_slider_end"))
        }
    }
    // This month against the amount being set, and the months behind it
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val over = now - value
        Text(
            when {
                value <= 0 -> tr("This month: {0} spent, no budget", Money.formatInr(now))
                over > 0 -> tr("This month: {0} spent · {1} over", Money.formatInr(now), Money.formatInr(over))
                else -> tr("This month: {0} spent · {1} left", Money.formatInr(now), Money.formatInr(-over))
            },
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            color = if (value > 0 && over > 0) sc.overFg else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag("budget_sheet_now"),
        )
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(sc.track)) {
            val f = if (value > 0) (now.toFloat() / value).coerceIn(0f, 1f) else if (now > 0) 1f else 0f
            Box(Modifier.fillMaxWidth(f.coerceAtLeast(0.001f)).height(6.dp).background(if (value > 0 && over > 0) sc.overFg else Color(c.color)))
        }
        if (known > 0) {
            val ok = Trends.enoughIn(months, value)
            Text(
                if (value <= 0) tr("No budget for {0}", c.name) else tr("Enough in {0} of the last {1} {2}", ok, known, if (known == 1) tr("month") else tr("months")),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                color = when {
                    value <= 0 -> muted
                    ok * 10 >= known * 8 -> sc.okFg
                    ok * 2 >= known -> sc.warnFg
                    else -> sc.overFg
                },
                modifier = Modifier.testTag("budget_sheet_enough"),
            )
        }
    }
    // One tap to a figure that means something
    val quick = buildList {
        if (usual > 0) add(Triple("usual", tr("Usual · {0}", Money.formatShort(usual)), usual))
        months.getOrNull(lastIdx)?.takeIf { it > 0 && it != usual }?.let { add(Triple("last", "${labels.getOrElse(lastIdx) { "" }} · ${Money.formatShort(it)}", it)) }
        current?.takeIf { it != usual }?.let { add(Triple("now", tr("As now · {0}", Money.formatShort(it)), it)) }
    }
    if (quick.isNotEmpty()) {
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            quick.forEach { (tag, label, v) ->
                androidx.compose.material3.FilterChip(
                    selected = value == v, onClick = { picked = v; stretched = 0L }, label = { Text(label) },
                    modifier = Modifier.testTag("budget_quick_$tag"),
                )
            }
        }
    }
    Text(
        tr("Drag in steps of ₹100, or tap the amount and type any figure.") +
            (if (known > 0) tr(" The dots are {0} to {1}, older ones fainter.", labels.getOrElse(h?.firstKnown ?: 0) { "" }, labels.getOrElse(lastIdx) { "" }) else ""),
        style = MaterialTheme.typography.bodySmall, color = muted,
    )
    // Full width, one under the other: side by side, big text cut "Remove" short
    Button(
        onClick = { vm.saveBudget(key, value) }, enabled = value > 0,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("save_budget_sheet"),
    ) { FitText(tr("Save · {0} a month", Money.formatInr(value)), minScale = 0.8f, maxLines = 2, textAlign = TextAlign.Center) }
    if (current != null) {
        TextButton(onClick = { vm.saveBudget(key, null) }, modifier = Modifier.fillMaxWidth().testTag("remove_budget")) {
            Text(tr("Remove this budget"), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        }
    }
}

/**
 * The month's whole budget on a slider: the same ₹100 steps, the month totals as dots, up to ₹5,00,000 (or twice the
 * usual month if that's more), stretched for any amount typed (up to ₹99 crore). Then this month so far and how often the
 * amount would have been enough.
 */
@Composable
internal fun MonthBudgetPicker(h: MonthHistory?, spent: Long, value: Long, boxTag: String, onValue: (Long) -> Unit) {
    val sc = LocalStatusColors.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var stretched by rememberSaveable { mutableStateOf(0L) }
    val months = h?.totals ?: emptyList()
    val labels = h?.labels ?: emptyList()
    val usual = Trends.usualMonth(months)
    val cap = maxOf(Trends.monthSliderMax(maxOf(usual, spent), value), stretched)
    val lastIdx = months.indexOfLast { it != null }
    val known = Trends.known(months).size
    SideOrStacked(
        Modifier.fillMaxWidth(), stackedGap = 6.dp,
        start = { Text(tr("Budget a month"), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold)) },
        end = {
            AmountBox("month", tr("Monthly"), value, tag = boxTag) { v ->
                onValue(v)
                if (v > cap) stretched = Trends.monthSliderMax(maxOf(usual, spent), v)
            }
        },
    )
    Column {
        MonthsSlider("month", tr("Monthly"), value, cap, months, labels.getOrElse(lastIdx) { "" }, MaterialTheme.colorScheme.primary) { onValue(it) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("₹0", style = MaterialTheme.typography.labelSmall, color = muted)
            Text(Money.formatInr(cap), style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.testTag("month_slider_end"))
        }
    }
    if (spent > 0 || known > 0) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val left = value - spent
            Text(
                when {
                    value <= 0 -> tr("This month: {0} spent", Money.formatInr(spent))
                    left < 0 -> tr("This month: {0} spent · {1} over", Money.formatInr(spent), Money.formatInr(-left))
                    else -> tr("This month: {0} spent · {1} left", Money.formatInr(spent), Money.formatInr(left))
                },
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = if (value > 0 && left < 0) sc.overFg else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("month_sheet_now"),
            )
            if (known > 0 && value > 0) {
                val ok = Trends.enoughIn(months, value)
                Text(
                    tr("Enough in {0} of the last {1} {2}", ok, known, if (known == 1) tr("month") else tr("months")),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                    color = when { ok * 10 >= known * 8 -> sc.okFg; ok * 2 >= known -> sc.warnFg; else -> sc.overFg },
                    modifier = Modifier.testTag("month_sheet_enough"),
                )
            }
        }
    }
}

/** Budgets → the month's Edit (and Home's pencil): the month's budget on its slider, with one-tap amounts. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MonthBudgetSheet(vm: AppViewModel) {
    val hist by vm.monthHistory.collectAsStateWithLifecycle()
    val budgets by vm.budgets.collectAsStateWithLifecycle()
    val d by vm.dashboard.collectAsStateWithLifecycle()
    val h = hist
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val sc = LocalStatusColors.current
    val current = budgets[Schema.OVERALL]
    val spent = d?.spent ?: h?.now?.values?.sum() ?: 0L
    val months = h?.totals ?: emptyList()
    val usual = Trends.usualMonth(months)
    // Until moved: the budget set, else the usual month rounded up to ₹1,000, else ₹75,000
    val start = current ?: usual.takeIf { it > 0 }?.let { (it + 999_99) / 1_000_00 * 1_000_00 } ?: 75_000_00L
    var picked by rememberSaveable { mutableStateOf<Long?>(null) }
    val value = picked ?: start
    val lastIdx = months.indexOfLast { it != null }
    val labels = h?.labels ?: emptyList()

    Column {
        Text(tr("Monthly budget"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        if (Trends.known(months).isNotEmpty()) {
            val (trend, kind) = trendWords(months, labels)
            Text(trend, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = trendColor(kind))
        } else {
            Text(tr("All your spending in a budget month"), style = MaterialTheme.typography.bodyMedium, color = muted)
        }
    }
    MonthBudgetPicker(h, spent, value, "budget_amount") { picked = it }
    val quick = buildList {
        if (usual > 0) add(Triple("usual", tr("Usual · {0}", Money.formatShort(usual)), usual))
        months.getOrNull(lastIdx)?.takeIf { it > 0 && it != usual }?.let { add(Triple("last", "${labels.getOrElse(lastIdx) { "" }} · ${Money.formatShort(it)}", it)) }
        h?.usualMoneyIn?.takeIf { it > 0 }?.let { add(Triple("in", tr("Money in · {0}", Money.formatShort(it)), it)) }
        current?.takeIf { it != usual }?.let { add(Triple("now", tr("As now · {0}", Money.formatShort(it)), it)) }
    }
    if (quick.isNotEmpty()) {
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            quick.forEach { (tag, label, v) ->
                androidx.compose.material3.FilterChip(selected = value == v, onClick = { picked = v }, label = { Text(label) }, modifier = Modifier.testTag("month_quick_$tag"))
            }
        }
    }
    // Against the categories' own budgets
    val categories = budgets.filterKeys { it != Schema.OVERALL && it != Schema.INVEST_GOAL }.values.sum()
    if (categories > 0) {
        Text(
            if (categories > value) tr("Your category budgets add up to {0}, more than this.", Money.formatInr(categories))
            else tr("Your category budgets add up to {0} of it.", Money.formatInr(categories)),
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
            color = if (categories > value) sc.warnFg else muted,
        )
    }
    Text(tr("Drag in steps of ₹100, or tap the amount and type any figure. Repeats every month until you change it."), style = MaterialTheme.typography.bodySmall, color = muted)
    Button(
        onClick = { vm.saveBudget(Schema.OVERALL, value) }, enabled = value > 0,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("save_budget_sheet"),
    ) { FitText(tr("Save · {0} a month", Money.formatInr(value)), minScale = 0.8f, maxLines = 2, textAlign = TextAlign.Center) }
    TextButton(onClick = { vm.openAdjustBudgets() }, modifier = Modifier.fillMaxWidth().testTag("open_adjust")) {
        Text(tr("Set it category by category, with sliders"), textAlign = TextAlign.Center)
    }
}

/**
 * 2.3: the month's invest goal, kept apart from the spending budget: an amount to put into investments each month.
 * It fills the purple ring on Home; the amount itself is never shown there.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun InvestGoalSheet(vm: AppViewModel) {
    val budgets by vm.budgets.collectAsStateWithLifecycle()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val current = budgets[Schema.INVEST_GOAL]
    var text by rememberSaveable { mutableStateOf(current?.let { (it / 100).toString() } ?: "") }
    val value = text.filter { it.isDigit() }.take(9).toLongOrNull()?.times(100) ?: 0L
    Column {
        Text(tr("Monthly invest goal"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Text(tr("What you'd like to put into investments each month. Kept apart from your spending budget."), style = MaterialTheme.typography.bodyMedium, color = muted)
    }
    androidx.compose.material3.OutlinedTextField(
        value = text, onValueChange = { v -> text = v.filter { it.isDigit() }.take(9) },
        prefix = { Text("₹") }, singleLine = true, label = { Text(tr("Amount a month")) },
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
        modifier = Modifier.fillMaxWidth().testTag("invest_goal_amount"),
    )
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(5_000L, 10_000L, 25_000L, 50_000L).forEach { r ->
            androidx.compose.material3.FilterChip(selected = value == r * 100, onClick = { text = r.toString() },
                label = { Text(Money.formatShort(r * 100)) }, modifier = Modifier.testTag("invest_quick_$r"))
        }
    }
    Text(tr("On Home it shows only as a ring and a percentage; tap the eye to see the amount for a few seconds."), style = MaterialTheme.typography.bodySmall, color = muted)
    Button(
        onClick = { vm.saveBudget(Schema.INVEST_GOAL, value) }, enabled = value > 0,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("save_invest_goal"),
    ) { FitText(tr("Save · {0} a month", Money.formatInr(value)), minScale = 0.8f, maxLines = 2, textAlign = TextAlign.Center) }
    if (current != null) TextButton(onClick = { vm.saveBudget(Schema.INVEST_GOAL, null) }, modifier = Modifier.fillMaxWidth().testTag("remove_invest_goal")) {
        Text(tr("Remove the invest goal"))
    }
}

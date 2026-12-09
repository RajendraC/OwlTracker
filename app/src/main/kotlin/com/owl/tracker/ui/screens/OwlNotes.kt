package com.owl.tracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.owl.tracker.core.Money
import com.owl.tracker.data.Goal
import com.owl.tracker.i18n.tr
import com.owl.tracker.ui.AppViewModel
import com.owl.tracker.ui.DueItem
import com.owl.tracker.ui.Screen
import com.owl.tracker.ui.components.OwlMark
import com.owl.tracker.ui.theme.ClaySurface
import com.owl.tracker.ui.theme.Ic
import java.time.LocalDate

/** One page of the owl's notes: its key (for the pager) and how to draw it. */
class OwlNote(val key: String, val draw: @Composable (Modifier) -> Unit)

/**
 * 1.9.55 (the tidy Home the user chose, 4 Dec): the small things on Home in one card you swipe through, the most
 * urgent first: a bill due today or tomorrow, a goal behind for the month, the salary and leftover offers, the
 * reminders, a no-spend day, what's changing. Every page stays laid out, so a note is never more than a swipe away.
 */
@Composable
fun OwlNotes(notes: List<OwlNote>, modifier: Modifier = Modifier) {
    if (notes.isEmpty()) return
    // A row that scrolls sideways and settles on a note: every note stays laid out (no lazy pages), and the row is as
    // tall as its tallest note, so a note that opens up (what's changing) is never cut off
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().testTag("owl_notes")) {
        val gap = 10.dp
        val page = maxWidth - 32.dp
        val scroll = androidx.compose.foundation.rememberScrollState()
        val density = androidx.compose.ui.platform.LocalDensity.current
        val step = with(density) { (page + gap).toPx() }.coerceAtLeast(1f)
        val at = ((scroll.value + step / 2) / step).toInt().coerceIn(0, notes.size - 1)
        // Let go of a swipe: it settles on a note (the next one with a quick flick). Only a finger's swipe snaps, so a
        // note scrolled to on purpose (TalkBack, tests) stays where it was brought
        // 2.5 fix (the user, 5 Dec: the first note snapped back on every swipe): the notes arrive one by one as Home
        // loads, so the fling reads the current count, not the one there was when it was first made (often just one)
        val count = androidx.compose.runtime.rememberUpdatedState(notes.size)
        val fling = androidx.compose.runtime.remember(scroll, step) {
            object : androidx.compose.foundation.gestures.FlingBehavior {
                override suspend fun androidx.compose.foundation.gestures.ScrollScope.performFling(initialVelocity: Float): Float {
                    val here = scroll.value / step
                    val page = when {
                        initialVelocity > 600f -> kotlin.math.floor(here) + 1
                        initialVelocity < -600f -> kotlin.math.ceil(here) - 1
                        else -> Math.round(here).toFloat()
                    }.coerceIn(0f, (count.value - 1).toFloat())
                    val delta = (page * step).coerceAtMost(scroll.maxValue.toFloat()) - scroll.value
                    var done = 0f
                    // Count only what was scrolled: a spring that overshoots the end is held there, so on its way back it lands on
                    // the note, not short of it (2.13: the last note sat a few dp off)
                    androidx.compose.animation.core.animate(0f, delta, initialVelocity) { v, _ -> done += scrollBy(v - done) }
                    return 0f
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Owl's notes"), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f).semantics { heading() })
                if (notes.size > 1) {
                    Text(tr("{0} of {1}", at + 1, notes.size), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp).testTag("owl_notes_count"))
                    repeat(notes.size) { i ->
                        val on = i == at
                        Box(Modifier.padding(horizontal = 2.dp).size(width = if (on) 14.dp else 6.dp, height = 6.dp)
                            .clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
                    }
                }
            }
            // 2.13 (the user, 9 Dec: a gap between a short note and the calendar): the row is as tall as the note you're
            // on, easing between two notes' heights as you swipe, so what's under it follows. Each note is measured at
            // its own height; until all are, the row is as tall as its tallest.
            val heights = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateMapOf<String, Int>() }
            val shadow = with(density) { 14.dp.toPx() }
            val fit: Int? = run {
                // At the end of the row it's the last note, even when the row can't scroll a whole step there
                val pos = if (scroll.maxValue in 1..scroll.value) (notes.size - 1).toFloat() else (scroll.value / step).coerceIn(0f, (notes.size - 1).toFloat())
                val i = kotlin.math.floor(pos).toInt()
                val a = heights[notes[i].key] ?: return@run null
                val b = heights[notes.getOrNull(i + 1)?.key ?: notes[i].key] ?: return@run null
                (a + (b - a) * (pos - i)).toInt()
            }
            Row(
                Modifier.fillMaxWidth()
                    .then(if (fit != null) Modifier.layout { m, c ->
                        val p = m.measure(c)
                        val h = fit + shadow.toInt()
                        layout(p.width, h) { p.placeRelative(0, 0) }
                    }.clipToBounds() else Modifier)
                    .horizontalScroll(scroll, flingBehavior = fling).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.Top,
            ) {
                notes.forEach { n ->
                    androidx.compose.runtime.key(n.key) {
                        Box(Modifier.width(page).onSizeChanged { heights[n.key] = it.height }) { n.draw(Modifier.fillMaxWidth()) }
                    }
                }
            }
        }
    }
}

/** A note's card: the owl, a small title, the big line, a line under it, and its buttons. */
@Composable
internal fun NoteCard(tag: String, title: String, big: String, sub: String?, tint: Color, modifier: Modifier, actions: @Composable () -> Unit) {
    ClaySurface(RoundedCornerShape(28.dp), modifier.fillMaxWidth().testTag(tag), elevation = 10.dp) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OwlMark(46.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), color = tint)
                Text(big, style = MaterialTheme.typography.titleMedium)
                if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                actions()
            }
        }
    }
}

/** A bill or plan due today or tomorrow (the list itself lives on the Bills tab). */
@Composable
fun BillDueNote(vm: AppViewModel, item: DueItem, today: LocalDate, modifier: Modifier = Modifier) {
    val title = if (item.date == today) tr("Due today") else tr("Due tomorrow")
    NoteCard("note_bill_${item.id}", title, "${item.name} · ${Money.formatInr(item.paise)}", tr("From your Bills"), Color(0xFFB26A00), modifier) {
        Text(tr("Open Bills"), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { vm.openBillsTab(0) }.padding(vertical = 6.dp).testTag("note_open_bills"))
    }
}

/** A goal behind this month: its share for the month, put in with one tap (1.9.55). */
@Composable
fun GoalBehindNote(vm: AppViewModel, g: Goal, still: Long, modifier: Modifier = Modifier) {
    NoteCard("note_goal_${g.id}", tr("Goal · behind this month"), tr("{0} needs {1}", g.name, Money.formatInr(still)),
        g.by?.let { tr("To stay on track for {0}. It comes off this month's budget.", it.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", com.owl.tracker.i18n.I18n.locale))) },
        Color(0xFF2E7D5B), modifier) {
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.addToGoal(g.id, still) }, modifier = Modifier.testTag("note_goal_put_${g.id}")) { Text(tr("Put in {0}", Money.formatInr(still)), maxLines = 1) }
            OutlinedButton(onClick = { vm.openSheet(com.owl.tracker.ui.Sheet.GoalAdd(g.id)) }, modifier = Modifier.testTag("note_goal_other_${g.id}")) { Text(tr("Other"), maxLines = 1) }
        }
    }
}

/** Streak and good money moves side by side under the calendar (1.9.55, in place of two big cards). */
@Composable
fun HomeChips(vm: AppViewModel, st: com.owl.tracker.ui.Streak?, modifier: Modifier = Modifier) {
    val mm by vm.moneyMoves.collectAsStateWithLifecycle()
    val m = mm?.takeIf { it.any }
    if (st == null && m == null) return
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (st != null) Chip(
            "streak_card", tr("Streak"), if (st.info.days > 0) trnDays(st.info.days) else tr("Start a streak today"),
            tr("within today's share"), Color(0xFFFDECDE), Color(0xFF993C1D), Modifier.weight(1f), { com.owl.tracker.ui.components.FeatherFlame(30.dp, lively = st.info.days > 0) },
        ) { vm.go(Screen.STREAKS) }
        if (m != null) {
            val (big, sub) = when {
                // 2.3: no invested amount on Home
                m.investMonths > 1 -> tr("Investing {0} months in a row", m.investMonths) to null
                m.investedPaise > 0 -> tr("Invested this month") to null
                m.noSpendDays > 0 -> com.owl.tracker.i18n.trn(m.noSpendDays, "{0} no-spend day", "{0} no-spend days") to tr("this month")
                m.goal != null -> tr("Saving for {0}", m.goal.name) to tr("{0}% of the way there", (m.goal.fraction * 100).toInt())
                else -> tr("Investing {0} months in a row", m.investMonths) to null
            }
            Chip("money_moves", tr("Good money moves"), big, sub, Color(0xFFEAF3DE), Color(0xFF27500A), Modifier.weight(1f), { com.owl.tracker.ui.components.NestEgg(30.dp) }) { vm.go(Screen.STREAKS) }
        }
    }
}

private fun trnDays(n: Int) = com.owl.tracker.i18n.trn(n, "{0} day in a row", "{0} days in a row")

@Composable
private fun Chip(tag: String, title: String, big: String, sub: String?, bg: Color, ink: Color, modifier: Modifier, icon: @Composable () -> Unit, onOpen: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).background(bg).clickable(onClickLabel = tr("See your streaks and badges"), onClick = onOpen)
            .testTag(tag).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            icon()
            Text(title, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold), color = ink, modifier = Modifier.weight(1f))
            Icon(Ic.chevR, contentDescription = null, tint = ink, modifier = Modifier.size(14.dp))
        }
        Text(big, style = MaterialTheme.typography.titleSmall, modifier = if (tag == "streak_card") Modifier.testTag("streak_days") else Modifier)
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * 2.9: a bank payment the owl couldn't sort, on Home, for when the app picked it up itself (no notification then):
 * two likely categories, More… for the full picker, or keep it in Others. The next one shows once this is sorted.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SortNote(vm: AppViewModel, t: com.owl.tracker.data.Txn, picks: List<com.owl.tracker.data.Category>, count: Int, done: () -> Unit, modifier: Modifier = Modifier) {
    NoteCard("note_sort", if (count > 1) tr("{0} payments need a category", count) else tr("A payment needs a category"),
        "${t.merchantName} · ${Money.formatInr(t.amountPaise)}", tr("The owl couldn't tell where it goes. Pick one so it's counted right."), Color(0xFFB26A00), modifier) {
        androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            picks.forEachIndexed { i, c ->
                Button(onClick = { vm.sortInto(t.id, c.id, done) }, modifier = Modifier.testTag("note_sort_pick_$i")) { Text(c.name, maxLines = 1) }
            }
            OutlinedButton(onClick = { vm.openSheet(com.owl.tracker.ui.Sheet.QuickCheck(t.id)) }, modifier = Modifier.testTag("note_sort_more")) { Text(tr("More…"), maxLines = 1) }
        }
        Text(tr("Keep in Others"), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { vm.keepInOthers(t.id, done) }.padding(vertical = 6.dp).testTag("note_sort_keep"))
    }
}

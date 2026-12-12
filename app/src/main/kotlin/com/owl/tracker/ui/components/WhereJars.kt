package com.owl.tracker.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.owl.tracker.core.Money
import com.owl.tracker.core.TrendKind
import com.owl.tracker.data.Category
import com.owl.tracker.i18n.tr
import com.owl.tracker.i18n.trn
import com.owl.tracker.ui.JarState
import com.owl.tracker.ui.MonthHistory
import com.owl.tracker.ui.theme.LocalDarkTheme
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 2.18: one category for "Where it went" as jars and cards. [daily] is each day of the month's spending (index 0 = the
 * month's first day), [day] today's place in the month (1-based; the last day for a month gone by), [payees] the
 * biggest payees and what went to each, [say] and [mood] the owl's line and face, [trend] and [trendKind] the months
 * behind it ("↑ Rising · 90% more than in Oct") when there are any.
 */
data class JarCard(
    val id: String, val name: String, val color: Color, val paise: Long, val budget: Long?, val state: JarState,
    val daily: List<Long>, val day: Int, val startLabel: String, val endLabel: String,
    val payees: List<Pair<String, Long>>, val say: String, val mood: OwlMood,
    val trend: String? = null, val trendKind: TrendKind? = null,
    /** A group: what it's made of, biggest first ("Groceries ₹1.2k · Food Delivery ₹1.2k"). */
    val inside: String? = null,
    /**
     * 2.18: a week or a day instead of the month. [budget] is then the week's or day's share of the month's budget, or
     * for a [monthly] bill the whole month's. [daily] holds the week's 7 days ([dayLabels] under them), [past] the weeks
     * or days before and this one last ([pastLabels]), [usual] what a usual week or day says, [times] a day's payments.
     */
    val scope: com.owl.tracker.ui.JarScope = com.owl.tracker.ui.JarScope.MONTH,
    val monthly: Boolean = false,
    val dayLabels: List<String> = emptyList(),
    val past: List<Long?> = emptyList(),
    val pastLabels: List<String> = emptyList(),
    val usual: String? = null,
    val times: List<Triple<String, String, Long>> = emptyList(),
)

/** The calm colours (the user, 12 Dec: no bright, cartoonish jars): sage on track, sand ahead, muted red over. */
private object JarInk {
    fun fill(s: JarState, dark: Boolean) = when (s) {
        JarState.OVER -> if (dark) Color(0xFFD66858) else Color(0xFFC4513F)
        JarState.AHEAD -> if (dark) Color(0xFFCEA860) else Color(0xFFB8862F)
        JarState.ON_TRACK, JarState.INVESTED -> if (dark) Color(0xFF70A08C) else Color(0xFF5E8F7A)
        JarState.NO_BUDGET -> if (dark) Color(0xFF5E7C74) else Color(0xFF9DB3AA)
    }
    fun words(s: JarState, scope: com.owl.tracker.ui.JarScope = com.owl.tracker.ui.JarScope.MONTH) = when (s) {
        JarState.OVER -> tr("Over budget")
        JarState.AHEAD -> if (scope == com.owl.tracker.ui.JarScope.MONTH) tr("Ahead of the month") else tr("Ahead of the week")
        JarState.ON_TRACK -> tr("On track")
        JarState.NO_BUDGET -> tr("No budget")
        JarState.INVESTED -> tr("Invested")
    }
}

private fun arrowOf(k: TrendKind?) = when (k) {
    TrendKind.RISING -> "↑"; TrendKind.FALLING -> "↓"; TrendKind.UP_AND_DOWN -> "↕"; TrendKind.STEADY -> "→"; else -> ""
}

private const val MAX_JARS = 6

/**
 * 2.18 (the user's pick, 12 Dec): "Where it went" for the month. A row of jars, each filling as its category spends (a
 * dotted line marks today, a thin red cap a jar that's over, an arrow its trend), with the owl standing on the picked
 * jar and saying one line about it in the bubble above. Under them a card a category, swiped sideways: its amount, its
 * last 6 months, how the month built up against its budget, and its biggest payees. A tap on a jar brings its card and
 * the owl hops across; a tap on the picked jar, or on a card, opens the category. Swiping the cards moves the owl too.
 */
@Composable
fun WhereJars(
    cards: List<JarCard>,
    history: MonthHistory?,
    catMap: Map<String, Category>,
    sweepKey: Any?,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (cards.isEmpty()) return
    val dark = LocalDarkTheme.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val reacts = LocalOwlReacts.current
    val noMotion = remember {
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f ||
            !com.owl.tracker.ui.AppViewModel.greetingsOn
    }
    val still = noMotion || reacts != "lively"
    val scope = rememberCoroutineScope()
    var sel by rememberSaveable(sweepKey) { mutableIntStateOf(0) }
    if (sel > cards.lastIndex) sel = 0
    val jars = cards.take(MAX_JARS)
    val extra = cards.size - jars.size
    // The jar the owl stands on: a category past the sixth stands on the "+N" jar
    val jarOf = { i: Int -> if (i < MAX_JARS) i else MAX_JARS }
    val slots = jars.size + if (extra > 0) 1 else 0
    val scroll = rememberScrollState()
    var pitchPx by remember { mutableStateOf(0) }
    fun bring(i: Int) {
        sel = i
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (pitchPx > 0) scope.launch { if (still) scroll.scrollTo(i * pitchPx) else scroll.animateScrollTo(i * pitchPx, tween(420)) }
    }
    // A swipe of the cards settles on the nearest one, and the owl follows
    LaunchedEffect(scroll, pitchPx) {
        var dragged = false
        launch { scroll.interactionSource.interactions.collect { if (it is DragInteraction.Start) dragged = true } }
        snapshotFlow { scroll.isScrollInProgress }.collect { moving ->
            if (!moving && dragged && pitchPx > 0) {
                dragged = false
                val i = ((scroll.value.toFloat() / pitchPx).roundToInt()).coerceIn(0, cards.lastIndex)
                sel = i
                scroll.animateScrollTo(i * pitchPx, tween(260))
            }
        }
    }
    val card = cards[sel]

    Column(modifier.fillMaxWidth().testTag("where_jars")) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val slot = maxWidth / slots
            val slotPx = with(density) { slot.toPx() }
            // The owl hops from jar to jar along a low arc (no arc with "Remove animations")
            val hop = remember { Animatable(jarOf(sel).toFloat()) }
            var from by remember { mutableStateOf(jarOf(sel).toFloat()) }
            LaunchedEffect(sel) {
                val to = jarOf(sel).toFloat()
                if (hop.value == to) return@LaunchedEffect
                from = hop.value
                if (still) hop.snapTo(to) else hop.animateTo(to, tween(480, easing = FastOutSlowInEasing))
            }
            val span = abs(jarOf(sel) - from).coerceAtLeast(0.001f)
            val progress = (1f - abs(jarOf(sel) - hop.value) / span).coerceIn(0f, 1f)
            val lift = if (still) 0f else sin(PI * progress).toFloat() * with(density) { (if (span > 1.5f) 30.dp else 22.dp).toPx() }
            val owlX = slotPx * (hop.value + 0.5f)
            val facingLeft = jarOf(sel) < from && progress < 0.95f

            Column(Modifier.fillMaxWidth()) {
                // The owl's bubble, its tail pointing down at the owl
                val bubble = if (dark) Color(0xFFFFFAF0) else Color(0xFFFFF3E2)
                val ink = Color(0xFF5A2F14)
                Box(Modifier.fillMaxWidth()) {
                    Text(
                        card.say,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = ink,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(bubble)
                            .padding(horizontal = 14.dp, vertical = 10.dp).testTag("owl_words"),
                    )
                }
                Canvas(Modifier.fillMaxWidth().height(9.dp)) {
                    val x = owlX.coerceIn(24.dp.toPx(), size.width - 24.dp.toPx())
                    drawPath(Path().apply { moveTo(x - 9.dp.toPx(), 0f); lineTo(x + 9.dp.toPx(), 0f); lineTo(x, size.height); close() }, bubble)
                }
                // The owl's perch above the jars
                Box(Modifier.fillMaxWidth().height(58.dp)) {
                    MoodOwl(
                        card.mood, 54.dp, dark = dark, playKey = sel, still = still,
                        modifier = Modifier
                            .offset { IntOffset((owlX - 27.dp.toPx()).roundToInt(), (4.dp.toPx() - lift).roundToInt()) }
                            .graphicsLayer { scaleX = if (facingLeft) -1f else 1f }
                            .clickable(onClickLabel = tr("Open {0}", card.name)) { onOpen(card.id) }
                            .testTag("orbit_owl"),
                    )
                }
                // The jars
                val jarH = 70.dp
                Box(Modifier.fillMaxWidth().height(jarH + 54.dp).testTag("orbit")) {
                    val maxNoBudget = cards.filter { it.budget == null }.maxOfOrNull { it.paise }?.coerceAtLeast(1L) ?: 1L
                    val outline = if (dark) Color(0xFF3E645A) else Color(0xFFC9D6D0)
                    val body = if (dark) Color(0xFF1A3831) else Color(0xFFF1F4F2)
                    val todayLine = if (dark) Color(0xFF96B9AC) else Color(0xFF7D978D)
                    val pickBg = if (dark) Color(0xFF1E4239) else Color(0xFFE3ECE8)
                    val dayFrac = card.day.toFloat() / card.daily.size.coerceAtLeast(1)
                    // A day, or a week or month gone by, has no "today" to mark
                    val showToday = card.scope != com.owl.tracker.ui.JarScope.DAY && card.day < card.daily.size
                    Canvas(Modifier.fillMaxWidth().height(jarH)) {
                        val w = 26.dp.toPx(); val r = 9.dp.toPx(); val top = 6.dp.toPx(); val bottom = size.height - 2.dp.toPx()
                        for (i in 0 until slots) {
                            val cx = slotPx * (i + 0.5f)
                            if (i == jarOf(sel)) drawRoundRect(pickBg, Offset(cx - slotPx * 0.42f, 0f), Size(slotPx * 0.84f, size.height + 54.dp.toPx()), CornerRadius(14.dp.toPx()))
                            drawRoundRect(body, Offset(cx - w / 2, top), Size(w, bottom - top), CornerRadius(r))
                            drawRoundRect(outline, Offset(cx - w / 2, top), Size(w, bottom - top), CornerRadius(r), style = Stroke(1.dp.toPx()))
                            val c = jars.getOrNull(i)
                            if (c != null) {
                                val level = if (c.budget != null && c.budget > 0) (c.paise.toFloat() / c.budget).coerceIn(0f, 1f) else 0.9f * c.paise / maxNoBudget
                                val inner = bottom - top - 4.dp.toPx()
                                val h = inner * level
                                if (h > 3.dp.toPx()) drawRoundRect(JarInk.fill(c.state, dark), Offset(cx - w / 2 + 2.dp.toPx(), bottom - 2.dp.toPx() - h), Size(w - 4.dp.toPx(), h), CornerRadius(r * 0.8f))
                                if (c.state == JarState.OVER) drawRoundRect(JarInk.fill(JarState.OVER, dark), Offset(cx - 8.dp.toPx(), top - 5.dp.toPx()), Size(16.dp.toPx(), 3.dp.toPx()), CornerRadius(2.dp.toPx()))
                            }
                        }
                        // Today, across every jar
                        val y = bottom - 2.dp.toPx() - (bottom - top - 4.dp.toPx()) * dayFrac
                        if (showToday) drawLine(todayLine, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                    }
                    // Under each jar: its icon, amount and trend; the whole slot is the button
                    for (i in 0 until slots) {
                        val c = jars.getOrNull(i)
                        val target = c?.let { i } ?: MAX_JARS
                        val picked = jarOf(sel) == i
                        Column(
                            Modifier.offset { IntOffset((slotPx * i).roundToInt(), 0) }.width(slot).height(jarH + 54.dp)
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = if (picked && c != null) tr("Open {0}", c.name) else tr("Show {0}", c?.name ?: tr("{0} more categories", extra)),
                                ) { if (picked && c != null) onOpen(c.id) else bring(target) }
                                .semantics {
                                    selected = picked
                                    contentDescription = if (c == null) tr("{0} more categories", extra) else c.name + ", " + Money.formatInr(c.paise) + ", " + JarInk.words(c.state, c.scope) +
                                        (c.trend?.let { ", $it" } ?: "")
                                }
                                .testTag(if (c == null) "orbit_+more" else "orbit_${c.id}"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Spacer(Modifier.height(jarH + 4.dp))
                            if (c == null) Text("+$extra", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold, color = muted)
                            else androidx.compose.material3.Icon(
                                com.owl.tracker.ui.theme.Ic.forCategory(catMap[c.id]?.icon ?: "others"), contentDescription = null,
                                tint = if (picked) MaterialTheme.colorScheme.onSurface else muted, modifier = Modifier.size(18.dp),
                            )
                            if (c != null) CapFontScale(1.15f) {
                                Text(
                                    Money.formatShort(c.paise) + arrowOf(c.trendKind).let { if (it.isEmpty()) "" else " $it" },
                                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1,
                                    color = if (picked) MaterialTheme.colorScheme.onSurface else muted,
                                )
                            }
                        }
                    }
                }
            }
        }
        Text(
            when (card.scope) {
                com.owl.tracker.ui.JarScope.MONTH -> tr("Fills as you spend · dotted line is today")
                com.owl.tracker.ui.JarScope.WEEK -> if (card.day < card.daily.size) tr("Fills against the week's share of each budget · dotted line is today")
                    else tr("Fills against the week's share of each budget")
                com.owl.tracker.ui.JarScope.DAY -> tr("Fills against the day's share of each budget")
            } + if (cards.any { it.trendKind != null }) tr(" · arrow is the trend") else "",
            Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 10.dp).testTag("orbit_note"),
            style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, color = muted,
        )
        // The cards, one a category, swiped sideways
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val gap = 10.dp
            val cardW = maxWidth - 22.dp
            pitchPx = with(density) { (cardW + gap).roundToPx() }
            Row(Modifier.fillMaxWidth().horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(gap)) {
                cards.forEachIndexed { i, c -> JarCardView(c, i, cards.size, history, catMap[c.id], dark, Modifier.width(cardW)) { onOpen(c.id) } }
            }
        }
    }
}

@Composable
private fun JarCardView(c: JarCard, i: Int, n: Int, history: MonthHistory?, category: Category?, dark: Boolean, modifier: Modifier, onOpen: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val stateInk = JarInk.fill(c.state, dark)
    val edge = if (c.state == JarState.OVER) stateInk.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val over = c.budget?.let { c.paise - it }
    var openMonths by remember { mutableStateOf(false) }
    Column(
        modifier.clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = if (dark) 0.55f else 0.9f))
            .border(BorderStroke(if (c.state == JarState.OVER) 1.5.dp else 1.dp, edge), RoundedCornerShape(24.dp))
            .clickable(onClickLabel = tr("Open {0}", c.name)) { onOpen() }
            .padding(16.dp)
            .testTag("cat_${c.id}"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CategoryTile(category, 40.dp)
            Column(Modifier.weight(1f)) {
                Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    JarInk.words(c.state, c.scope) + if (c.monthly) tr(" · monthly bill") else "",
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = if (c.state == JarState.ON_TRACK || c.state == JarState.NO_BUDGET) muted else stateInk,
                    modifier = Modifier.testTag("jar_state_${c.id}"),
                )
            }
            Text(tr("{0} of {1}", i + 1, n), style = MaterialTheme.typography.labelMedium, color = muted)
        }
        if (c.inside != null) Text(c.inside, style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.testTag("ring_inside_${c.id}"))
        Column {
            Text(
                Money.formatInr(c.paise),
                style = MaterialTheme.typography.headlineMedium.copy(fontFamily = com.owl.tracker.ui.theme.LocalDisplayFont.current, fontWeight = FontWeight.Bold),
            )
            if (c.budget != null && over != null) Text(
                when {
                    c.scope == com.owl.tracker.ui.JarScope.MONTH || c.monthly ->
                        if (over > 0) tr("{0} over {1}", Money.formatInr(over), Money.formatInr(c.budget)) else tr("{0} left of {1}", Money.formatInr(-over), Money.formatInr(c.budget))
                    c.scope == com.owl.tracker.ui.JarScope.WEEK ->
                        if (over > 0) tr("{0} over its {1} for the week", Money.formatInr(over), Money.formatInr(c.budget)) else tr("{0} left of its {1} for the week", Money.formatInr(-over), Money.formatInr(c.budget))
                    else ->
                        if (over > 0) tr("{0} over its {1} for the day", Money.formatInr(over), Money.formatInr(c.budget)) else tr("{0} left of its {1} for the day", Money.formatInr(-over), Money.formatInr(c.budget))
                },
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = if (over > 0) stateInk else muted,
            )
        }
        // 2.18: a week or a day: the weeks or days before it, then the week day by day or the day's payments
        if (c.scope != com.owl.tracker.ui.JarScope.MONTH) {
            ScopeCard(c, dark)
        } else if (history != null && c.trend != null) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .clickable(onClickLabel = if (openMonths) tr("Hide the months") else tr("Show the months")) { openMonths = !openMonths }
                    .semantics { contentDescription = c.name + ": " + c.trend }
                    .testTag("where_bars_${c.id}"),
            ) {
                Text(tr("Last 6 months"), style = MaterialTheme.typography.labelSmall, color = muted)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MonthBars(history.of(c.id), history.now[c.id] ?: 0L, c.color, Modifier.size(width = 64.dp, height = 22.dp))
                    Text(c.trend, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = trendTint(c.trendKind ?: TrendKind.NONE))
                }
            }
            if (openMonths) Column(Modifier.fillMaxWidth().testTag("where_bars_open_${c.id}"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val labels = history.labels + MonthHistory.label(history.current)
                BarsWithAmounts(history.of(c.id), history.now[c.id] ?: 0L, labels, c.color, c.budget, Modifier.fillMaxWidth())
                Text(
                    (if (c.budget != null) tr("Its {0} budget is the dashed line. ", Money.formatInr(c.budget)) else tr("No budget on it. ")) +
                        tr("{0} so far is the lighter bar.", labels.last()),
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
            }
        }
        // How the month built up, day by day, against its budget and an even pace
        if (c.scope == com.owl.tracker.ui.JarScope.MONTH) MonthBuildUp(c, dark)
        // Its biggest payees
        val top = if (c.scope == com.owl.tracker.ui.JarScope.DAY) emptyList() else c.payees.take(3)
        if (top.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            top.forEach { (name, paise) ->
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Money.formatInr(paise), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                    }
                    val share = (paise.toFloat() / c.paise.coerceAtLeast(1)).coerceIn(0.02f, 1f)
                    Canvas(Modifier.fillMaxWidth().height(4.dp).padding(top = 1.dp)) {
                        drawRoundRect(if (dark) Color(0xFF2C4F46) else Color(0xFFE2E9E5), cornerRadius = CornerRadius(2.dp.toPx()))
                        drawRoundRect(JarInk.fill(JarState.ON_TRACK, dark), size = Size(size.width * share, size.height), cornerRadius = CornerRadius(2.dp.toPx()))
                    }
                }
            }
        }
        Text(
            tr("Tap for all payments  ›"), Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold, color = muted, textAlign = TextAlign.End,
        )
    }
}

/** The month's spending added up day by day (a step a payment), the budget dashed, an even pace from nothing to it. */
@Composable
private fun MonthBuildUp(c: JarCard, dark: Boolean) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val line = when (c.state) { JarState.OVER, JarState.AHEAD -> JarInk.fill(c.state, dark); else -> JarInk.fill(JarState.ON_TRACK, dark) }
    val grid = if (dark) Color(0xFF2C4F46) else Color(0xFFDCE4E0)
    val pace = if (dark) Color(0xFF4F7569) else Color(0xFFB7C7C0)
    val dot = MaterialTheme.colorScheme.onSurface
    val days = c.daily.size.coerceAtLeast(1)
    Column(Modifier.semantics {
        contentDescription = tr("{0} so far this month", Money.formatInr(c.paise)) + (c.budget?.let { ", " + tr("budget {0}", Money.formatInr(it)) } ?: "")
    }) {
        if (c.budget != null) Text(tr("budget {0}", Money.formatShort(c.budget)), Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelSmall, color = muted, textAlign = TextAlign.End)
        Canvas(Modifier.fillMaxWidth().height(96.dp)) {
            val top = (maxOf(c.paise, c.budget ?: 0L).coerceAtLeast(1L) * 1.1f)
            fun x(d: Float) = size.width * d / days
            fun y(v: Long) = size.height - size.height * (v / top)
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            c.budget?.let { b ->
                drawLine(muted, Offset(0f, y(b)), Offset(size.width, y(b)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))
                drawLine(pace, Offset(0f, size.height), Offset(size.width, y(b)), 1.dp.toPx())
            }
            val p = Path().apply { moveTo(0f, size.height) }
            var run = 0L
            for (d in 0 until c.day.coerceAtMost(days)) {
                p.lineTo(x(d.toFloat()), y(run)); run += c.daily.getOrElse(d) { 0L }; p.lineTo(x(d.toFloat()), y(run))
            }
            p.lineTo(x(c.day.toFloat()), y(run))
            drawPath(p, line, style = Stroke(2.5.dp.toPx(), join = StrokeJoin.Round))
            drawCircle(dot, 4.dp.toPx(), Offset(x(c.day.toFloat()), y(run)))
            drawLine(grid, Offset(x(c.day.toFloat()), 0f), Offset(x(c.day.toFloat()), size.height), 1.dp.toPx())
        }
        Row(Modifier.fillMaxWidth()) {
            Text(c.startLabel, style = MaterialTheme.typography.labelSmall, color = muted)
            Spacer(Modifier.weight(1f))
            Text(c.endLabel, style = MaterialTheme.typography.labelSmall, color = muted)
        }
    }
}

/**
 * 2.18: a week's or a day's card. The weeks (or days) before it as small bars, this one last, with how it compares to a
 * usual one; then for a week its 7 days as bars against the day's share, or for a day its payments by time.
 */
@Composable
private fun ScopeCard(c: JarCard, dark: Boolean) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val week = c.scope == com.owl.tracker.ui.JarScope.WEEK
    if (c.past.size >= 2) Column(Modifier.fillMaxWidth().semantics { contentDescription = c.name + ": " + (c.usual ?: "") }.testTag("where_bars_${c.id}")) {
        Text(if (week) tr("Last {0} weeks", c.past.size) else tr("Last {0} days", c.past.size), style = MaterialTheme.typography.labelSmall, color = muted)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MonthBars(c.past.dropLast(1), c.past.last() ?: 0L, c.color, Modifier.size(width = 76.dp, height = 22.dp))
            if (c.usual != null) Text(c.usual, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = trendTint(c.trendKind ?: TrendKind.NONE))
        }
    }
    if (week && c.daily.size == 7) {
        val line = when (c.state) { JarState.OVER, JarState.AHEAD -> JarInk.fill(c.state, dark); else -> JarInk.fill(JarState.ON_TRACK, dark) }
        val grid = if (dark) Color(0xFF2C4F46) else Color(0xFFDCE4E0)
        val share = c.budget?.takeIf { !c.monthly }?.let { it / 7 }
        Column(Modifier.testTag("week_days_${c.id}").semantics { contentDescription = tr("{0} this week", Money.formatInr(c.paise)) }) {
            if (share != null) Text(tr("a day's share {0}", Money.formatShort(share)), Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelSmall, color = muted, textAlign = TextAlign.End)
            Canvas(Modifier.fillMaxWidth().height(72.dp)) {
                val top = (maxOf(c.daily.maxOrNull() ?: 0L, share ?: 0L).coerceAtLeast(1L) * 1.15f)
                val slot = size.width / 7f
                val bw = slot * 0.56f
                drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                c.daily.forEachIndexed { i, v ->
                    val h = size.height * (v / top)
                    val x = slot * i + (slot - bw) / 2
                    val ink = if (i < c.day) line else grid
                    if (h > 0f) drawRoundRect(ink, Offset(x, size.height - h), Size(bw, h), CornerRadius(4.dp.toPx()))
                }
                share?.let { sh ->
                    val y = size.height - size.height * (sh / top)
                    drawLine(muted, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())))
                }
            }
            Row(Modifier.fillMaxWidth()) {
                c.dayLabels.take(7).forEach { l -> Text(l, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = muted, textAlign = TextAlign.Center, maxLines = 1) }
            }
        }
    }
    if (!week && c.times.isNotEmpty()) Column(Modifier.fillMaxWidth().testTag("day_payments_${c.id}"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(trn(c.times.size, "{0} payment that day", "{0} payments that day"), style = MaterialTheme.typography.labelSmall, color = muted)
        c.times.take(5).forEach { (time, name, paise) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(time, Modifier.width(64.dp), style = MaterialTheme.typography.labelMedium, color = muted, maxLines = 1)
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(Money.formatInr(paise), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            }
        }
        if (c.times.size > 5) Text(tr("+{0} more", c.times.size - 5), style = MaterialTheme.typography.labelSmall, color = muted)
    }
}

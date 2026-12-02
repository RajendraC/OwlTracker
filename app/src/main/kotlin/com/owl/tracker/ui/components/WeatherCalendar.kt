package com.owl.tracker.ui.components

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.owl.tracker.core.BudgetPeriod
import com.owl.tracker.core.Money
import com.owl.tracker.i18n.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.sin
import kotlin.math.sqrt

/** The sky over a category's month: sun when spending is down, clouds when steady, rain when rising, a storm when over. */
enum class Weather { SUN, CLOUD, RAIN, STORM }

/**
 * What the weather calendar shows: the period's days, what was spent on each, the day the owl walks to ([today]),
 * and the days lightning strikes (a big spend, or the day the month went over its budget) with the amount to print.
 */
class WeatherMonth(
    val period: BudgetPeriod,
    val today: LocalDate,
    val daily: Map<LocalDate, Long>,
    val weather: Weather,
    val strikes: Map<LocalDate, Long>,
    val crossed: LocalDate?,
    /** 1.9.52: an investment category's month is a money garden: always sunny, a plant on each day money went in, no lightning. */
    val garden: Boolean = false,
) {
    val days: List<LocalDate> = (0 until period.days).map { period.start.plusDays(it.toLong()) }
    val todayIndex: Int = ChronoUnit.DAYS.between(period.start, today).toInt().coerceIn(0, max(0, period.days - 1))

    companion object {
        /**
         * Works the month out. The weather: over the budget is a storm; otherwise the month's pace (spent so far,
         * stretched to the whole period) against the usual month (or the budget, with no months behind it):
         * 15% above is rain, 15% below is sun (30% below the budget), else clouds. Lightning: the day the
         * month crossed its budget, and up to two days of at least ₹1,000 that are 3 times a usual spending day
         * and a quarter of the month.
         */
        fun of(period: BudgetPeriod, today: LocalDate, daily: Map<LocalDate, Long>, spent: Long, budget: Long?, usual: Long, garden: Boolean = false): WeatherMonth {
            val inside = daily.filterKeys { period.contains(it) && !it.isAfter(today) }
            // More money invested is good news: no rain, no storm, no lightning
            if (garden) return WeatherMonth(period, today, inside, Weather.SUN, emptyMap(), null, garden = true)
            val dayNo = period.dayNumber(today).coerceAtLeast(1)
            val pace = spent.toDouble() * period.days / dayNo
            val weather = when {
                budget != null && budget > 0 && spent > budget -> Weather.STORM
                usual > 0 -> when {
                    pace > usual * 1.15 -> Weather.RAIN
                    pace < usual * 0.85 -> Weather.SUN
                    else -> Weather.CLOUD
                }
                budget != null && budget > 0 -> when {
                    pace > budget -> Weather.RAIN
                    pace < budget * 0.7 -> Weather.SUN
                    else -> Weather.CLOUD
                }
                else -> Weather.CLOUD
            }
            var crossed: LocalDate? = null
            if (budget != null && budget > 0) {
                var run = 0L
                for (d in inside.keys.sorted()) { run += inside.getValue(d); if (run > budget) { crossed = d; break } }
            }
            val spendDays = inside.values.filter { it > 0 }.sorted()
            val median = if (spendDays.isEmpty()) 0L else spendDays[spendDays.size / 2]
            val big = if (spendDays.size < 3) emptyList() else inside.entries
                .filter { it.value >= 100_000 && it.value >= median * 3 && it.value * 4 >= spent }
                .sortedByDescending { it.value }.take(2).map { it.key }
            val strikes = (big + listOfNotNull(crossed)).distinct().associateWith { inside[it] ?: 0L }
            return WeatherMonth(period, today, inside, weather, strikes, crossed)
        }
    }
}

private val SKY = mapOf(
    Weather.SUN to listOf(Color(0xFFBFE6FF), Color(0xFFFFF3D6)),
    Weather.CLOUD to listOf(Color(0xFFD5E0EA), Color(0xFFF3EEE6)),
    Weather.RAIN to listOf(Color(0xFFA7B8C8), Color(0xFFE2E6EA)),
    Weather.STORM to listOf(Color(0xFF56627A), Color(0xFF8F99AA)),
)
private val GARDEN_SKY = listOf(Color(0xFFCDEBFF), Color(0xFFDDF0CF))
private val HIT = Color(0xFFD9412C)
private val GOLD_RING = Color(0xFFE0A800)
// 1.9.45: the walk lands only on days with spending: 0.6 s a hop, a stop of 0.2 to 0.6 s by the day's amount,
// 1.2 s on a lightning day; a busy month takes about 20 s
private const val HOP = 600L
private const val STOP_MIN = 200L
private const val STOP_MAX = 600L
private val Ease = CubicBezierEasing(0.45f, 0.05f, 0.4f, 1f)

fun weatherWord(w: Weather): String = when (w) {
    Weather.SUN -> tr("Sunny: spending is down")
    Weather.CLOUD -> tr("Cloudy: steady as usual")
    Weather.RAIN -> tr("Rain: spending is rising")
    Weather.STORM -> tr("Storm: over the budget")
}

private fun owlLine(w: Weather): String = when (w) {
    Weather.SUN -> tr("Lovely, spending's down")
    Weather.CLOUD -> tr("Steady as usual")
    Weather.RAIN -> tr("Spending's rising")
    Weather.STORM -> tr("Over the budget")
}

private fun gardenWord(): String = tr("Money garden: a plant on each day you invested, bigger for more money")

/** A little plant for a day money went in: a stem, two leaves, and a gold bud on the bigger ones (1.9.52). */
@Composable
private fun Plant(side: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val bud = side >= 18.dp
    Canvas(modifier.size(side)) {
        val w = this.size.width; val h = this.size.height
        val stem = Color(0xFF3B6D11)
        drawLine(stem, Offset(w * 0.5f, h), Offset(w * 0.5f, h * 0.38f), w * 0.09f, StrokeCap.Round)
        drawOval(Color(0xFF639922), Offset(w * 0.04f, h * 0.36f), Size(w * 0.46f, h * 0.28f))
        drawOval(Color(0xFF97C459), Offset(w * 0.5f, h * 0.24f), Size(w * 0.46f, h * 0.28f))
        if (bud) drawCircle(Color(0xFFEF9F27), w * 0.13f, Offset(w * 0.5f, h * 0.2f))
    }
}

/** Whether the category's colour is a red, where a red "big day" wouldn't stand out (then a gold ring marks it). */
private fun reddish(c: Color): Boolean {
    val r = c.red; val g = c.green; val b = c.blue
    return r > 0.6f && r > g * 1.6f && r > b * 1.6f
}

/** The full walk plays the first time a category is opened each day; after that the owl is already at today. */
private fun walkedToday(context: Context, id: String, today: LocalDate): Boolean {
    val p = context.getSharedPreferences("owl_calendar", Context.MODE_PRIVATE)
    val seen = p.getLong(id, -1L) == today.toEpochDay()
    if (!seen) p.edit().putLong(id, today.toEpochDay()).apply()
    return seen
}

/**
 * A category's month on Home (1.9.40, in place of its picture; the user's design of 29 Nov 2026): a Monday-first
 * calendar over the month's weather, each day with spending marked with the category's badge (bigger for more money).
 * A small owl hops one day at a time to today; lightning strikes it on a big-spend day and on the day the month went
 * over its budget, and that day turns red with the amount. At today it reacts to the weather (an umbrella in rain).
 * The walk plays the first time each category is opened each day; a tap on the calendar plays it again. Still with
 * "Remove animations", under tests, and when the owl's reactions are Calm or Off.
 *
 * 1.9.43: a tap on a day with a mark picks it ([onPick]): the walk stops, the owl hops there day by day and says the
 * day's total, and the screen lists that day's payments. A tap on it again, or on the sky, puts the owl back at today.
 */
@Composable
fun WeatherCalendar(
    categoryId: String,
    categoryName: String,
    icon: String?,
    color: Color,
    month: WeatherMonth,
    spent: Long,
    budget: Long?,
    modifier: Modifier = Modifier,
    picked: LocalDate? = null,
    onPick: ((LocalDate?) -> Unit)? = null,
) {
    val context = LocalContext.current
    val reacts = LocalOwlReacts.current
    val noMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f || !com.owl.tracker.ui.AppViewModel.greetingsOn
    }
    val still = noMotion || reacts != "lively"
    val seenToday = remember(categoryId, month.today) { still || walkedToday(context, categoryId, month.today) }
    var replay by remember(categoryId) { mutableIntStateOf(0) }
    // Once a day has been picked the walk doesn't start again by itself; a tap on the sky or the owl replays it
    var hopped by remember(categoryId) { mutableStateOf(false) }
    val walk = !still && (replay > 0 || !seenToday) && picked == null && !hopped
    // 1.9.49: opened again the same day, the owl starts on day 1 and flies straight to today (about 1.5 s)
    val swoop = remember(categoryId) { !still && seenToday && picked == null }
    val last = month.todayIndex
    val w = month.weather
    val garden = month.garden
    val rainy = !garden && (w == Weather.RAIN || w == Weather.STORM)
    fun said(): String = if (garden) tr("Your money is growing") else owlLine(w)
    val gold = reddish(color)
    val maxDay = month.daily.filterKeys { it !in month.strikes }.values.maxOrNull()?.coerceAtLeast(1) ?: 1

    // The walk's state: where the owl is (a day index, fractional while hopping), which days it has passed, lightning
    val pos = remember(categoryId, replay) { Animatable(if (walk || (swoop && replay == 0 && last > 0)) 0f else last.toFloat()) }
    var passed by remember(categoryId, replay) { mutableIntStateOf(if (walk) 0 else last) }
    // A hop of the walk, from one day with spending straight to the next (-1: between neighbouring days, as a pick hops)
    var arcFrom by remember(categoryId, replay) { mutableIntStateOf(-1) }
    var arcTo by remember(categoryId, replay) { mutableIntStateOf(-1) }
    var flying by remember(categoryId, replay) { mutableStateOf(false) }
    var struck by remember(categoryId, replay) { mutableStateOf(if (walk) emptySet<LocalDate>() else month.strikes.keys) }
    var arrived by remember(categoryId, replay) { mutableStateOf(!walk) }
    var line by remember(categoryId, replay) { mutableStateOf<String?>(if (walk || (swoop && replay == 0 && last > 0)) null else said()) }
    var lineBad by remember(categoryId, replay) { mutableStateOf(w == Weather.STORM) }
    val bolt = remember(categoryId, replay) { Animatable(0f) }
    val shake = remember(categoryId, replay) { Animatable(0f) }
    var mood by remember(categoryId, replay) { mutableStateOf(if (walk) OwlMood.HAPPY else moodFor(w)) }
    var act by remember(categoryId, replay) { mutableIntStateOf(0) }
    // 1.9.52: in the money garden the owl waters each plant it stops at
    var watering by remember(categoryId, replay) { mutableStateOf(false) }

    LaunchedEffect(categoryId, replay, walk) {
        if (!walk) return@LaunchedEffect
        delay(300)
        // Only the days with spending, then today; a quiet stretch is one longer hop
        val stops = (0..last).filter { i -> val d = month.days[i]; (month.daily[d] ?: 0L) > 0 || d in month.strikes }
        val plain = stops.map { month.daily[month.days[it]] ?: 0L }.filterIndexed { k, _ -> month.days[stops[k]] !in month.strikes }
        val small = plain.minOrNull() ?: 0L
        val big = plain.maxOrNull() ?: 0L
        fun stopFor(paise: Long): Long =
            if (big <= small) STOP_MIN
            else STOP_MIN + ((STOP_MAX - STOP_MIN) * Math.pow((paise - small).toDouble() / (big - small), 0.8)).toLong()
        suspend fun land(i: Int) {
            passed = i
            val d = month.days[i]
            val paise = month.daily[d] ?: 0L
            if (d in month.strikes) {
                delay(40)
                launch { bolt.snapTo(0f); bolt.animateTo(1f, tween(600, easing = LinearEasing)); bolt.snapTo(0f) }
                launch {
                    shake.snapTo(0f)
                    shake.animateTo(0f, keyframes { durationMillis = 900; 1f at 90; -1f at 230; 1f at 360; -0.6f at 500; 0.3f at 640 })
                }
                mood = OwlMood.UPSET
                delay(200)
                struck = struck + d
                line = if (d == month.crossed) tr("Crossed the budget!") else tr("Zap! Big spend")
                lineBad = true
                delay(960)
                mood = OwlMood.HAPPY
            } else if (paise > 0) {
                line = Money.formatInr(paise)
                lineBad = false
                watering = garden
                delay(if (garden) stopFor(paise) + 250 else stopFor(paise))
                watering = false
            }
            line = null
        }
        var at = 0
        if (stops.firstOrNull() == 0) land(0)
        for (i in stops.filter { it > 0 } + listOf(last).filter { it !in stops }) {
            line = null
            arcFrom = at
            arcTo = i
            pos.animateTo(i.toFloat(), tween(HOP.toInt(), easing = Ease))
            at = i
            if (i in stops) land(i) else passed = i
        }
        arcFrom = -1
        if (last == 0) passed = 0
        delay(200)
        arrived = true
        mood = moodFor(w)
        act++
        line = said()
        lineBad = w == Weather.STORM
    }

    LaunchedEffect(categoryId) {
        if (!swoop || last <= 0 || picked != null) return@LaunchedEffect
        delay(350)
        if (picked != null || replay > 0) return@LaunchedEffect
        arcFrom = 0
        arcTo = last
        flying = true
        try {
            pos.animateTo(last.toFloat(), tween(1400, easing = Ease))
        } finally {
            flying = false
            arcFrom = -1
        }
        mood = moodFor(w)
        line = said()
        lineBad = w == Weather.STORM
    }

    // A day picked: the owl hops there through the days between (or back to today when it's let go)
    val pickedIndex = picked?.let { d -> month.days.indexOf(d).takeIf { it in 0..last } }
    LaunchedEffect(categoryId, pickedIndex) {
        if (pickedIndex == null && !hopped) return@LaunchedEffect
        hopped = true
        arcFrom = -1
        passed = last
        struck = month.strikes.keys
        arrived = true
        val to = (pickedIndex ?: last).toFloat()
        if (pickedIndex != null) { line = null; mood = OwlMood.HAPPY }
        // 1.9.46: it flies straight there in one arc, wings out: 0.5 s nearby, at most 0.9 s across the month
        val from = pos.value.roundToInt().coerceIn(0, last)
        val days = kotlin.math.abs(to - pos.value)
        if (still || days < 0.01f) pos.snapTo(to) else {
            line = null
            arcFrom = from
            arcTo = to.toInt()
            flying = true
            try {
                pos.animateTo(to, tween((500 + 30 * kotlin.math.abs(to.toInt() - from)).coerceAtMost(900), easing = Ease))
            } finally {
                flying = false
                arcFrom = -1
            }
        }
        if (pickedIndex != null) {
            line = Money.formatInr(month.daily[month.days[pickedIndex]] ?: 0L)
            lineBad = month.days[pickedIndex] in month.strikes
            act++
        } else {
            mood = moodFor(w)
            line = said()
            lineBad = w == Weather.STORM
        }
    }

    val spoken = categoryName + ": " + (if (garden) gardenWord() else weatherWord(w)) + ". " + Money.formatInr(spent) + (budget?.let { " " + tr("of {0}", Money.formatInr(it)) } ?: "") +
        month.strikes.keys.sorted().joinToString("") { ". " + tr("Big spend on {0}: {1}", dayTitle(it), Money.formatInr(month.strikes.getValue(it))) }

    Column(modifier.fillMaxWidth()) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Brush.verticalGradient(if (garden) GARDEN_SKY else SKY.getValue(w)))
                .then(
                    // 1.9.46: blank space lets go of a picked day; with none picked it does nothing (the owl replays the walk)
                    if (picked != null) Modifier.clickable(onClickLabel = tr("Show the whole month"), role = Role.Button) { onPick?.invoke(null) } else Modifier,
                )
                .semantics { contentDescription = spoken }
                .testTag("category_scene"),
        ) {
            val density = LocalDensity.current
            val maxW = maxWidth
            val pad = 8.dp
            val gap = 4.dp
            val cellW = (maxW - pad * 2 - gap * 6) / 7
            val cellH = 38.dp
            val headH = 16.dp
            val lead = month.period.start.dayOfWeek.value - 1   // Monday-first
            val rows = (lead + month.days.size + 6) / 7
            val gridTop = pad + 24.dp   // room for the owl over the first row
            val totalH = gridTop + headH + gap + (cellH + gap) * rows + pad - gap
            fun cellX(i: Int) = pad + (cellW + gap) * ((lead + i) % 7)
            fun cellY(i: Int) = gridTop + headH + gap + (cellH + gap) * ((lead + i) / 7)
            val infinite = rememberInfiniteTransition(label = "sky")
            val drift by if (still) remember { mutableStateOf(0f) } else infinite.animateFloat(0f, 1f, infiniteRepeatable(tween(10_000, easing = LinearEasing), RepeatMode.Reverse), label = "drift")
            val fall by if (still || !(rainy || garden)) remember { mutableStateOf(0.4f) } else infinite.animateFloat(0f, 1f, infiniteRepeatable(tween(800, easing = LinearEasing)), label = "rain")

            Box(Modifier.fillMaxWidth().height(totalH)) {
                // The sky: a sun, clouds drifting, rain falling
                Canvas(Modifier.matchParentSize()) {
                    val sunA = when (w) { Weather.SUN -> 1f; Weather.CLOUD -> 0.3f; else -> 0f }
                    if (sunA > 0f) {
                        val c = Offset(size.width - 34.dp.toPx(), 30.dp.toPx())
                        drawCircle(Color(0xFFFFD54A).copy(alpha = 0.27f * sunA), 28.dp.toPx(), c)
                        drawCircle(Color(0xFFFFD54A).copy(alpha = sunA), 20.dp.toPx(), c)
                    }
                    if (garden) {
                        // A soft green hill along the bottom
                        drawOval(Color(0xFFB9DD9A).copy(alpha = 0.55f), Offset(-size.width * 0.2f, size.height - 26.dp.toPx()), Size(size.width * 0.8f, 60.dp.toPx()))
                        drawOval(Color(0xFFC6E5AA).copy(alpha = 0.55f), Offset(size.width * 0.4f, size.height - 20.dp.toPx()), Size(size.width * 0.8f, 60.dp.toPx()))
                    }
                    if (w != Weather.SUN) {
                        val cloud = when (w) { Weather.STORM -> Color(0xFF3E475B); Weather.RAIN -> Color(0xFFC4CFDA); else -> Color.White }
                        fun puff(x: Float, y: Float, wd: Float) {
                            drawRoundRect(cloud.copy(alpha = 0.9f), Offset(x, y), Size(wd, 22.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(11.dp.toPx()))
                            drawCircle(cloud.copy(alpha = 0.9f), 14.dp.toPx(), Offset(x + 26.dp.toPx(), y + 2.dp.toPx()))
                            drawCircle(cloud.copy(alpha = 0.9f), 10.dp.toPx(), Offset(x + 44.dp.toPx(), y + 6.dp.toPx()))
                        }
                        val dx = drift * 16.dp.toPx()
                        puff(10.dp.toPx() + dx, 8.dp.toPx(), 66.dp.toPx())
                        puff(size.width * 0.48f + dx, 16.dp.toPx(), 80.dp.toPx())
                    }
                    if (rainy) {
                        val step = 15.dp.toPx()
                        var x = 4.dp.toPx(); var k = 0
                        while (x < size.width) {
                            val y = ((fall + (k % 6) * 0.16f) % 1f) * (size.height + 20.dp.toPx()) - 20.dp.toPx()
                            drawLine(Color(0xFF8DBDE6).copy(alpha = 0.8f), Offset(x, y), Offset(x, y + 12.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                            x += step; k++
                        }
                    }
                }
                // Monday first
                java.time.DayOfWeek.entries.map { it.getDisplayName(java.time.format.TextStyle.NARROW, com.owl.tracker.i18n.I18n.locale) }.forEachIndexed { i, d ->
                    Text(
                        d, Modifier.offset(x = pad + (cellW + gap) * i, y = gridTop).width(cellW),
                        fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                        color = if (w == Weather.STORM) Color(0xFFF2EEE8) else Color(0xFF4A3626),
                    )
                }
                month.days.forEachIndexed { i, d ->
                    val future = i > last
                    val hit = d in struck
                    val isToday = i == last && arrived && pickedIndex == null
                    val isPicked = i == pickedIndex
                    val paise = month.daily[d] ?: 0L
                    val shown = !future && i <= passed && (paise > 0 || hit)
                    val grow by animateFloatAsState(if (shown) 1f else 0f, if (still) tween(0) else spring(dampingRatio = 0.45f, stiffness = 500f), label = "mark")
                    Box(
                        Modifier.offset(x = cellX(i), y = cellY(i)).size(cellW, cellH).clip(RoundedCornerShape(9.dp))
                            .background(
                                when {
                                    hit && !gold -> Color(0xFFFDE0D9)
                                    future -> Color(0xFFFFFDF8).copy(alpha = 0.35f)
                                    else -> Color(0xFFFFFDF8).copy(alpha = 0.62f)
                                },
                            )
                            .then(
                                when {
                                    hit -> Modifier.border(2.dp, if (gold) GOLD_RING else HIT, RoundedCornerShape(9.dp))
                                    isToday || isPicked -> Modifier.border(2.dp, Color(0xFF2B1A10), RoundedCornerShape(9.dp))
                                    else -> Modifier
                                },
                            )
                            .then(
                                if (onPick != null && !future && (paise > 0 || d in month.strikes)) Modifier.clickable(
                                    onClickLabel = if (isPicked) tr("Show the whole month") else tr("Show this day's payments"), role = Role.Button,
                                ) { onPick(if (isPicked) null else d) }.semantics { selected = isPicked } else Modifier,
                            )
                            .testTag("cal_day_${d.dayOfMonth}"),
                    ) {
                        Text(
                            "${d.dayOfMonth}", Modifier.padding(start = 4.dp, top = 1.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold,
                            color = Color(0xFF7A6556).copy(alpha = if (future) 0.55f else 1f),
                        )
                        if (grow > 0.01f) {
                            val sz = if (hit) 20.dp else (13f + 11f * sqrt(min(paise, maxDay).toFloat() / maxDay)).dp
                            // 1.9.49: a lightning day's mark sits a little higher, so its amount fits under it
                            if (garden) Plant(sz + 4.dp, Modifier.align(Alignment.BottomEnd).padding(end = 2.dp).graphicsLayer { scaleX = grow; scaleY = grow; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f) }.testTag("cal_plant"))
                            else CategoryBadge(icon, if (hit && !gold) HIT else color, sz, Modifier.align(Alignment.Center).offset(x = 4.dp, y = if (hit) (-2).dp else 5.dp).scale(grow).graphicsLayer { rotationZ = -10f })
                        }
                        if (hit) Text(
                            Money.formatShort(month.strikes[d] ?: 0L),
                            Modifier.align(Alignment.BottomCenter).padding(bottom = 1.dp).clip(RoundedCornerShape(50)).background(Color(0xFFFDE0D9)).padding(horizontal = 3.dp).testTag("cal_strike"),
                            fontSize = 8.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFB23A23), maxLines = 1,
                        )
                    }
                }
                // The owl, between days while hopping
                val p = pos.value
                val owl = 34.dp
                var flapAt = 0f
                val (ox, oy) = if (arcFrom >= 0 && arcTo >= 0 && arcTo != arcFrom) {
                    // One arc over the quiet days (higher for a longer jump), or a flight straight to a picked day
                    val a = arcFrom.coerceIn(0, last)
                    val b = arcTo.coerceIn(0, last)
                    val f = ((p - a) / (b - a)).coerceIn(0f, 1f)
                    flapAt = f
                    val span = kotlin.math.abs(b - a)
                    val lift = if (flying) (26 + 3 * span).coerceAtMost(60).dp else 16.dp + 6.dp * (span - 1).coerceIn(0, 5)
                    (cellX(a) + (cellX(b) - cellX(a)) * f + cellW / 2 - owl / 2) to (cellY(a) + (cellY(b) - cellY(a)) * f - 22.dp - lift * sin(PI.toFloat() * f))
                } else {
                    val a = p.toInt().coerceIn(0, last)
                    val b = (a + 1).coerceAtMost(last)
                    val f = p - a
                    (cellX(a) + (cellX(b) - cellX(a)) * f + cellW / 2 - owl / 2) to (cellY(a) + (cellY(b) - cellY(a)) * f - 22.dp - 16.dp * sin(PI.toFloat() * f))
                }
                // Lightning from the top of the calendar down to the owl, and a flash over it all
                if (bolt.value > 0f) {
                    val on = when { bolt.value < 0.15f -> bolt.value / 0.15f; bolt.value < 0.35f -> 0.3f; bolt.value < 0.5f -> 1f; else -> (1f - bolt.value) * 2f }
                    Canvas(Modifier.matchParentSize()) {
                        drawRect(Color.White.copy(alpha = (0.75f * (1f - bolt.value * 1.6f)).coerceIn(0f, 0.75f)))
                        val x = with(density) { (ox + owl / 2).toPx() }
                        val bottom = with(density) { (oy + 14.dp).toPx() }
                        val wd = 34.dp.toPx()
                        val path = Path().apply {
                            moveTo(x - wd * 0.5f + wd * 0.55f, 0f); lineTo(x - wd * 0.5f + wd * 0.15f, bottom * 0.52f); lineTo(x - wd * 0.5f + wd * 0.45f, bottom * 0.52f)
                            lineTo(x - wd * 0.5f + wd * 0.25f, bottom); lineTo(x - wd * 0.5f + wd * 0.88f, bottom * 0.4f); lineTo(x - wd * 0.5f + wd * 0.58f, bottom * 0.4f)
                            lineTo(x - wd * 0.5f + wd * 0.8f, 0f); close()
                        }
                        drawPath(path, Color(0xFFFFF59D).copy(alpha = on * 0.6f), style = androidx.compose.ui.graphics.drawscope.Stroke(6.dp.toPx()))
                        drawPath(path, Color(0xFFFFD600).copy(alpha = on))
                    }
                }
                // The umbrella at today, in rain or a storm
                if (flying) Canvas(Modifier.offset(x = ox - 12.dp, y = oy + 8.dp).size(owl + 24.dp, 16.dp).testTag("owl_wings")) {
                    // Wings out while it flies, flapping four times on the way
                    val flap = sin(flapAt * PI.toFloat() * 8f) * 35f
                    val w = 16.dp.toPx()
                    val h = 10.dp.toPx()
                    val wing = Color(0xFF6B4423)
                    rotate(flap, Offset(w, h / 2)) { drawOval(wing, Offset(0f, 0f), Size(w, h)) }
                    rotate(-flap, Offset(size.width - w, h / 2)) { drawOval(wing, Offset(size.width - w, 0f), Size(w, h)) }
                }
                if (watering && !flying) Canvas(Modifier.offset(x = ox + owl - 8.dp, y = oy + 10.dp).size(30.dp, 30.dp).testTag("owl_watering")) {
                    // A blue watering can tipped over the day, three drops falling
                    val u = size.width / 30f
                    val can = Color(0xFF4A90C2)
                    rotate(25f, Offset(10 * u, 10 * u)) {
                        drawRoundRect(can, Offset(2 * u, 4 * u), Size(14 * u, 11 * u), androidx.compose.ui.geometry.CornerRadius(2 * u))
                        drawLine(can, Offset(15 * u, 7 * u), Offset(25 * u, 2 * u), 2.5f * u, StrokeCap.Round)
                    }
                    val t = fall
                    for (k in 0..2) {
                        val y = 14 * u + ((t + k * 0.33f) % 1f) * 14 * u
                        drawCircle(Color(0xFF8DBDE6), 1.4f * u, Offset((21 + k * 2.5f) * u, y))
                    }
                }
                if (arrived && rainy && !flying) Canvas(Modifier.offset(x = ox - 6.dp, y = oy - 20.dp).size(46.dp, 42.dp).testTag("owl_umbrella")) {
                    drawArc(Color(0xFFE5533D), 180f, 180f, true, Offset(0f, 0f), Size(size.width, 48.dp.toPx()))
                    drawLine(Color(0xFF5A3822), Offset(size.width / 2, 22.dp.toPx()), Offset(size.width / 2, 40.dp.toPx()), 2.dp.toPx())
                }
                MoodOwl(
                    mood, owl, dark = false, playKey = act, still = still || !arrived,
                    modifier = Modifier.offset { with(density) { IntOffset(ox.roundToPx(), oy.roundToPx()) } }
                        .graphicsLayer { rotationZ = shake.value * 12f; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f) }
                        .clickable(onClickLabel = tr("Walk the month again"), role = Role.Button) {
                            if (!still) { hopped = false; replay++ }
                            if (picked != null) onPick?.invoke(null)
                        }
                        .testTag("cal_owl"),
                )
                // What the owl says, beside it
                line?.let { text ->
                    val bubW = 150.dp
                    val right = ox + owl + 4.dp
                    val bx = if (right + bubW < maxW - 4.dp) right else max(4f, (ox - bubW - 4.dp).value).dp
                    Box(Modifier.offset(x = bx, y = max(2f, (oy - 4.dp).value).dp).width(bubW)) {
                        Text(
                            text,
                            Modifier.clip(RoundedCornerShape(50)).background(
                                when { lineBad -> Color(0xFFFDE3DE); w == Weather.RAIN -> Color(0xFFFFF0C9); else -> Color(0xFFDDF3E3) },
                            ).padding(horizontal = 8.dp, vertical = 3.dp).testTag("cal_owl_says"),
                            fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                            color = when { lineBad -> Color(0xFFB23A23); w == Weather.RAIN -> Color(0xFF7A5300); else -> Color(0xFF1E7A43) },
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, start = 4.dp, end = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                (if (garden) gardenWord() else weatherWord(w) + " · " + tr("a mark on each day you spent, bigger for more money")) +
                    (if (onPick != null) " · " + tr("tap a day for its payments") else "") + if (still || onPick != null) "" else " · " + tr("tap to walk it again"),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("cal_weather"),
            )
        }
    }
}

private fun moodFor(w: Weather) = when (w) {
    Weather.SUN -> OwlMood.CHEERING
    Weather.CLOUD -> OwlMood.HAPPY
    Weather.RAIN -> OwlMood.WORRIED
    Weather.STORM -> OwlMood.UPSET
}

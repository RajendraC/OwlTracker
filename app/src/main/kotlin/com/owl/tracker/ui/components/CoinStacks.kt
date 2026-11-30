package com.owl.tracker.ui.components

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.owl.tracker.core.Money
import com.owl.tracker.i18n.tr
import com.owl.tracker.ui.theme.LocalDarkTheme
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The owl's reactions setting ("lively", "calm" or "off"), provided at the root. */
val LocalOwlReacts = compositionLocalOf { "lively" }

/** At most this many coins in the tallest stack (or budget line). */
private const val MAX_COINS = 22
private const val MORE = "+more"
private val UNITS = longArrayOf(100, 200, 500, 1_000, 2_000, 5_000, 10_000, 20_000, 50_000, 1_00_000, 2_00_000, 5_00_000, 10_00_000).map { it * 100 }
private val OVER = Color(0xFFD9412C)

/** The value of one coin: a round amount that keeps the tallest stack within [MAX_COINS]. */
fun coinUnit(maxPaise: Long): Long = UNITS.firstOrNull { (maxPaise + it / 2) / it <= MAX_COINS } ?: UNITS.last()

/** How many coins [paise] makes (at least one for any spending). */
fun coinsFor(paise: Long, unit: Long): Int = if (paise <= 0) 0 else max(1, ((paise + unit / 2) / unit).toInt())

private class CoinStack(val id: String, val name: String, val color: Color, val paise: Long, val icon: String?, val budget: Long?) {
    val over get() = budget != null && paise > budget
}

/** What the owl says about one stack, in the strip above the stacks. */
private fun stackLine(s: CoinStack): String {
    val b = s.budget
    return when {
        b == null -> tr("{0}: {1} this month", s.name, Money.formatInr(s.paise))
        s.paise > b -> tr("{0} went {1} over its budget", s.name, Money.formatInr(s.paise - b))
        s.paise >= b * 0.9 -> tr("{0} is close: {1} left", s.name, Money.formatInr(b - s.paise))
        else -> tr("{0}: {1} left of {2}", s.name, Money.formatInr(b - s.paise), Money.formatInr(b))
    }
}

private val GOLD = listOf(Color(0xFFFFF1B8), Color(0xFFF2C94C), Color(0xFFD9A21E), Color(0xFFB07C10))
private val ROSE = listOf(Color(0xFFFFD9CF), Color(0xFFE8907A), Color(0xFFC9533D), Color(0xFF9A3422))
private val SILVER = listOf(Color(0xFFF4F1EC), Color(0xFFD6CFC5), Color(0xFFB3AA9E), Color(0xFF8E8578))

/**
 * Home's "Where it went" (1.9.38 coin stacks; calmer in 1.9.40, the user's pick "C1"). Each of the six biggest
 * categories is a stack of gold coins, one coin a round amount; the rest share a silver "+N" stack. A dashed line
 * marks each budget and coins past it are rose-gold, with the over amount in red under the stack. Nothing floats
 * over the stacks: the owl sits in a strip above them and says one line. When the card comes into view the coins
 * drop in and the owl goes through the stacks once, biggest first (each one lit up as it speaks), then settles on
 * the one most over. A tap picks a stack ([picked]); a second tap opens it. Still with "Remove animations", under
 * tests, and when the owl's reactions are Calm (face only) or Off.
 */
@Composable
fun CoinStacksStage(
    items: List<OrbitItem>,
    say: OwlSay,
    picked: String?,
    actKey: Any?,
    sweepKey: Any?,
    onTap: (RingHit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = LocalDarkTheme.current
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val reacts = LocalOwlReacts.current
    val noMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f || !com.owl.tracker.ui.AppViewModel.greetingsOn
    }
    val still = noMotion || reacts != "lively"
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val overRed = if (dark) Color(0xFFFFB4A8) else Color(0xFFB23A23)

    val shown = items.take(6)
    val rest = items.drop(6)
    val stacks = shown.map { CoinStack(it.id, it.name, it.color, it.paise, it.icon, it.use?.takeIf { u -> u > 0f }?.let { u -> (it.paise / u).toLong() }) } +
        if (rest.isNotEmpty()) listOf(CoinStack(MORE, "+${rest.size}", Color(0xFFB9AFA4), rest.sumOf { it.paise }, null, null)) else emptyList()
    val unit = coinUnit(stacks.maxOfOrNull { max(it.paise, it.budget ?: 0) } ?: 1)
    val counts = stacks.map { coinsFor(it.paise, unit) }
    val lines = stacks.map { s -> s.budget?.let { b -> coinsFor(b, unit) } }
    val overIdx = stacks.indices.filter { stacks[it].over }.maxByOrNull { stacks[it].paise - (stacks[it].budget ?: 0) }
    val overCount = shown.indices.count { stacks[it].over }
    val budgeted = shown.indices.count { stacks[it].budget != null }

    var seen by remember(sweepKey) { mutableStateOf(false) }
    val drop = remember(sweepKey) { Animatable(if (still) 1f else 0f) }
    val totalCoins = counts.sum()
    LaunchedEffect(seen, sweepKey) { if (seen && !still) drop.animateTo(1f, tween(900 + totalCoins * 14, easing = LinearEasing)) }
    var tourAt by remember(sweepKey) { mutableStateOf<Int?>(null) }
    LaunchedEffect(seen, sweepKey, stacks.size) {
        if (!seen || still) return@LaunchedEffect
        delay(900L + totalCoins * 14)
        for (i in shown.indices.sortedByDescending { stacks[it].paise }) { tourAt = i; delay(1500) }
        tourAt = null
    }
    val pickedIdx = stacks.indexOfFirst { it.id == picked }.takeIf { it >= 0 }
    val lit = pickedIdx ?: tourAt ?: overIdx
    val litStack = lit?.let { stacks.getOrNull(it) }?.takeIf { it.id != MORE }
    val mood = when {
        pickedIdx != null -> say.mood
        litStack != null -> OwlMood.of(litStack.paise, litStack.budget)
        else -> say.mood
    }
    val line = when {
        litStack != null -> stackLine(litStack)
        budgeted == 0 -> tr("Taller stack, bigger spend")
        else -> tr("All {0} within budget", shown.size)
    }

    Column(
        modifier.fillMaxWidth().onGloballyPositioned {
            if (!seen) { val b = it.boundsInWindow(); if (b.height >= it.size.height * 0.35f) seen = true }
        },
    ) {
        // The owl's strip: one line about the lit stack
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(if (dark) Color(0xFF3A2E24) else Color(0xFFFFF3E2))
                .clickable(onClickLabel = tr("Back to the month")) { onTap(RingHit.Middle) }
                .padding(horizontal = 10.dp, vertical = 6.dp).testTag("orbit_owl"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MoodOwl(mood, 34.dp, dark = dark, playKey = Triple(actKey, lit, tourAt), still = reacts != "lively" || noMotion)
            Text(
                line, Modifier.weight(1f).testTag("owl_words"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
                color = if (litStack?.over == true) overRed else MaterialTheme.colorScheme.onSurface, maxLines = 2,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            val density = LocalDensity.current
            val maxW = maxWidth
            val k = min(1f, maxW.value / 300f)
            val n = stacks.size.coerceAtLeast(1)
            val tallest = stacks.indices.maxOfOrNull { max(counts[it], lines[it] ?: 0) } ?: 0
            val belowH = 74f
            val stageH = ((belowH + tallest * 6f + 12f + 10f) * k).coerceIn(140f * k, 230f * k).dp
            val slot = maxW / n
            val stackW = min(36f, slot.value * 0.72f).dp
            val pitch = 6.dp * k
            val coinH = 10.dp * k
            val px = { d: androidx.compose.ui.unit.Dp -> with(density) { d.toPx() } }
            val baseY = px(stageH) - px((belowH * k).dp)
            fun cx(i: Int) = px(slot) * (i + 0.5f)
            Box(
                Modifier.fillMaxWidth().height(stageH)
                    .semantics { contentDescription = tr("Spending by category, in coin stacks: ") + shown.joinToString { "${it.name} ${Money.formatInr(it.paise)}" } }
                    .testTag("orbit"),
            ) {
                Canvas(Modifier.fillMaxWidth().height(stageH).testTag("budget_track")) {
                    drawRoundRect(if (dark) Color(0xFF4A3D33) else Color(0xFFEADCC8), Offset(0f, baseY), Size(size.width, 4.dp.toPx() * k), CornerRadius(2.dp.toPx()))
                    stacks.forEachIndexed { i, s ->
                        val w = stackW.toPx()
                        val x0 = cx(i) - w / 2f
                        val p = (drop.value * (1f + 0.1f * n) - 0.1f * i).coerceIn(0f, 1f)
                        val showing = counts[i] * p
                        val whole = showing.toInt()
                        val falling = showing - whole
                        val last = min(counts[i] - 1, if (falling > 0f) whole else whole - 1)
                        for (j in 0..last) {
                            val fallOff = if (j == whole) (1f - falling) * 40.dp.toPx() else 0f
                            val y = baseY - j * pitch.toPx() - coinH.toPx() - fallOff
                            val g = when {
                                s.id == MORE -> SILVER
                                lines[i] != null && j >= lines[i]!! -> ROSE
                                else -> GOLD
                            }
                            // The coin's edge, then its face (light at the top, deep at the rim), and a glint
                            drawOval(g[3], Offset(x0, y + 2.dp.toPx() * k), Size(w, coinH.toPx()))
                            drawOval(androidx.compose.ui.graphics.Brush.verticalGradient(g.take(3), startY = y, endY = y + coinH.toPx()), Offset(x0, y), Size(w, coinH.toPx()))
                            drawOval(Color.White.copy(alpha = 0.3f), Offset(x0 + w * 0.2f, y + coinH.toPx() * 0.15f), Size(w * 0.45f, coinH.toPx() * 0.28f))
                        }
                        lines[i]?.let { b ->
                            val y = baseY - b * pitch.toPx() - 2.dp.toPx()
                            drawLine(
                                if (dark) Color(0xFFBFAE9C) else Color(0xFF9B8571), Offset(x0 - 5.dp.toPx(), y), Offset(x0 + w + 5.dp.toPx(), y),
                                strokeWidth = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
                            )
                        }
                    }
                }
                stacks.forEachIndexed { i, s ->
                    val isLit = i == lit
                    Box(
                        Modifier.offset { IntOffset((px(slot) * i).roundToInt(), 0) }.width(slot).fillMaxHeight()
                            .then(if (s.id == MORE) Modifier else Modifier.clickable(onClickLabel = if (i == pickedIdx) tr("Open {0}", s.name) else tr("See how {0} is doing", s.name), role = Role.Button) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onTap(RingHit.Slice(s.id))
                            })
                            .semantics {
                                contentDescription = if (s.id == MORE) tr("{0} more categories", rest.size) else
                                    s.name + ", " + Money.formatInr(s.paise) + when {
                                        s.budget == null -> ""
                                        s.over -> ", " + tr("{0} over its budget", Money.formatInr(s.paise - s.budget))
                                        else -> ", " + tr("{0}% of its budget", (s.paise * 100 / s.budget.coerceAtLeast(1)).toInt())
                                    }
                            }
                            .testTag("orbit_${s.id}"),
                    ) {
                        // Under the stack, never over it: from just below the shelf down
                        Column(
                            Modifier.align(Alignment.TopCenter).offset { IntOffset(0, (baseY + 7.dp.toPx() * k).roundToInt()) }.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Box(
                                (if (isLit) Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)) else Modifier).padding(2.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (s.id == MORE) Text(s.name, fontSize = 12.sp * k, fontWeight = FontWeight.ExtraBold, color = muted, modifier = Modifier.padding(4.dp))
                                else CategoryBadge(s.icon, s.color, 24.dp * k)
                            }
                            Text(Money.formatShort(s.paise), fontSize = 10.sp * k.coerceAtLeast(0.9f), fontWeight = FontWeight.Bold, maxLines = 1, color = muted)
                            if (s.over) Text(
                                "+" + Money.formatShort(s.paise - (s.budget ?: 0)), fontSize = 10.sp * k.coerceAtLeast(0.9f), fontWeight = FontWeight.ExtraBold,
                                maxLines = 1, color = overRed, modifier = Modifier.testTag("stack_over_${s.id}"),
                            ) else Text(" ", fontSize = 10.sp * k.coerceAtLeast(0.9f))
                        }
                    }
                }
            }
        }
        Text(
            when {
                budgeted == 0 -> tr("Taller stack, bigger spend")
                overCount > 0 -> tr("{0} of {1} over budget", overCount, shown.size)
                else -> tr("All {0} within budget", shown.size)
            },
            Modifier.fillMaxWidth().padding(top = 4.dp).testTag("orbit_note"),
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
            color = if (overCount > 0) Color(0xFFD32F2F) else if (budgeted == 0) muted else Color(0xFF2E7D32),
        )
        Text(
            tr("Each coin is {0} · dashed line is the budget", Money.formatInr(unit)),
            Modifier.fillMaxWidth().padding(top = 2.dp).testTag("coin_value"),
            style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, color = muted,
        )
    }
}

package com.owl.tracker.ui.components

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.owl.tracker.i18n.tr
import com.owl.tracker.nudge.WidgetMood
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Which ring Home's owl stands over. */
enum class OwlSpot { SPENT, INVEST }

/** The widget owl's frames for a mood (2.5: Home plays the very same pictures, outline and all). */
private fun framesOf(m: WidgetMood): Pair<IntArray, IntArray> = when (m) {
    WidgetMood.PROUD -> OwlFrames.PROUD to OwlFrames.PROUD_MS
    WidgetMood.HAPPY -> OwlFrames.HAPPY to OwlFrames.HAPPY_MS
    WidgetMood.CALM -> OwlFrames.CALM to OwlFrames.CALM_MS
    WidgetMood.ANXIOUS -> OwlFrames.ANXIOUS to OwlFrames.ANXIOUS_MS
    WidgetMood.WORRIED -> OwlFrames.WORRIED to OwlFrames.WORRIED_MS
    WidgetMood.SAD -> OwlFrames.SAD to OwlFrames.SAD_MS
    WidgetMood.ANGRY -> OwlFrames.ANGRY to OwlFrames.ANGRY_MS
}

/** Plays [frames] for [ms] each, looping; the first frame only when not [play]. */
@Composable
private fun FrameOwl(frames: IntArray, ms: IntArray, play: Boolean, modifier: Modifier = Modifier) {
    var i by remember(frames) { mutableIntStateOf(0) }
    if (play) LaunchedEffect(frames) { while (true) { delay(ms[i].toLong()); i = (i + 1) % frames.size } }
    Image(painterResource(frames[i.coerceIn(0, frames.size - 1)]), contentDescription = null, modifier = modifier)
}

/**
 * 2.5 (the user's option B, 5 Dec): the owl stands on the budget card's top edge, over one of the rings, acting out
 * its mood, with a line in a bubble. The first time Home shows after the app opens it walks in from the left; a tap
 * sends it hopping to the other ring. Its strip has room for the owl and the bubble (the bubble can grow taller for
 * longer languages), so neither is ever cut off. With "Remove animations" (and under tests) it simply stands there.
 * The rings' centres are a quarter and three quarters across the card, inside its [cardPadding].
 */
@Composable
fun HomeOwl(
    spentMood: WidgetMood, investMood: WidgetMood, spentLine: String, investLine: String, start: OwlSpot,
    hasInvest: Boolean, onInvestLine: (() -> Unit)?, modifier: Modifier = Modifier, cardPadding: androidx.compose.ui.unit.Dp = 16.dp,
) {
    val context = LocalContext.current
    val still = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f || !com.owl.tracker.ui.AppViewModel.greetingsOn }
    // Where the month says the owl should stand, until a tap picks the other ring
    var picked by rememberSaveable { mutableStateOf<OwlSpot?>(null) }
    val spot = (picked ?: start).let { if (!hasInvest) OwlSpot.SPENT else it }
    val scope = rememberCoroutineScope()
    BoxWithConstraints(modifier.fillMaxWidth().heightIn(min = 74.dp)) {
        val owlW = 60.dp
        val owlH = 67.dp
        val inner = maxWidth - cardPadding * 2
        fun xOf(s: OwlSpot) = (cardPadding + inner * (if (s == OwlSpot.SPENT || !hasInvest) 0.25f else 0.75f) - owlW / 2).value
        val walkIn = !still && !walked
        val x = remember { Animatable(if (walkIn) -owlW.value else xOf(spot)) }
        var walking by remember { mutableStateOf(walkIn) }
        var hopFrom by remember { mutableStateOf<Float?>(null) }
        LaunchedEffect(Unit) {
            if (walkIn) {
                x.animateTo(xOf(spot), tween(2400, easing = LinearOutSlowInEasing))
                walked = true
            } else x.snapTo(xOf(spot))
            walking = false
        }
        LaunchedEffect(maxWidth, spot) { if (!walking && hopFrom == null) x.snapTo(xOf(spot)) }
        val target = xOf(spot)
        // Up and down: a little bob while walking, an arc while hopping
        val lift = when {
            walking -> 5f * abs(sin(x.value / 9f))
            hopFrom != null -> {
                val from = hopFrom!!
                val p = if (target != from) ((x.value - from) / (target - from)).coerceIn(0f, 1f) else 1f
                30f * sin(PI.toFloat() * p)
            }
            else -> 0f
        }
        val mood = if (walking) WidgetMood.CALM else if (spot == OwlSpot.SPENT) spentMood else investMood
        val (frames, ms) = framesOf(mood)
        val line = if (spot == OwlSpot.SPENT) spentLine else investLine
        FrameOwl(
            frames, ms, play = !still,
            modifier = Modifier.align(Alignment.BottomStart).offset(x = x.value.dp, y = (-lift).dp).size(owlW, owlH)
                .clickable(enabled = hasInvest && !walking, onClickLabel = tr("Ask the owl about the other ring")) {
                    val from = x.value
                    val next = if (spot == OwlSpot.SPENT) OwlSpot.INVEST else OwlSpot.SPENT
                    picked = next
                    hopFrom = from
                    scope.launch { x.animateTo(xOf(next), tween(if (still) 0 else 700)); hopFrom = null }
                }
                .semantics { contentDescription = tr("The owl: {0}", line) }
                .testTag("home_owl"),
        )
        if (!walking && hopFrom == null) {
            val owlRight = (target.dp + owlW)
            val onLeft = spot == OwlSpot.SPENT || !hasInvest
            val bubbleMod = if (onLeft) Modifier.align(Alignment.BottomStart).padding(start = owlRight + 4.dp, end = 8.dp, bottom = 22.dp)
            else Modifier.align(Alignment.BottomEnd).padding(start = 8.dp, end = maxWidth - target.dp + 4.dp, bottom = 22.dp)
            val tappable = spot == OwlSpot.INVEST && onInvestLine != null
            Text(
                line,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = Color(0xFF5A2F14),
                modifier = bubbleMod.widthIn(max = 260.dp).shadow(3.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFFFFFBF3))
                    .then(if (tappable) Modifier.clickable(onClickLabel = tr("Set a monthly invest goal")) { onInvestLine?.invoke() } else Modifier)
                    .padding(horizontal = 12.dp, vertical = 7.dp).testTag("owl_bubble"),
            )
        }
    }
}

/** Whether the owl has walked in since the app opened (it walks once a launch). */
private var walked = false

package com.owl.tracker.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import kotlin.math.sin

/**
 * 1.9.50: the owl family of small pictures, in the owl's own colours (its brown, wing tan, cream and beak orange),
 * drawn here so they look the same on every phone. The owl itself is always [OwlMark] (the user's rule: one owl).
 * Each is drawn in a 64 x 64 box centred on 0, like the mockups the user approved on 2 Dec.
 */
object OwlInk {
    val Brown = Color(0xFF5A2F14)
    val Tan = Color(0xFFCC8D54)
    val Light = Color(0xFFF5D9B4)
    val Cream = Color(0xFFFFF4E2)
    val Orange = Color(0xFFFF9A1F)
    val Gold = Color(0xFFFF9A1F)
    val GoldLight = Color(0xFFFFC36B)
    val GoldDark = Color(0xFFC66F00)
}

private class Box64(val scope: DrawScope) {
    val s = scope.size.minDimension / 64f
    val cx = scope.size.width / 2
    val cy = scope.size.height / 2
    fun o(x: Float, y: Float) = Offset(cx + x * s, cy + y * s)
    fun path(block: Path.() -> Unit) = Path().apply(block)
    fun Path.m(x: Float, y: Float) = moveTo(cx + x * s, cy + y * s)
    fun Path.l(x: Float, y: Float) = lineTo(cx + x * s, cy + y * s)
    fun Path.c(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) =
        cubicTo(cx + x1 * s, cy + y1 * s, cx + x2 * s, cy + y2 * s, cx + x * s, cy + y * s)
    fun oval(x: Float, y: Float, rx: Float, ry: Float, fill: Color, edge: Color? = null, w: Float = 1.4f) {
        scope.drawOval(fill, o(x - rx, y - ry), Size(2 * rx * s, 2 * ry * s))
        if (edge != null) scope.drawOval(edge, o(x - rx, y - ry), Size(2 * rx * s, 2 * ry * s), style = Stroke(w * s))
    }
    fun line(a: Offset, b: Offset, color: Color, w: Float) = scope.drawLine(color, a, b, w * s, StrokeCap.Round)
}

@Composable
private fun OwlCanvas(size: Dp, modifier: Modifier, background: Boolean, draw: Box64.() -> Unit) {
    Box(modifier.size(size).then(if (background) Modifier.clip(CircleShape).background(OwlInk.Cream) else Modifier), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) { Box64(this).draw() }
    }
}

/** A streak: a brown feather with a flame at its tip (the flame flickers when [lively]). */
@Composable
fun FeatherFlame(size: Dp, modifier: Modifier = Modifier, lively: Boolean = false, background: Boolean = true) {
    val t by if (lively) rememberInfiniteTransition(label = "flame").animateFloat(0f, 6.283f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "flick")
    else androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    OwlCanvas(size, modifier, background) {
        scope.drawPath(path { m(-12f, 22f); c(-5f, 6f, 4f, -6f, 15f, -20f); c(11f, -3f, 4f, 9f, -12f, 22f); close() }, OwlInk.Brown)
        scope.drawPath(path { m(-12f, 22f); c(-2f, 8f, 6f, -2f, 13f, -16f) }, OwlInk.Tan, style = Stroke(1.8f * s))
        line(o(-3f, 9f), o(-9f, 7f), OwlInk.Light, 1.4f)
        line(o(2f, 3f), o(-4f, 1f), OwlInk.Light, 1.4f)
        line(o(7f, -4f), o(1f, -6f), OwlInk.Light, 1.4f)
        val f = 1f + 0.08f * sin(t)
        scope.drawPath(path { m(15f, -26f * f); c(20f, -20f, 22f, -17f, 22f, -13f); c(22f, -6f, 8f, -6f, 8f, -13f); c(8f, -17f, 10f, -20f, 15f, -26f * f); close() }, OwlInk.Orange)
        scope.drawPath(path { m(15f, -17f * f); c(17f, -15f, 18.5f, -13f, 18.5f, -11f); c(18.5f, -7f, 11.5f, -7f, 11.5f, -11f); c(11.5f, -13f, 13f, -15f, 15f, -17f * f); close() }, OwlInk.Cream)
    }
}

/** Badges: an orange crest with a feather on it. */
@Composable
fun FeatherCrest(size: Dp, modifier: Modifier = Modifier) = OwlCanvas(size, modifier, false) {
    val shield = path { m(0f, -26f); l(20f, -12f); l(20f, 14f); l(0f, 28f); l(-20f, 14f); l(-20f, -12f); close() }
    scope.drawPath(shield, OwlInk.Orange)
    scope.drawPath(shield, OwlInk.Brown, style = Stroke(3f * s))
    scope.drawPath(path { m(-8f, 10f); c(-3f, -3f, 3f, -9f, 10f, -16f); c(7f, -3f, 1f, 4f, -8f, 10f); close() }, OwlInk.Brown)
}

/** Investing: a nest of golden eggs ([eggs] 0..1 lets them pop in); [empty] for a month with none. */
@Composable
fun NestEgg(size: Dp, modifier: Modifier = Modifier, eggs: Float = 1f, empty: Boolean = false, background: Boolean = true) =
    OwlCanvas(size, modifier, background) {
        if (!empty && eggs > 0f) {
            val e = eggs
            val dy = (1f - e) * 10f
            oval(-6f, 1f + dy, 7f * e, 9f * e, OwlInk.Gold, OwlInk.GoldDark)
            oval(7f, -1f + dy, 7f * e, 9.5f * e, OwlInk.GoldLight, OwlInk.GoldDark)
            oval(4f, -4f + dy, 2f * e, 3f * e, OwlInk.Cream)
        }
        val twig = if (empty) Color(0xFFE4D6C6) else OwlInk.Brown
        val mark = if (empty) Color(0xFFCDBBA6) else OwlInk.Tan
        scope.drawPath(path { m(-22f, 6f); c(-18f, 20f, 18f, 20f, 22f, 6f); c(14f, 12f, -14f, 12f, -22f, 6f); close() }, twig)
        line(o(-20f, 8f), o(-14f, 12f), mark, 1.6f)
        line(o(-10f, 12f), o(-5f, 14f), mark, 1.6f)
        line(o(6f, 13f), o(11f, 11f), mark, 1.6f)
        line(o(14f, 11f), o(20f, 7f), mark, 1.6f)
    }

/** Months in a row: three eggs, growing. */
@Composable
fun GrowingEggs(size: Dp, modifier: Modifier = Modifier) = OwlCanvas(size, modifier, true) {
    oval(-14f, 11f, 4f, 5f, OwlInk.Light, OwlInk.Tan, 1.2f)
    oval(-2f, 7f, 5.5f, 7f, OwlInk.GoldLight, OwlInk.GoldDark, 1.2f)
    oval(13f, 1f, 7.5f, 10f, OwlInk.Gold, OwlInk.GoldDark)
    line(o(-24f, 18f), o(24f, 18f), OwlInk.Brown, 3.2f)
}

/** A no-spend day: a quiet night, a crescent moon over a branch, stars twinkling when [lively]. */
@Composable
fun QuietNight(size: Dp, modifier: Modifier = Modifier, lively: Boolean = false) {
    val t by if (lively) rememberInfiniteTransition(label = "night").animateFloat(0f, 6.283f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart), label = "tw")
    else androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    OwlCanvas(size, modifier, true) {
        oval(0f, -4f, 16f, 16f, OwlInk.GoldLight)
        oval(8f, -10f, 14f, 14f, OwlInk.Cream)
        scope.drawPath(path { m(-22f, 15f); c(-12f, 7f, 0f, 19f, 12f, 11f) }, OwlInk.Brown, style = Stroke(3.2f * s, cap = StrokeCap.Round))
        listOf(Triple(-14f, -14f, 1.8f), Triple(18f, -21f, 1.5f), Triple(-4f, -24f, 1.2f)).forEachIndexed { i, (x, y, r) ->
            val k = r * (1f + 0.5f * sin(t + i * 2f))
            oval(x, y, k, k, OwlInk.GoldLight)
        }
    }
}

/** The app's own owl ([OwlMark]) on a cream circle with two little sparkles: proud of a good month. */
@Composable
fun ProudOwl(size: Dp, modifier: Modifier = Modifier, lively: Boolean = false) {
    val t by if (lively) rememberInfiniteTransition(label = "proud").animateFloat(0f, 6.283f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "sp")
    else androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(1.5f) }
    Box(modifier.size(size).clip(CircleShape).background(OwlInk.Cream), contentAlignment = Alignment.Center) {
        OwlMark(size * 0.84f)
        Canvas(Modifier.size(size)) {
            val b = Box64(this)
            listOf(Triple(-23f, -16f, 3.4f), Triple(21f, -19f, 2.6f)).forEachIndexed { i, (x, y, r) ->
                val k = r * (0.7f + 0.45f * (1f + sin(t + i * 1.7f)) / 2f)
                drawPath(b.path {
                    with(b) { m(x, y - k * 1.6f); l(x + k * .5f, y - k * .5f); l(x + k * 1.6f, y); l(x + k * .5f, y + k * .5f); l(x, y + k * 1.6f)
                        l(x - k * .5f, y + k * .5f); l(x - k * 1.6f, y); l(x - k * .5f, y - k * .5f); close() }
                }, OwlInk.Orange)
            }
        }
    }
}

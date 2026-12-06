package com.owl.tracker.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The welcome's festive touches, all drawn (no pictures): a marigold toran, diyas, kumkum footprints at the
 * threshold, a rangoli that fills in one ring per setup step, and the small things the owl explains with
 * (a kalash, a sealed letter, a tijori, a temple bell). Fixed colours: these screens look the same in dark mode.
 */
object Festive {
    val Cream = Color(0xFFFFF8EC)
    val Dawn = Color(0xFFFFD6A0)
    val Ink = Color(0xFF3C2214)
    val Soft = Color(0xFF805F46)
    val Marigold = Color(0xFFFF991F)
    val Marigold2 = Color(0xFFFFC428)
    val Kumkum = Color(0xFFB22234)
    val Leaf = Color(0xFF3C8246)
    val Brass = Color(0xFFC48C28)
    val Brass2 = Color(0xFFECBE5A)
    val Wood = Color(0xFF6E4628)
    val Button = Color(0xFF963C14)
    val Card = Color(0xFFFFFFFF)
    val Green = Color(0xFF28965A)
    val Faint = Color(0xFFDCC8B4)
}

/** A string of marigolds and mango leaves across the top of the screen. */
@Composable
fun Toran(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(52.dp)) {
        val u = 1.dp.toPx()
        drawLine(Color(0xFF965A28), Offset(0f, 8 * u), Offset(size.width, 8 * u), 1.5f * u)
        var i = 0
        var x = 6 * u
        while (x < size.width) {
            val leaf = Path().apply { moveTo(x, 8 * u); lineTo(x + 12 * u, 8 * u); lineTo(x + 6 * u, 30 * u); close() }
            drawPath(leaf, Festive.Leaf)
            if (i % 2 == 0) for (k in 0..2) {
                val c = Offset(x + 21 * u, 16 * u + k * 11 * u)
                drawCircle(if (k % 2 == 0) Festive.Marigold else Festive.Marigold2, 5.5f * u, c)
                drawCircle(Color(0xFFE67814), 2.2f * u, c)
            }
            x += 25 * u; i++
        }
    }
}

/** A clay lamp with a soft glow. */
@Composable
fun Diya(size: Dp = 56.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) { drawDiya(Offset(this.size.width * 0.42f, this.size.height * 0.72f), this.size.width / 120f) }
}

fun DrawScope.drawDiya(c: Offset, s: Float) {
    drawCircle(Brush.radialGradient(listOf(Color(0x88FFC850), Color(0x00FFC850)), Offset(c.x + 50 * s, c.y - 40 * s), 70 * s), 70 * s, Offset(c.x + 50 * s, c.y - 40 * s))
    drawArc(Color(0xFFBE5A28), 0f, 180f, true, Offset(c.x - 45 * s, c.y - 30 * s), Size(90 * s, 60 * s))
    val lip = Path().apply { moveTo(c.x + 34 * s, c.y); lineTo(c.x + 58 * s, c.y - 12 * s); lineTo(c.x + 42 * s, c.y + 5 * s); close() }
    drawPath(lip, Color(0xFFBE5A28))
    drawLine(Color(0xFFE6963C), Offset(c.x - 44 * s, c.y), Offset(c.x + 44 * s, c.y), 4 * s)
    drawOval(Color(0xFFFFBE28), Offset(c.x + 46 * s, c.y - 46 * s), Size(18 * s, 34 * s))
    drawOval(Color(0xFFFFF5C8), Offset(c.x + 51 * s, c.y - 35 * s), Size(8 * s, 18 * s))
}

/** Two kumkum footprints stepping in, as painted at a threshold to welcome good fortune home. */
fun DrawScope.drawFootprint(c: Offset, s: Float, right: Boolean) {
    val side = if (right) 1f else -1f
    drawOval(Festive.Kumkum, Offset(c.x - 13 * s, c.y - 30 * s), Size(26 * s, 32 * s))
    drawOval(Festive.Kumkum, Offset(c.x - 10 * s, c.y), Size(20 * s, 24 * s))
    listOf(Triple(-12f, -40f, 5.5f), Triple(-3f, -44f, 4.8f), Triple(5f, -43f, 4.4f), Triple(11f, -39f, 4f), Triple(15f, -33f, 3.6f)).forEach { (tx, ty, r) ->
        drawCircle(Festive.Kumkum, r * s, Offset(c.x - side * tx * s, c.y + ty * s))
    }
}

/** The arched doorway of the first screen, with footprints stepping in (the owl sits inside it). */
@Composable
fun Doorway(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height; val u = 1.dp.toPx()
        val dw = w * 0.5f; val left = (w - dw) / 2
        drawRoundRect(Color(0xFFC8965A), Offset(left, 4 * u), Size(dw, h - 8 * u), CornerRadius(dw / 2), style = Stroke(5 * u))
        // side by side at the threshold, below the owl
        drawFootprint(Offset(w / 2 - 16 * u, h - 18 * u), 0.46f * u, right = false)
        drawFootprint(Offset(w / 2 + 16 * u, h - 22 * u), 0.46f * u, right = true)
        drawDiya(Offset(left - dw * 0.34f, h - 30 * u), 0.62f * u)
        drawDiya(Offset(left + dw * 1.24f, h - 30 * u), 0.62f * u)
    }
}

/** A rangoli that grows one ring per step of setup: the progress bar of the welcome. */
@Composable
fun RangoliProgress(done: Int, total: Int = 4, modifier: Modifier = Modifier, width: Dp = 120.dp) {
    Canvas(modifier.size(width, width * 0.46f)) {
        val c = Offset(size.width / 2, size.height / 2); val r = size.width / 2 * 0.94f; val u = 1.dp.toPx()
        val cols = listOf(Festive.Kumkum, Festive.Marigold, Color(0xFF288C82), Color(0xFF823CA0))
        for (k in 0 until total) {
            val rr = r * (k + 1) / total; val n = 8 + k * 4
            for (j in 0 until n) {
                val a = 2 * PI * j / n + k * 0.2
                val p = Offset(c.x + (rr * cos(a)).toFloat(), c.y + (rr * 0.42f * sin(a)).toFloat())
                if (k < done) drawOval(cols[k % cols.size], Offset(p.x - (2.6f + k * 0.5f) * u, p.y - 1.6f * u), Size((5.2f + k) * u, 3.2f * u))
                else drawCircle(Festive.Faint, 1.3f * u, p)
            }
        }
        drawOval(if (done > 0) Festive.Kumkum else Festive.Faint, Offset(c.x - 4 * u, c.y - 2.4f * u), Size(8 * u, 4.8f * u))
    }
}

/** A brass kalash with mango leaves and a coconut, holding a bank alert: what the owl reads. */
@Composable
fun Kalash(modifier: Modifier = Modifier) {
    Canvas(modifier.size(56.dp)) {
        val s = size.width / 130f; val cx = size.width / 2; val cy = size.height * 0.62f
        drawOval(Festive.Brass, Offset(cx - 52 * s, cy - 36 * s), Size(104 * s, 96 * s))
        drawRect(Festive.Brass2, Offset(cx - 26 * s, cy - 56 * s), Size(52 * s, 24 * s))
        for (k in 0..4) {
            val leaf = Path().apply { moveTo(cx - 46 * s + k * 22 * s, cy - 54 * s); lineTo(cx - 37 * s + k * 22 * s, cy - 88 * s); lineTo(cx - 28 * s + k * 22 * s, cy - 54 * s); close() }
            drawPath(leaf, Festive.Leaf)
        }
        drawOval(Color(0xFF966428), Offset(cx - 22 * s, cy - 104 * s), Size(44 * s, 42 * s))
        drawRoundRect(Color.White, Offset(cx - 36 * s, cy), Size(72 * s, 30 * s), CornerRadius(6 * s))
        drawLine(Festive.Ink, Offset(cx - 24 * s, cy + 15 * s), Offset(cx + 24 * s, cy + 15 * s), 4 * s, StrokeCap.Round)
    }
}

/** A letter with a kumkum seal: what the owl never opens. */
@Composable
fun SealedLetter(modifier: Modifier = Modifier) {
    Canvas(modifier.size(56.dp)) {
        val s = size.width / 130f; val cx = size.width / 2; val cy = size.height / 2
        drawRect(Color(0xFFFAECD6), Offset(cx - 58 * s, cy - 38 * s), Size(116 * s, 76 * s))
        drawRect(Color(0xFFC8A078), Offset(cx - 58 * s, cy - 38 * s), Size(116 * s, 76 * s), style = Stroke(3 * s))
        val flap = Path().apply { moveTo(cx - 58 * s, cy - 38 * s); lineTo(cx, cy + 6 * s); lineTo(cx + 58 * s, cy - 38 * s) }
        drawPath(flap, Color(0xFFC8A078), style = Stroke(3 * s))
        drawCircle(Festive.Kumkum, 18 * s, Offset(cx, cy + 8 * s))
    }
}

/** A wooden tijori with a brass dial; [big] draws it as the last screen's centrepiece. */
@Composable
fun Tijori(modifier: Modifier = Modifier, size: Dp = 56.dp) {
    Canvas(modifier.size(size, size * 1.05f)) {
        val s = this.size.width / 130f; val w = this.size.width; val h = this.size.height
        drawRoundRect(Festive.Wood, Offset.Zero, Size(w, h), CornerRadius(12 * s))
        drawRoundRect(Festive.Brass2, Offset(12 * s, 12 * s), Size(w - 24 * s, h - 24 * s), CornerRadius(8 * s), style = Stroke(5 * s))
        val c = Offset(w / 2, h * 0.58f)
        drawCircle(Festive.Brass2, 22 * s, c)
        drawLine(Festive.Wood, c, Offset(c.x + 12 * s, c.y - 12 * s), 6 * s, StrokeCap.Round)
    }
}

/** A small brass temple bell: notifications, rung only when it matters. */
@Composable
fun TempleBell(modifier: Modifier = Modifier, size: Dp = 32.dp, rope: Boolean = false) {
    Canvas(modifier.size(size, if (rope) size * 1.5f else size)) {
        val s = this.size.width / 100f; val cx = this.size.width / 2
        val top = if (rope) this.size.height - 100 * s else 0f
        if (rope) drawLine(Color(0xFF965A28), Offset(cx, 0f), Offset(cx, top + 14 * s), 3 * s)
        val bell = Path().apply {
            moveTo(cx - 40 * s, top + 78 * s); lineTo(cx - 32 * s, top + 34 * s); quadraticTo(cx - 26 * s, top + 14 * s, cx, top + 12 * s)
            quadraticTo(cx + 26 * s, top + 14 * s, cx + 32 * s, top + 34 * s); lineTo(cx + 40 * s, top + 78 * s); close()
        }
        drawPath(bell, Festive.Brass)
        drawRoundRect(Festive.Brass2, Offset(cx - 46 * s, top + 74 * s), Size(92 * s, 10 * s), CornerRadius(5 * s))
        drawCircle(Color(0xFF966428), 9 * s, Offset(cx, top + 91 * s))
    }
}

package com.owl.tracker.nudge

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.owl.tracker.R
import com.owl.tracker.core.Money
import com.owl.tracker.i18n.tr
import java.time.temporal.ChronoUnit

/** 1.9.51: the month widget's sky, from how the month is going. */
enum class WidgetSky { SUN, RAIN, STORM }

/**
 * The widgets' words (1.9.51), worked out from a [MonthSnapshot]: the sky, and what the owl says. Hidden amounts
 * are never put in a line the owl says, so a private widget's words can always show.
 */
object WidgetWords {
    data class Month(val header: String, val big: String, val bigHidden: String, val sub: String, val say: String)

    /** Sunny on track; rain when spending runs more than a tenth ahead of the month; a storm past the budget. */
    fun sky(s: MonthSnapshot): WidgetSky {
        if (s.overall <= 0) return WidgetSky.SUN
        if (s.left < 0) return WidgetSky.STORM
        val elapsed = s.period.dayNumber(s.today).toDouble() / s.period.days
        return if (s.used > elapsed + 0.1) WidgetSky.RAIN else WidgetSky.SUN
    }

    fun month(s: MonthSnapshot): Month {
        val name = s.today.month.getDisplayName(java.time.format.TextStyle.FULL, com.owl.tracker.i18n.I18n.locale)
        val left = ChronoUnit.DAYS.between(s.today, s.period.endExclusive).toInt().coerceAtLeast(1)
        if (s.overall <= 0) {
            val big = tr("{0} spent", Money.formatInr(s.spent))
            return Month(tr("{0} so far", name), big, OwlWidgets.mask(big), today(s), tr("Set a budget and I'll keep watch."))
        }
        return when (sky(s)) {
            WidgetSky.STORM -> Month(tr("{0} · stormy", name), tr("Over by {0}", Money.formatInr(-s.left)), tr("Over budget"), today(s), tr("Over the budget. Let's go easy."))
            WidgetSky.RAIN -> tr("{0} left", Money.formatInr(s.left)).let { Month(tr("{0} · a bit rainy", name), it, OwlWidgets.mask(it), today(s), tr("A bit fast this month. Slow down?")) }
            WidgetSky.SUN -> tr("{0} left", Money.formatInr(s.left)).let {
                Month(tr("{0} · sunny so far", name), it, OwlWidgets.mask(it), today(s),
                    if (left <= 1) tr("Nicely on track. Last day of the month!") else tr("Nicely on track. {0} days to go.", left))
            }
        }
    }

    private fun today(s: MonthSnapshot): String = when {
        s.dayShare <= 0 -> tr("Today {0}", Money.formatInr(s.todaySpent))
        s.dayShare > s.todaySpent -> tr("{0} is yours today", Money.formatInr(s.dayShare - s.todaySpent))
        else -> tr("Today's share is used up")
    }

    /** The owl's note about today; amounts only when [show]. */
    fun today(s: MonthSnapshot, show: Boolean): String {
        if (s.todaySpent <= 0) return tr("A quiet day so far. Nice!")
        if (s.dayShare <= 0) return if (show) tr("{0} spent today.", Money.formatInr(s.todaySpent)) else tr("Some spending today.")
        val f = s.todaySpent.toDouble() / s.dayShare
        return when {
            f < 0.8 -> if (show) tr("{0} left for today.", Money.formatInr(s.dayShare - s.todaySpent)) else tr("Plenty left for today.")
            f <= 1.0 -> tr("Close to today's share. Easy now.")
            else -> tr("Over today's share. Tomorrow's a new day.")
        }
    }
}

/**
 * The month widget's picture (1.9.51): the budget ring, big, with the app's own owl inside it (the user's rule: one
 * owl). When it rains or storms the owl holds the red umbrella, the canopy and stick inside the ring (the user's
 * pick on 2 Dec). Drawn on a 150 x 150 grid, scaled to [size].
 */
object WidgetScene {
    private var owl: Bitmap? = null

    fun draw(context: Context, size: Int, sky: WidgetSky, used: Double): Bitmap {
        val n = size.coerceAtLeast(1)
        val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val k = n / 150f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 12 * k; strokeCap = Paint.Cap.ROUND }
        val box = RectF(13 * k, 13 * k, 137 * k, 137 * k)
        p.color = 0xFFFFF4E2.toInt()
        c.drawArc(box, 0f, 360f, false, p)
        val f = if (sky == WidgetSky.STORM) 1.0 else used.coerceIn(0.0, 1.0)
        if (f > 0) {
            p.color = when (sky) { WidgetSky.SUN -> 0xFF4CAF6A.toInt(); WidgetSky.RAIN -> 0xFFEF9F27.toInt(); WidgetSky.STORM -> 0xFFE24B4A.toInt() }
            c.drawArc(box, -90f, (f * 360).toFloat().coerceAtMost(359.5f), false, p)
        }
        val bird = owl ?: BitmapFactory.decodeResource(context.resources, R.drawable.owl_mascot).also { owl = it }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (sky == WidgetSky.SUN) {
            c.drawBitmap(bird, null, RectF(39 * k, 39 * k, 111 * k, 111 * k), fill)
            return b
        }
        // The umbrella first (the owl's wing is in front of the stick's foot), then the owl
        val ink = if (sky == WidgetSky.STORM) 0xFFFFF4E2.toInt() else 0xFF5A2F14.toInt()
        val stick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * k; strokeCap = Paint.Cap.ROUND; color = ink }
        val hook = Path().apply { moveTo(99 * k, 48 * k); lineTo(99 * k, 96 * k); quadTo(99 * k, 102 * k, 94 * k, 102 * k) }
        c.drawPath(hook, stick)
        c.drawLine(75 * k, 28 * k, 75 * k, 25 * k, stick)
        val canopy = Path().apply {
            moveTo(43 * k, 48 * k)
            arcTo(RectF(43 * k, 28 * k, 107 * k, 68 * k), 180f, 180f)
            var x = 107f
            repeat(6) { quadTo((x - 5.33f) * k, 44.4f * k, (x - 10.67f) * k, 48 * k); x -= 10.67f }
            close()
        }
        c.drawPath(canopy, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE24B4A.toInt() })
        c.drawBitmap(bird, Rect(0, 0, bird.width, bird.height), RectF(42 * k, 52 * k, 106 * k, 116 * k), fill)
        return b
    }
}

/** Each widget's privacy (1.9.51): amounts hidden unless the person chose to show them; a peek lasts 10 seconds. */
object WidgetPrivacy {
    private const val PEEK_MS = 10_000L
    private fun prefs(context: Context) = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    fun alwaysShow(context: Context, id: Int) = prefs(context).getBoolean("show_$id", false)
    fun setAlwaysShow(context: Context, id: Int, show: Boolean) = prefs(context).edit().putBoolean("show_$id", show).apply()
    fun peeking(context: Context, id: Int) = prefs(context).getLong("peek_$id", 0L) > System.currentTimeMillis()
    fun showing(context: Context, id: Int) = alwaysShow(context, id) || peeking(context, id)

    fun peek(context: Context, id: Int) {
        prefs(context).edit().putLong("peek_$id", System.currentTimeMillis() + PEEK_MS).apply()
        // Hide again on its own (Android may run this a little later than asked)
        val i = Intent(context, WidgetPeekReceiver::class.java).setAction(WidgetPeekReceiver.HIDE).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        val pi = PendingIntent.getBroadcast(context, 7400 + id, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        runCatching { (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + PEEK_MS, pi) }
    }

    fun hide(context: Context, id: Int) = prefs(context).edit().remove("peek_$id").apply()

    fun forget(context: Context, ids: IntArray) = prefs(context).edit().apply { ids.forEach { remove("show_$it"); remove("peek_$it") } }.apply()
}

/** The eye on a widget: peek at its amounts, or hide them again (also sent by the alarm after 10 seconds). */
class WidgetPeekReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID || !OwlWidgets.isOurs(context, id)) return
        when (intent.action) {
            PEEK -> WidgetPrivacy.peek(context, id)
            HIDE -> WidgetPrivacy.hide(context, id)
            else -> return
        }
        OwlWidgets.refreshAsync(context, goAsync())
    }

    companion object {
        const val PEEK = "com.owl.tracker.widget.PEEK"
        const val HIDE = "com.owl.tracker.widget.HIDE"
    }
}

/**
 * "Show amounts on this widget?" (1.9.51), when a widget is added, and from its pencil later. Only saves that choice,
 * and only for a widget of this app.
 */
class WidgetSetupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID || !OwlWidgets.isOurs(this, id)) { finish(); return }
        fun done(show: Boolean) {
            WidgetPrivacy.setAlwaysShow(this, id, show)
            OwlWidgets.refreshAsync(this)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
            finish()
        }
        setContent {
            com.owl.tracker.ui.theme.OwlTrackerTheme {
                AlertDialog(
                    onDismissRequest = { done(WidgetPrivacy.alwaysShow(this, id)) },
                    icon = { com.owl.tracker.ui.components.OwlMark(44.dp) },
                    title = { Text(tr("Show amounts on this widget?")) },
                    text = {
                        Text(tr("Anyone who sees your home screen sees this widget. Hidden amounts show as dots; tap the eye to see them for a few seconds. The owl still says how it's going."),
                            style = MaterialTheme.typography.bodyMedium)
                    },
                    confirmButton = {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { done(false) }, modifier = Modifier.fillMaxWidth().testTag("widget_hide")) { Text(tr("Hide, peek with the eye")) }
                            OutlinedButton(onClick = { done(true) }, modifier = Modifier.fillMaxWidth().testTag("widget_show")) { Text(tr("Show amounts")) }
                        }
                    },
                )
            }
        }
    }
}


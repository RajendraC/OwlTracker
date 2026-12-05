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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.unit.dp
import com.owl.tracker.R
import com.owl.tracker.core.Money
import com.owl.tracker.i18n.tr
import java.time.temporal.ChronoUnit

/**
 * 2.4: how the owl feels about the month (the user's pick, 5 Dec: the owl's face instead of rain and storms). The ring
 * goes green, amber or red with it.
 */
enum class WidgetMood(val ring: Int) {
    PROUD(0xFF4CAF6A.toInt()), HAPPY(0xFF4CAF6A.toInt()), CALM(0xFF4CAF6A.toInt()),
    ANXIOUS(0xFFEF9F27.toInt()), WORRIED(0xFFEF9F27.toInt()), SAD(0xFFE24B4A.toInt()), ANGRY(0xFFE24B4A.toInt());

    companion object {
        /** From how much of the budget is used (goals' set-aside counted) against how much of the month has gone; shared with Home's owl (2.5). */
        fun of(used: Double, elapsed: Double, hasBudget: Boolean): WidgetMood = when {
            !hasBudget -> CALM
            used > 1.25 -> ANGRY
            used > 1.0 -> SAD
            used >= 0.9 -> WORRIED
            used > elapsed + 0.1 -> ANXIOUS
            used <= elapsed - 0.15 -> PROUD
            used < elapsed - 0.03 -> HAPPY
            else -> CALM
        }
    }

    /** The owl's moving picture for this mood (made by tools/make_widget_owl.py). */
    val view: Int get() = when (this) {
        PROUD -> R.id.widget_owl_proud; HAPPY -> R.id.widget_owl_happy; CALM -> R.id.widget_owl_calm; ANXIOUS -> R.id.widget_owl_anxious
        WORRIED -> R.id.widget_owl_worried; SAD -> R.id.widget_owl_sad; ANGRY -> R.id.widget_owl_angry
    }
}

/** 2.4: the widgets' sky follows the clock: morning 6–10, day 10–17, evening 17–19:30, night after. */
enum class WidgetTime(val background: Int, val small: Int) {
    MORNING(R.drawable.widget_sky_morning, R.drawable.widget_small_morning), DAY(R.drawable.widget_sky_day, R.drawable.widget_small_day),
    EVENING(R.drawable.widget_sky_evening, R.drawable.widget_small_evening), NIGHT(R.drawable.widget_sky_night, R.drawable.widget_small_night);

    val dark get() = this == NIGHT

    companion object {
        /** The times the sky changes, in minutes after midnight. */
        val CHANGES = listOf(6 * 60, 10 * 60, 17 * 60, 19 * 60 + 30)

        fun of(now: java.time.LocalDateTime): WidgetTime {
            val m = now.hour * 60 + now.minute
            return when {
                m < CHANGES[0] || m >= CHANGES[3] -> NIGHT
                m < CHANGES[1] -> MORNING
                m < CHANGES[2] -> DAY
                else -> EVENING
            }
        }
    }
}

/**
 * The widgets' words (1.9.51), worked out from a [MonthSnapshot]: the owl's mood, and what it says. Hidden amounts
 * are never put in a line the owl says, so a private widget's words can always show.
 */
object WidgetWords {
    data class Month(val header: String, val big: String, val bigHidden: String, val sub: String, val say: String)

    /**
     * Proud: well under the days gone; happy: under them; calm: about level; anxious: more than a tenth ahead of the
     * days; worried: nearly all of it used; sad: over by up to a quarter; angry: further over. No budget: calm.
     */
    fun mood(s: MonthSnapshot): WidgetMood =
        WidgetMood.of(s.used, s.period.dayNumber(s.today).toDouble() / s.period.days, s.overall > 0)

    fun month(s: MonthSnapshot): Month {
        val name = s.today.month.getDisplayName(java.time.format.TextStyle.FULL, com.owl.tracker.i18n.I18n.locale)
        val left = ChronoUnit.DAYS.between(s.today, s.period.endExclusive).toInt().coerceAtLeast(1)
        if (s.overall <= 0) {
            val big = tr("{0} spent", Money.formatInr(s.spent))
            return Month(tr("{0} so far", name), big, OwlWidgets.mask(big), today(s), tr("Set a budget and I'll keep watch."))
        }
        val togo = if (left <= 1) tr("Last day of the month!") else tr("{0} days to go.", left)
        fun leftOf(header: String, say: String) = tr("{0} left", Money.formatInr(s.left)).let { Month(header, it, OwlWidgets.mask(it), today(s), say) }
        fun over(header: String, say: String) = Month(header, tr("Over by {0}", Money.formatInr(-s.left)), tr("Over budget"), today(s), say)
        return when (mood(s)) {
            WidgetMood.PROUD -> leftOf(tr("{0} · going great", name), tr("Look at you! {0}", togo))
            WidgetMood.HAPPY -> leftOf(tr("{0} · on track", name), tr("Nicely on track. {0}", togo))
            WidgetMood.CALM -> leftOf(tr("{0} · steady", name), tr("All steady. {0}", togo))
            WidgetMood.ANXIOUS -> leftOf(tr("{0} · a bit fast", name), tr("Spending a bit fast. Slow down?"))
            WidgetMood.WORRIED -> leftOf(tr("{0} · nearly used", name), tr("Not much left. Careful now."))
            WidgetMood.SAD -> over(tr("{0} · a little over", name), tr("A little over. We'll make it up."))
            WidgetMood.ANGRY -> over(tr("{0} · well over", name), tr("Way over! Pause the extras."))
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
    private var bitmap: Bitmap? = null

    /** A small picture in the ring's lower left, for the cards past the month (1.9.53). */
    enum class Badge { NONE, CALENDAR, SPROUT }

    /**
     * [owl] false (1.9.53): the ring and umbrella only, the owl is drawn over it by the home screen (it moves).
     * [ringColor] for the cards past the month; [day] is the calendar badge's date.
     */
    fun draw(context: Context, size: Int, used: Double, owl: Boolean = true, ringColor: Int = 0xFF4CAF6A.toInt(), badge: Badge = Badge.NONE, day: Int = 0, invest: Double? = null, dark: Boolean = false): Bitmap {
        val n = size.coerceAtLeast(1)
        val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val k = n / 150f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 12 * k; strokeCap = Paint.Cap.ROUND }
        val box = RectF(13 * k, 13 * k, 137 * k, 137 * k)
        p.color = if (dark) 0xFF464878.toInt() else 0xFFFFF4E2.toInt()
        c.drawArc(box, 0f, 360f, false, p)
        val f = used.coerceIn(0.0, 1.0)
        if (f > 0) {
            p.color = ringColor
            c.drawArc(box, -90f, (f * 360).toFloat().coerceAtMost(359.5f), false, p)
        }
        // 2.3: the invest ring, inside the spending one (purple, towards the month's invest goal); the owl stays inside both
        if (invest != null) {
            val ip = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 7 * k; strokeCap = Paint.Cap.ROUND }
            val ib = RectF(28 * k, 28 * k, 122 * k, 122 * k)
            ip.color = if (dark) 0xFF5A5096.toInt() else 0x2E7B5CD6; c.drawArc(ib, 0f, 360f, false, ip)
            if (invest > 0) { ip.color = if (dark) 0xFFAA91FF.toInt() else 0xFF7B5CD6.toInt(); c.drawArc(ib, -90f, (invest.coerceIn(0.0, 1.0) * 360).toFloat().coerceAtMost(359.5f), false, ip) }
        }
        badge(c, k, badge, day)
        if (owl) {
            val bird = bitmap ?: BitmapFactory.decodeResource(context.resources, R.drawable.owl_mascot).also { bitmap = it }
            c.drawBitmap(bird, null, RectF(39 * k, 39 * k, 111 * k, 111 * k), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        }
        return b
    }

    private fun badge(c: Canvas, k: Float, badge: Badge, day: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (badge) {
            Badge.NONE -> {}
            Badge.CALENDAR -> {
                // A little calendar page: red top, the day it's due
                p.color = 0xFFFFFFFF.toInt(); c.drawRoundRect(RectF(4 * k, 104 * k, 38 * k, 142 * k), 6 * k, 6 * k, p)
                p.color = 0xFFE5533D.toInt(); c.drawRoundRect(RectF(4 * k, 104 * k, 38 * k, 115 * k), 6 * k, 6 * k, p)
                c.drawRect(RectF(4 * k, 110 * k, 38 * k, 115 * k), p)
                p.color = 0xFF2B1A10.toInt(); p.textSize = 17 * k; p.textAlign = Paint.Align.CENTER; p.isFakeBoldText = true
                c.drawText("$day", 21 * k, 135 * k, p)
            }
            Badge.SPROUT -> {
                // The money garden's plant (1.9.52)
                p.color = 0xFF3B6D11.toInt(); p.strokeWidth = 3 * k; p.strokeCap = Paint.Cap.ROUND
                c.drawLine(22 * k, 142 * k, 22 * k, 118 * k, p)
                p.color = 0xFF639922.toInt(); c.drawOval(RectF(8 * k, 116 * k, 22 * k, 125 * k), p)
                p.color = 0xFF97C459.toInt(); c.drawOval(RectF(22 * k, 112 * k, 36 * k, 121 * k), p)
                p.color = 0xFFEF9F27.toInt(); c.drawCircle(22 * k, 111 * k, 3.5f * k, p)
            }
        }
    }

    /**
     * Where the moving owl goes over this picture, as padding in [sizeDp] (left, top, right, bottom): the frames are
     * x 150..1100, y -26..1044 in the owl's units, its 870 box (x 190..1060, y 174..1044) on the ring's owl spot.
     */
    fun owlPadding(sizeDp: Float): FloatArray {
        val k = sizeDp / 150f
        val (x0, y0, side) = Triple(39f, 39f, 72f)
        val u = side * k / 870f
        val left = x0 * k - 40f * u
        val top = y0 * k - 200f * u
        val w = 950f * u
        val h = 1070f * u
        return floatArrayOf(left, top, sizeDp - left - w, sizeDp - top - h)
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
        // 1.9.53: the owl's hours changed, or a hop is over: draw the widgets again
        if (intent.action == REFRESH) { OwlWidgets.refreshAsync(context, goAsync()); return }
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID || !OwlWidgets.isOurs(context, id)) return
        when (intent.action) {
            PEEK -> WidgetPrivacy.peek(context, id)
            HIDE -> WidgetPrivacy.hide(context, id)
            NEXT -> WidgetCards.next(context, id)
            else -> return
        }
        OwlWidgets.refreshAsync(context, goAsync())
    }

    companion object {
        const val PEEK = "com.owl.tracker.widget.PEEK"
        const val HIDE = "com.owl.tracker.widget.HIDE"
        const val NEXT = "com.owl.tracker.widget.NEXT"
        const val REFRESH = "com.owl.tracker.widget.REFRESH"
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
        // 1.9.53: the month widget's cards, all four unless the person unticks some
        val month = runCatching { AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider?.className == BudgetWidget::class.java.name }.getOrDefault(false)
        val picked = androidx.compose.runtime.mutableStateListOf<WidgetCard>().apply { addAll(WidgetCards.chosen(this@WidgetSetupActivity, id)) }
        fun done(show: Boolean) {
            WidgetPrivacy.setAlwaysShow(this, id, show)
            if (month) WidgetCards.choose(this, id, picked)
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
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(tr("Anyone who sees your home screen sees this widget. Hidden amounts show as dots; tap the eye to see them for a few seconds. The owl still says how it's going."),
                                style = MaterialTheme.typography.bodyMedium)
                            if (month) {
                                Text(tr("Cards on this widget"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
                                for ((c, label) in listOf(WidgetCard.MONTH to tr("The month"), WidgetCard.TODAY to tr("Today"), WidgetCard.COMING to tr("Coming up"), WidgetCard.MOVES to tr("Good money moves"))) {
                                    val on = c in picked
                                    androidx.compose.foundation.layout.Row(
                                        Modifier.fillMaxWidth().toggleable(value = on, enabled = c != WidgetCard.MONTH, role = androidx.compose.ui.semantics.Role.Checkbox) {
                                            if (it) picked.add(c) else picked.remove(c)
                                        }.testTag("widget_card_${c.key}"),
                                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                    ) {
                                        androidx.compose.material3.Checkbox(checked = on, onCheckedChange = null, enabled = c != WidgetCard.MONTH)
                                        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp))
                                    }
                                }
                            }
                        }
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


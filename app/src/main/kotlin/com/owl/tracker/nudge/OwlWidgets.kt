package com.owl.tracker.nudge

import com.owl.tracker.i18n.tr
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.widget.RemoteViews
import com.owl.tracker.OwlTrackerApp
import com.owl.tracker.R
import com.owl.tracker.core.Money
import com.owl.tracker.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** The big widget: the budget ring, what went out this month, what's left, and today. */
class BudgetWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = OwlWidgets.refreshAsync(context, goAsync())
    override fun onDeleted(context: Context, ids: IntArray) = WidgetPrivacy.forget(context, ids)
}

/** The small widget: today against its share, and a button to add cash. */
class TodayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = OwlWidgets.refreshAsync(context, goAsync())
    override fun onDeleted(context: Context, ids: IntArray) = WidgetPrivacy.forget(context, ids)
}

/**
 * Draws both widgets from a [MonthSnapshot]. They are refreshed after each SMS sync, every evening, and when the
 * app goes to the background. With app lock on, they show no amounts: only a prompt to open the app.
 */
object OwlWidgets {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun refreshAsync(context: Context, pending: android.content.BroadcastReceiver.PendingResult? = null) {
        val app = context.applicationContext
        scope.launch {
            try { refresh(app) } catch (_: Exception) { } finally { pending?.finish() }
        }
    }

    private fun ids(context: Context, cls: Class<*>): IntArray =
        runCatching { AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, cls)) }.getOrDefault(IntArray(0))

    /** True when at least one widget is on the home screen (nothing to do otherwise). */
    fun any(context: Context) = ids(context, BudgetWidget::class.java).isNotEmpty() || ids(context, TodayWidget::class.java).isNotEmpty()

    /** True when [id] is one of this app's widgets (the setup screen checks it). */
    fun isOurs(context: Context, id: Int) = id in ids(context, BudgetWidget::class.java) || id in ids(context, TodayWidget::class.java)

    suspend fun refresh(context: Context) {
        if (!any(context)) return
        val app = context.applicationContext as? OwlTrackerApp ?: return
        val settings = app.container.repo.settings()
        val snapshot = if (settings.onboarded) MonthSnapshot.load(app.container.repo, app.container.clock) else null
        val manager = AppWidgetManager.getInstance(context)
        // 1.9.51: each widget has its own privacy (and its own peek), so each is drawn on its own
        for (id in ids(context, BudgetWidget::class.java)) manager.updateAppWidget(id, budgetViews(context, snapshot, id))
        for (id in ids(context, TodayWidget::class.java)) manager.updateAppWidget(id, todayViews(context, snapshot, id))
    }

    private fun open(context: Context, what: String, code: Int): PendingIntent {
        val i = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(Nudges.EXTRA_OPEN, what)
        return PendingIntent.getActivity(context, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** The eye: peek at this widget's amounts for a few seconds, or hide them again. */
    private fun eye(context: Context, id: Int, peeking: Boolean): PendingIntent {
        val i = Intent(context, WidgetPeekReceiver::class.java).setAction(if (peeking) WidgetPeekReceiver.HIDE else WidgetPeekReceiver.PEEK)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        return PendingIntent.getBroadcast(context, 7200 + id * 2 + (if (peeking) 1 else 0), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** Amounts as dots ("₹49,760" becomes "₹••,•••"): the widget keeps its shape, the numbers stay private. */
    fun mask(text: String): String = text.map { if (it.isDigit()) '•' else it }.joinToString("")

    /** The privacy part of drawing a widget: whether its amounts show, and the eye (none with app lock on). */
    private fun RemoteViews.privacy(context: Context, id: Int, s: MonthSnapshot?): Boolean {
        val showing = s != null && !s.appLock && WidgetPrivacy.showing(context, id)
        val peeking = s != null && !s.appLock && !WidgetPrivacy.alwaysShow(context, id) && WidgetPrivacy.peeking(context, id)
        val eyeOn = s != null && !s.appLock && !WidgetPrivacy.alwaysShow(context, id)
        setViewVisibility(R.id.widget_eye, if (eyeOn) android.view.View.VISIBLE else android.view.View.GONE)
        if (eyeOn) {
            setImageViewResource(R.id.widget_eye, if (peeking) R.drawable.ic_widget_eye_off else R.drawable.ic_widget_eye)
            setContentDescription(R.id.widget_eye, if (peeking) tr("Hide amounts now") else tr("Show amounts for a few seconds"))
            setOnClickPendingIntent(R.id.widget_eye, eye(context, id, peeking))
        }
        return showing
    }

    fun budgetViews(context: Context, s: MonthSnapshot?, id: Int = 0): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_budget)
        v.setOnClickPendingIntent(R.id.widget_root, open(context, Nudges.OPEN_HOME, 7101))
        v.setOnClickPendingIntent(R.id.widget_add, open(context, Nudges.OPEN_ADD, 7104))
        val show = v.privacy(context, id, s)
        val dp = context.resources.displayMetrics.density
        val size = (132 * dp).toInt()
        val sky = if (s == null) WidgetSky.SUN else WidgetWords.sky(s)
        v.setInt(R.id.widget_root, "setBackgroundResource", when (sky) {
            WidgetSky.RAIN -> R.drawable.widget_sky_rain
            WidgetSky.STORM -> R.drawable.widget_sky_storm
            else -> R.drawable.widget_sky_sun
        })
        val light = sky == WidgetSky.STORM
        val ink = if (light) 0xFFFFF4E2.toInt() else 0xFF2B1A10.toInt()
        v.setTextColor(R.id.widget_label, ink); v.setTextColor(R.id.widget_spent, ink); v.setTextColor(R.id.widget_left, ink)
        v.setImageViewBitmap(R.id.widget_scene, WidgetScene.draw(context, size, sky, if (s != null && s.overall > 0) s.used else 0.0))
        if (s == null) {
            v.setTextViewText(R.id.widget_label, tr("Owl Tracker"))
            v.setTextViewText(R.id.widget_spent, tr("Set up"))
            v.setTextViewText(R.id.widget_left, tr("Open the app to start"))
            v.setTextViewText(R.id.widget_say, tr("Hello! I'll keep watch over your month."))
            return v
        }
        val w = WidgetWords.month(s)
        v.setTextViewText(R.id.widget_label, w.header)
        v.setTextViewText(R.id.widget_spent, if (show) w.big else w.bigHidden)
        v.setTextViewText(R.id.widget_left, if (show) w.sub else mask(w.sub))
        v.setTextViewText(R.id.widget_say, w.say)
        return v
    }

    fun todayViews(context: Context, s: MonthSnapshot?, id: Int = 0): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_today)
        v.setOnClickPendingIntent(R.id.widget_root, open(context, Nudges.OPEN_HOME, 7102))
        v.setOnClickPendingIntent(R.id.widget_add, open(context, Nudges.OPEN_ADD, 7103))
        val show = v.privacy(context, id, s)
        if (s == null) {
            v.setTextViewText(R.id.widget_say, tr("Hello! Open the app to start."))
            v.setTextViewText(R.id.widget_label, tr("Today"))
            v.setTextViewText(R.id.widget_spent, "")
            return v
        }
        v.setTextViewText(R.id.widget_say, WidgetWords.today(s, show))
        v.setTextViewText(R.id.widget_label, tr("Today"))
        v.setTextViewText(R.id.widget_spent, Money.formatInr(s.todaySpent).let { if (show) it else mask(it) })
        return v
    }

    private val GREEN = 0xFF2E9E57.toInt()
    private val MANGO = 0xFFFFB21A.toInt()
    private val RED = 0xFFD63B41.toInt()
    private val RED_LIGHT = 0xFFFF6B6B.toInt()
    // Set from the palette before each drawing
    @Volatile private var track = 0xFFEADBC8.toInt()
    @Volatile private var ink = 0xFF3A1C0C.toInt()

    /** The same ring as Home: once round for the budget, an inner red lap past it, a tick for an even pace. */
    fun ring(used: Double, size: Int, pace: Float?): Bitmap {
        val b = Bitmap.createBitmap(size.coerceAtLeast(1), size.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val ow = size * 0.12f
        val r = size / 2f - ow / 2f - size * 0.02f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = ow }
        val box = RectF(size / 2f - r, size / 2f - r, size / 2f + r, size / 2f + r)
        p.color = track; c.drawArc(box, 0f, 360f, false, p)
        if (used > 0) { p.color = if (used < 0.8) GREEN else MANGO; c.drawArc(box, -90f, (used.coerceAtMost(1.0) * 360).toFloat().coerceAtMost(359.5f), false, p) }
        if (used > 1) {
            val iw = size * 0.085f
            val ir = r - ow / 2f - iw / 2f - size * 0.025f
            val ib = RectF(size / 2f - ir, size / 2f - ir, size / 2f + ir, size / 2f + ir)
            p.strokeWidth = iw
            val past = used - 1
            p.color = track; c.drawArc(ib, 0f, 360f, false, p)
            if (past > 1) { p.color = RED; c.drawArc(ib, 0f, 360f, false, p) }
            p.color = RED_LIGHT; c.drawArc(ib, -90f, (((if (past > 1) past - 1 else past).coerceAtMost(1.0)) * 360).toFloat().coerceAtMost(359.5f), false, p)
        }
        if (pace != null && used in 0.0..1.0) {
            val a = Math.toRadians((pace * 360 - 90).toDouble())
            val r0 = r - ow / 2f - 2; val r1 = r + ow / 2f + 2
            val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; strokeWidth = size * 0.022f; strokeCap = Paint.Cap.ROUND }
            c.drawLine(size / 2f + r0 * Math.cos(a).toFloat(), size / 2f + r0 * Math.sin(a).toFloat(), size / 2f + r1 * Math.cos(a).toFloat(), size / 2f + r1 * Math.sin(a).toFloat(), t)
        }
        // The middle: % used, or how many times the budget
        val text = when { used <= 0 -> "–"; used > 1 -> String.format(java.util.Locale.ROOT, "%.1f×", used); else -> "${(used * 100).toInt()}%" }
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = size * 0.22f; textAlign = Paint.Align.CENTER; typeface = android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD) }
        c.drawText(text, size / 2f, size / 2f + tp.textSize * 0.35f, tp)
        return b
    }

    /** Today's bar: green up to half the share, mango up to all of it, red past it. */
    fun bar(f: Float, w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = track; c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), h / 2f, h / 2f, p)
        if (f > 0) {
            p.color = when { f <= 0.5f -> GREEN; f <= 1f -> MANGO; else -> RED }
            c.drawRoundRect(RectF(0f, 0f, w * f.coerceAtMost(1f), h.toFloat()), h / 2f, h / 2f, p)
        }
        return b
    }
}

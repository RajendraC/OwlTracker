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
    override fun onDeleted(context: Context, ids: IntArray) { WidgetPrivacy.forget(context, ids); WidgetCards.forget(context, ids) }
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
        val budgetIds = ids(context, BudgetWidget::class.java)
        val extras = if (snapshot != null && budgetIds.isNotEmpty()) runCatching { WidgetExtras.load(app, snapshot) }.getOrNull() else null
        // 1.9.53: what the owl does this time (once for all widgets), and when to draw them again
        val now = java.time.LocalDateTime.now(app.container.clock)
        val owl = if (budgetIds.isEmpty()) WidgetOwl.Mode.MOOD else WidgetOwl.mode(context)
        WidgetOwl.schedule(context, now, owl)
        // 1.9.51: each widget has its own privacy (and its own peek), so each is drawn on its own
        for (id in budgetIds) manager.updateAppWidget(id, budgetViews(context, snapshot, id, extras, owl = owl, now = now))
        for (id in ids(context, TodayWidget::class.java)) manager.updateAppWidget(id, todayViews(context, snapshot, id, now, owl))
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

    /** The next card's arrow. */
    private fun nextCard(context: Context, id: Int): PendingIntent {
        val i = Intent(context, WidgetPeekReceiver::class.java).setAction(WidgetPeekReceiver.NEXT).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        return PendingIntent.getBroadcast(context, 7500 + id, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** The dots under the ring: one long dot for the card on show. */
    private fun dots(context: Context, count: Int, at: Int, ink: Int): Bitmap {
        val d = context.resources.displayMetrics.density
        val b = Bitmap.createBitmap((60 * d).toInt().coerceAtLeast(1), (8 * d).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        var x = 1 * d
        for (i in 0 until count) {
            p.color = if (i == at) ink else (ink and 0x00FFFFFF) or 0x55000000
            val w = if (i == at) 14 * d else 6 * d
            c.drawRoundRect(RectF(x, 1 * d, x + w, 7 * d), 3 * d, 3 * d, p)
            x += w + 5 * d
        }
        return b
    }

    /**
     * The month widget. 1.9.53: [card] the one to draw (else this widget's page), [x] what the cards past the month
     * need, [owl] what the owl does, [now] for the owl's hours.
     */
    fun budgetViews(
        context: Context, s: MonthSnapshot?, id: Int = 0, x: WidgetExtras? = null, card: WidgetCard? = null,
        owl: WidgetOwl.Mode = WidgetOwl.Mode.MOOD, now: java.time.LocalDateTime = java.time.LocalDateTime.now(),
    ): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_budget)
        v.setOnClickPendingIntent(R.id.widget_root, open(context, Nudges.OPEN_HOME, 7101))
        v.setOnClickPendingIntent(R.id.widget_add, open(context, Nudges.OPEN_ADD, 7104))
        val show = v.privacy(context, id, s)
        val dp = context.resources.displayMetrics.density
        val size = (132 * dp).toInt()
        val cards = WidgetCards.showing(context, id, s, x)
        val page = if (card != null) cards.indexOf(card).coerceAtLeast(0) else Math.floorMod(WidgetCards.page(context, id), cards.size)
        val on = card ?: cards[page]
        // 2.4: the sky follows the clock on every card; the owl's face (and the ring) say how the month is going
        val time = WidgetTime.of(now)
        val mood = if (s == null) WidgetMood.CALM else WidgetWords.mood(s)
        v.setInt(R.id.widget_root, "setBackgroundResource", time.background)
        val light = time.dark
        val ink = if (light) 0xFFFFF6E8.toInt() else 0xFF2B1A10.toInt()
        val soft = if (light) 0xFFD6D2E6.toInt() else 0xFF3A1C0C.toInt()
        v.setTextColor(R.id.widget_label, soft); v.setTextColor(R.id.widget_spent, ink); v.setTextColor(R.id.widget_left, soft)
        v.setTextColor(R.id.widget_invest, if (light) 0xFFAA91FF.toInt() else 0xFF5B3FB8.toInt())
        v.setInt(R.id.widget_say, "setBackgroundResource", if (light) R.drawable.widget_bubble_night else R.drawable.widget_bubble)
        v.setTextColor(R.id.widget_say, if (light) 0xFFFFF6E8.toInt() else 0xFF5A2F14.toInt())
        for (b in listOf(R.id.widget_next, R.id.widget_eye)) {
            v.setInt(b, "setBackgroundResource", if (light) R.drawable.widget_eye_bg_night else R.drawable.widget_eye_bg)
            v.setInt(b, "setColorFilter", if (light) 0xFFFFF6E8.toInt() else 0xFF2B1A10.toInt())
        }
        // Next card and the dots, when there's more than one
        val many = cards.size > 1
        v.setViewVisibility(R.id.widget_next, if (many) android.view.View.VISIBLE else android.view.View.GONE)
        v.setViewVisibility(R.id.widget_dots, if (many) android.view.View.VISIBLE else android.view.View.GONE)
        if (many) {
            v.setOnClickPendingIntent(R.id.widget_next, nextCard(context, id))
            v.setContentDescription(R.id.widget_next, tr("Next card"))
            v.setImageViewBitmap(R.id.widget_dots, dots(context, cards.size, page, ink))
        }
        // The picture: the ring (its meaning by card) and a badge; the owl moves over it
        val used = when (on) {
            WidgetCard.MONTH -> if (s != null && s.overall > 0) s.used else 0.0
            WidgetCard.TODAY -> if (s != null && s.dayShare > 0) s.todaySpent.toDouble() / s.dayShare else 0.0
            WidgetCard.COMING -> x?.coming?.firstOrNull()?.let { (_, d, _) -> s?.let { 1.0 - (java.time.temporal.ChronoUnit.DAYS.between(it.today, d).coerceIn(0, 7) / 7.0) } } ?: 0.0
            WidgetCard.MOVES -> ((x?.streakDays ?: 0).coerceAtMost(7) / 7.0).let { if (it <= 0 && (x?.invested ?: 0) > 0) 1.0 else it }
        }
        val ringColor = when (on) {
            WidgetCard.MONTH -> mood.ring
            WidgetCard.TODAY -> when { used <= 0.8 -> 0xFF4CAF6A.toInt(); used <= 1.0 -> 0xFFEF9F27.toInt(); else -> 0xFFE24B4A.toInt() }
            WidgetCard.COMING -> 0xFFEF9F27.toInt()
            WidgetCard.MOVES -> 0xFF4CAF6A.toInt()
        }
        val badge = when (on) { WidgetCard.COMING -> WidgetScene.Badge.CALENDAR; WidgetCard.MOVES -> WidgetScene.Badge.SPROUT; else -> WidgetScene.Badge.NONE }
        val due = x?.coming?.firstOrNull()?.second?.dayOfMonth ?: 0
        // 2.3: on the month card, the invest ring inside the spending one (only with an invest goal)
        val invest = if (on == WidgetCard.MONTH) s?.investRing else null
        v.setImageViewBitmap(R.id.widget_scene, WidgetScene.draw(context, size, if (on == WidgetCard.MONTH && s != null && s.left < 0) 1.0 else used, owl = false,
            ringColor = ringColor, badge = badge, day = due, invest = invest, dark = light))
        val pad = WidgetScene.owlPadding(132f)
        v.setViewPadding(R.id.widget_owl_box, (pad[0] * dp).toInt(), (pad[1] * dp).toInt(), (pad[2] * dp).toInt(), (pad[3] * dp).toInt())
        // The owl: its mood on the month card (and the cards past it), or a hop after adding
        val showing = if (owl == WidgetOwl.Mode.HOP) R.id.widget_owl_hop else mood.view
        for (view in WidgetMood.entries.map { it.view } + R.id.widget_owl_hop) {
            v.setViewVisibility(view, if (view == showing) android.view.View.VISIBLE else android.view.View.GONE)
        }
        v.setContentDescription(R.id.widget_scene, tr("The owl feels {0}", moodWord(mood)))
        if (s == null) {
            v.setTextViewText(R.id.widget_label, tr("Owl Tracker"))
            v.setTextViewText(R.id.widget_spent, tr("Set up"))
            v.setTextViewText(R.id.widget_left, tr("Open the app to start"))
            v.setTextViewText(R.id.widget_say, tr("Hello! I'll keep watch over your month."))
            return v
        }
        val m: (String) -> String = { if (show) it else mask(it) }
        val words = when {
            on == WidgetCard.TODAY -> CardWords.today(s, show, m)
            on == WidgetCard.COMING && x != null -> CardWords.coming(s, x, show, m)
            on == WidgetCard.MOVES && x != null -> CardWords.moves(x, m)
            else -> WidgetWords.month(s).let { w -> CardWords.Card(w.header, if (show) w.big else w.bigHidden, m(w.sub), w.say) }
        }
        v.setTextViewText(R.id.widget_label, words.header)
        v.setTextViewText(R.id.widget_spent, words.big)
        v.setTextViewText(R.id.widget_left, words.sub)
        v.setViewVisibility(R.id.widget_left, if (words.sub.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE)
        // 2.3: "Invested ₹••,•••": the amount is never shown on a widget, only how far the invest ring has filled
        val investLine = if (on == WidgetCard.MONTH && (s.investGoal > 0 || s.invested > 0)) {
            val hidden = tr("Invested {0}", "₹••,•••")
            // 2.5: short, so it fits in every language (the text also shrinks to fit)
            if (s.investGoal > 0) "$hidden · ${(s.invested * 100 / s.investGoal).coerceAtMost(999)}%" else hidden
        } else null
        v.setTextViewText(R.id.widget_invest, investLine ?: "")
        v.setViewVisibility(R.id.widget_invest, if (investLine == null) android.view.View.GONE else android.view.View.VISIBLE)
        v.setTextViewText(R.id.widget_say, words.say)
        return v
    }

    fun todayViews(context: Context, s: MonthSnapshot?, id: Int = 0, now: java.time.LocalDateTime = java.time.LocalDateTime.now(), owl: WidgetOwl.Mode = WidgetOwl.Mode.MOOD): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_today)
        // 2.4: the sky by the clock, and the owl in the month's mood
        val time = WidgetTime.of(now)
        v.setInt(R.id.widget_root, "setBackgroundResource", time.small)
        v.setTextColor(R.id.widget_label, if (time.dark) 0xFFD6D2E6.toInt() else 0xFF7A5A44.toInt())
        v.setTextColor(R.id.widget_spent, if (time.dark) 0xFFFFF6E8.toInt() else 0xFF2B1A10.toInt())
        v.setInt(R.id.widget_say, "setBackgroundResource", if (time.dark) R.drawable.widget_bubble_night else R.drawable.widget_bubble_white)
        v.setTextColor(R.id.widget_say, if (time.dark) 0xFFFFF6E8.toInt() else 0xFF5A2F14.toInt())
        v.setInt(R.id.widget_eye, "setBackgroundResource", if (time.dark) R.drawable.widget_eye_bg_night else R.drawable.widget_eye_bg)
        v.setInt(R.id.widget_eye, "setColorFilter", if (time.dark) 0xFFFFF6E8.toInt() else 0xFF2B1A10.toInt())
        val mood = if (s == null) WidgetMood.CALM else WidgetWords.mood(s)
        val showing = if (owl == WidgetOwl.Mode.HOP) R.id.widget_owl_hop else mood.view
        for (view in WidgetMood.entries.map { it.view } + R.id.widget_owl_hop) {
            v.setViewVisibility(view, if (view == showing) android.view.View.VISIBLE else android.view.View.GONE)
        }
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

    /** The owl's mood in words, for screen readers. */
    fun moodWord(m: WidgetMood): String = when (m) {
        WidgetMood.PROUD -> tr("proud"); WidgetMood.HAPPY -> tr("happy"); WidgetMood.CALM -> tr("calm"); WidgetMood.ANXIOUS -> tr("anxious")
        WidgetMood.WORRIED -> tr("worried"); WidgetMood.SAD -> tr("sad"); WidgetMood.ANGRY -> tr("angry")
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

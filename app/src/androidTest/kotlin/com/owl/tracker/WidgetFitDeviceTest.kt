package com.owl.tracker

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.owl.tracker.core.BudgetMath
import com.owl.tracker.i18n.I18n
import com.owl.tracker.nudge.MonthSnapshot
import com.owl.tracker.nudge.OwlWidgets
import com.owl.tracker.nudge.WidgetCard
import com.owl.tracker.nudge.WidgetExtras
import com.owl.tracker.nudge.WidgetPrivacy
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * 2.5: every line on both widgets fits, in every language, on a small home screen, with the phone's real fonts (a 4×2 widget on a 360dp-wide phone is about 340 × 160dp):
 * no line cut short or wrapped past its room (5 Dec: Tamil, Telugu, Kannada, Bengali and Hindi lost the invest
 * line's percentage, and Tamil lost half of the owl's note).
 */
@RunWith(AndroidJUnit4::class)
class WidgetFitDeviceTest {
    private val app = ApplicationProvider.getApplicationContext<android.content.Context>()

    @After fun english() = I18n.load(app, "en")

    @Test
    fun everyWidgetLineFitsInEveryLanguage() {
        val today = LocalDate.of(2026, 11, 21)
        val period = BudgetMath.periodFor(today, 1)
        fun snap(spent: Long, overall: Long = 135_000) = MonthSnapshot(period, today, spent * 100, overall * 100, 1_200L * 100, 2_181L * 100, 0, 0,
            emptyList(), null, false, invested = 10_000L * 100, investGoal = 15_000L * 100)
        val snaps = listOf(30_000L, 60_000L, 90_000L, 110_000L, 128_000L, 145_000L, 190_000L).map { snap(it) } + snap(40_000, overall = 0)
        val x = WidgetExtras(listOf(Triple("Rent", today.plusDays(2), 1_800_000L), Triple("Netflix", today.plusDays(4), 64_900L)), 6, 1_000_000L)
        val cut = mutableListOf<String>()
        for (lang in I18n.languages.map { it.code }) {
            I18n.load(app, lang)
            for (shown in listOf(false, true)) {
                WidgetPrivacy.setAlwaysShow(app, 0, shown)
                for ((i, s) in snaps.withIndex()) for (h in listOf(9, 22)) {
                    val now = today.atTime(h, 0)
                    for (c in WidgetCard.entries) check(OwlWidgets.budgetViews(app, s, 0, x, c, now = now), 340, 160, "$lang month#$i ${c.key} $h:00 shown=$shown", cut)
                    check(OwlWidgets.todayViews(app, s, 0, now), 150, 150, "$lang today#$i $h:00 shown=$shown", cut)
                }
            }
        }
        WidgetPrivacy.forget(app, intArrayOf(0))
        // One line, so the whole list shows in the CI log (Gradle prints only an assertion's first lines)
        // Each line once (not once per month, card and hour), so the list stays short enough to read in the CI log
        val each = cut.map { it.replace(Regex("#\\d+"), "").replace(Regex(" \\d+:00 shown=\\w+"), "") }.distinct()
        assertTrue("Cut off on a widget (${each.size}): " + each.take(80).joinToString(" | "), cut.isEmpty())
    }

    private fun check(views: RemoteViews, wDp: Int, hDp: Int, what: String, cut: MutableList<String>) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val d = app.resources.displayMetrics.density
            val v = views.apply(app, FrameLayout(app))
            v.measure(View.MeasureSpec.makeMeasureSpec((wDp * d).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((hDp * d).toInt(), View.MeasureSpec.EXACTLY))
            v.layout(0, 0, (wDp * d).toInt(), (hDp * d).toInt())
            fun walk(g: View) {
                if (g.visibility != View.VISIBLE) return
                if (g is TextView && g.text.isNotEmpty()) {
                    val l = g.layout
                    val name = runCatching { app.resources.getResourceEntryName(g.id) }.getOrDefault("?")
                    if (l == null) cut += "$what: $name has no room"
                    else {
                        val last = (l.lineCount - 1).coerceAtLeast(0)
                        if (l.lineCount > g.maxLines || l.getEllipsisCount(last) > 0) cut += "$what: $name \"${g.text}\""
                        else if (g.height > 0 && l.height > g.height - g.totalPaddingTop - g.totalPaddingBottom + 2) cut += "$what: $name too tall \"${g.text}\""
                    }
                }
                if (g is ViewGroup) for (k in 0 until g.childCount) walk(g.getChildAt(k))
            }
            walk(v)
        }
    }
}

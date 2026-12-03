package com.owl.tracker.nudge

import com.owl.tracker.core.BudgetMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** 1.9.51: the widgets' sky and words, and that hidden amounts never reach what the owl says. */
class WidgetWordsTest {
    private val today = LocalDate.of(2026, 12, 15)
    private val period = BudgetMath.periodFor(today, 1)
    private fun snap(spent: Long, todaySpent: Long = 0, overall: Long = 100_000) =
        MonthSnapshot(period, today, spent * 100, overall * 100, todaySpent * 100, 2_000L * 100, 0, 0, emptyList(), null, false)

    @Test
    fun skyFollowsTheMonth() {
        assertEquals(WidgetSky.SUN, WidgetWords.sky(snap(40_000)))   // half the month gone, 40% spent
        assertEquals(WidgetSky.RAIN, WidgetWords.sky(snap(70_000)))  // 70% spent at half way
        assertEquals(WidgetSky.STORM, WidgetWords.sky(snap(104_000)))
        assertEquals(WidgetSky.SUN, WidgetWords.sky(snap(5_000, overall = 0))) // no budget
    }

    @Test
    fun hiddenAmountsAreDotsAndTheOwlNeverSaysOne() {
        assertEquals("₹••,••• left", OwlWidgets.mask("₹49,760 left"))
        for (s in listOf(snap(40_000, 500), snap(70_000, 1_900), snap(104_000, 3_000), snap(5_000, 800, overall = 0))) {
            val w = WidgetWords.month(s)
            assertFalse(w.say, w.say.any { it.isDigit() } && w.say.contains("₹"))
            assertFalse(w.bigHidden, w.bigHidden.any { it.isDigit() })
            assertFalse(WidgetWords.today(s, show = false).contains("₹"))
        }
        assertTrue(WidgetWords.today(snap(40_000, 500), show = true).contains("₹"))
        assertEquals("Over budget", WidgetWords.month(snap(104_000)).bigHidden)
    }

    @Test
    fun theCardsPastTheMonthKeepAmountsHiddenAndSkipWhenEmpty() {
        val s = snap(40_000, 500)
        val x = WidgetExtras(listOf(Triple("Rent", today.plusDays(2), 1_800_000L), Triple("Netflix", today.plusDays(4), 64_900L)), 6, 1_000_000L)
        val hide: (String) -> String = { OwlWidgets.mask(it) }
        val c = CardWords.coming(s, x, show = false, m = hide)
        assertEquals("Rent in 2 days", c.big)
        assertEquals("Then Netflix", c.say)
        assertFalse(c.sub, c.sub.any { it.isDigit() && c.sub.indexOf(it) > c.sub.indexOf('₹') && c.sub.indexOf(it) < c.sub.indexOf(" on") })
        assertEquals("Then Netflix ₹649", CardWords.coming(s, x, show = true, m = { it }).say)
        val m = CardWords.moves(x, hide)
        assertEquals("6 days in a row", m.big)
        assertFalse(m.say.contains("₹"))
        assertFalse(CardWords.today(s, show = false, m = hide).big.any { it.isDigit() })
        // Nothing coming up, no streak and nothing invested: those cards are skipped
        val empty = WidgetExtras(emptyList(), 0, 0)
        assertFalse(WidgetCards.has(WidgetCard.COMING, s, empty))
        assertFalse(WidgetCards.has(WidgetCard.MOVES, s, empty))
        assertTrue(WidgetCards.has(WidgetCard.MONTH, null, null))
    }

    @Test
    fun theOwlDozesThroughTheDay() {
        assertTrue(WidgetOwl.asleep(today.atTime(9, 0)))
        assertFalse(WidgetOwl.asleep(today.atTime(19, 30)))
        assertFalse(WidgetOwl.asleep(today.atTime(2, 0)))
        assertTrue(WidgetOwl.justWoke(today.atTime(18, 20)))
    }
}

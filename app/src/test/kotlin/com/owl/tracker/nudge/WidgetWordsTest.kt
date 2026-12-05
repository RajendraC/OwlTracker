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

    /** 2.4: the owl's mood follows the month (15 Dec: about 48% of the month gone). */
    @Test
    fun theOwlsMoodFollowsTheMonth() {
        assertEquals(WidgetMood.PROUD, WidgetWords.mood(snap(25_000)))
        assertEquals(WidgetMood.HAPPY, WidgetWords.mood(snap(40_000)))
        assertEquals(WidgetMood.CALM, WidgetWords.mood(snap(48_000)))
        assertEquals(WidgetMood.ANXIOUS, WidgetWords.mood(snap(70_000)))
        assertEquals(WidgetMood.WORRIED, WidgetWords.mood(snap(93_000)))
        assertEquals(WidgetMood.SAD, WidgetWords.mood(snap(110_000)))
        assertEquals(WidgetMood.ANGRY, WidgetWords.mood(snap(140_000)))
        assertEquals(WidgetMood.CALM, WidgetWords.mood(snap(5_000, overall = 0))) // no budget
    }

    @Test
    fun hiddenAmountsAreDotsAndTheOwlNeverSaysOne() {
        assertEquals("₹••,••• left", OwlWidgets.mask("₹49,760 left"))
        for (s in listOf(snap(25_000), snap(40_000, 500), snap(48_000), snap(70_000, 1_900), snap(93_000), snap(104_000, 3_000), snap(140_000), snap(5_000, 800, overall = 0))) {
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

    /** 2.4: the sky follows the clock, and the widgets are drawn again when it changes. */
    @Test
    fun theSkyFollowsTheClock() {
        assertEquals(WidgetTime.NIGHT, WidgetTime.of(today.atTime(5, 59)))
        assertEquals(WidgetTime.MORNING, WidgetTime.of(today.atTime(6, 0)))
        assertEquals(WidgetTime.DAY, WidgetTime.of(today.atTime(13, 0)))
        assertEquals(WidgetTime.EVENING, WidgetTime.of(today.atTime(19, 29)))
        assertEquals(WidgetTime.NIGHT, WidgetTime.of(today.atTime(19, 30)))
        assertTrue(WidgetTime.NIGHT.dark && !WidgetTime.DAY.dark)
        assertEquals(today.atTime(10, 0), WidgetOwl.nextChange(today.atTime(9, 15)))
        assertEquals(today.atTime(19, 30), WidgetOwl.nextChange(today.atTime(17, 0)))
        assertEquals(today.plusDays(1).atTime(6, 0), WidgetOwl.nextChange(today.atTime(23, 0)))
    }
}

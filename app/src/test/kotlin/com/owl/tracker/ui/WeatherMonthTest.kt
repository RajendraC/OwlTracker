package com.owl.tracker.ui

import com.owl.tracker.core.BudgetPeriod
import com.owl.tracker.ui.components.Weather
import com.owl.tracker.ui.components.WeatherMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The weather calendar's month: its weather, the day it crossed the budget, and the big-spend days. */
class WeatherMonthTest {
    private val nov = BudgetPeriod(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1))
    private val today = LocalDate.of(2026, 11, 22)
    private fun d(n: Int) = LocalDate.of(2026, 11, n)
    private fun rs(r: Long) = r * 100

    @Test
    fun overTheBudgetIsAStormAndTheCrossingDayIsStruck() {
        val daily = (1..22).associate { d(it) to rs(400) }
        val m = WeatherMonth.of(nov, today, daily, rs(8_800), rs(7_000), rs(8_000))
        assertEquals(Weather.STORM, m.weather)
        assertEquals(d(18), m.crossed)   // 18 × ₹400 = ₹7,200 > ₹7,000
        assertTrue(d(18) in m.strikes)
        assertEquals(21, m.todayIndex)
    }

    @Test
    fun oneBigPaymentIsLightningAndPaceDecidesTheSky() {
        val daily = mapOf(d(2) to rs(200), d(5) to rs(300), d(8) to rs(6_500), d(10) to rs(200), d(16) to rs(300))
        val spent = daily.values.sum()
        val m = WeatherMonth.of(nov, today, daily, spent, rs(12_000), rs(9_000))
        assertEquals(setOf(d(8)), m.strikes.keys)
        assertNull(m.crossed)
        // ₹7,500 in 22 days is about ₹10,200 for the month: above the usual ₹9,000 by over 11%, under 15%
        assertEquals(Weather.CLOUD, m.weather)
        assertEquals(Weather.RAIN, WeatherMonth.of(nov, today, daily, spent, rs(12_000), rs(7_000)).weather)
        assertEquals(Weather.SUN, WeatherMonth.of(nov, today, daily, spent, rs(12_000), rs(14_000)).weather)
    }

    @Test
    fun smallOrFewDaysAreNeverStruckAndFutureDaysAreLeftOut() {
        val daily = mapOf(d(3) to rs(900), d(4) to rs(100), d(25) to rs(5_000))
        val m = WeatherMonth.of(nov, today, daily, rs(1_000), null, 0)
        assertTrue(m.strikes.isEmpty())
        assertTrue(d(25) !in m.daily)
        assertEquals(Weather.CLOUD, m.weather)
    }

    @Test
    fun anInvestmentMonthIsAGardenWithNoRainOrLightning() {
        // Far above the usual month and over a "budget": still sunny, nothing struck
        val daily = mapOf(d(1) to rs(10_000), d(3) to rs(200), d(5) to rs(300), d(9) to rs(10_000))
        val m = WeatherMonth.of(nov, today, daily, rs(20_500), rs(5_000), rs(2_000), garden = true)
        assertTrue(m.garden)
        assertEquals(Weather.SUN, m.weather)
        assertTrue(m.strikes.isEmpty())
        assertNull(m.crossed)
        assertEquals(4, m.daily.size)
    }
}

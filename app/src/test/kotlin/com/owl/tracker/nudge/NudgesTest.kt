package com.owl.tracker.nudge

import com.owl.tracker.core.BudgetPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** What the owl says, and when: the words of each nudge from a month's figures. */
class NudgesTest {
    private val nov = BudgetPeriod(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1))
    private fun rs(r: Long) = r * 100

    private fun snap(
        spent: Long, overall: Long = rs(99500), today: Long = rs(1240), share: Long = rs(2317), at: LocalDate = LocalDate.of(2026, 11, 27),
        over: List<Triple<String, Long, Long>> = emptyList(), week: Long = 0, lastWeek: Long = 0,
    ) = MonthSnapshot(nov, at, spent, overall, today, share, week, lastWeek, over, "Shopping", appLock = false)

    @Test
    fun theEveningLineSaysHowTodayWent() {
        val n = Nudges.due(snap(rs(85240)), LocalDateTime.of(2026, 11, 27, 21, 0), null)
        val day = n.single { it.kind == Nudges.DAILY }
        assertEquals("Today: ₹1,240 👍", day.title)
        assertTrue(day.text, day.text.startsWith("Within today's ₹2,317 share."))
        // Before 7 pm there's no evening line yet
        assertTrue(Nudges.due(snap(rs(85240)), LocalDateTime.of(2026, 11, 27, 15, 0), null).none { it.kind == Nudges.DAILY })
        // Over the share
        val over = Nudges.due(snap(rs(85240), today = rs(3000)), LocalDateTime.of(2026, 11, 27, 21, 0), null).single { it.kind == Nudges.DAILY }
        assertEquals("₹683 over today's ₹2,317 share.", over.text)
        // A ₹0 day
        assertEquals(
            "Nothing went out today. A no-spend day!",
            Nudges.due(snap(rs(85240), today = 0), LocalDateTime.of(2026, 11, 27, 21, 0), null).single { it.kind == Nudges.DAILY }.text,
        )
    }

    @Test
    fun budgetAlertsAt80AndPastTheBudget() {
        val at80 = Nudges.due(snap(rs(80000)), LocalDateTime.of(2026, 11, 20, 10, 0), null).single { it.kind == Nudges.ALERTS }
        assertEquals("80% of November's budget used", at80.title)
        assertEquals("80_2026-11-01", at80.key)
        val past = Nudges.due(snap(rs(105000)), LocalDateTime.of(2026, 11, 20, 10, 0), null).single { it.kind == Nudges.ALERTS }
        assertEquals("You've gone past November's budget", past.title)
        assertTrue(past.text, past.text.startsWith("₹5,500 over"))
        // Under 80%: nothing
        assertTrue(Nudges.due(snap(rs(50000)), LocalDateTime.of(2026, 11, 20, 10, 0), null).none { it.kind == Nudges.ALERTS })
        // A category going over
        val cat = Nudges.due(snap(rs(50000), over = listOf(Triple("Shopping", rs(25645), rs(20000)))), LocalDateTime.of(2026, 11, 20, 10, 0), null).single()
        assertEquals("Shopping went over its budget", cat.title)
    }

    @Test
    fun sundayBringsTheWeekInsteadOfTheDay() {
        val sunday = LocalDateTime.of(2026, 11, 29, 21, 0)
        val n = Nudges.due(snap(rs(50000), week = rs(14420), lastWeek = rs(16520), at = sunday.toLocalDate()), sunday, null)
        assertTrue(n.none { it.kind == Nudges.DAILY })
        val w = n.single { it.kind == Nudges.WEEKLY }
        assertEquals("Your week: ₹14,420", w.title)
        assertTrue(w.text, w.text.startsWith("₹2,100 less than last week."))
    }

    @Test
    fun theRecapComesInTheFirstDaysOfTheNewMonth() {
        val dec = BudgetPeriod(LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 1))
        val now = MonthSnapshot(dec, LocalDate.of(2026, 12, 1), 0, rs(99500), 0, rs(3000), 0, 0, emptyList(), null, false)
        val last = snap(rs(87560), at = LocalDate.of(2026, 11, 30))
        val r = Nudges.due(now, LocalDateTime.of(2026, 12, 1, 9, 0), last).single { it.kind == Nudges.RECAP }
        assertEquals("Your November recap is ready", r.title)
        assertEquals("You came in ₹11,940 under budget. See the highlights.", r.text)
        // Day 4: no more
        val later = now.copy(today = LocalDate.of(2026, 12, 4))
        assertTrue(Nudges.due(later, LocalDateTime.of(2026, 12, 4, 9, 0), last).none { it.kind == Nudges.RECAP })
    }

    @Test
    fun aBillDueSoonGetsANudge() {
        val emi = com.owl.tracker.core.RecurringBill("hdfc emi", "HDFC EMI", "emi", rs(18500), 30, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1), 4, true)
        val n = Nudges.due(snap(rs(50000)), LocalDateTime.of(2026, 11, 29, 10, 0), null, listOf(emi to LocalDate.of(2026, 12, 1)))
        val b = n.single { it.key.startsWith("bill_") }
        assertEquals("HDFC EMI: ₹18,500 due in 2 days", b.title)
        // Three days out: not yet
        assertTrue(Nudges.due(snap(rs(50000)), LocalDateTime.of(2026, 11, 28, 10, 0), null, listOf(emi to LocalDate.of(2026, 12, 1))).none { it.key.startsWith("bill_") })
    }

    @Test
    fun theMonthlyReportComesOnTheSecond() {
        val dec = BudgetPeriod(LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 1))
        val last = snap(rs(87560), at = LocalDate.of(2026, 11, 30))
        fun on(day: Int, hour: Int) = Nudges.due(
            MonthSnapshot(dec, LocalDate.of(2026, 12, day), 0, rs(99500), 0, rs(3000), 0, 0, emptyList(), null, false),
            LocalDateTime.of(2026, 12, day, hour, 0), last,
        ).filter { it.kind == Nudges.REPORT }
        assertTrue(on(1, 10).isEmpty())   // the 1st is the recap's
        val r = on(2, 10).single()
        assertEquals("Your November report is ready 📊", r.title)
        assertEquals("Spent ₹87,560 · saved ₹11,940. Dig into it on a computer: an interactive page that opens in any browser.", r.text)
        assertTrue(on(2, 7).isEmpty())    // not before 9 am
        assertTrue(on(5, 10).isEmpty())
    }

    @Test
    fun salaryDayOffersToSetSomeAside() {
        val pay = com.owl.tracker.core.SalarySeen(LocalDate.of(2026, 11, 27), rs(120000))
        val n = Nudges.due(snap(rs(20000)), LocalDateTime.of(2026, 11, 27, 10, 0), null, salary = pay, goalName = "Goa trip").single { it.kind == Nudges.SALARY }
        assertEquals("Salary's in 💰 ₹1,20,000", n.title)
        assertEquals("A good moment to put ₹12,000 into Goa trip.", n.text)
        assertEquals(Nudges.OPEN_GOALS, n.open)
        // Without a goal; and not before 9 am, nor two days later
        assertEquals("A good moment to set some aside before the month starts.",
            Nudges.due(snap(rs(20000)), LocalDateTime.of(2026, 11, 28, 10, 0), null, salary = pay).single { it.kind == Nudges.SALARY }.text)
        assertTrue(Nudges.due(snap(rs(20000)), LocalDateTime.of(2026, 11, 27, 7, 0), null, salary = pay).none { it.kind == Nudges.SALARY })
        assertTrue(Nudges.due(snap(rs(20000)), LocalDateTime.of(2026, 11, 29, 10, 0), null, salary = pay).none { it.kind == Nudges.SALARY })
    }

    @Test
    fun householdReminderOnlyForPeopleInOneOnSundayEvening() {
        val sunday = LocalDateTime.of(2026, 12, 6, 19, 0)
        val ms = { t: LocalDateTime -> t.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }
        val ravi = com.owl.tracker.data.HouseMember("r", "Ravi", ms(sunday.minusDays(2)), false, emptyMap(), emptyMap(), emptyList())
        val h = com.owl.tracker.data.Household("h", "Sharma family", "k", "a", "Asha", false, 0, 0, listOf(ravi), lastSentAt = ms(sunday.minusDays(8)))
        // Not in a household: never
        assertTrue(Nudges.houseNudge(null, sunday) == null)
        // In one, a week since the last update, Sunday evening: once, naming who sent theirs
        val n = Nudges.houseNudge(h, sunday)!!
        assertEquals(Nudges.HOUSE, n.kind)
        assertTrue(n.text.contains("Ravi"))
        // Sent in the last week, not Sunday, or before 6 pm: nothing
        assertTrue(Nudges.houseNudge(h.copy(lastSentAt = ms(sunday.minusDays(3))), sunday) == null)
        assertTrue(Nudges.houseNudge(h, sunday.minusDays(1)) == null)
        assertTrue(Nudges.houseNudge(h, sunday.withHour(17)) == null)
    }

    @Test
    fun aGoalBehindGetsItsShareWithTheSalaryAndOnTheTwentieth() {
        val pay = com.owl.tracker.core.SalarySeen(LocalDate.of(2026, 11, 27), rs(120000))
        val behind = listOf(Nudges.GoalBehind("Cricket Kit Bag", rs(833), LocalDate.of(2027, 2, 28)))
        val n = Nudges.due(snap(rs(20000)), LocalDateTime.of(2026, 11, 27, 10, 0), null, salary = pay, goalName = "Cricket Kit Bag", goalsBehind = behind).single { it.kind == Nudges.SALARY }
        assertEquals("Salary's in. ₹833 for Cricket Kit Bag?", n.title)
        assertEquals("That keeps it on track for 28 Feb. It comes off this month's budget.", n.text)
        // The 20th of the budget month, from 9 am, once a month
        val twentieth = Nudges.due(snap(rs(20000), at = LocalDate.of(2026, 11, 20)), LocalDateTime.of(2026, 11, 20, 10, 0), null, goalsBehind = behind).single { it.kind == Nudges.GOALS }
        assertEquals("Cricket Kit Bag is behind this month", twentieth.title)
        assertTrue(Nudges.due(snap(rs(20000), at = LocalDate.of(2026, 11, 12)), LocalDateTime.of(2026, 11, 12, 10, 0), null, goalsBehind = behind).none { it.kind == Nudges.GOALS })
        assertTrue(Nudges.due(snap(rs(20000), at = LocalDate.of(2026, 11, 20)), LocalDateTime.of(2026, 11, 20, 10, 0), null).none { it.kind == Nudges.GOALS })
    }
}

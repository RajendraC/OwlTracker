package com.owl.tracker.ui

import com.owl.tracker.core.Cat
import com.owl.tracker.core.Direction
import com.owl.tracker.core.TxKind
import com.owl.tracker.data.Category
import com.owl.tracker.data.CategoryKind
import com.owl.tracker.data.CategoryTree
import com.owl.tracker.data.Source
import com.owl.tracker.data.Txn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** 2.18: a week's and a day's jars: shares of the month's budgets, monthly bills, and a usual week or day. */
class ScopeJarsTest {
    private val food = Category(Cat.FOOD, "Food", "food", 0xFF5E8F7AL, CategoryKind.EXPENSE, 0, true, false, null)
    private val rent = Category(Cat.RENT, "Rent", "rent", 0xFF9DB3AAL, CategoryKind.EXPENSE, 1, true, false, null)
    private val tree = CategoryTree(listOf(food, rent))
    private val start = LocalDate.of(2026, 12, 6) // a Sunday
    private var nextId = 1L

    private fun at(d: LocalDate, hour: Int = 13) = d.atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun pay(d: LocalDate, cat: String, rupees: Long, who: String = "Swiggy") = Txn(
        nextId++, rupees * 100, Direction.DEBIT, at(d), who, who.lowercase(), null, null, cat, null, null, null, null,
        Source.SMS, null, false, false, null, TxKind.NORMAL, null,
    )
    private fun dateOf(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()

    private fun week(scope: List<Txn>, window: List<Txn>, shares: Map<String, Long>, months: Map<String, Long>, day: Int = 7) =
        ScopeJars.cards(
            JarScope.WEEK, start, day,
            rollUp(scope, listOf(food, rent)).first, emptyMap(), scope, window, shares, months, tree,
            ::dateOf, { "1:00 PM" }, { it.dayOfWeek.name.take(1) },
        )

    @Test
    fun aWeekFillsAgainstItsShareAndRentAgainstTheMonth() {
        val scope = listOf(pay(start, Cat.FOOD, 900), pay(start.plusDays(2), Cat.FOOD, 700), pay(start.plusDays(1), Cat.RENT, 20_000, "Landlord"))
        val cards = week(scope, scope, mapOf(Cat.FOOD to 1_400_00, Cat.RENT to 4_516_00), mapOf(Cat.FOOD to 6_200_00, Cat.RENT to 20_000_00))
        val f = cards.first { it.id == Cat.FOOD }
        assertEquals(JarState.OVER, f.state)
        assertEquals(1_400_00L, f.budget)
        assertEquals(listOf(900_00L, 0L, 700_00L, 0L, 0L, 0L, 0L), f.daily)
        assertTrue(f.say, f.say.startsWith("₹200 over its ₹1,400 for the week."))
        val r = cards.first { it.id == Cat.RENT }
        assertTrue(r.monthly)
        assertEquals(20_000_00L, r.budget)
        assertEquals(JarState.ON_TRACK, r.state)
        assertEquals("A monthly bill: ₹20,000 of its month budget of ₹20,000.", r.say)
        // Over first
        assertEquals(Cat.FOOD, cards.first().id)
    }

    @Test
    fun withoutABudgetAWeekIsWeighedAgainstAUsualOne() {
        // Four weeks of ₹1,000 on food before, then ₹1,400 this week
        val before = (1..4).map { k -> pay(start.minusDays(7L * k), Cat.FOOD, 1_000) }
        val scope = listOf(pay(start.plusDays(3), Cat.FOOD, 1_400))
        val cards = week(scope, before + scope, emptyMap(), emptyMap())
        val f = cards.single()
        assertEquals(JarState.NO_BUDGET, f.state)
        assertEquals(com.owl.tracker.core.TrendKind.RISING, f.trendKind)
        // 28 days of records: ₹4,000 over 28 days is a usual week of ₹1,000
        assertEquals("₹400 more than a usual week", f.usual)
        assertEquals(8, f.past.size)
        assertEquals(1_400_00L, f.past.last())
        assertNull("before the records began", f.past.first())
    }

    @Test
    fun aDayListsItsPaymentsByTime() {
        val d = start.plusDays(4)
        val scope = listOf(pay(d, Cat.FOOD, 120, "Chai Point"), pay(d, Cat.FOOD, 300, "Zomato"))
        val cards = ScopeJars.cards(
            JarScope.DAY, d, 1, rollUp(scope, listOf(food)).first, emptyMap(), scope, scope, mapOf(Cat.FOOD to 200_00), emptyMap(), tree,
            ::dateOf, { "1:00 PM" }, { "" },
        )
        val f = cards.single()
        assertEquals(JarState.OVER, f.state)
        assertEquals(2, f.times.size)
        assertEquals("₹220 over its ₹200 for the day.", f.say)
        assertEquals(7, f.past.size)
    }
}

package com.owl.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PlannedTest {
    private fun d(m: Int, day: Int, y: Int = 2026) = LocalDate.of(y, m, day)
    private val netflix = PlannedPay("n", "Netflix", 649_00, Every.MONTH, d(11, 7), how = PaidHow.AUTOPAY, match = "netflix")
    private val prime = PlannedPay("p", "Amazon Prime", 1499_00, Every.YEAR, d(12, 3), how = PaidHow.CARD)
    private val hotstar = PlannedPay("h", "JioHotstar", 0, Every.MONTH, d(12, 1), how = PaidHow.PLAN)

    /** 2.18 (the user, 12 Dec): Claude billed $20 a month in dollars. */
    @Test
    fun aSubscriptionInDollarsMatchesItsDollarPayments() {
        val claude = PlannedPay("c", "Claude", Fx.toPaise(2000, 92_50), Every.MONTH, d(12, 5), how = PaidHow.CARD, match = "claude", fx = Foreign("USD", 2000))
        // The same $20, whatever the bank charged in ₹
        assertTrue(Planned.matches(claude, PaidSeen("claude", "ANTHROPIC", d(12, 5), 1_782_40, Foreign("USD", 2000, confirmed = true))))
        // $100 is another plan
        assertFalse(Planned.matches(claude, PaidSeen("claude", "ANTHROPIC", d(12, 5), 9_250_00, Foreign("USD", 10000))))
        // Only ₹ in the SMS: within 10% of its ₹ amount
        assertTrue(Planned.matches(claude, PaidSeen("claude", "ANTHROPIC", d(12, 5), 1_910_00)))
        assertFalse(Planned.matches(claude, PaidSeen("claude", "ANTHROPIC", d(12, 5), 2_300_00)))
        assertEquals(d(1, 5, 2027), Planned.nextDue(claude, d(12, 6), listOf(PaidSeen("claude", "ANTHROPIC", d(12, 5), 1_850_00, Foreign("USD", 2000)))))
    }

    @Test
    fun aPassedRenewalMovesOnACycle() {
        assertEquals(d(12, 7), Planned.nextDue(netflix, d(11, 30), emptyList()))
        assertEquals(d(11, 7), Planned.nextDue(netflix, d(11, 7), emptyList()))
    }

    @Test
    fun aPaymentThatCameInEarlyPaysTheRenewal() {
        val paid = listOf(PaidSeen("netflix", "NETFLIX.COM", d(11, 5), 649_00))
        assertEquals(d(12, 7), Planned.nextDue(netflix, d(11, 6), paid))
        // Not its amount: not its payment
        assertEquals(d(11, 7), Planned.nextDue(netflix, d(11, 6), listOf(PaidSeen("netflix", "NETFLIX", d(11, 5), 2_000_00))))
        // Matched by name when the merchant isn't known
        assertTrue(Planned.matches(prime, PaidSeen("amazon", "Amazon Prime membership", d(12, 2), 1499_00)))
        assertEquals(d(11, 5), Planned.lastPaid(netflix, d(12, 7), paid))
    }

    @Test
    fun yearlyPlansStayYearlyAndPlansInsideOthersAreNotCounted() {
        val all = listOf(netflix, prime, hotstar)
        assertEquals(649_00, Planned.monthlyTotal(all))
        assertEquals(649_00 * 12 + 1499_00, Planned.yearTotal(all))
        assertFalse(hotstar.counted)
        val dec = Planned.dueBetween(all, emptyMap(), d(12, 1), d(1, 1, 2027))
        assertEquals(listOf("h", "p", "n"), dec.map { it.first.id })
        assertEquals(1499_00, dec.first { it.first.id == "p" }.first.paise)
    }

    @Test
    fun theHeavyMonthIsWhereTwoOrMoreBigOnesLand() {
        val times = PlannedPay("t", "Times Prime", 1199_00, Every.YEAR, d(12, 9))
        val heavy = Planned.heavyMonth(listOf(prime, times, netflix), emptyMap(), d(11, 30))!!
        assertEquals(d(12, 1), heavy.first)
        assertEquals(2698_00, heavy.second)
        assertNull(Planned.heavyMonth(listOf(prime, netflix), emptyMap(), d(11, 30)))
    }
}

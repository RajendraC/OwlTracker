package com.owl.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.14: what left an account with no message, from the balances its SMS still show. */
class BalanceGapTest {
    private fun d(at: Long, rupees: Long, bal: Long?, acc: String = "HDFC ••1234") = BalanceGap.Seen(acc, at, rupees * 100, Direction.DEBIT, bal?.times(100))
    private fun c(at: Long, rupees: Long, bal: Long?, acc: String = "HDFC ••1234") = BalanceGap.Seen(acc, at, rupees * 100, Direction.CREDIT, bal?.times(100))

    @Test
    fun theBalanceFellMoreThanThePaymentsSeen() {
        // 20,000 left; ₹1,200 paid (seen); then small payments with no SMS; ₹800 paid, 17,560 left: ₹440 unseen
        val seen = listOf(d(1, 1200, 20_000), d(2, 800, 17_560))
        assertEquals(listOf(BalanceGap.Gap("HDFC ••1234", 440_00)), BalanceGap.perAccount(seen))
        assertEquals(340_00L, BalanceGap.total(seen, otherwiseSeen = 100_00)) // ₹100 read from a notification
    }

    @Test
    fun paymentsWithoutABalanceInBetweenCountAsSeen() {
        val seen = listOf(d(1, 1200, 20_000), d(2, 600, null), c(3, 5000, null), d(4, 800, 23_500))
        // fell -3,500; seen 600 - 5000 + 800 = -3,600: ₹100 unseen
        assertEquals(100_00L, BalanceGap.total(seen, 0))
    }

    @Test
    fun moneyInWithoutAMessageOrAHugeStepIsNotSmallPayments() {
        assertTrue(BalanceGap.perAccount(listOf(d(1, 1000, 20_000), d(2, 1000, 19_500))).isEmpty()) // interest came in
        assertTrue(BalanceGap.perAccount(listOf(d(1, 1000, 80_000), d(2, 1000, 40_000))).isEmpty()) // a cheque, not small payments
        assertTrue(BalanceGap.perAccount(listOf(d(1, 1000, 20_000))).isEmpty())
    }

    @Test
    fun eachAccountOnItsOwn() {
        val seen = listOf(d(1, 1000, 20_000), d(2, 500, 9_000, "SBI ••9876"), d(3, 1000, 18_800), d(4, 500, 8_300, "SBI ••9876"))
        assertEquals(mapOf("HDFC ••1234" to 200_00L, "SBI ••9876" to 200_00L), BalanceGap.perAccount(seen).associate { it.account to it.paise })
    }
}

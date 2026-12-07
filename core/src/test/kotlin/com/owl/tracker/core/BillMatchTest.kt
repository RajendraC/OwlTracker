package com.owl.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** 2.12: a bill you added, against a payment: clear match, maybe, or neither. */
class BillMatchTest {
    private val dec5 = LocalDate.of(2026, 12, 5)
    private val pru = PlannedPay("p", "Icici Prudential Life", 1_489_00, Every.MONTH, dec5, bill = true, how = PaidHow.AUTOPAY, categoryId = Cat.INSURANCE)
    private val power = PlannedPay("e", "BESCOM", 1_800_00, Every.MONTH, dec5, bill = true, categoryId = Cat.UTILITIES)
    private fun paid(name: String, rupees: Long, on: LocalDate = dec5, key: String = name.lowercase()) = PaidSeen(key, name, on, rupees * 100)

    @Test
    fun theUsersInsurancePremiumIsAClearMatch() {
        assertTrue(Planned.matches(pru, paid("Icici Prudential Life Insurance Company Limited", 1489)))
        assertEquals(dec5, Planned.dueNear(pru, dec5))
    }

    @Test
    fun theUsersAxisSmsNamesTheInsurerNotTheUpiId() {
        val r = SmsParser.parse(SmsMessage(1, "AX-AXISBK-S",
            "Your A/c has been debited towards Icici Prudential Life Insurance Company Limited for INR 1489.00 on 05-12-26. a2f0d57668d24814a696593ec3add1cb@okaxis - Axis Bank", 0))
        val t = (r as ParseResult.Accepted).tx
        assertEquals(1_489_00L, t.amountPaise)
        assertTrue("payee was ${t.merchantRaw}", t.merchantRaw.orEmpty().lowercase().startsWith("icici prudential life"))
    }

    @Test
    fun aFixedBillWantsTheAmountWithinAboutTwoPercent() {
        assertTrue(Planned.amountFits(pru, 1_510_00))
        assertFalse(Planned.amountFits(pru, 1_600_00))
        // A bill that varies (power, phone) takes a wider range
        assertTrue(Planned.amountFits(power, 2_300_00))
        assertFalse(Planned.amountFits(power, 3_000_00))
    }

    @Test
    fun aUpiIdWithTheAmountNearTheDateIsAMaybe() {
        val upi = paid("a2f0d57668d24814a696593ec3add1cb@okaxis", 1489)
        assertFalse(Planned.matches(pru, upi))
        assertTrue(Planned.mayBe(pru, upi))
        assertFalse(Planned.mayBe(pru, paid("a2f0d57668d2@okaxis", 1489, dec5.plusDays(15)))) // too far from a due date
        assertFalse(Planned.mayBe(pru, paid("a2f0d57668d2@okaxis", 1700))) // not close
        // Once Yes remembers that payee, it's a clear match
        assertTrue(Planned.matches(pru.copy(match = upi.key), upi))
    }

    @Test
    fun theLastDueDateOnOrBeforeADay() {
        assertEquals(dec5, Planned.lastDueOnOrBefore(pru, LocalDate.of(2026, 12, 9)))
        assertEquals(LocalDate.of(2026, 11, 5), Planned.lastDueOnOrBefore(pru, LocalDate.of(2026, 12, 4)))
        assertNull(Planned.dueNear(pru, LocalDate.of(2026, 12, 20)))
    }
}

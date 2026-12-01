package com.owl.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** AutoPay messages, from the user's own (masked) bank SMS, 30 Nov and 1 Dec 2026. */
class MandatesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val nov30 = LocalDate.of(2026, 11, 30).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
    private fun sms(from: String, body: String, at: Long = nov30) = SmsMessage(1, from, body, at)

    private val revoked = sms("AX-AXISBK-S", "Your UPI mandate has been successfully revoked towards Google Asia Pacific Pte.Ltd for INR 529.00 - Axis Bank")
    private val siCard = sms("VM-ICICIT-S", "We have activated Standing Instruction on ICICI Bank Credit Card XX01. Merchant: Mahindra Holidays Resorts Indi, Maximum Amount: INR 21467, Frequency: as_presented, Start Date: 27/10/2026, End Date: 7/9/2027, Mandate ID: ICKxxxxxxx. To manage your Standing Instructions, visit www.icici.bank.in - Personal - Cards - Manage Standing Instructions. Call 1800 1080 for queries.", nov30 - 34L * 86_400_000)
    private val upcoming = sms("AX-AXISBK-S", "For the upcoming mandate set for 05-11-26, INR 1489.00 will be debited from your A/c towards Icici Prudential Life Insurance Company Limited for UPI Mandate, 000000000000. To stop execution, pause mandate - Axis Bank", nov30 - 26L * 86_400_000)

    @Test
    fun aCancelledUpiMandate() {
        val m = Mandates.parse(revoked, zone)!!
        assertEquals(MandateEvent.REVOKED, m.event)
        assertEquals("Google Asia Pacific", m.payee)
        assertEquals(529_00L, m.paise)
    }

    @Test
    fun aStandingInstructionOnACard() {
        val m = Mandates.parse(siCard, zone)!!
        assertEquals(MandateEvent.SET_UP, m.event)
        assertEquals("Mahindra Holidays Resorts Indi", m.payee)
        assertEquals(21467_00L, m.paise)
        assertEquals("when billed", m.every)
        assertEquals(LocalDate.of(2026, 10, 27), m.start)
        assertEquals(LocalDate.of(2027, 9, 7), m.end)
        assertTrue(m.onCard)
    }

    @Test
    fun anUpcomingDebit() {
        val m = Mandates.parse(upcoming, zone)!!
        assertEquals(MandateEvent.UPCOMING, m.event)
        assertEquals("Icici Prudential Life Insurance", m.payee)
        assertEquals(1489_00L, m.paise)
        assertEquals(LocalDate.of(2026, 11, 5), m.debitOn)
        assertFalse(MandateState.isInvestment(m.payee))
    }

    @Test
    fun paymentsAndOtherMessagesAreNotAutoPayNews() {
        SampleSms.messages(nov30).forEach { assertNull(it.body, Mandates.parse(it, zone)) }
        assertNull(Mandates.parse(sms("+919876543210", "Your UPI mandate has been successfully revoked towards X for INR 5"), zone))
    }

    @Test
    fun theirNewsFoldsIntoWhereEachStands() {
        val seen = listOf(siCard, upcoming, revoked).mapNotNull { Mandates.parse(it, zone) }
        val states = MandateState.fold(seen, LocalDate.of(2026, 11, 30))
        val mahindra = states.first { it.payee.startsWith("Mahindra") }
        assertTrue(mahindra.active)
        val google = states.first { it.payee.startsWith("Google") }
        assertFalse(google.active)
        // The 5 Nov debit has passed: nothing still to come
        assertNull(states.first { it.payee.startsWith("Icici") }.nextOn)
        assertTrue(MandateState.isInvestment("Indian Clearing Corporation"))
    }

    @Test
    fun anIciciAchDebitToGrowwIsAnInvestment() {
        val r = SmsParser.parse(sms("JD-ICICIT-S", "ICICI Bank Acc XX856 debited Rs. 10,000.00 on 01-Dec-26 InfoACH*GROWW INV.Avl Bal Rs. 8,488.21.To dispute call 18002662 or SMS BLOCK 856 to 9215676766"))
        val t = (r as ParseResult.Accepted).tx
        assertEquals(10_000_00L, t.amountPaise)
        val known = MerchantRegistry.match(t.merchantRaw, t.vpa)
        assertEquals("groww", known?.key)
        assertEquals(Cat.INVESTMENTS, Categorizer().categorize(t, MerchantRegistry.keyFor(known, t.merchantRaw, t.vpa), known))
        // A clearing house named instead of the app
        assertEquals(Cat.INVESTMENTS, MerchantRegistry.match("ICCL", null)?.category)
        assertEquals(Cat.INVESTMENTS, Categorizer().categorize("x", "BSE LTD", null, Direction.DEBIT, TxKind.NORMAL, null, ""))
    }
}

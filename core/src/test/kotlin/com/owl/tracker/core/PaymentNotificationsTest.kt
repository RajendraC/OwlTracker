package com.owl.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** 2.14: payments of ₹500 or less without an SMS from 1 Jan 2027, read from UPI and bank app notifications. */
class PaymentNotificationsTest {
    private val gpay = "com.google.android.apps.nbu.paisa.user"
    private val phonepe = "com.phonepe.app"
    private val paytm = "net.one97.paytm"

    private fun out(pkg: String, title: String?, text: String?) = PaymentNotifications.parse(pkg, title, text, 1_000L)

    @Test
    fun paymentsOutInTheUsualWordings() {
        out(phonepe, "Paid ₹120 to Ramesh Kumar", "Payment successful").let {
            assertEquals(120_00L, it!!.amountPaise); assertEquals(Direction.DEBIT, it.direction); assertEquals("Ramesh Kumar", it.merchantRaw)
        }
        out(paytm, "Paid Rs.45 to Sri Sai Tea Stall", "From your Paytm UPI").let { assertEquals(45_00L, it!!.amountPaise); assertEquals("Sri Sai Tea Stall", it.merchantRaw) }
        out(gpay, "₹250 paid to Fresh Mart", "Paid via UPI").let { assertEquals(250_00L, it!!.amountPaise); assertEquals("Fresh Mart", it.merchantRaw) }
        out(gpay, null, "You sent ₹80.50 to auto.driver7@okicici").let {
            assertEquals(80_50L, it!!.amountPaise); assertEquals("auto.driver7@okicici", it.vpa)
        }
    }

    @Test
    fun moneyIn() {
        out(phonepe, "Received ₹500 from Priya", null).let { assertEquals(Direction.CREDIT, it!!.direction); assertEquals("Priya", it.merchantRaw) }
        out(gpay, "Anil sent you ₹300", "Tap to view").let { assertEquals(Direction.CREDIT, it!!.direction); assertEquals(300_00L, it.amountPaise) }
    }

    @Test
    fun notPaymentsAreLeftAlone() {
        assertNull(out(gpay, "Ramesh requested ₹200", "Pay now"))
        assertNull(out(phonepe, "You won ₹25 cashback", "Scratch card"))
        assertNull(out(paytm, "Payment of ₹120 to Ramesh failed", null))
        assertNull(out(phonepe, "Electricity bill of ₹1,200 due on 5 Jan", null))
        assertNull(out("com.whatsapp.w4b", "Paid ₹120 to Ramesh", null)) // not an app on the list
        assertNull(out(gpay, "Hi there", "Your weekly summary is ready"))
    }

    @Test
    fun aBankAppIsReadLikeItsSms() {
        val t = out("com.snapwork.hdfc", "Money Sent", "Rs.140.00 debited from A/c **1234 on 02-01-27 to VPA chai.point@ybl (UPI Ref No 400012345678)")
        assertEquals(140_00L, t!!.amountPaise); assertEquals(Direction.DEBIT, t.direction); assertEquals("1234", t.accountLast4)
    }

    // 2.15 (the user, 10 Dec): one PhonePe notification listing several payments
    private val combined = "· PhonePe has sent ₹2 to you\n· ₹648 has been sent to pinelabs.11697545@pineaxis\n+ 5 more"

    @Test
    fun aNotificationListingSeveralPaymentsIsReadLineByLine() {
        val all = PaymentNotifications.parseAll(phonepe, "7 new completed transaction updates", combined, null, 1_000L)
        assertEquals(2, all.size)
        all[0].let {
            assertEquals(2_00L, it.amountPaise); assertEquals(Direction.CREDIT, it.direction); assertEquals("PhonePe", it.merchantRaw)
            assertTrue(PaymentNotifications.small(it))
        }
        all[1].let {
            assertEquals(648_00L, it.amountPaise); assertEquals(Direction.DEBIT, it.direction); assertEquals("pinelabs.11697545@pineaxis", it.vpa)
            assertFalse("above ₹500: only its SMS counts", PaymentNotifications.small(it))
        }
        // Android's own lines (InboxStyle) read the same
        val lines = listOf("PhonePe has sent ₹2 to you", "₹648 has been sent to pinelabs.11697545@pineaxis")
        assertEquals(all.map { it.amountPaise to it.direction }, PaymentNotifications.parseAll(phonepe, "7 new completed transaction updates", "+ 5 more", lines, 1_000L).map { it.amountPaise to it.direction })
    }

    @Test
    fun moneySentToYouIsMoneyIn() {
        out(phonepe, "PhonePe has sent ₹2 to you", null).let { assertEquals(Direction.CREDIT, it!!.direction); assertEquals("PhonePe", it.merchantRaw) }
        out(gpay, "₹150 credited to your account", null).let { assertEquals(Direction.CREDIT, it!!.direction); assertEquals("Google Pay", it.merchantRaw) }
        out(paytm, "Rs.40 has been sent to you by Suresh", null).let { assertEquals(Direction.CREDIT, it!!.direction); assertEquals("Suresh", it.merchantRaw) }
        out(phonepe, "Ravi has sent you ₹75", null).let { assertEquals(Direction.CREDIT, it!!.direction); assertEquals(75_00L, it.amountPaise) }
        // never a payment "to you" going out
        listOf("You", "your account", "me").forEach { who ->
            out(gpay, "Paid ₹30 to $who", null)?.let { assertFalse("paid to $who", it.direction == Direction.DEBIT) }
        }
    }

    @Test
    fun newWordingsForMoneyGoingOut() {
        out(phonepe, "₹120 has been paid to Ramesh Kumar", null).let { assertEquals(Direction.DEBIT, it!!.direction); assertEquals("Ramesh Kumar", it.merchantRaw) }
        out(gpay, "₹45 sent to Chai Point successfully", null).let { assertEquals(45_00L, it!!.amountPaise); assertEquals("Chai Point", it.merchantRaw) }
        out(paytm, "₹60 was sent to auto.driver7@okicici", null).let { assertEquals("auto.driver7@okicici", it!!.vpa) }
        // a single PhonePe payment as before
        out(phonepe, "Paid ₹137 to Chai Point", "Payment successful").let { assertEquals(137_00L, it!!.amountPaise); assertEquals(Direction.DEBIT, it.direction) }
    }

    @Test
    fun oneLineThatIsntAPaymentDoesntSpoilTheOthers() {
        val all = PaymentNotifications.parseAll(gpay, "3 new updates", "Paid ₹50 to Tea Stall\nRamesh requested ₹200\nPayment of ₹90 to Bus Pass failed", null, 1_000L)
        assertEquals(listOf(50_00L), all.map { it.amountPaise })
    }

    @Test
    fun eachSmsIsCheckedAgainstTheNotificationReadForIt() {
        val m = 60_000L
        val reads = listOf(
            NotificationCheck.Read(10 * m, 120_00, Direction.DEBIT, "Paid ₹120 to A"),
            NotificationCheck.Read(20 * m, 2_00, Direction.DEBIT, "PhonePe has sent ₹2 to you"),
            NotificationCheck.Read(30 * m, 60_00, Direction.DEBIT, "Paid ₹60 to B"),
        )
        val sms = listOf(
            NotificationCheck.Sms(10 * m + 40_000, 120_00, Direction.DEBIT), // matched
            NotificationCheck.Sms(21 * m, 2_00, Direction.CREDIT),           // differed: the other way
            NotificationCheck.Sms(40 * m, 60_00, Direction.DEBIT),           // 10 minutes off: missed
            NotificationCheck.Sms(99 * m, 70_00, Direction.DEBIT),           // too recent to judge
        )
        val s = NotificationCheck.score(reads, sms, 0, 100 * m)
        assertEquals(1, s.matched); assertEquals(1, s.differed); assertEquals(1, s.missed)
        assertEquals(listOf("PhonePe has sent ₹2 to you"), s.differedTexts)
    }
}

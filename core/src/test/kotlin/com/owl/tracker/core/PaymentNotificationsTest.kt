package com.owl.tracker.core

import org.junit.Assert.assertEquals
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
}

package com.owl.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.18: payments in another currency. Card numbers here are made up and already masked. */
class FxTest {
    private val now = 1_792_300_000_000L

    private fun parse(body: String, sender: String = "AX-HDFCBK-S", rates: Map<String, Long> = Fx.DEFAULT_RATES) =
        (SmsParser.parse(SmsMessage(1, sender, body, now), rates) as? ParseResult.Accepted)?.tx

    @Test
    fun aDollarCardPaymentIsReadAtTheRateInUse() {
        val t = parse("Spent USD 20.00 On HDFC Bank Card 1234 At ANTHROPIC On 2026-12-05:10:22:11. Not You? To Block+Reissue Call 18002586161")
        assertNotNull(t)
        t!!
        assertEquals(Foreign("USD", 2000), t.foreign)
        assertEquals(Fx.toPaise(2000, 92_50), t.amountPaise)
        assertEquals(185_000L, t.amountPaise)
        assertEquals(Direction.DEBIT, t.direction)
        assertEquals("1234", t.accountLast4)
        assertEquals("Claude", MerchantRegistry.match(t.merchantRaw, t.vpa)?.displayName)
        assertTrue("an estimate waits for a look", t.needsReview)
        assertEquals(4, t.format)
    }

    @Test
    fun theUsersOwnRateIsUsed() {
        val t = parse("USD 20.00 spent using ICICI Bank Card XX1234 on 05-Dec-26 on OPENAI *CHATGPT SUBSCR. Avl Limit: INR 1,23,456.78.", "VM-ICICIT-S",
            Fx.rates(mapOf("USD" to 89_10)))!!
        assertEquals(178_200L, t.amountPaise)
        assertEquals("USD", t.foreign?.code)
    }

    @Test
    fun theLimitInRupeesIsNotTheAmount() {
        val t = parse("USD 20.00 spent using ICICI Bank Card XX1234 on 05-Dec-26 on ANTHROPIC. Avl Limit: INR 1,23,456.78.", "VM-ICICIT-S")!!
        assertEquals(185_000L, t.amountPaise)
    }

    @Test
    fun aRupeeAmountGivenByTheBankIsUsedAndCountsAsChecked() {
        val t = parse("INR 1,782.40 spent on HDFC Bank Card 1234 at ANTHROPIC (USD 20.00) on 05-Dec-26.")!!
        assertEquals(178_240L, t.amountPaise)
        assertEquals(Foreign("USD", 2000, confirmed = true), t.foreign)
        assertFalse(t.needsReview && t.foreign?.confirmed == false)
    }

    @Test
    fun otherCurrenciesAndSymbols() {
        assertEquals("EUR" to 999L, Fx.find("Card used for €9.99 at SPOTIFY"))
        assertEquals("GBP" to 400L, Fx.find("Spent £4 at TFL"))
        assertEquals("AED" to 15_000L, Fx.find("AED 150.00 spent at DUBAI MALL"))
        assertEquals("AED" to 15_000L, Fx.find("Purchase of 150.00 AED at CARREFOUR"))
        assertEquals("SGD" to 1_250L, Fx.find("Txn of S$12.50 at GRAB"))
        assertEquals("USD" to 2_000L, Fx.find("Txn of US$20 at CURSOR"))
        assertNull(Fx.find("Rs.500 debited from A/c XX1234 to ZOMATO"))
        assertNull(Fx.find("Avl Limit: USD 5,000"))
    }

    @Test
    fun aCardAlertWithNoVerbInDollars() {
        val t = parse("Txn USD 49.00 On HDFC Bank Card 1234 At GITHUB On 05-12 Not You? Call 18002586161")!!
        assertEquals(Fx.toPaise(4900, 92_50), t.amountPaise)
    }

    @Test
    fun aRupeeSmsIsUnchanged() {
        val t = parse("Rs.649.00 debited from A/c XX5521 on 17-10-26 UPI/P2M/629212345678/NETFLIX")!!
        assertNull(t.foreign)
        assertEquals(64_900L, t.amountPaise)
    }

    @Test
    fun storedAndReadBack() {
        val f = Foreign("USD", 2000, confirmed = true, feePaise = 6_250, feeSms = 4417)
        assertEquals(f, Foreign.decode(f.encode()))
        assertEquals(Foreign("EUR", 999), Foreign.decode("EUR 999 0"))
        assertNull(Foreign.decode("bad"))
        assertEquals("$20.00", Foreign("USD", 2000).label)
        assertEquals("AED 1,500.00", Foreign("AED", 150_000).label)
    }

    @Test
    fun typedRates() {
        assertEquals(89_10L, Fx.parseRate("89.1"))
        assertEquals(92_50L, Fx.parseRate("92.50"))
        assertEquals(60L, Fx.parseRate("0.60"))
        assertNull(Fx.parseRate("abc"))
        assertNull(Fx.parseRate("0"))
        assertEquals("89.10", Fx.rateText(89_10))
        assertEquals(89_12L, Fx.rateOf(178_240, 2000))
    }

    @Test
    fun feeMessages() {
        assertTrue(Fx.isFee("Rs.62.50 debited from your card XX1234 towards Forex Markup Fee"))
        assertTrue(Fx.isFee("Cross currency charges of INR 45.00 levied on Card XX1234"))
        assertFalse(Fx.isFee("Rs.500 spent at ZOMATO"))
    }
}

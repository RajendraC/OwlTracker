package com.owl.tracker.sms

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.owl.tracker.TEST_CLOCK
import com.owl.tracker.TestApp
import com.owl.tracker.core.PaymentNotifications
import com.owl.tracker.core.SmsMessage
import com.owl.tracker.data.Source
import com.owl.tracker.sampleInbox
import com.owl.tracker.ui.AppViewModel
import com.owl.tracker.ui.MainActivity
import com.owl.tracker.ui.passSetupSteps
import com.owl.tracker.ui.setMonthlyTotal
import com.owl.tracker.ui.tapTag
import com.owl.tracker.ui.waitForTag
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 2.14 (the user, 9 Dec): from 1 Jan 2027 banks need not text about payments of ₹500 or less. Those are read from
 * payment app notifications (an SMS for the same payment takes its place, never a second one), and money that left an
 * account with no message is worked out from the balances in the SMS.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [30])
class PaymentNotificationsFlowTest {
    private val inbox = sampleInbox()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(object : ExternalResource() {
        override fun before() { TestApp.inboxOverride = inbox }
        override fun after() { TestApp.inboxOverride = null; AppViewModel.homeOffersOn = false }
    }).around(compose)

    private fun onboard() = with(compose) {
        tapTag("get_started"); tapTag("allow_sms"); waitForTag("import_all"); tapTag("import_all"); tapTag("import_continue")
        setMonthlyTotal("40000"); tapTag("save_budget"); passSetupSteps(); waitForTag("budget_hero")
    }

    private val app get() = compose.activity.application as TestApp
    private val now get() = TEST_CLOCK.millis()
    private fun sync() = runBlocking { app.container.importEngine.syncNew() }
    private fun gapOf(last4: String) = runBlocking { NoSmsGap.measure(app) }!!.accounts.firstOrNull { it.account.endsWith(last4) }?.paise ?: 0L
    private fun total() = runBlocking { NoSmsGap.measure(app) }!!.total

    @Test
    fun aSmallPaymentFromPhonePeIsAddedOnceAndItsSmsTakesItsPlace() {
        onboard()
        val p = PaymentNotifications.parse("com.phonepe.app", "Paid ₹137 to Chai Point", "Payment successful", now - 600_000)!!
        val id = runBlocking { app.container.importEngine.addFromNotification(p) }
        assertNotNull(id)
        assertNull("the same payment again", runBlocking { app.container.importEngine.addFromNotification(p.copy(timestamp = p.timestamp + 30_000)) })
        val t = runBlocking { app.container.repo.transaction(id!!) }!!
        assertEquals(Source.NOTIFICATION, t.source); assertEquals("Chai Point", t.merchantName); assertEquals(137_00L, t.amountPaise)

        // The bank did send an SMS after all: one payment, now the SMS's, with its account
        inbox += SmsMessage(99_301, "VM-HDFCBK", "Rs.137.00 debited from A/c **1234 on 18-10-26 to VPA chaipoint@ybl (UPI Ref No 400012345678)", now - 540_000)
        sync()
        val all = runBlocking { app.container.repo.transactions(now - 3_600_000, now + 60_000) }.filter { it.amountPaise == 137_00L }
        assertEquals(1, all.size)
        assertEquals(Source.SMS, all.single().source)
        assertEquals("Chai Point", all.single().merchantName)
        assertTrue(all.single().accountLabel.orEmpty().endsWith("1234"))
    }

    @Test
    fun aNotificationAfterItsSmsIsNotASecondPayment() {
        onboard()
        inbox += SmsMessage(99_311, "VM-HDFCBK", "Rs.640.00 debited from A/c **1234 on 18-10-26 to VPA freshmart@okhdfc (UPI Ref No 400012345679)", now - 900_000)
        sync()
        val p = PaymentNotifications.parse("com.google.android.apps.nbu.paisa.user", "₹640 paid to Fresh Mart", null, now - 880_000)!!
        assertNull(runBlocking { app.container.importEngine.addFromNotification(p) })
    }

    @Test
    fun moneyGoneWithoutAMessageIsWorkedOutAndAddsUp() {
        onboard()
        // Balance 20,000 after ₹1,000; later ₹800 more and 18,560 left: ₹640 went without a message
        inbox += SmsMessage(99_321, "VM-HDFCBK", "Rs.1000.00 debited from A/c **7777 on 18-10-26 to VPA shop1@ybl. Avl Bal Rs 20000.00", now - 7_200_000)
        inbox += SmsMessage(99_322, "VM-HDFCBK", "Rs.800.00 debited from A/c **7777 on 18-10-26 to VPA shop2@ybl. Avl Bal Rs 18560.00", now - 3_600_000)
        sync()
        assertEquals(640_00L, gapOf("7777"))
        val before = total()
        // a ₹140 payment read from a notification explains part of it
        runBlocking { app.container.importEngine.addFromNotification(PaymentNotifications.parse("net.one97.paytm", "Paid Rs.140 to Tea Stall", null, now - 5_000_000)!!) }
        assertEquals(before - 140_00L, total())
        // and added as one payment, the rest is accounted for
        val vm = ViewModelProvider(compose.activity)[AppViewModel::class.java]
        vm.addNoSmsGap(500_00L)
        compose.waitUntil(5_000) { total() == before - 640_00L }
    }

    @Test
    fun notNowKeepsItAwayUnlessItGrows() {
        onboard()
        inbox += SmsMessage(99_331, "VM-HDFCBK", "Rs.1000.00 debited from A/c **7777 on 18-10-26 to VPA shop1@ybl. Avl Bal Rs 20000.00", now - 7_200_000)
        inbox += SmsMessage(99_332, "VM-HDFCBK", "Rs.800.00 debited from A/c **7777 on 18-10-26 to VPA shop2@ybl. Avl Bal Rs 18560.00", now - 3_600_000)
        sync()
        val g = runBlocking { NoSmsGap.now(app) }!!
        NoSmsGap.notNow(app, g)
        assertNull(runBlocking { NoSmsGap.now(app) })
        inbox += SmsMessage(99_333, "VM-HDFCBK", "Rs.600.00 debited from A/c **7777 on 18-10-26 to VPA shop3@ybl. Avl Bal Rs 17660.00", now - 600_000)
        sync()
        assertEquals(g.paise + 300_00L, runBlocking { NoSmsGap.now(app) }!!.paise) // grew by ₹300
    }
}

package com.owl.tracker.sms

import android.provider.Settings
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.app.NotificationManagerCompat
import com.owl.tracker.TEST_CLOCK
import com.owl.tracker.TestApp
import com.owl.tracker.core.Direction
import com.owl.tracker.core.SmsMessage
import com.owl.tracker.data.Doubles
import com.owl.tracker.data.NewTxn
import com.owl.tracker.data.Source
import com.owl.tracker.nudge.Nudges
import com.owl.tracker.nudge.SmallPays
import com.owl.tracker.sampleInbox
import com.owl.tracker.ui.AppViewModel
import com.owl.tracker.ui.MainActivity
import com.owl.tracker.ui.passSetupSteps
import com.owl.tracker.ui.setMonthlyTotal
import com.owl.tracker.ui.tapTag
import com.owl.tracker.ui.waitForTag
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 2.15 (the user, 10 Dec): PhonePe listed "PhonePe has sent ₹2 to you" (cashback) and "₹648 has been sent to …" in one
 * notification; it was saved as ₹2 paid to "You". Now each line is read on its own, "to you" is money in, only ₹500 or
 * less comes from a notification, an SMS within 2 minutes is the same payment and 2 to 30 minutes is a possible double.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [30])
class CombinedNotificationsTest {
    private val inbox = sampleInbox()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(object : ExternalResource() {
        override fun before() { TestApp.inboxOverride = inbox }
        override fun after() { TestApp.inboxOverride = null; AppViewModel.homeOffersOn = false }
    }).around(compose)

    private val app get() = compose.activity.application as TestApp
    private val repo get() = app.container.repo
    private val now get() = TEST_CLOCK.millis()
    private val phonepe = "com.phonepe.app"
    private val heading = "7 new completed transaction updates"
    private val combined = "· PhonePe has sent ₹2 to you\n· ₹648 has been sent to pinelabs.11697545@pineaxis\n+ 5 more"

    private fun onboard() = with(compose) {
        tapTag("get_started"); tapTag("allow_sms"); waitForTag("import_all"); tapTag("import_all"); tapTag("import_continue")
        setMonthlyTotal("40000"); tapTag("save_budget"); passSetupSteps(); waitForTag("budget_hero")
        // Notification access, as Android records it when the user turns it on
        Settings.Secure.putString(app.contentResolver, "enabled_notification_listeners", "${app.packageName}/${PaymentNotificationService::class.java.name}")
        PayNotifs.setOn(app, true)
    }

    private fun sync() = runBlocking { app.container.importEngine.syncNew() }
    private fun handle(title: String?, text: String?, at: Long, pkg: String = phonepe) = runBlocking { PayNotifs.handle(app, pkg, title, text, null, at) }
    private fun around(at: Long) = runBlocking { repo.transactions(at - 3_600_000, at + 3_600_000) }.filter { !it.isPortion }.distinctBy { it.id }
    private fun doubles() = Doubles.parse(runBlocking { repo.settings() }.possibleDoubles).toMap()

    @Test
    fun theCombinedPhonePeNotificationAddsTheCashbackAsMoneyInAndLeavesTheBigOneToTheSms() {
        onboard()
        val at = now - 3_000_000
        assertEquals(1, handle(heading, combined, at))
        val two = around(at).filter { it.amountPaise == 2_00L }
        assertEquals(1, two.size)
        assertEquals(Direction.CREDIT, two.single().direction)
        assertEquals("PhonePe", two.single().merchantName)
        assertTrue("₹648 is the SMS's to add", around(at).none { it.amountPaise == 648_00L })
        assertEquals("both were read, for the check", 2, PayNotifs.reads(app).count { it.at == at })
        // PhonePe posts it again as more come in: nothing twice
        assertEquals(0, handle(heading, combined, at + 20_000))
    }

    @Test
    fun anSmsWithinTwoMinutesIsTheSamePaymentAndLaterIsAPossibleDouble() {
        onboard()
        val a = now - 5_000_000
        handle("Paid ₹137 to Chai Point", "Payment successful", a)
        inbox += SmsMessage(99_501, "VM-HDFCBK", "Rs.137.00 debited from A/c **1234 on 18-10-26 to VPA chaipoint@ybl (UPI Ref No 400012345601)", a + 90_000)
        sync()
        around(a).filter { it.amountPaise == 137_00L }.let { assertEquals(1, it.size); assertEquals(Source.SMS, it.single().source) }

        val b = now - 2_000_000
        handle("Paid ₹143 to Tea Stall", null, b)
        inbox += SmsMessage(99_502, "VM-HDFCBK", "Rs.143.00 debited from A/c **1234 on 18-10-26 to VPA teastall@ybl (UPI Ref No 400012345602)", b + 4 * 60_000)
        sync()
        val both = around(b).filter { it.amountPaise == 143_00L }
        assertEquals("4 minutes apart: both kept", 2, both.size)
        val sms = both.single { it.source == Source.SMS }
        assertEquals(both.single { it.source == Source.NOTIFICATION }.id, doubles()[sms.id])

        // Merge: one payment, the SMS's
        runBlocking { repo.mergeDouble(sms.id, doubles()[sms.id]!!) }
        around(b).filter { it.amountPaise == 143_00L }.let { assertEquals(1, it.size); assertEquals(Source.SMS, it.single().source) }
        assertTrue(doubles().isEmpty())
    }

    @Test
    fun twoEqualPaymentsAMinuteApartStayTwo() {
        onboard()
        val a = now - 4_000_000
        handle("Paid ₹23 to Chai Point", null, a)
        handle("Paid ₹23 to Chai Point", null, a + 3 * 60_000)
        inbox += SmsMessage(99_511, "VM-HDFCBK", "Rs.23.00 debited from A/c **1234 on 18-10-26 to VPA chaipoint@ybl (UPI Ref No 400012345611)", a + 20_000)
        inbox += SmsMessage(99_512, "VM-HDFCBK", "Rs.23.00 debited from A/c **1234 on 18-10-26 to VPA chaipoint@ybl (UPI Ref No 400012345612)", a + 3 * 60_000 + 30_000)
        sync()
        val rows = around(a).filter { it.amountPaise == 23_00L }
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.source == Source.SMS })
    }

    @Test
    fun turnedOffNothingIsReadAndTheEveningAsksInstead() {
        onboard()
        PayNotifs.setOn(app, false)
        assertEquals(0, handle("Paid ₹61 to Auto", null, now - 600_000))
        assertTrue(around(now).none { it.amountPaise == 61_00L })
        assertTrue(SmallPays.wanted(app))
        assertTrue(runBlocking { SmallPays.run(app) })
        val shown = shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).allNotifications
        assertTrue(shown.any { it.channelId == Nudges.SMALL })
        assertFalse("once a day", runBlocking { SmallPays.run(app) })
        Nudges.setOn(app, Nudges.SMALL, false)
        assertFalse(SmallPays.wanted(app))
    }

    @Test
    fun theCheckCountsWhatTheSmsAgreedWith() {
        onboard()
        val a = now - 3_000_000
        handle("Paid ₹151 to Chai Point", null, a)
        inbox += SmsMessage(99_521, "VM-HDFCBK", "Rs.151.00 debited from A/c **1234 on 18-10-26 to VPA chaipoint@ybl (UPI Ref No 400012345621)", a + 40_000)
        inbox += SmsMessage(99_522, "VM-HDFCBK", "Rs.152.00 debited from A/c **1234 on 18-10-26 to VPA teastall@ybl (UPI Ref No 400012345622)", a + 600_000)
        sync()
        val s = runBlocking { PayNotifs.check(app) }!!
        assertEquals(1, s.matched); assertEquals(1, s.missed); assertEquals(0, s.differed)
    }

    @Test
    fun theTwoRupeePaidToYouIsPutRightOnUpdate() {
        onboard()
        // As 2.14 saved it
        val at = now - 7_000_000
        val row = NewTxn(
            amountPaise = 2_00L, direction = Direction.DEBIT, occurredAt = at, merchantName = "You", merchantKey = "you", merchantPackage = null,
            vpa = null, categoryId = com.owl.tracker.core.Cat.OTHERS, accountLabel = null, senderGroup = null, sender = "PhonePe", refNo = null,
            source = Source.NOTIFICATION, smsId = null, needsReview = false, excluded = false, note = null, kind = com.owl.tracker.core.TxKind.NORMAL,
            smsBody = "$heading\n$combined",
        )
        val id = runBlocking { repo.addManual(row) }
        runBlocking { repo.updateSettings { it.copy(notifFix = 0) } }
        sync()
        val t = runBlocking { repo.transaction(id) }!!
        assertEquals(Direction.CREDIT, t.direction)
        assertEquals("PhonePe", t.merchantName)
    }
}

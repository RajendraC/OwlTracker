package com.owl.tracker.nudge

import android.app.NotificationManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.owl.tracker.TEST_CLOCK
import com.owl.tracker.TestApp
import com.owl.tracker.core.Cat
import com.owl.tracker.core.Every
import com.owl.tracker.core.PaidHow
import com.owl.tracker.core.PlannedPay
import com.owl.tracker.core.SmsMessage
import com.owl.tracker.data.PlannedStore
import com.owl.tracker.sampleInbox
import com.owl.tracker.ui.AppViewModel
import com.owl.tracker.ui.MainActivity
import com.owl.tracker.ui.passSetupSteps
import com.owl.tracker.ui.setMonthlyTotal
import com.owl.tracker.ui.tapTag
import com.owl.tracker.ui.waitForTag
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
import java.time.LocalDate

/**
 * 2.12 (the user, 7 Dec): a bill you added, against the payments that come in. The user's own Axis SMS for their
 * ICICI Prudential premium is a clear match (a quiet "paid ✓"); the same amount to a bare UPI ID is asked about; a
 * bill a few days past its date with nothing seen is asked about once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [30])
class BillChecksTest {
    private val inbox = sampleInbox()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(object : ExternalResource() {
        override fun before() { TestApp.inboxOverride = inbox }
        override fun after() { TestApp.inboxOverride = null; AppViewModel.homeOffersOn = false }
    }).around(compose)

    /** The user's SMS (7 Dec), its date moved to the test clock's week. */
    private fun axis(id: Long) = SmsMessage(id, "AX-AXISBK-S",
        "Your A/c has been debited towards Icici Prudential Life Insurance Company Limited for INR 1489.00 on 16-10-26. a2f0d57668d24814a696593ec3add1cb@okaxis - Axis Bank",
        TEST_CLOCK.millis() - 2 * 3_600_000L)

    private fun upi(id: Long, rupees: String) = SmsMessage(id, "VM-HDFCBK",
        "Rs $rupees debited from a/c **4321 on 16-10-26 to VPA a2f0d57668d24814a696593ec3add1cb@okaxis. Ref 999888777611 -HDFC Bank",
        TEST_CLOCK.millis() - 3_600_000L)

    private val oct18: LocalDate = LocalDate.of(2026, 10, 18)

    private fun onboard() = with(compose) {
        tapTag("get_started"); tapTag("allow_sms"); waitForTag("import_all"); tapTag("import_all"); tapTag("import_continue")
        setMonthlyTotal("40000"); tapTag("save_budget"); passSetupSteps(); waitForTag("budget_hero")
    }

    private fun addBill(app: TestApp, next: LocalDate, match: String = "") = runBlocking {
        val b = PlannedPay("icici_pru", "Icici Prudential Life", 1_489_00, Every.MONTH, next, bill = true, how = PaidHow.AUTOPAY,
            categoryId = Cat.INSURANCE, match = match)
        app.container.repo.updateSettings { s ->
            val st = PlannedStore.fromJson(s.planned)
            s.copy(planned = PlannedStore.toJson(st.copy(items = st.items.filterNot { it.id == b.id } + b)))
        }
    }

    private fun titles(app: TestApp) = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
        .map { it.extras.getCharSequence("android.title").toString() }

    @Test
    fun theUsersAxisSmsIsAClearMatchAndTicksQuietly() {
        onboard()
        val app = compose.activity.application as TestApp
        addBill(app, LocalDate.of(2026, 10, 15))
        runBlocking { PaymentChecks.run(app) } // the first run only notes where it's up to
        inbox += axis(99_201)
        runBlocking { app.container.importEngine.syncNew(); PaymentChecks.run(app) }
        val t = runBlocking { app.container.repo.smsTransactionsSince(0) }.first { it.smsId == 99_201L }
        assertTrue("payee was ${t.merchantName}", titles(app).contains("Icici Prudential Life ₹1,489 paid ✓"))
        assertTrue(titles(app).none { it.contains("Was it your") })
        // Asked once only, however often the check runs
        runBlocking { BillChecks.check(app, listOf(t)) }
        assertEquals(1, titles(app).count { it.endsWith("paid ✓") })
    }

    @Test
    fun theSameAmountToAUpiIdIsAskedAndYesRemembersThePayee() {
        onboard()
        val app = compose.activity.application as TestApp
        addBill(app, LocalDate.of(2026, 10, 15))
        runBlocking { PaymentChecks.run(app) }
        inbox += upi(99_211, "1489.00")
        inbox += upi(99_212, "2300.00") // not close to ₹1,489: never asked
        runBlocking { app.container.importEngine.syncNew(); PaymentChecks.run(app) }
        val asked = titles(app).filter { it.contains("Was it your") }
        assertEquals(listOf("₹1,489 paid on 16 Oct. Was it your Icici Prudential Life bill?"), asked)

        val t = runBlocking { app.container.repo.smsTransactionsSince(0) }.first { it.smsId == 99_211L }
        // On Home too, for one the app picked up itself
        assertEquals(listOf(t.id), runBlocking { BillChecks.asks(app) }.map { it.txn.id })
        runBlocking { BillChecks.confirm(app, "icici_pru", t.id) }
        val bill = runBlocking { PlannedStore.fromJson(app.container.repo.settings().planned).items.single { it.id == "icici_pru" } }
        assertEquals(t.merchantKey, bill.match)
        assertEquals(Cat.INSURANCE, runBlocking { app.container.repo.transaction(t.id) }!!.categoryId)
        assertTrue(runBlocking { BillChecks.asks(app) }.isEmpty())
        // From now on, that payee is a clear match
        assertTrue(BillChecks.paidBill(app, listOf(bill), t) != null)
    }

    @Test
    fun aBillPastItsDateUnpaidIsAskedOnceAndNotYetWaits() {
        onboard()
        val app = compose.activity.application as TestApp
        addBill(app, oct18.minusDays(6)) // due 12 Oct, nothing seen
        val missed = runBlocking { BillChecks.missed(app) }
        assertEquals(listOf("icici_pru|2026-10-12"), missed.map { it.key })
        runBlocking { BillChecks.checkMissed(app) }
        assertTrue(titles(app).contains("Icici Prudential Life ₹1,489 was due on 12 Oct"))
        runBlocking { BillChecks.checkMissed(app) } // not again the same evening
        assertEquals(1, titles(app).count { it.contains("was due on") })

        BillChecks.notYet(app, missed.single().key)
        assertTrue(runBlocking { BillChecks.missed(app) }.isEmpty()) // asked again in two days, not now
        BillChecks.paidElsewhere(app, missed.single().key)
        assertTrue(runBlocking { BillChecks.missed(app) }.isEmpty())
    }

    @Test
    fun aBillAddedTodayIsNotMissedForLastMonth() {
        onboard()
        val app = compose.activity.application as TestApp
        addBill(app, LocalDate.of(2026, 11, 12))
        assertTrue(runBlocking { BillChecks.missed(app) }.isEmpty())
    }

    @Test
    fun theSwitchTurnsItAllOff() {
        onboard()
        val app = compose.activity.application as TestApp
        addBill(app, oct18.minusDays(6))
        Nudges.setOn(app, Nudges.BILLS_PAID, false)
        assertTrue(runBlocking { BillChecks.missed(app) }.isEmpty())
        Nudges.setOn(app, Nudges.BILLS_PAID, true)
        assertEquals(1, runBlocking { BillChecks.missed(app) }.size)
    }
}

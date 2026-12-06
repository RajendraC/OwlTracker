package com.owl.tracker.nudge

import android.app.NotificationManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.owl.tracker.TEST_CLOCK
import com.owl.tracker.TestApp
import com.owl.tracker.core.SmsMessage
import com.owl.tracker.sampleInbox
import com.owl.tracker.ui.MainActivity
import com.owl.tracker.ui.passSetupSteps
import com.owl.tracker.ui.setMonthlyTotal
import com.owl.tracker.ui.tapTag
import com.owl.tracker.ui.waitForTag
import com.owl.tracker.ui.waitForText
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

/**
 * 2.5 (the user, 5 Dec): a new payment the owl can't put in a category is asked about straight away, with likely
 * categories as buttons; one it could sort only gets the quieter "Was this right?".
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [30])
class SortNudgeTest {
    private val inbox = sampleInbox()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(object : ExternalResource() {
        override fun before() { TestApp.inboxOverride = inbox }
        override fun after() { TestApp.inboxOverride = null }
    }).around(compose)

    private fun card(id: Long, merchant: String, rupees: Int) = SmsMessage(id, "VM-ICICIT-T",
        "INR $rupees.00 spent using ICICI Bank Card XX1234 on 18-Oct-26 on $merchant. Avl Limit: INR 1,40,000.00. If not you, call 1800 2662/SMS BLOCK 1234 to 9215676766",
        TEST_CLOCK.millis() - 60_000)

    @Test
    fun aPaymentTheOwlCantSortIsAskedAboutStraightAway() {
        with(compose) {
            tapTag("get_started"); tapTag("allow_sms"); waitForTag("import_all"); tapTag("import_all"); tapTag("import_continue")
            setMonthlyTotal("20000"); tapTag("save_budget"); waitForTag("budget_hero")
        }
        val app = compose.activity.application as TestApp
        runBlocking { PaymentChecks.run(app) } // the first run only notes where it's up to
        inbox += card(99_001, "KUMAR TRADERS", 640)
        inbox += card(99_002, "SWIGGY", 320)
        val before = runBlocking { app.container.repo.maxTransactionId() }
        val added = runBlocking { app.container.importEngine.syncNew() }
        val after = runBlocking { app.container.repo.maxTransactionId() }
        val fresh = runBlocking { app.container.repo.transactionsAfter(before).map { "${it.merchantName}/${it.categoryId}/${it.source}" } }
        runBlocking { PaymentChecks.run(app) }
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        val titles = nm.allNotifications.map { it.extras.getCharSequence("android.title").toString() }
        val st = runBlocking { app.container.repo.settings() }
        val why = "added=$added ids $before→$after fresh=$fresh onboarded=${st.onboarded} sms=${st.smsEnabled} last=${st.lastSmsTimestamp} now=${TEST_CLOCK.millis()} allowed=${Nudges.allowed(app)} titles=$titles"
        assertTrue(why, titles.any { it.startsWith("Kumar Traders") && it.endsWith("which category?") })
        assertTrue(why, titles.none { it.startsWith("Swiggy") && it.endsWith("which category?") })
        val ask = nm.allNotifications.first { it.extras.getCharSequence("android.title").toString().startsWith("Kumar Traders") }
        // Two likely categories and More…
        assertEquals(3, ask.actions.size)
        assertEquals("More…", ask.actions.last().title.toString())
        assertEquals(Nudges.SORT, ask.channelId)
    }

    private fun onboard() = with(compose) {
        tapTag("get_started"); tapTag("allow_sms"); waitForTag("import_all"); tapTag("import_all"); tapTag("import_continue")
        setMonthlyTotal("20000"); tapTag("save_budget"); passSetupSteps(); waitForTag("budget_hero")
    }

    /** 2.9: one the app picked up itself (no notification then) is asked about in the owl's notes on Home. */
    @Test
    fun homeAsksAboutAPaymentTheAppPickedUpItself() {
        com.owl.tracker.ui.AppViewModel.homeOffersOn = true
        try {
            onboard()
            val app = compose.activity.application as TestApp
            inbox += card(99_011, "KUMAR TRADERS", 640)
            runBlocking { app.container.importEngine.syncNew(); PaymentChecks.markSeen(app) } // as when the app is open
            val first = runBlocking { PaymentChecks.waiting(app) }.first().first
            assertEquals("Kumar Traders", first.merchantName)
            with(compose) {
                // Home looks again when the month's numbers change
                waitForTag("note_sort", 15_000) // scrolls Home down to the owl's notes
                waitForText("Kumar Traders · ₹640")
                waitForTag("note_sort_pick_0")
                tapTag("note_sort_pick_0")
                waitUntil(10_000) { runBlocking { PaymentChecks.waiting(app) }.none { it.first.id == first.id } }
            }
            val now = runBlocking { app.container.repo.transaction(first.id) }!!
            assertTrue(now.categoryId != com.owl.tracker.core.Cat.OTHERS)
        } finally { com.owl.tracker.ui.AppViewModel.homeOffersOn = false }
    }

    /** 2.9, Settings → "Show me an example": the same notification, for the newest unsorted payment. */
    @Test
    fun theExampleButtonSendsTheNotificationForTheNewestUnsortedPayment() {
        onboard()
        val app = compose.activity.application as TestApp
        inbox += card(99_021, "KUMAR TRADERS", 640)
        runBlocking { app.container.importEngine.syncNew(); PaymentChecks.markSeen(app) }
        assertEquals(PaymentChecks.Example.SENT, runBlocking { PaymentChecks.showExample(app) })
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        assertTrue(nm.allNotifications.any { it.extras.getCharSequence("android.title").toString().startsWith("Kumar Traders") })
        // Kept in Others: not asked about again
        PaymentChecks.keep(app, runBlocking { PaymentChecks.waiting(app) }.first { it.first.merchantName == "Kumar Traders" }.first.id)
        assertTrue(runBlocking { PaymentChecks.waiting(app) }.none { it.first.merchantName == "Kumar Traders" })
    }
}

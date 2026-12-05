package com.owl.tracker.nudge

import android.app.NotificationManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.owl.tracker.TEST_CLOCK
import com.owl.tracker.TestApp
import com.owl.tracker.core.SmsMessage
import com.owl.tracker.sampleInbox
import com.owl.tracker.ui.MainActivity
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
        assertTrue(why, titles.any { it.startsWith("KUMAR TRADERS") && it.endsWith("which category?") })
        assertTrue(why, titles.none { it.startsWith("SWIGGY") && it.endsWith("which category?") })
        val ask = nm.allNotifications.first { it.extras.getCharSequence("android.title").toString().startsWith("KUMAR TRADERS") }
        // Two likely categories and More…
        assertEquals(3, ask.actions.size)
        assertEquals("More…", ask.actions.last().title.toString())
        assertEquals(Nudges.SORT, ask.channelId)
    }
}

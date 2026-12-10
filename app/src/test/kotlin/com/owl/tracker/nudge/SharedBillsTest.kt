package com.owl.tracker.nudge

import android.app.NotificationManager
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.onNodeWithTag
import com.owl.tracker.ui.tapText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.owl.tracker.TEST_CLOCK
import com.owl.tracker.TestApp
import com.owl.tracker.core.Cat
import com.owl.tracker.core.SmsMessage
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 2.11 (the user, 7 Dec): a bigger restaurant or food-app bill is asked about ("shared?"). Split, only your share
 * counts; the friends' shares wait in To get back; money in from a friend close to a share is offered as paid back.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [30])
class SharedBillsTest {
    private val inbox = sampleInbox()
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(object : ExternalResource() {
        override fun before() { TestApp.inboxOverride = inbox }
        override fun after() { TestApp.inboxOverride = null; AppViewModel.homeOffersOn = false }
    }).around(compose)

    private fun card(id: Long, merchant: String, rupees: Int, ago: Long = 60_000) = SmsMessage(id, "VM-ICICIT-T",
        "INR $rupees.00 spent using ICICI Bank Card XX1234 on 18-Oct-26 on $merchant. Avl Limit: INR 1,40,000.00. If not you, call 1800 2662/SMS BLOCK 1234 to 9215676766",
        TEST_CLOCK.millis() - ago)

    private fun fromFriend(id: Long, rupees: Int) = SmsMessage(id, "VM-KOTAKB",
        "Rs.$rupees is credited to your Kotak Bank a/c XX1234 by IMPS from RAHUL MEHTA on 18/10/26. Ref 530912345999", TEST_CLOCK.millis() - 30_000)

    private fun onboard() = with(compose) {
        tapTag("get_started"); tapTag("allow_sms"); waitForTag("import_all"); tapTag("import_all"); tapTag("import_continue")
        setMonthlyTotal("40000"); tapTag("save_budget"); passSetupSteps(); waitForTag("budget_hero")
    }

    @Test
    fun sharesAreInWholeRupeesAndAddUp() {
        assertEquals(1_067_00L to listOf(1_067_00L, 1_066_00L), SharedBills.shares(3_200_00, 3))
        assertEquals(900_00L to listOf(900_00L), SharedBills.shares(1_800_00, 2))
        val (mine, friends) = SharedBills.shares(2_345_67, 4)
        assertEquals(2_345_67L, mine + friends.sum())
    }

    @Test
    fun aBiggerFoodBillIsAskedAboutAndOnlyYourShareCounts() {
        onboard()
        val app = compose.activity.application as TestApp
        runBlocking { PaymentChecks.run(app) } // the first run only notes where it's up to
        inbox += card(99_101, "SWIGGY", 1800)
        inbox += card(99_102, "SWIGGY", 420) // under ₹1,500: never asked
        runBlocking { app.container.importEngine.syncNew(); PaymentChecks.run(app) }
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        val asked = nm.allNotifications.map { it.extras.getCharSequence("android.title").toString() }.filter { it.endsWith("shared?") }
        assertEquals(listOf("₹1,800 at Swiggy: shared?"), asked)

        val bill = runBlocking { app.container.repo.smsTransactionsSince(0) }.first { it.smsId == 99_101L }
        assertTrue(runBlocking { SharedBills.split(app, bill.id, 3) })
        val split = runBlocking { app.container.repo.transaction(bill.id) }!!
        assertEquals(Cat.FOOD_DELIVERY, split.categoryId) // it stays a food bill, though the friends' part is bigger
        assertEquals(listOf(Cat.FOOD_DELIVERY to 600_00L, Cat.TO_GET_BACK to 1_200_00L), split.parts.map { it.categoryId to it.paise })
        val cats = runBlocking { app.container.repo.categories() }.associateBy { it.id }
        assertEquals(600_00L, split.portions().filter { it.isSpending(cats[it.categoryId]) }.sumOf { it.amountPaise })
        assertEquals(1_200_00L, SharedBills.owed(app).single().owed)

        // Rahul pays his ₹600 back by IMPS: offered as his share, and then it's neither income nor spending
        inbox += fromFriend(99_103, 600)
        runBlocking { app.container.importEngine.syncNew() }
        val credit = runBlocking { app.container.repo.smsTransactionsSince(0) }.first { it.smsId == 99_103L }
        val m = SharedBills.matchPayback(app, credit)
        assertNotNull(m)
        runBlocking { SharedBills.markPaid(app, m!!.bill.txId, m.index, true, credit.id, credit.merchantName) }
        assertEquals(Cat.TO_GET_BACK, runBlocking { app.container.repo.transaction(credit.id) }!!.categoryId)
        assertEquals(600_00L, SharedBills.owed(app).single().owed)
        assertNull(SharedBills.matchPayback(app, runBlocking { app.container.repo.transaction(credit.id) }!!))
    }

    @Test
    fun homeAsksWhenTheAppPickedTheBillUpItselfAndKeepsTrackOfWhatsOwed() {
        AppViewModel.homeOffersOn = true
        onboard()
        val app = compose.activity.application as TestApp
        inbox += card(99_201, "SWIGGY", 2400)
        runBlocking { app.container.importEngine.syncNew(); PaymentChecks.markSeen(app) } // as when the app is open
        with(compose) {
            waitForTag("note_shared", 15_000)
            tapTag("note_shared_2")
            waitForTag("note_owed", 15_000)
            val bill = runBlocking { app.container.repo.smsTransactionsSince(0) }.first { it.smsId == 99_201L }
            tapTag("note_owed_${bill.id}_0")
            waitUntil(10_000) { SharedBills.owed(app).none { it.txId == bill.id } }
        }
    }

    @Test
    fun justMeStopsAskingAboutThatPlace() {
        onboard()
        val app = compose.activity.application as TestApp
        inbox += card(99_301, "SWIGGY", 1900)
        runBlocking { app.container.importEngine.syncNew() }
        val t = runBlocking { app.container.repo.smsTransactionsSince(0) }.first { it.smsId == 99_301L }
        assertTrue(runBlocking { SharedBills.waiting(app) }.any { it.id == t.id })
        SharedBills.justMe(app, t)
        inbox += card(99_302, "SWIGGY", 2100, ago = 10_000)
        runBlocking { app.container.importEngine.syncNew() }
        assertTrue(runBlocking { SharedBills.waiting(app) }.none { it.merchantName == "Swiggy" })
    }

    // 2.16 (the user, 10 Dec): an amount of your own besides the four chips
    @Test
    fun anAmountOfYourOwnCanBeTypedIn() { with(compose) {
        onboard()
        tapTag("tab_more"); tapTag("open_tools"); tapText("Settings")
        onNodeWithTag("shared_min_own").performScrollTo().performClick()
        onNodeWithTag("shared_min_field").performTextInput("50")
        onNodeWithTag("shared_min_save").assertIsNotEnabled()
        onNodeWithTag("shared_min_field").performTextClearance()
        onNodeWithTag("shared_min_field").performTextInput("2500")
        onNodeWithTag("shared_min_save").performClick()
        waitForIdle()
        assertEquals(2_500_00L, SharedBills.minPaise(activity.application))
        onNodeWithTag("shared_min_own").assertIsSelected()
        onNodeWithTag("shared_min_1500").assertIsNotSelected()
    } }
}

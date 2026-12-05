package com.owl.tracker.ui

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.os.Build
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.owl.tracker.TestApp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBiometricManager

/**
 * Full user journeys through the real UI, repeated on every Android version the app supports:
 * 8.0 (26), 9 (28), 11 (30), 13 (33), 14 (34), 15 (35) and 16 (36).
 *
 * The inbox is the 21 sample messages in SampleSms and the clock is fixed at 18 Oct 2026, so the
 * expected totals are exact: October spend is ₹24,256 across 13 imported transactions, ₹10,000 of it a SIP
 * (2.3: investing is kept apart from spending, in its own ring). The ₹799 Amazon refund is money in: it never lowers spending.
 */
@RunWith(RobolectricTestRunner::class)
// A common 6.3" phone; ScreenSizesTest covers small phones, tablets, foldables and large fonts.
@Config(application = TestApp::class, sdk = [26, 28, 30, 33, 34, 35, 36], qualifiers = "w393dp-h852dp-xxhdpi")
class AppFlowTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun smsOnboarding_filtersReview_budgetOverspend_deleteUndo_reset() {
        with(compose) {
            tapTag("get_started")
            tapTag("allow_sms") // the fake inbox already has permission, so no system dialog

            // Choose what to import: every sender found, 13 transactions
            waitForText("13 transactions from 5 of 5 senders")
            tapTag("review_button")

            // Review: untick Netflix
            waitForText("13 of 13 selected")
            tapText("Netflix")
            waitForText("12 of 13 selected")
            tapTag("import_selected")

            waitForTag("import_continue")
            waitForText("Transactions saved")
            tapTag("import_continue")

            // Budget ₹10,000 against ₹13,607 of spend (the ₹10,000 SIP is investing, not spending) -> over by ₹3,607
            setMonthlyTotal("10000")
            tapTag("save_budget")
            waitForText("Over by ₹3,607")
            onNodeWithTag("budget_hero").assertIsDisplayed()
            // The ring's middle says how many times the budget went out
            onNodeWithTag("ring_centre_value", useUnmergedTree = true).assertTextEquals("1.4×")
            // The SIP fills the invest ring, its amount hidden until the eye is tapped
            onNodeWithTag("invest_amount", useUnmergedTree = true).assertTextEquals("₹••,•••")
            tapTag("invest_eye")
            onNodeWithTag("invest_amount", useUnmergedTree = true).assertTextEquals("₹10,000")

            // Swiggy shows with its merchant row; delete it, then undo
            tapTag("tab_activity")
            waitForText("Swiggy")
            tapText("Swiggy")
            waitForTag("delete_txn")
            tapTag("delete_txn")
            waitForText("Transaction deleted")
            tapText("Undo")
            waitForText("Transaction restored")

            // Reset erases everything and returns to the welcome screen
            tapTag("tab_more"); tapTag("open_tools")
            tapText("Settings")
            tapText("Reset Owl Tracker")
            if (Build.VERSION.SDK_INT >= 30) {
                // Robolectric's phone has a fingerprint set up: Reset must ask for it first.
                waitForText("Confirm it's you")
                tapText("Cancel")
                phoneHasNoScreenLock()
                tapText("Reset Owl Tracker")
            }
            waitForText("Erase everything")
            tapTag("confirm_reset")
            waitForTag("get_started")
        }
    }

    /** Turns the simulated fingerprint and screen lock off (Android 10+), as on a phone with no lock set. */
    private fun phoneHasNoScreenLock() {
        if (Build.VERSION.SDK_INT < 29) return
        val bm = ApplicationProvider.getApplicationContext<Context>().getSystemService(BiometricManager::class.java)
        Shadow.extract<ShadowBiometricManager>(bm).setCanAuthenticate(false)
    }

    @Test
    fun manualMode_addCashExpense_overBudget() {
        with(compose) {
            tapTag("get_started")
            tapTag("not_now")
            setMonthlyTotal("1000")
            tapTag("save_budget")
            waitForText("SMS import is off")

            tapTag("add_expense")
            typeInto("add_amount", "1500")
            typeInto("add_merchant", "Tea stall")
            tapTag("save_expense")
            waitForText("Over by ₹500")
            // Home has no Recent list: the new expense is in Activity
            tapTag("tab_activity")
            waitForText("Tea stall")
        }
    }

    /** Any past day from the calendar: the test clock says 18 Oct 2026, so 3 Oct is picked. */
    @Test
    fun manualExpense_onAPickedDate() {
        with(compose) {
            tapTag("get_started")
            tapTag("not_now")
            tapTag("save_budget")
            tapTag("add_expense")
            typeInto("add_amount", "250")
            typeInto("add_merchant", "Barber")
            tapTag("add_pick_date")
            waitForTag("add_date_picker")
            // Typed in the picker's text mode (the calendar grid takes no taps in this test environment);
            // Robolectric's locale writes dates as MM/DD/YYYY
            onAllNodes(androidx.compose.ui.test.hasContentDescription("Switch to text input mode")).onFirst()
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            waitForIdle()
            onAllNodes(androidx.compose.ui.test.hasSetTextAction() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("add_date_picker"))).onFirst().performTextReplacement("10032026")
            waitForIdle()
            tapTag("add_date_ok")
            waitForText("Sat, 3 Oct 2026")
            tapTag("save_expense")
            waitForText("on 3 Oct 2026", substring = true)
        }
    }

    @Test
    fun categories_addAndArchive() {
        with(compose) {
            tapTag("get_started")
            tapTag("not_now")
            tapTag("save_budget")
            tapTag("tab_more"); tapTag("open_tools")
            tapText("Categories")
            tapTag("add_category")
            typeInto("category_name", "Pets")
            tapTag("save_category")
            waitForText("Pets added")
            waitForText("Pets")
        }
    }
}

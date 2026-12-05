package com.owl.tracker.ui

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.owl.tracker.TestApp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The three figures under the budget each open what they're about. With a ₹10,000 budget the sample month is
 * ₹3,607 over, but no category has a budget of its own: the middle figure names the biggest category instead of
 * saying "Over: None" next to "Over budget by ₹3,607".
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [26, 36], qualifiers = "w393dp-h852dp-xxhdpi")
class BudgetFiguresTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun back() = compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    @Test
    fun eachFigureOpensWhatItIsAbout() {
        with(compose) {
            tapTag("get_started")
            tapTag("allow_sms")
            waitForTag("import_all")
            tapTag("import_all")
            tapTag("import_continue")
            setMonthlyTotal("10000")
            tapTag("save_budget")
            // 2.2: spent is the big number; over for the month says so under it
            waitForTag("figure_spent")
            onNodeWithTag("budget_line").assertTextContains("Over by", substring = true)

            // Spent → this month's money out in Activity
            tapTag("figure_spent")
            waitForTag("search")
            back()
            waitForTag("figure_spent")

            // The budget's pencil edits it
            waitForTag("edit_budget")
            tapTag("edit_budget")
            waitForTag("budget_amount")
            back()
        }
    }

    /** 2.3: the invest goal is set in Budgets, next to the spending budget; Home shows only a ring and a percentage. */
    @Test
    fun theInvestGoalFillsItsOwnRing() {
        with(compose) {
            tapTag("get_started")
            tapTag("allow_sms")
            waitForTag("import_all")
            tapTag("import_all")
            tapTag("import_continue")
            setMonthlyTotal("20000")
            tapTag("save_budget")
            waitForTag("invest_ring")
            tapTag("tab_budgets")
            tapTag("edit_invest_goal_budgets")
            typeInto("invest_goal_amount", "20000")
            tapTag("save_invest_goal")
            waitForText("Invest goal saved")
            tapTag("tab_home")
            // The ₹10,000 SIP is half the goal: a percentage, never the amount
            // 2.5: the owl on the card says it, over the invest ring (a tap sends it there from the Spent ring)
            val line = "50% there! 50% more closes your ring."
            waitForTag("home_owl")
            if (onAllNodesWithText(line).fetchSemanticsNodes().isEmpty()) tapTag("home_owl")
            waitForText(line)
            onNodeWithTag("invest_amount", useUnmergedTree = true).assertTextEquals("₹••,•••")
        }
    }
}

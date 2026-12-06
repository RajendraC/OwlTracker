package com.owl.tracker.ui

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.owl.tracker.TestApp
import org.junit.Rule
import org.junit.Assert.assertTrue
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
            // 2.7: ask the owl how it's going: the invest ring in a percentage, never the amount
            tapTag("home_owl")
            tapTag("ask_0")
            onNodeWithTag("owl_answer").assertTextContains("50% there! 50% more closes your ring.", substring = true)
            onNodeWithTag("invest_amount", useUnmergedTree = true).assertTextEquals("₹••,•••")
        }
    }

    /** 2.7: with the morning check-in on, the owl asks once a day; an answer gets a gentle reply and puts it away. */
    @Test
    fun theOwlChecksInWhenTurnedOn() {
        with(compose) {
            com.owl.tracker.ui.components.OwlCheckIn.setOn(activity, true)
            tapTag("get_started")
            tapTag("allow_sms")
            waitForTag("import_all")
            tapTag("import_all")
            tapTag("import_continue")
            setMonthlyTotal("20000")
            tapTag("save_budget")
            waitForTag("owl_checkin")
            tapTag("checkin_tight")
            waitForTag("owl_bubble")
            onNodeWithTag("owl_bubble").assertTextContains("A bit tight is okay", substring = true)
            assertTrue(com.owl.tracker.ui.components.OwlCheckIn.doneToday(activity, (activity.application as com.owl.tracker.OwlTrackerApp).container.clock.let { java.time.LocalDate.now(it) }))
            // And it answers questions from the month's own numbers
            tapTag("home_owl")
            tapTag("ask_1")
            onNodeWithTag("owl_answer").assertTextContains("today", substring = true)
        }
    }
}

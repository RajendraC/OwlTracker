package com.owl.tracker.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.lifecycle.ViewModelProvider
import com.owl.tracker.TestApp
import org.junit.Rule
import org.junit.Test
import androidx.compose.ui.test.assertTextEquals
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Round 27 B: budgets that are over no longer stack up as a card each on Home. One line names them and, with the
 * Over budget figure, opens a sheet listing every one with See where it went and Adjust budget.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [26, 36], qualifiers = "w393dp-h852dp-xxhdpi")
class OverBudgetSheetTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val vm get() = ViewModelProvider(compose.activity)[AppViewModel::class.java]

    @Test
    fun oneLineOnHomeAndASheetWithThemAll() {
        with(compose) {
            tapTag("get_started")
            tapTag("allow_sms")
            waitForTag("import_all")
            tapTag("import_all")
            tapTag("import_continue")
            setMonthlyTotal("10000")
            tapTag("save_budget")
            waitForTag("figure_spent")

            // A ₹1 budget on the two biggest categories: both are over
            val top = waitUntilValue { vm.dashboard.value?.byCategory?.take(2)?.takeIf { it.size == 2 } }
            runOnUiThread { top.forEach { vm.saveBudget(it.category.id, 100L) } }
            // 2.2: one pill names the category furthest over, "+1" for the other; no row under the card
            waitUntil(10_000) { onAllNodesWithTag("figure_badge", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            onAllNodesWithTag("over_line").assertCountEquals(0)
            onNodeWithTag("figure_over").assertTextContains(" over", substring = true)
            onNodeWithTag("figure_badge", useUnmergedTree = true).assertTextEquals("+1")

            // The pill opens the sheet; See where it went goes to that category's payments
            tapTag("figure_over")
            waitForTag("over_sheet")
            waitForTag("over_row_" + top[0].category.id)
            waitForTag("over_row_" + top[1].category.id)
            tapTag("over_see_" + top[0].category.id)
            waitForTag("search")
            compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

            // Again; Adjust budget opens that budget
            waitForTag("figure_over")
            tapTag("figure_over")
            waitForTag("over_sheet")
            tapTag("over_adjust_" + top[1].category.id)
            waitForTag("save_budget_sheet")
        }
    }

    private fun <T : Any> waitUntilValue(get: () -> T?): T {
        var v: T? = null
        compose.waitUntil(10_000) { v = get(); v != null }
        return v!!
    }
}

package com.owl.tracker.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import com.owl.tracker.OwlTrackerApp
import com.owl.tracker.TestApp
import com.owl.tracker.core.Cat
import com.owl.tracker.core.SmsMessage
import com.owl.tracker.data.Schema
import com.owl.tracker.sampleInbox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import androidx.compose.ui.test.performSemanticsAction
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** Three months of SMS before October, so the first budget is set with a slider per category. */
fun historyInbox(): List<SmsMessage> {
    fun at(m: Int, d: Int) = LocalDate.of(2026, m, d).atTime(12, 0).atZone(ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()
    var ref = 8100L
    fun sent(m: Int, d: Int, rupees: Int, to: String) =
        SmsMessage(ref, "VM-HDFCBK-S", "Sent Rs.$rupees.00 From HDFC Bank A/C *4821 To $to On %02d/%02d/26 Ref 62999998%04d".format(d, m, ref), at(m, d)).also { ref++ }
    fun salary(m: Int) =
        SmsMessage(ref, "VM-HDFCBK-S", "Rs.120000.00 credited to HDFC Bank A/c XX4821 on 01-%02d-26 by NEFT from ACME SOFTWARE (salary). Avl Bal Rs.1,46,250.00".format(m), at(m, 1)).also { ref++ }
    return listOf(
        salary(7), salary(8), salary(9),
        // Food rising: ₹4,000, ₹5,000, ₹6,000
        sent(7, 2, 4000, "SWIGGY"), sent(8, 9, 5000, "SWIGGY"), sent(9, 9, 6000, "SWIGGY"),
        // Shopping steady at ₹3,000
        sent(7, 12, 3000, "AMAZON"), sent(8, 12, 3000, "AMAZON"), sent(9, 12, 3000, "AMAZON"),
        // One stay in August
        sent(8, 14, 12000, "OYO ROOMS"),
    )
}

/** Budgets set with sliders, first time and from Budgets, and Reports' trend by category, through the real UI. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [26, 36], qualifiers = "w393dp-h852dp-xxhdpi")
class BudgetSlidersTest {

    private val compose = createAndroidComposeRule<MainActivity>()
    private val app get() = compose.activity.application as OwlTrackerApp

    @get:Rule
    val rules: TestRule = RuleChain
        .outerRule(object : ExternalResource() {
            override fun before() { TestApp.inboxOverride = sampleInbox(historyInbox()) }
            override fun after() { TestApp.inboxOverride = null }
        })
        .around(compose)

    private fun budgets() = runBlocking { app.container.repo.observeBudgets().first() }

    private fun importAll() = with(compose) {
        tapTag("get_started")
        tapTag("allow_sms")
        waitForTag("import_all")
        tapTag("import_all")
        tapTag("import_continue")
    }

    private fun sliderValue(tag: String) = compose.run {
        waitForTag(tag)
        onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
    }

    /** The list scrolls, so find the node first. */
    private fun hasTextAt(tag: String, text: String) = compose.run {
        waitForTag(tag)
        onNodeWithTag(tag, useUnmergedTree = true).assertTextEquals(text)
    }

    @Test
    fun firstBudgetWithASliderPerCategoryThenAdjustedFromBudgets() {
        importAll()
        with(compose) {
            // Each category starts at its usual month: Food ₹5,000, Holiday ₹4,000, Shopping ₹3,000
            waitForTag("save_budgets")
            hasTextAt("slider_total", "₹12,000")
            waitForText("₹1,08,000") // left to save from ₹1,20,000 coming in
            waitForText("↑ Rising · Jul ₹4k, Aug ₹5k, Sep ₹6k")
            hasTextAt("enough_${Cat.FOOD}", "Enough in 2 of the last 3 months")
            hasTextAt("enough_${Cat.SHOPPING}", "Enough in 3 of the last 3 months")
            waitForText("↕ Up and down · ₹0 to ₹12k")
            waitForTag("more_categories")

            // Type an amount; the slider follows
            typeInto("budget_amount_${Cat.FOOD}", "9000")
            hasTextAt("slider_total", "₹16,000")
            assertEquals(9000f, sliderValue("budget_slider_${Cat.FOOD}").current)

            // Typed past the slider's end (twice the usual ₹3,000), the slider stretches: ₹25,000 → up to ₹32,000
            assertEquals(6_000f, sliderValue("budget_slider_${Cat.SHOPPING}").range.endInclusive)
            typeInto("budget_amount_${Cat.SHOPPING}", "25000")
            assertEquals(32_000f, sliderValue("budget_slider_${Cat.SHOPPING}").range.endInclusive)
            assertEquals(25_000f, sliderValue("budget_slider_${Cat.SHOPPING}").current)

            // Drag, in steps of ₹100
            waitForTag("budget_slider_${Cat.FOOD}")
            onNodeWithTag("budget_slider_${Cat.FOOD}").performSemanticsAction(SemanticsActions.SetProgress) { it(7_040f) }
            waitForIdle()
            hasTextAt("slider_total", "₹36,000")
            hasTextAt("enough_${Cat.FOOD}", "Enough in 3 of the last 3 months")

            tapTag("save_budgets")
            waitForTag("budget_hero")
            budgets().let { b ->
                assertEquals(7_000_00L, b[Cat.FOOD])
                assertEquals(25_000_00L, b[Cat.SHOPPING])
                assertEquals(4_000_00L, b[Cat.FUN])
                assertEquals(36_000_00L, b[Schema.OVERALL])
            }

            // Budgets → Adjust: starts from what was saved, with this month so far
            tapTag("tab_budgets")
            tapTag("adjust_budgets")
            waitForTag("slider_summary")
            hasTextAt("slider_total", "₹36,000")
            waitForText("This month: ₹2,468 spent · ₹4,532 left") // Swiggy, Zomato and Zepto in October
            typeInto("budget_amount_${Cat.FUN}", "")
            waitForText("No budget for this category")
            hasTextAt("slider_total", "₹32,000")
            tapTag("save_budgets")
            waitForText("Budgets saved · ₹32,000 a month")
            waitForText("Monthly budget")
            budgets().let { b ->
                assertNull(b[Cat.FUN])
                assertEquals(32_000_00L, b[Schema.OVERALL])
            }
        }
    }

    @Test
    fun oneMonthlyTotalStillThereAndStartsFromTheUsualMonth() {
        importAll()
        with(compose) {
            tapTag("one_total")
            waitForText("₹12,000 a month")
            tapTag("by_category")
            waitForTag("save_budgets")
            setMonthlyTotal("15000")
            tapTag("save_budget")
            waitForTag("budget_hero")
            assertEquals(15_000_00L, budgets()[Schema.OVERALL])
            assertNull(budgets()[Cat.FOOD])
        }
    }

    @Test
    fun aCategoryOnBudgetsGetsTheSliderToo() {
        importAll()
        with(compose) {
            setMonthlyTotal("20000")
            tapTag("save_budget")
            waitForTag("budget_hero")
            tapTag("tab_budgets")

            // No budget on Food yet: the row opens the slider, starting at the usual month
            tapTag("set_budget_${Cat.FOOD}")
            waitForTag("budget_slider_${Cat.FOOD}")
            waitForText("Save · ₹5,000 a month")
            waitForText("↑ Rising · Jul ₹4k, Aug ₹5k, Sep ₹6k")
            hasTextAt("budget_sheet_now", "This month: ₹2,468 spent · ₹2,532 left")
            hasTextAt("budget_sheet_enough", "Enough in 2 of the last 3 months")
            // ₹100 a step: up to twice the usual month, ₹10,000, is 99 stops between the ends
            assertEquals(99, sliderValue("budget_slider_${Cat.FOOD}").steps)

            onNodeWithTag("budget_slider_${Cat.FOOD}").performSemanticsAction(SemanticsActions.SetProgress) { it(7_040f) }
            waitForText("Save · ₹7,000 a month")
            hasTextAt("budget_sheet_enough", "Enough in 3 of the last 3 months")

            // Any amount can be typed; the slider stretches to fit
            typeInto("budget_amount_${Cat.FOOD}", "25000")
            hasTextAt("budget_slider_end", "₹32,000")
            waitForText("Save · ₹25,000 a month")

            // One tap back to the usual month, then save
            tapTag("budget_quick_usual")
            waitForText("Save · ₹5,000 a month")
            tapTag("save_budget_sheet")
            waitForText("Food budget: ₹5,000 a month")
            assertEquals(5_000_00L, budgets()[Cat.FOOD])
            assertEquals(20_000_00L, budgets()[Schema.OVERALL]) // the month's budget is left as it was

            // Now under "By category": the same sheet, starting from the budget, with Remove
            tapTag("budget_row_${Cat.FOOD}")
            waitForText("Save · ₹5,000 a month")
            tapTag("remove_budget")
            waitForText("Food budget removed")
            assertNull(budgets()[Cat.FOOD])

            // The month's own budget: a slider too, up to ₹5,00,000 in ₹100 steps, and any amount typed past it
            tapTag("edit_month_budget")
            waitForTag("budget_amount")
            hasTextAt("month_slider_end", "₹5,00,000")
            assertEquals(4999, sliderValue("budget_slider_month").steps)
            waitForText("Save · ₹20,000 a month")
            onNodeWithTag("budget_slider_month").performSemanticsAction(SemanticsActions.SetProgress) { it(5_00_000f) }
            waitForText("Save · ₹5,00,000 a month")
            typeInto("budget_amount", "600000")
            waitForText("Save · ₹6,00,000 a month")
            hasTextAt("month_slider_end", "₹7,50,000")
            tapTag("save_budget_sheet")
            waitForText("Budget set to ₹6,00,000")
            assertEquals(6_00_000_00L, budgets()[Schema.OVERALL])
            // … and offers every category's slider
            tapTag("edit_month_budget")
            waitForText("Save · ₹6,00,000 a month")
            tapTag("open_adjust")
            waitForTag("slider_summary")
        }
    }

    @Test
    fun homeShowsWhatsChanging() {
        importAll()
        with(compose) {
            setMonthlyTotal("20000")
            tapTag("save_budget")
            waitForTag("budget_hero")
            // Food rose from ₹4,000 to ₹6,000; Shopping held steady and the stay was a one-off, so only Food
            waitForTag("whats_changing")
            waitForTag("change_${Cat.FOOD}")
            waitForText("↑ Rising · 50% more than in Jul")
            assertEquals(0, onAllNodes(hasTestTag("change_${Cat.SHOPPING}")).fetchSemanticsNodes().size)
            assertEquals(0, onAllNodes(hasTestTag("change_${Cat.FUN}")).fetchSemanticsNodes().size)
            // Tap it: its months with amounts, a note, and its budget's slider
            tapTag("change_${Cat.FOOD}")
            waitForTag("change_bars_${Cat.FOOD}")
            waitForText("Usual month now ₹5,000. No budget on it yet.")
            // 1.9.55: the card is one of the owl's notes (a row that scrolls sideways): bring its button up the list first
            // (tapped by its action: Robolectric's small screen can't show the whole opened card; captures check the look)
            onNodeWithTag("change_budget_${Cat.FOOD}").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            waitForIdle()
            waitForTag("budget_slider_${Cat.FOOD}")
            waitForText("Save · ₹5,000 a month")
            tapTag("save_budget_sheet")
            waitForText("Food budget: ₹5,000 a month")
            waitForText("Over its ₹5,000 budget in 1 of the last 3 months. Usual month now ₹5,000.")
            // All › opens Reports at the trend by category
            tapTag("changes_all")
            waitForTag("report_category_trends")
        }
    }

    @Test
    fun whereItWentShowsEachCategorysMonthsAndSixMonths() {
        importAll()
        with(compose) {
            setMonthlyTotal("20000")
            tapTag("save_budget")
            waitForTag("budget_hero")
            // This month: every row has its months as small bars and which way it's going
            waitForTag("where_bars_${Cat.FOOD}")
            waitForTag("where_bars_${Cat.SHOPPING}")
            pickJar(Cat.FOOD)
            tapTag("where_bars_${Cat.FOOD}")
            waitForTag("where_bars_open_${Cat.FOOD}")
            waitForText("No budget on it. Oct so far is the lighter bar.")

            // 6 months: a bar a month with the budget as a line, and each category's trend (the stay in August too)
            tapTag("where_six_months")
            waitForTag("six_months_bars")
            hasTextAt("six_months_caption", "Within the ₹20,000 budget, the dashed line, in all 3 months. Tap a category to light it up.")
            waitForTag("six_${Cat.FUN}")
            tapTag("six_${Cat.FOOD}")
            hasTextAt("six_months_caption", "Food: ↑ Rising · 50% more than in Jul. Its part of each bar is lit.")
            tapTag("where_this_month")
            waitForTag("where_bars_${Cat.FOOD}")
        }
    }

    @Test
    fun reportsShowEachCategorysTrend() {
        importAll()
        with(compose) {
            setMonthlyTotal("20000")
            tapTag("save_budget")
            waitForTag("budget_hero")
            tapTag("tab_more"); tapTag("open_tools")
            tapText("Reports")
            waitForTag("report_category_trends")
            waitForTag("trend_${Cat.FOOD}")
            waitForText("↑ Rising · 50% more than in Jul")
            waitForText("↕ Up and down · ₹0 to ₹12k")
            hasTextAt("trend_usual_${Cat.FOOD}", "₹5k a month")
            // Tapping one narrows Reports to it
            tapTag("trend_${Cat.FOOD}")
            waitForTag("filter_category")
        }
    }
}

/** Right after a first import with no month behind it: a category's budget still has its slider, without dots. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class CategoryBudgetWithoutHistoryTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()
    private val app get() = compose.activity.application as OwlTrackerApp

    @Test
    fun theSliderStartsFromThisMonthSoFar() {
        with(compose) {
            tapTag("get_started")
            tapTag("allow_sms")
            waitForTag("import_all")
            tapTag("import_all")
            tapTag("import_continue")
            // Nothing before October: the single amount, and a word about the sliders
            waitForTag("budget_input")
            waitForText("In Budgets, tap any category")
            setMonthlyTotal("20000")
            tapTag("save_budget")
            waitForTag("budget_hero")
            tapTag("tab_budgets")

            // Food: ₹2,468 so far in October (Swiggy, Zomato, Zepto), rounded up to ₹2,500
            tapTag("set_budget_${Cat.FOOD}")
            waitForTag("budget_slider_${Cat.FOOD}")
            waitForText("This month so far: ₹2,468")
            waitForText("Save · ₹2,500 a month")
            tapTag("save_budget_sheet")
            waitForText("Food budget: ₹2,500 a month")
            assertEquals(2_500_00L, runBlocking { app.container.repo.observeBudgets().first() }[Cat.FOOD])
        }
    }
}

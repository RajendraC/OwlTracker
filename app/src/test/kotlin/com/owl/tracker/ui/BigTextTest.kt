package com.owl.tracker.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import com.owl.tracker.TestApp
import com.owl.tracker.core.SmsMessage
import com.owl.tracker.sampleInbox
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.ZoneId

/**
 * Big text, as many people set it on their phones: through every main screen, no word or amount may be broken across
 * lines ("Groce / ries", "₹6,00,7 / 99") and no amount or short label cut off ("₹1,14…", "Novem…"). A narrow phone
 * with large text (many Realme and Redmi phones), the largest text Android 14+ allows on a Pixel-size phone, and
 * normal text with lakh-size spending (a tester's ₹1,14,931 month). Three months of history first, so the budget sliders
 * and Reports' trend by category are on the way. Real text measurement (native graphics).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [35])
class BigTextTest {

    private val compose = createAndroidComposeRule<MainActivity>()

    private fun at(month: Int, day: Int) = LocalDate.of(2026, month, day).atTime(12, 0).atZone(ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()

    // A ₹98,000 purchase on top of the sample month: spending in lakhs, far over a ₹20,000 budget
    private val big = listOf(
        SmsMessage(7101, "VM-HDFCBK-S", "Sent Rs.98000.00 From HDFC Bank A/C *4821 To CROMA RETAIL On 12/10/26 Ref 629999997101", at(10, 12)),
    )

    @get:Rule
    val rules: TestRule = RuleChain
        .outerRule(object : ExternalResource() {
            override fun before() { TestApp.inboxOverride = sampleInbox(big + historyInbox()) }
            override fun after() { TestApp.inboxOverride = null }
        })
        .around(compose)

    private val found = mutableListOf<String>()

    private fun back() = compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    /** Goes somewhere, then notes every text on screen that doesn't fit. A step that fails is noted too. */
    private fun screen(name: String, go: () -> Unit) {
        runCatching(go).onFailure { found += "$name: couldn't get there: ${it.message?.lineSequence()?.firstOrNull()}" }
        compose.waitForIdle()
        found += compose.textProblems().map { "$name: $it" }
    }

    private fun journey() = with(compose) {
        tapTag("get_started")
        tapTag("allow_sms")
        waitForTag("import_all")
        tapTag("import_all")
        tapTag("import_continue")
        screen("Budget setup, sliders") { waitForTag("save_budgets"); waitForTag("slider_row_food") }
        screen("Budget setup, more categories") { tapTag("more_categories"); waitForTag("slider_row_health") }
        screen("Budget setup, one total") { tapTag("one_total"); waitForTag("budget_input") }
        tapTag("by_category")
        setMonthlyTotal("20000")
        tapTag("save_budget")
        waitForTag("budget_hero")

        screen("Home") { waitForTag("figure_spent") }
        // 2.5/2.7: the owl on its branch and its bubble, whole and on screen (not cut off by the card or the screen's edge)
        screen("Home, the owl") {
            waitForTag("home_owl"); tapTag("owl_more"); waitForTag("owl_bubble")
            val root = onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().first().boundsInRoot
            for (tag in listOf("home_owl", "owl_bubble")) {
                val b = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
                if (b.left < root.left - 1 || b.right > root.right + 1 || b.top < root.top - 1) found += "Home, the owl: $tag goes off screen ($b)"
                if (b.width < 20f || b.height < 20f) found += "Home, the owl: $tag is squeezed ($b)"
            }
        }
        screen("Home, over budget") { waitForTag("budget_line") }
        screen("Home, what's changing") {
            // An owl's note (a row that scrolls sideways): tapped by its action; the text check below looks at all of it
            waitForTag("whats_changing"); onNodeWithTag("change_food").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); waitForTag("change_bars_food")
        }
        screen("Home, calendar") { waitForTag("month_calendar") }
        screen("Home, where it went") { waitForText("Where it went") }
        screen("Home, a row's months") { pickJar("food"); tapTag("where_bars_food"); waitForTag("where_bars_open_food") }
        screen("Home, 6 months") { tapTag("where_six_months"); waitForTag("six_months_caption"); tapTag("six_food") }
        screen("Home, back to this month") { tapTag("where_this_month"); waitForTag("where_jars") }
        // A group opened: its categories (Croma in Phones & Electronics, Amazon not sorted yet), then one of them
        screen("Home, a group") { pickJar("shopping"); tapTag("cat_shopping"); waitForTag("group_cat_electronics"); waitForTag("group_unsorted_shopping") }
        screen("Home, a group's category") { tapTag("group_cat_electronics"); waitForTag("ring_merchant_croma") }
        back()
        screen("Sorting an Amazon order") { tapTag("sort_shopping"); waitForText("what was it?") }
        back()
        back()
        screen("Home, paid by") { tapTag("where_paid_by"); waitForTag("paid_row_0") }
        screen("Home, a card opened") { tapTag("paid_row_0"); waitForTag("paid_up") }
        back()
        tapTag("where_this_month")
        screen("Home, a week") { tapTag("mode_week"); waitForTag("week_card") }
        screen("Home, a day") { waitForTag("week_card"); tapTag("week_day_2026-10-18"); waitForTag("day_filter") }
        screen("Activity") { tapTag("tab_activity"); waitForTag("search") }
        screen("A payment") { tapText("Amazon"); waitForTag("delete_txn") }
        screen("Category picker") { tapTag("change_category"); waitForText("Choose category") }
        back()
        screen("Split") { tapText("Amazon"); waitForTag("split_open"); tapTag("split_open"); waitForTag("split_save") }
        back()
        screen("Budgets") { tapTag("tab_budgets"); waitForText("Monthly budget") }
        screen("Adjust budgets") { tapTag("adjust_budgets"); waitForTag("slider_summary") }
        screen("Adjust budgets, a row") { waitForTag("slider_row_food") }
        back()
        screen("A category's budget") { tapTag("set_budget_food"); waitForTag("save_budget_sheet") }
        // Saved, then opened again: with Remove
        screen("A category's budget, with Remove") { tapTag("save_budget_sheet"); tapTag("budget_row_food"); waitForTag("remove_budget") }
        back()
        screen("The month's budget") { tapTag("edit_month_budget"); waitForTag("month_slider_end") }
        back()
        // 1.9.54: a goal whose name wraps; its "+ Put in" must sit inside its tile (it was cut off on the user's phone)
        screen("Budgets, goals") {
            tapTag("budgets_goals")
            tapTag("goal_new")
            waitForTag("goal_name")
            onNodeWithTag("goal_name").performTextInput("Cricket Kit Bag for the weekend")
            onNodeWithTag("goal_target").performTextInput("2500")
            tapTag("goal_save")
            val tag = androidx.compose.ui.semantics.SemanticsProperties.TestTag
            val put = androidx.compose.ui.test.SemanticsMatcher("a goal's Put in") { n -> val t: String? = n.config.getOrElseNullable(tag) { null }; t != null && t.startsWith("goal_add_") && t != "goal_add_amount" }
            waitUntil(10_000) { onAllNodes(put).fetchSemanticsNodes().isNotEmpty() }
            val button = onAllNodes(put).fetchSemanticsNodes().first()
            val id = button.config[tag].removePrefix("goal_add_")
            val tile = onNodeWithTag("goal_$id").fetchSemanticsNode().boundsInRoot
            if (button.boundsInRoot.bottom > tile.bottom + 0.5f) found += "Budgets, goals: '+ Put in' runs past the bottom of its tile"
        }
        screen("More") { tapTag("tab_more"); tapTag("open_tools"); waitForTag("open_rules") }
        screen("Settings") { tapText("Settings"); waitForTag("theme_choice") }
        back()
        screen("Categories") { tapText("Categories"); waitForTag("kids_switch") }
        back()
        screen("Reports") { waitForText("Reports"); tapText("Reports"); waitForTag("reports") }
        screen("Reports, income & expenses") { waitForTag("income_expenses") }
        screen("Reports, trend by category") { waitForTag("report_category_trends"); waitForTag("trend_food") }
        screen("Reports, by day of the week") { waitForText("By day of the week") }

        assertTrue("Text that doesn't fit:\n" + found.joinToString("\n"), found.isEmpty())
    }

    @Test @Config(qualifiers = "w360dp-h780dp-xxhdpi", fontScale = 1.3f)
    fun narrowPhoneWithLargeText() = journey()

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi", fontScale = 2.0f)
    fun largestTextOnAPixelSizePhone() = journey()

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun normalTextWithLakhSizeSpending() = journey()
}

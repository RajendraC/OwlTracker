package com.owl.tracker.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import com.owl.tracker.TestApp
import com.owl.tracker.core.SmsMessage
import com.owl.tracker.sampleInbox
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * Saving nudges through the real UI: the sample inbox plus Netflix and Spotify in August and September,
 * so the two repeat and Home suggests dropping one. Hidden with × until next month; always in Reports.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [26, 36], qualifiers = "w393dp-h852dp-xxhdpi")
class SavingNudgeTest {

    private val compose = createAndroidComposeRule<MainActivity>()

    private fun at(month: Int, day: Int) = LocalDate.of(2026, month, day).atTime(12, 0).atZone(ZoneId.of("Asia/Kolkata")).toInstant().toEpochMilli()

    private val history = listOf(
        SmsMessage(7001, "VM-HDFCBK-S", "Sent Rs.119.00 From HDFC Bank A/C *4821 To SPOTIFY On 20/08/26 Ref 629999997001", at(8, 20)),
        SmsMessage(7002, "VM-HDFCBK-S", "Sent Rs.119.00 From HDFC Bank A/C *4821 To SPOTIFY On 20/09/26 Ref 629999997002", at(9, 20)),
        SmsMessage(7003, "VM-HDFCBK-S", "Sent Rs.649.00 From HDFC Bank A/C *4821 To NETFLIX On 17/09/26 Ref 629999997003", at(9, 17)),
    )

    @get:Rule
    val rules: TestRule = RuleChain
        .outerRule(object : ExternalResource() {
            override fun before() { TestApp.inboxOverride = sampleInbox(history) }
            override fun after() { TestApp.inboxOverride = null }
        })
        .around(compose)

    @Test
    fun homeNudgesTowardsSavingAndReportsListsEveryWay() {
        with(compose) {
            tapTag("get_started")
            tapTag("allow_sms")
            waitForTag("import_all")
            tapTag("import_all")
            tapTag("import_continue")
            setMonthlyTotal("20000")
            tapTag("save_budget")
            waitForTag("budget_hero")

            // 1.9.55: the tip card left Home (the tidy Home); "Could save" under the budget is the way in
            onAllNodesWithTag("saving_nudge").assertCountEquals(0)

            // "Could save" under the budget opens the same list in Reports
            tapTag("figure_save")
            waitForText("You could save about ₹119 a month")
            activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitForTag("budget_hero")

            // Reports lists every way to save
            tapTag("figure_save")
            waitForTag("ways_to_save")
            waitForText("That's ₹1,428 a year.")
        }
    }
}

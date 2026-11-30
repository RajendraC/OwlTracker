package com.owl.tracker.ui

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import com.owl.tracker.TestApp
import com.owl.tracker.core.Every
import com.owl.tracker.core.PaidHow
import com.owl.tracker.core.PlannedPay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.9.41: the Bills tab, subscriptions added by hand, yearly plans landing whole in their month, and the tools behind the gear. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [26, 36], qualifiers = "w393dp-h852dp-xxhdpi")
class SubscriptionsFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(compose.activity)[AppViewModel::class.java]

    private fun setUpWithSms() = with(compose) {
        tapTag("get_started")
        tapTag("allow_sms")
        waitForTag("import_all")
        tapTag("import_all")
        tapTag("import_continue")
        setMonthlyTotal("40000")
        tapTag("save_budget")
        waitForTag("budget_hero")
    }

    @Test
    fun aSubscriptionIsAddedFromThePopularList() {
        setUpWithSms()
        with(compose) {
            tapTag("tab_more")
            waitForTag("bills_hub")
            tapTag("bills_tab_subs")
            tapTag("subs_add")
            waitForTag("planned_name")
            tapTag("popular_netflix")
            onNodeWithTag("planned_amount").performTextInput("649")
            onNodeWithTag("planned_save").performScrollTo()
            tapTag("planned_save")
            waitUntil(5_000) { vm.plannedState.value.items.size == 1 }
            val p = vm.plannedState.value.items.single()
            assertEquals("Netflix", p.name)
            assertEquals("netflix", p.match)
            assertEquals(649_00L, p.paise)
            waitForTag("subs_list")
            onNodeWithTag("subs_monthly").assertTextContains("649", substring = true)
        }
    }

    @Test
    fun aYearlyPlanLandsWholeInItsMonthAndIsSetAside() {
        setUpWithSms()
        with(compose) {
            val today = vm.today()
            compose.runOnUiThread {
                vm.savePlanned(PlannedPay("t-prime", "Amazon Prime", 1499_00L, Every.YEAR, today.plusDays(2), how = PaidHow.CARD))
                vm.savePlanned(PlannedPay("t-hot", "JioHotstar", 0, Every.MONTH, today.plusDays(4), how = PaidHow.PLAN))
            }
            waitUntil(5_000) { vm.plannedState.value.items.size == 2 }
            // Subscriptions: the monthly total leaves the yearly plan (and the one inside a plan) out
            tapTag("tab_more")
            tapTag("bills_tab_subs")
            waitForTag("subs_monthly")
            onNodeWithTag("subs_monthly").assertTextContains("₹0", substring = true)
            waitForText("Amazon Prime ₹1,499 in", substring = true)
            // Coming up: it lands whole this month, with the owl's warning
            tapTag("bills_tab_coming")
            waitForTag("coming_up")
            waitUntil(5_000) { vm.billsPicture.value.dueBetween(today, today.plusDays(10)).any { it.big } }
            waitForText("tighter than usual", substring = true)
            // Home: set aside from what's left, unless the month is almost over
            val p = vm.dashboard.value?.period
            if (p != null && today.plusDays(2).isBefore(p.endExclusive)) {
                tapTag("tab_home")
                waitForTag("set_aside")
            }
            assertTrue(vm.billsPicture.value.planned.any { !it.counted })
        }
    }

    @Test
    fun theToolsAreBehindTheGear() {
        setUpWithSms()
        with(compose) {
            tapTag("tab_more")
            tapTag("open_tools")
            waitForText("Settings & tools")
            waitForTag("open_household")
            waitForTag("open_rules")
            waitForText("Backup & restore")
        }
    }
}

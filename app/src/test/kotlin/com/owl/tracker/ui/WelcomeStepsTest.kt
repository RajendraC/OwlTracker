package com.owl.tracker.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.owl.tracker.TestApp
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 2.8: the owl's welcome: the doorway, the SMS explainer, then (after the budget) the bell and the tijori. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [26, 36], qualifiers = "w393dp-h852dp-xxhdpi")
class WelcomeStepsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(compose.activity)[AppViewModel::class.java]

    @After fun offersOff() { AppViewModel.homeOffersOn = false }

    @Test
    fun theOwlWalksYouThroughSetupToTheTijori() {
        AppViewModel.homeOffersOn = true
        with(compose) {
            waitForTag("welcome_door")
            waitForText("Welcome home")
            tapTag("get_started")
            waitForTag("sms_owl")
            waitForTag("sms_wording")
            waitForTag("setup_progress_1")
            tapTag("not_now")
            setMonthlyTotal("40000")
            tapTag("save_budget")
            waitUntil(10_000) { listOf("setup_nudges_later", "ready_home").any { onAllNodes(androidx.compose.ui.test.hasTestTag(it)).fetchSemanticsNodes().isNotEmpty() } }
            if (onAllNodes(androidx.compose.ui.test.hasTestTag("setup_nudges_later")).fetchSemanticsNodes().isNotEmpty()) {
                waitForTag("setup_progress_3")
                waitForText("I'll ring only when it matters")
                tapTag("setup_nudges_later")
            }
            waitForTag("ready_home")
            waitForText("Your tijori is ready")
            waitForText("₹40,000 a month")
            tapTag("ready_home")
            waitForTag("budget_hero")
            // the bell step was the ask: Home doesn't ask again
            assertFalse(vm.askForNudges(vm.settings.value))
        }
    }
}

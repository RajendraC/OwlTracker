package com.owl.tracker.store

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.pm.PackageManager
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.owl.tracker.OwlTrackerApp
import com.owl.tracker.core.Cat
import com.owl.tracker.data.Schema
import com.owl.tracker.licence.TrialClock
import com.owl.tracker.sms.AndroidSmsSource
import androidx.lifecycle.ViewModelProvider
import com.owl.tracker.ui.AppViewModel
import com.owl.tracker.ui.MainActivity
import com.owl.tracker.ui.Screen
import com.owl.tracker.ui.tapTag
import com.owl.tracker.ui.pickJar
import com.owl.tracker.ui.tapText
import com.owl.tracker.ui.typeInto
import com.owl.tracker.ui.waitForNode
import com.owl.tracker.ui.waitForTag
import com.owl.tracker.ui.waitForText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Captures the Google Play screenshots and the promo-video tour on an emulator. Not part of the
 * normal test run: it only runs with `-e storeShots 1` (see .github/workflows/store-assets.yml),
 * and only on an emulator, because it replaces the SMS inbox and erases the app's data.
 *
 * [capture] fills the emulator inbox with [DemoInbox], goes through onboarding like a new user, sets
 * a few budgets and saves a PNG of each screen. [tour] then walks through the app slowly while the
 * workflow records the screen.
 */
@RunWith(AndroidJUnit4::class)
class StoreScreenshots {

    private val app get() = ApplicationProvider.getApplicationContext<OwlTrackerApp>()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val out: File by lazy { File(app.getExternalFilesDir(null), "store-screens").apply { mkdirs() } }

    private val compose = createAndroidComposeRule<MainActivity>()

    /** Runs before the activity starts: [capture] needs a fresh app with a full inbox. */
    private val prepare = object : TestRule {
        override fun apply(base: Statement, description: Description) = object : Statement() {
            override fun evaluate() {
                assumeTrue("Store screenshots run only with -e storeShots 1", InstrumentationRegistry.getArguments().getString("storeShots") == "1")
                assumeTrue("Store screenshots replace the SMS inbox, so they run only on an emulator", isEmulator())
                when (description.methodName) {
                    "capture", "seedInbox" -> freshAppWithDemoInbox()
                    "smsDemo" -> prepareSmsDemo()
                }
                // -e language hi: the whole run in that language (set before the screen opens)
                InstrumentationRegistry.getArguments().getString("language")?.takeIf { it.isNotBlank() }?.let { lang ->
                    val ctx = InstrumentationRegistry.getInstrumentation().targetContext
                    com.owl.tracker.i18n.I18n.load(ctx, lang)
                }
                base.evaluate()
            }
        }
    }

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(prepare).around(compose)

    @Test
    fun capture() {
        with(compose) {
            waitForTag("get_started", 30_000)
            Thread.sleep(2500) // the first frame can still be drawing
            shot("01_welcome")

            tapTag("get_started")
            waitForTag("allow_sms")
            shot("02_disclosure")

            tapTag("allow_sms") // READ_SMS is already granted, so no system dialog
            // the scan's summary line, in whichever language: the longest fixed piece of its translated template
            val summary = com.owl.tracker.i18n.tr("{0} transactions from {1} of {2} senders")
                .split(Regex("\\{\\d\\}")).map { it.trim() }.maxBy { it.length }
            compose.waitUntil(60_000) {
                listOf(summary, "transactions from").any { t -> compose.onAllNodes(hasText(t, substring = true)).fetchSemanticsNodes().isNotEmpty() }
            }
            shot("03_import_filters")

            tapTag("review_button")
            waitForTag("import_selected", 30_000)
            shot("04_import_review")

            tapTag("import_selected")
            waitForTag("import_continue", 60_000)
            shot("05_import_done")
            tapTag("import_continue")

            val budgets = budgetsFromSpending()
            // With months of history the setup opens on a slider per category
            compose.waitForNode(hasTestTag("save_budgets") or hasTestTag("budget_input"), 30_000)
            if (exists(hasTestTag("save_budgets"))) {
                Thread.sleep(800)
                shot("06_budget_setup")
                runCatching { tapTag("more_categories") }
                runCatching { scrollTo(hasTestTag("slider_row_${Cat.FUN}")) }
                shot("06b_budget_setup_lower")
                tapTag("one_total")
            }
            typeInto("budget_input", (budgets.getValue(Schema.OVERALL) / 100).toString())
            shot("06c_budget_one_total")
            // 2.8: the welcome's last steps (the owl's bell on Android 13+, then the tijori) show only with offers on
            com.owl.tracker.ui.AppViewModel.homeOffersOn = true
            tapTag("save_budget")
            runCatching {
                compose.waitUntil(15_000) { exists(hasTestTag("setup_nudges_later")) || exists(hasTestTag("ready_home")) }
                if (exists(hasTestTag("setup_nudges_later"))) { Thread.sleep(800); shot("06d_setup_bell"); tapTag("setup_nudges_later") }
                compose.waitUntil(15_000) { exists(hasTestTag("ready_home")) }
                Thread.sleep(800); shot("06e_setup_ready"); tapTag("ready_home")
            }.onFailure { Log.w(TAG, "Setup steps: not shown", it) }
            com.owl.tracker.ui.AppViewModel.homeOffersOn = false
            runBlocking { budgets.filterKeys { it != Schema.OVERALL }.forEach { (k, v) -> app.container.repo.setBudget(k, v) } }

            waitForTag("budget_hero", 30_000)
            Thread.sleep(6000) // the pictures come in a moment later, then play (the first WebView takes longest)
            shot("10_home")
            // 2.7: the owl on its branch says its one thing, then answers a question
            runCatching {
                tapTag("owl_more"); Thread.sleep(700); shot("10a_owl_says")
                tapTag("home_owl"); Thread.sleep(900); tapTag("ask_1"); Thread.sleep(600); shot("10b_ask_owl")
                androidx.test.espresso.Espresso.pressBack(); Thread.sleep(700)
            }.onFailure { Log.w(TAG, "The owl: not shown", it) }
            // 2.9: a payment the owl couldn't sort waits in the owl's notes (shown with Home offers on)
            runCatching {
                com.owl.tracker.ui.AppViewModel.homeOffersOn = true
                // a card payment at a shop the owl doesn't know, as a bank SMS would bring it in
                val app = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as com.owl.tracker.OwlTrackerApp
                runBlocking {
                    app.container.repo.insertAll(listOf(com.owl.tracker.data.NewTxn(640_00, com.owl.tracker.core.Direction.DEBIT, System.currentTimeMillis() - 3_600_000L,
                        "Kumar Traders", "kumar traders", null, null, com.owl.tracker.core.Cat.OTHERS, "ICICI Card XX1234", "ICICI", "VM-ICICIT-T", null,
                        com.owl.tracker.data.Source.SMS, -95L, false)))
                }
                tapTag("tab_more"); Thread.sleep(500); tapTag("tab_home")
                compose.waitUntil(8_000) { exists(hasTestTag("note_sort")) }
                scrollTo(hasTestTag("note_sort")); Thread.sleep(600); shot("10c_sort_note")
            }.onFailure { Log.w(TAG, "Sort note: not shown", it) }
            // 2.11: a bigger restaurant bill: shared? Then what friends owe you, and the split sheet
            runCatching {
                val app = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as com.owl.tracker.OwlTrackerApp
                val now = System.currentTimeMillis()
                runBlocking {
                    app.container.repo.insertAll(listOf(
                        com.owl.tracker.data.NewTxn(3_200_00, com.owl.tracker.core.Direction.DEBIT, now - 1_800_000L,
                            "Truffles", "truffles", null, null, com.owl.tracker.core.Cat.DINING, "ICICI Card XX1234", "ICICI", "VM-ICICIT-T", null,
                            com.owl.tracker.data.Source.SMS, -98L, false),
                        com.owl.tracker.data.NewTxn(2_400_00, com.owl.tracker.core.Direction.DEBIT, now - 3_600_000L,
                            "Toit", "toit", null, null, com.owl.tracker.core.Cat.DINING, "ICICI Card XX1234", "ICICI", "VM-ICICIT-T", null,
                            com.owl.tracker.data.Source.SMS, -99L, false),
                    ))
                }
                tapTag("tab_more"); Thread.sleep(500); tapTag("tab_home")
                compose.waitUntil(8_000) { exists(hasTestTag("note_shared")) }
                scrollTo(hasTestTag("note_shared")); Thread.sleep(600); quiet(); shot("10d_shared_ask")
                tapTag("note_shared_3"); Thread.sleep(1500)
                compose.waitUntil(8_000) { exists(hasTestTag("note_owed")) }
                scrollTo(hasTestTag("note_owed")); Thread.sleep(600); quiet(); shot("10e_friends_owe")
                val toit = runBlocking { app.container.repo.smsTransactionsSince(0) }.first { it.smsId == -99L }
                withVm { it.openSheet(com.owl.tracker.ui.Sheet.SharedBill(toit.id)) }
                Thread.sleep(1200); shot("10f_shared_sheet")
                withVm { it.closeSheet() }
                Thread.sleep(600)
            }.onFailure { Log.w(TAG, "Shared bills: not shown", it) }
            // 2.12: bills against payments: the notifications, "was it your … bill?" and a missed one on Home, "paid on" in Bills
            runCatching {
                val app = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as com.owl.tracker.OwlTrackerApp
                val now = System.currentTimeMillis()
                withVm { vm ->
                    val t = vm.today()
                    vm.savePlanned(com.owl.tracker.core.PlannedPay("cap-icici-pru", "Icici Prudential Life", 1_489_00, com.owl.tracker.core.Every.MONTH, t.minusDays(2),
                        bill = true, how = com.owl.tracker.core.PaidHow.AUTOPAY, categoryId = Cat.INSURANCE), quiet = true)
                    vm.savePlanned(com.owl.tracker.core.PlannedPay("cap-home-loan", "Home loan EMI", 24_500_00, com.owl.tracker.core.Every.MONTH, t.minusDays(5),
                        bill = true, how = com.owl.tracker.core.PaidHow.AUTOPAY, categoryId = Cat.EMI), quiet = true)
                }
                runBlocking {
                    app.container.repo.insertAll(listOf(com.owl.tracker.data.NewTxn(1_489_00, com.owl.tracker.core.Direction.DEBIT, now - 2 * 3_600_000L,
                        "a2f0d57668d2@okaxis", "a2f0d57668d2@okaxis", null, null, Cat.OTHERS, "Axis A/c XX4321", "Axis", "AX-AXISBK-S", null,
                        com.owl.tracker.data.Source.SMS, -97L, false)))
                }
                Thread.sleep(1500)
                val pay = runBlocking { app.container.repo.smsTransactionsSince(0) }.first { it.smsId == -97L }
                val bills = runBlocking { com.owl.tracker.nudge.BillChecks.bills(app) }
                // The three notifications, in the shade
                runCatching {
                    val t = java.time.LocalDate.now()
                    com.owl.tracker.nudge.BillChecks.notifyPaid(app, bills.first { it.id == "cap-icici-pru" }, pay, t.plusMonths(1).minusDays(2))
                    com.owl.tracker.nudge.BillChecks.notifyAsk(app, bills.first { it.id == "cap-icici-pru" }, pay)
                    com.owl.tracker.nudge.BillChecks.notifyMissed(app, com.owl.tracker.nudge.BillChecks.Missed(bills.first { it.id == "cap-home-loan" }, t.minusDays(5)))
                    Thread.sleep(800)
                    shell("cmd statusbar expand-notifications"); Thread.sleep(1800)
                    shot("10g_bill_notifications")
                    shell("cmd statusbar collapse"); Thread.sleep(800)
                    (app.getSystemService(android.app.NotificationManager::class.java)).cancelAll()
                }.onFailure { Log.w(TAG, "Bill notifications: not shown", it) }
                tapTag("tab_more"); Thread.sleep(500); tapTag("tab_home")
                compose.waitUntil(8_000) { exists(hasTestTag("note_bill_ask")) }
                scrollTo(hasTestTag("note_bill_ask")); Thread.sleep(600); shot("10h_bill_ask")
                tapTag("note_bill_yes"); Thread.sleep(1500)
                compose.waitUntil(8_000) { exists(hasTestTag("note_bill_missed")) }
                scrollTo(hasTestTag("note_bill_missed")); Thread.sleep(600); shot("10i_bill_missed")
                tapTag("note_bill_elsewhere"); Thread.sleep(800)
                nav(com.owl.tracker.ui.Screen.BILLS)
                waitForTag("bills_screen", 20_000)
                Thread.sleep(1200)
                runCatching { scrollTo(hasText("Icici Prudential Life", substring = true)) }
                Thread.sleep(600); quiet(); shot("10j_bill_paid_on")
                withVm { it.deletePlanned("cap-icici-pru"); it.deletePlanned("cap-home-loan") }
                nav(com.owl.tracker.ui.Screen.HOME)
                quiet() // the "removed" notes gone before the next shots
            }.onFailure { Log.w(TAG, "Bills paid: not shown", it) }
            // 2.14: small payments with no SMS: the note for money gone without a message, the ask, and the sheet
            runCatching {
                val app = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as com.owl.tracker.OwlTrackerApp
                val now = System.currentTimeMillis()
                fun sms(paise: Long, at: Long, payee: String, bal: String, id: Long) = com.owl.tracker.data.NewTxn(
                    amountPaise = paise, direction = com.owl.tracker.core.Direction.DEBIT, occurredAt = at, merchantName = payee, merchantKey = payee.lowercase(),
                    merchantPackage = null, vpa = null, categoryId = Cat.OTHERS, accountLabel = "HDFC Bank ••7777", senderGroup = "hdfc", sender = "VM-HDFCBK",
                    refNo = null, source = com.owl.tracker.data.Source.SMS, smsId = id, needsReview = false,
                    smsBody = "Rs.${paise / 100}.00 debited from A/c **7777 to VPA shop@ybl. Avl Bal Rs $bal",
                )
                runBlocking {
                    app.container.repo.insertAll(listOf(sms(1_200_00, now - 30 * 3_600_000L, "Reliance Smart", "24000.00", -120L), sms(900_00, now - 2 * 3_600_000L, "Apollo Pharmacy", "21860.00", -121L)))
                    app.container.importEngine.addFromNotification(com.owl.tracker.core.PaymentNotifications.parse("com.phonepe.app", "Paid ₹120 to Chai Point", "Payment successful", now - 5 * 3_600_000L)!!)
                }
                Thread.sleep(1000)
                tapTag("tab_more"); Thread.sleep(500); tapTag("tab_home")
                compose.waitUntil(8_000) { exists(hasTestTag("note_gap")) }
                scrollTo(hasTestTag("note_gap")); Thread.sleep(600); shot("10k_nosms_gap")
                runCatching { scrollTo(hasTestTag("note_paynotifs")); Thread.sleep(600); shot("10l_paynotifs_ask") }
                withVm { it.openSheet(com.owl.tracker.ui.Sheet.PayNotifs) }
                waitForTag("paynotifs_sheet", 10_000); Thread.sleep(900); shot("10m_paynotifs_sheet")
                withVm { it.closeSheet() }
                Thread.sleep(600)
            }.onFailure { Log.w(TAG, "No-SMS payments: not shown", it) }
            // 2.15: a PhonePe notification listing several payments (₹2 cashback in, ₹648 left to the SMS), a possible
            // double, and the sheet with reading turned off (the evening question) and the check against SMS
            runCatching {
                val ins = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
                val app = ins.targetContext.applicationContext as com.owl.tracker.OwlTrackerApp
                ins.uiAutomation.executeShellCommand("cmd notification allow_listener ${app.packageName}/${com.owl.tracker.sms.PaymentNotificationService::class.java.name}").close()
                Thread.sleep(1500)
                com.owl.tracker.sms.PayNotifs.setOn(app, true)
                val now = System.currentTimeMillis()
                fun smsRow(paise: Long, at: Long, payee: String, vpa: String, id: Long) = com.owl.tracker.data.NewTxn(
                    amountPaise = paise, direction = com.owl.tracker.core.Direction.DEBIT, occurredAt = at, merchantName = payee, merchantKey = payee.lowercase(),
                    merchantPackage = null, vpa = vpa, categoryId = Cat.OTHERS, accountLabel = "HDFC Bank ••7777", senderGroup = "hdfc", sender = "VM-HDFCBK",
                    refNo = null, source = com.owl.tracker.data.Source.SMS, smsId = id, needsReview = false,
                    smsBody = "Rs.${paise / 100}.00 debited from A/c **7777 to VPA $vpa",
                )
                val cashbackAt = now - 90 * 60_000L
                runBlocking {
                    // the check against SMS: two payments read, both with their SMS
                    listOf(Triple(60_00L, "Sri Sai Tea", -123L), Triple(85_00L, "Auto fare", -124L)).forEachIndexed { i, (p, who, id) ->
                        val at = now - (6 + i) * 3_600_000L
                        com.owl.tracker.sms.PayNotifs.noteForCheck(app, com.owl.tracker.core.NotificationCheck.Read(at, p, com.owl.tracker.core.Direction.DEBIT, "Paid ₹${p / 100} to $who"))
                        app.container.repo.addManual(smsRow(p, at + 30_000, who, "pay$i@ybl", id))
                    }
                }
                val (cashback, double) = runBlocking {
                    com.owl.tracker.sms.PayNotifs.handle(app, "com.phonepe.app", "7 new completed transaction updates",
                        "· PhonePe has sent ₹2 to you\n· ₹648 has been sent to pinelabs.11697545@pineaxis\n+ 5 more", null, cashbackAt)
                    val two = app.container.repo.transactions(cashbackAt - 60_000, cashbackAt + 60_000).first { it.amountPaise == 2_00L }.id
                    val teaAt = now - 3 * 3_600_000L
                    val n = app.container.importEngine.addFromNotification(com.owl.tracker.core.PaymentNotifications.parse("com.phonepe.app", "Paid ₹143 to Tea Stall", null, teaAt)!!)!!
                    val s = app.container.repo.addManual(smsRow(143_00, teaAt + 4 * 60_000L, "Tea Stall", "teastall@ybl", -122L))
                    app.container.repo.markDouble(s, n)
                    two to s
                }
                withVm { it.openSheet(com.owl.tracker.ui.Sheet.TxnDetail(cashback)) }
                Thread.sleep(1200); shot("10n_cashback_money_in")
                withVm { it.closeSheet() }; Thread.sleep(500)
                withVm { it.openSheet(com.owl.tracker.ui.Sheet.TxnDetail(double)) }
                waitForTag("double_card", 10_000); Thread.sleep(900); shot("10o_possible_double")
                withVm { it.closeSheet() }; Thread.sleep(500)
                com.owl.tracker.sms.PayNotifs.setOn(app, false)
                withVm { it.openSheet(com.owl.tracker.ui.Sheet.PayNotifs) }
                waitForTag("smallpays_switch", 10_000); runCatching { scrollTo(hasTestTag("smallpays_20")) }; Thread.sleep(1200); shot("10p_paynotifs_off")
                withVm { it.closeSheet() }; Thread.sleep(500)
                com.owl.tracker.sms.PayNotifs.setOn(app, true)
                quiet()
            }.onFailure { Log.w(TAG, "2.15 notifications: not shown", it) }
            // 2.16: shared bills from an amount of your own
            runCatching {
                val app = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
                com.owl.tracker.nudge.SharedBills.setMinPaise(app, 2_500_00L)
                withVm { it.go(com.owl.tracker.ui.Screen.SETTINGS) }
                waitForTag("theme_choice", 10_000)
                compose.onNodeWithTag("shared_min_own").performScrollTo()
                Thread.sleep(900); shot("10q_shared_own_amount")
                compose.onNodeWithTag("shared_min_own").performClick()
                waitForTag("shared_min_field", 5_000); Thread.sleep(900); shot("10r_shared_own_dialog")
                compose.onNodeWithTag("shared_min_save").performClick(); Thread.sleep(500)
                com.owl.tracker.nudge.SharedBills.setMinPaise(app, 1_500_00L)
                withVm { it.back() }; Thread.sleep(600)
            }.onFailure { Log.w(TAG, "2.16 shared own amount: not shown", it) }
            com.owl.tracker.ui.AppViewModel.homeOffersOn = false
            // What's changing, with its first row opened (then closed again for the shots after it)
            runCatching {
                scrollTo(hasTestTag("whats_changing"), below = 40f)
                val row = SemanticsMatcher("a change") { n ->
                    n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)
                        ?.let { t -> t.startsWith("change_") && !t.startsWith("change_bars_") && !t.startsWith("change_budget_") } == true
                }
                compose.onAllNodes(row)[0].performClick()
                Thread.sleep(900)
                shot("10c_home_changes")
                compose.onAllNodes(row)[0].performClick()
                Thread.sleep(500)
            }.onFailure { Log.w(TAG, "What's changing: not shown", it) }
            runCatching { scrollTo(hasTestTag("saving_nudge"), below = 300f) }
            shot("11_home_lower")
            runCatching { scrollTo(hasTestTag("saving_nudge")) }
            shot("12_saving_nudge")
            // The month calendar, each day filled against its share; then a day opened in Activity
            runCatching {
                scrollTo(hasTestTag("month_calendar"), below = 40f)
                Thread.sleep(600)
                shot("12b_home_calendar")
                val day = onAllNodes(hasTestTagStartingWith("cal_amount_"), useUnmergedTree = true).fetchSemanticsNodes().maxByOrNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString()?.length ?: 0 }
                val tag = day?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.removePrefix("cal_amount_")
                onAllNodes(hasTestTag("cal_day_$tag"))[0].performClick()
                Thread.sleep(1200)
                shot("12c_day_picked")
                scrollTo(hasTestTag("where_day"), below = 40f)
                Thread.sleep(1500)
                shot("12d_day_where")
                onAllNodes(hasTestTag("where_day"))[0].performClick()
                Thread.sleep(800)
            }.onFailure { Log.w(TAG, "Calendar: not shown", it) }
            // Home drill-down: tap the budget circle's biggest part, then come back up
            runCatching {
                // The budget ring leads to "Where it went"; open its biggest category
                scrollTo(hasTestTag("budget_ring"))
                onAllNodes(hasTestTag("budget_ring"))[0].performClick()
                Thread.sleep(900)
                // 2.18: the first card, tapped the way a test taps (it may be below the screen)
                val first = compose.onAllNodes(hasTestTagStartingWith("cat_")).fetchSemanticsNodes().first()
                    .config[androidx.compose.ui.semantics.SemanticsProperties.TestTag]
                tapTag(first)
            }
            Thread.sleep(1500)
            shot("13_home_drill")
            // Back only from an opened category: on Home itself Back would close the app
            if (compose.onAllNodes(hasTestTag("ring_up")).fetchSemanticsNodes().isNotEmpty())
                runCatching { activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() } }
            Thread.sleep(800)
            // The orbit with the owl: the month, then a bubble brought to the front
            runCatching {
                scrollTo(hasTestTag("orbit"), below = 150f, both = true)
                Thread.sleep(3800)
                shot("14_home_ring")
                // 2.18: jars not picked yet (a tap on the picked jar opens it)
                val tags = compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("jar") {
                    it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { null }?.let { t -> t.startsWith("orbit_") && t != "orbit_owl" && t != "orbit_note" && t != "orbit_+more" } == true &&
                        it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Selected) { null } != true
                }).fetchSemanticsNodes().map { it.config[androidx.compose.ui.semantics.SemanticsProperties.TestTag] }
                compose.onNodeWithTag(tags[0]).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
                Thread.sleep(2600)
                shot("15_home_ring_pick")
                compose.onNodeWithTag(tags[1]).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
                Thread.sleep(2600)
                shot("15b_home_ring_pick")
                // 2.18: the picked jar's card under the jars
                runCatching { scrollTo(hasTestTag("cat_" + tags[1].removePrefix("orbit_")), below = 60f) }
                Thread.sleep(900)
                shot("15e_home_jar_card")
            }

            // A group opened on Home: Shopping's categories, with the Amazon orders not sorted yet; then sorting one
            if (compose.onAllNodes(hasTestTag("ring_up")).fetchSemanticsNodes().isNotEmpty())
                runCatching { activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() } }
            section("groups") {
                runCatching { pickJar(Cat.SHOPPING) }
                runCatching { scrollTo(hasTestTag("cat_${Cat.SHOPPING}"), below = 220f) }
                tapTag("cat_${Cat.SHOPPING}")
                Thread.sleep(1800)
                runCatching { scrollTo(hasTestTag("ring_up"), below = 40f) }
                shot("13b_home_group")
                runCatching { scrollTo(hasTestTag("group_unsorted_${Cat.SHOPPING}"), below = 260f) }
                Thread.sleep(600)
                shot("13c_home_group_list")
                runCatching { tapTag("group_cat_${Cat.FASHION}") }
                Thread.sleep(1500)
                shot("13d_home_group_category")
                // 1.9.40: the category's month under the weather, the owl at today
                runCatching { scrollTo(hasTestTag("category_scene"), below = 150f, both = true) }
                Thread.sleep(800)
                shot("13d2_home_category_calendar")
                // 1.9.43: a day with a mark picked, its payments under the calendar
                runCatching {
                    val marked = androidx.compose.ui.test.hasClickAction() and SemanticsMatcher("a calendar day") {
                        it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.startsWith("cal_day_") == true
                    }
                    val days = compose.onAllNodes(marked).fetchSemanticsNodes().size
                    if (days > 0) {
                        compose.onAllNodes(marked)[days - 1].performClick()
                        Thread.sleep(1600)
                        runCatching { scrollTo(hasTestTag("cal_pick_payments"), below = 60f) }
                        Thread.sleep(500)
                        shot("13d3_home_category_day")
                        runCatching { compose.onNodeWithTag("cal_pick_close").performClick() }
                        Thread.sleep(600)
                    }
                }
                runCatching { activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() } }
                Thread.sleep(900)
                runCatching { tapTag("sort_${Cat.SHOPPING}") }
                Thread.sleep(1200)
                shot("34b_sort_amazon")
                withVm { it.closeSheet() }
                Thread.sleep(500)
                runCatching { activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() } }
                Thread.sleep(800)
            }

            // Health opened on Home: Medicines, Doctor & Tests and Sports & Fitness (cult.fit)
            section("health_group") {
                runCatching { pickJar(Cat.HEALTH) }
                runCatching { scrollTo(hasTestTag("cat_${Cat.HEALTH}"), below = 220f) }
                Thread.sleep(600)
                shot("13e_home_health_row")
                tapTag("cat_${Cat.HEALTH}")
                Thread.sleep(1800)
                runCatching { scrollTo(hasTestTag("ring_up"), below = 40f) }
                shot("13f_home_health_group")
                runCatching { scrollTo(hasTestTag("group_cat_${Cat.SPORTS}"), below = 200f) }
                Thread.sleep(600)
                shot("13g_home_health_list")
                // Under an opened group: Ways to save and Reports, no Recent
                runCatching { scrollTo(hasText("Income & expenses, ways to save", substring = true), below = 700f) }
                Thread.sleep(600)
                shot("13h_home_group_below")
                runCatching { activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() } }
                Thread.sleep(800)
            }

            // 1.9.52: Investments opened on Home: the money garden, plants where money went in, the owl watering them
            section("money_garden") {
                // Investments aren't on Home (kept private there), so there may be no jar to open the garden from
                // Back out of any group or category still open, to the jars
                repeat(3) {
                    if (compose.onAllNodes(hasTestTag("ring_up")).fetchSemanticsNodes().isNotEmpty()) {
                        runCatching { activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() } }
                        Thread.sleep(700)
                    }
                }
                runCatching { scrollTo(hasTestTag("where_jars"), below = 40f) }
                if (compose.onAllNodes(hasTestTag("cat_${Cat.INVESTMENTS}")).fetchSemanticsNodes().isEmpty()) return@section
                runCatching { pickJar(Cat.INVESTMENTS) }
                runCatching { scrollTo(hasTestTag("cat_${Cat.INVESTMENTS}"), below = 220f) }
                Thread.sleep(600)
                tapTag("cat_${Cat.INVESTMENTS}")
                Thread.sleep(1800)
                runCatching { scrollTo(hasTestTag("category_scene"), below = 150f, both = true) }
                Thread.sleep(900)
                shot("13i_home_money_garden")
                runCatching { compose.onNodeWithTag("cal_owl").performClick() }
                Thread.sleep(1500)
                shot("13j_home_money_garden_watering")
                runCatching { scrollTo(hasTestTag("ring_centre"), below = 40f) }
                Thread.sleep(600)
                shot("13k_home_investments_ring")
                runCatching { activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() } }
                Thread.sleep(800)
            }

            // Where it went with the months behind it: a row's bars opened, then the 6 months tab (and back)
            section("where_trends") {
                runCatching { pickJar(Cat.SHOPPING) }
                runCatching { scrollTo(hasTestTag("where_bars_${Cat.SHOPPING}"), below = 220f) }
                Thread.sleep(600)
                shot("15c_home_where_bars")
                tapTag("where_bars_${Cat.SHOPPING}")
                Thread.sleep(900)
                shot("15d_home_where_bars_open")
                tapTag("where_bars_${Cat.SHOPPING}")
                scrollTo(hasTestTag("where_six_months"), below = 20f)
                tapTag("where_six_months")
                Thread.sleep(1000)
                // The tabs in sight, clear of the status bar
                scrollTo(hasTestTag("where_six_months"), below = 130f, both = true)
                shot("15e_home_six_months")
                runCatching { tapTag("six_${Cat.SHOPPING}") }
                Thread.sleep(700)
                shot("15f_home_six_months_pick")
                runCatching { tapTag("six_${Cat.SHOPPING}") }
                tapTag("where_this_month")
                Thread.sleep(600)
            }

            // The third tab: the month by card and account; one opened, then a group's payments from it
            section("paid_by") {
                scrollTo(hasTestTag("where_paid_by"), below = 20f)
                tapTag("where_paid_by")
                Thread.sleep(1000)
                scrollTo(hasTestTag("where_paid_by"), below = 130f, both = true)
                shot("15g_home_paid_by")
                runCatching { scrollTo(hasTestTag("paid_section_debit"), below = 120f) }
                Thread.sleep(500)
                shot("15h_home_paid_by_list")
                tapTag("paid_row_0")
                Thread.sleep(1000)
                runCatching { scrollTo(hasTestTag("paid_up"), below = 20f) }
                shot("15i_home_paid_by_open")
                // Correcting what it is: the choice of credit card, debit card or bank account
                runCatching {
                    tapTag("paid_kind_change")
                    Thread.sleep(700)
                    shot("15k_paid_kind_change")
                    compose.onAllNodes(hasText("Cancel"))[0].performClick()
                    Thread.sleep(400)
                }
                // Still to pay: set the billing cycle, the bill, a part payment
                runCatching {
                    scrollTo(hasTestTag("card_tab_bill"), below = 120f)
                    tapTag("card_tab_bill")
                    Thread.sleep(800)
                    shot("15l_card_bill_no_cycle")
                    tapTag("bill_cycle_set")
                    Thread.sleep(600)
                    runCatching { scrollTo(hasTestTag("bill_day_10"), below = 60f) }
                    tapTag("bill_day_10")
                    Thread.sleep(500)
                    shot("15m_card_bill_cycle")
                    tapTag("bill_cycle_save")
                    Thread.sleep(1200)
                    runCatching { scrollTo(hasTestTag("card_tab_bill"), below = 20f, both = true) }
                    shot("15n_card_bill")
                    runCatching { scrollTo(hasTestTag("bill_add_payment"), below = 200f) }
                    shot("15o_card_bill_rows")
                    tapTag("bill_add_payment")
                    Thread.sleep(600)
                    compose.onNodeWithTag("bill_payment_amount").performTextInput("5000")
                    shot("15p_card_bill_payment")
                    tapTag("bill_payment_save")
                    Thread.sleep(1500)
                    runCatching { scrollTo(hasTestTag("bill_payment_0"), below = 200f) }
                    shot("15q_card_bill_paid_part")
                    runCatching {
                        scrollTo(hasTestTag("card_credits_open"), below = 120f)
                        tapTag("card_credits_open")
                        Thread.sleep(700)
                        shot("15r_card_credits")
                        tapTag("card_credits_done")
                        Thread.sleep(400)
                    }
                    runCatching { scrollTo(hasTestTag("card_tab_used"), below = 20f, both = true) }
                    tapTag("card_tab_used")
                    Thread.sleep(600)
                }
                runCatching {
                    val tag = compose.onAllNodes(SemanticsMatcher("a group's row") { n ->
                        n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.startsWith("paid_top_") == true
                    }).fetchSemanticsNodes().first().config[androidx.compose.ui.semantics.SemanticsProperties.TestTag]
                    scrollTo(hasTestTag(tag), below = 200f)
                    tapTag(tag)
                    Thread.sleep(800)
                    shot("15j_home_paid_by_payments")
                }
                runCatching { activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() } }
                Thread.sleep(600)
                runCatching { scrollTo(hasTestTag("where_this_month"), below = 20f); tapTag("where_this_month") }
                Thread.sleep(600)
            }

            // The month as a calendar, a day picked in it, then a week at a time and a day in it
            section("week") {
                val day = java.time.LocalDate.now().minusDays(1)
                scrollTo(hasTestTag("month_calendar"), below = 40f)
                Thread.sleep(800)
                shot("16_home_calendar")
                tapTag("cal_day_$day")
                Thread.sleep(2000)
                // 2.18: the month's day picked: "Where it went" narrows to it, as jars
                runCatching { scrollTo(hasTestTag("where_day"), below = 40f) }
                Thread.sleep(1200)
                shot("17_home_day")
                runCatching { scrollTo(hasTestTag("where_jars"), below = 40f); Thread.sleep(1200); shot("17b_home_day_jars") }
                runCatching { scrollTo(hasTestTag("where_day"), below = 40f); tapTag("where_day") }
                Thread.sleep(800)
                // The screenshots' clock is a Sunday morning: last week is the full one, with yesterday in it
                withVm { it.showWeek(); it.previousWeek() }
                runCatching { onAllNodes(hasTestTag("home"))[0].performScrollToIndex(0) }
                Thread.sleep(1500)
                shot("18_home_week")
                runCatching { scrollTo(hasTestTag("where_jars"), below = 40f); Thread.sleep(1500); shot("18b_home_week_jars") }
                runCatching { onAllNodes(hasTestTag("home"))[0].performScrollToIndex(0) }
                Thread.sleep(800)
                tapTag("week_day_$day")
                scrollTo(hasTestTag("day_filter"), below = 40f)
                Thread.sleep(2500)
                shot("19_home_week_day")
                runCatching { scrollTo(hasTestTag("where_jars"), below = 40f); Thread.sleep(1200); shot("19b_home_week_day_jars") }
                withVm { it.showMonth() }
            }

            section("budgets") {
                tapTag("tab_budgets")
                Thread.sleep(800)
                shot("20_budgets")
                tapTag("adjust_budgets")
                waitForTag("slider_summary", 20_000)
                Thread.sleep(800)
                shot("21_adjust_budgets")
                runCatching { scrollTo(hasTestTag("slider_row_${Cat.SHOPPING}")) }
                shot("22_adjust_budgets_shopping")
                withVm { it.back() }
                Thread.sleep(600)
                // A category's own budget: the slider sheet
                tapTag("budget_row_${Cat.SHOPPING}")
                waitForTag("save_budget_sheet", 20_000)
                Thread.sleep(900)
                shot("23_category_budget")
                withVm { it.closeSheet() }
                Thread.sleep(600)
                // The month's budget: on a slider too
                tapTag("edit_month_budget")
                waitForTag("month_slider_end", 20_000)
                Thread.sleep(900)
                shot("24_month_budget")
                withVm { it.closeSheet() }
                Thread.sleep(600)
            }
            section("activity") {
                tapTag("tab_activity")
                waitForText("Swiggy", timeoutMs = 20_000)
                shot("30_activity")
                tapText("Swiggy")
                Thread.sleep(1200)
                shot("31_txn_detail")
                withVm { it.closeSheet() }
                Thread.sleep(600)
                // A swimming academy could be for you or your children: one tap, remembered
                runCatching { tapText("Aqua Swim Academy", substring = true) }
                Thread.sleep(1200)
                shot("31b_for_you_or_kids")
                withVm { it.closeSheet() }
                Thread.sleep(600)
                runCatching { tapText("Received") }
                Thread.sleep(800)
                shot("32_money_in")
                runCatching { onAllNodes(hasText("+₹", substring = true))[0].performClick() }
                Thread.sleep(1200)
                shot("33_money_in_detail")
                withVm { it.closeSheet() }
                Thread.sleep(600)
                runCatching { tapText("All") }
            }

            // 2.10: a FASTag recharge (counted) and a toll paid from the FASTag balance (a trip, not counted again)
            section("tolls") {
                val app = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as com.owl.tracker.OwlTrackerApp
                val now = System.currentTimeMillis()
                runBlocking {
                    app.container.repo.insertAll(listOf(
                        com.owl.tracker.data.NewTxn(500_00, com.owl.tracker.core.Direction.DEBIT, now - 26 * 3_600_000L,
                            "FASTag", "fastag", null, null, com.owl.tracker.core.Cat.TOLLS, "HDFC Bank A/c XX4821", "HDFC Bank", "VM-HDFCBK-S", null,
                            com.owl.tracker.data.Source.SMS, -96L, false,
                            smsBody = "Rs.500.00 debited from A/c XX4821 to NETC FASTAG RECHARGE. -HDFC Bank"),
                        com.owl.tracker.data.NewTxn(65_00, com.owl.tracker.core.Direction.DEBIT, now - 2 * 3_600_000L,
                            "Clever Leaf Plaza", "fastag", null, null, com.owl.tracker.core.Cat.TOLLS, "HDFC Bank FASTag", "HDFC Bank", "VM-HDFCBK-S", null,
                            com.owl.tracker.data.Source.SMS, -9_800_097L, false, excluded = true,
                            smsBody = "Toll Paid! Rs.65 for KA01XX1234 At Clever Leaf (P4) Plaza On 2026-12-06 17:13:12 Wallet Bal: Rs.435.00 HDFC Bank"),
                    ))
                }
                tapTag("tab_activity"); Thread.sleep(1200)
                runCatching { compose.onNodeWithTag("search").performTextInput("Plaza") }
                Thread.sleep(1500)
                shot("30t_toll_trip")
                runCatching { tapText("Clever Leaf Plaza") }
                Thread.sleep(1200)
                shot("30u_toll_trip_detail")
                withVm { it.closeSheet() }
                Thread.sleep(600)
                runCatching { compose.onNodeWithTag("search").performTextClearance(); compose.onNodeWithTag("search").performTextInput("FASTag") }
                Thread.sleep(1500)
                shot("30v_fastag_recharge")
                runCatching { compose.onNodeWithTag("search").performTextClearance() }
                Thread.sleep(600)
            }
            // 2.18: a card payment in dollars, its ₹ amount an estimate until the bank's is typed in
            section("usd") {
                val app = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as com.owl.tracker.OwlTrackerApp
                // The screenshots' own clock (a Sunday morning in November), so it lands in the month on screen
                val now = app.container.clock.millis()
                runBlocking {
                    val rate = app.container.repo.settings().rates.getValue("USD")
                    app.container.repo.insertAll(listOf(
                        com.owl.tracker.data.NewTxn(com.owl.tracker.core.Fx.toPaise(2000, rate), com.owl.tracker.core.Direction.DEBIT, now - 5 * 3_600_000L,
                            "Claude", "claude", "com.anthropic.claude", null, com.owl.tracker.core.Cat.SUBSCRIPTIONS, "HDFC Bank card ••9012", "HDFC Bank", "VM-HDFCBK-T", null,
                            com.owl.tracker.data.Source.SMS, -9_800_098L, true,
                            smsBody = "USD 20.00 spent on HDFC Bank Credit Card ending 9012 at ANTHROPIC", fx = com.owl.tracker.core.Foreign("USD", 2000)),
                    ))
                }
                tapTag("tab_activity"); Thread.sleep(1200)
                runCatching { compose.onNodeWithTag("search").performTextInput("Claud") }
                Thread.sleep(1500)
                shot("30w_usd_payment")
                runCatching { tapText("Claude") }
                Thread.sleep(1500)
                shot("30x_usd_question")
                runCatching { tapTag("fx_enter_rate"); Thread.sleep(500); compose.onNodeWithTag("fx_rate_field").performTextInput("89.10"); Thread.sleep(800) }
                shot("30y_usd_rate")
                runCatching { tapTag("fx_save"); Thread.sleep(1200) }
                shot("30z_usd_keep_rate")
                runCatching { tapTag("fx_just_this"); Thread.sleep(800) }
                withVm { it.closeSheet() }
                Thread.sleep(600)
                runCatching { compose.onNodeWithTag("search").performTextClearance() }
                Thread.sleep(600)
            }

            // Amazon: the picker that moves one payment at a time, a split, then a rule on the Rules screen
            section("split") {
                tapTag("tab_activity")
                waitForText("Amazon", timeoutMs = 20_000)
                // An everyday rule for Swiggy, to sit next to the Amazon one made below (this opens Swiggy's detail: close it)
                withVm { vm -> vm.periodTxns.value.firstOrNull { it.merchantKey == "swiggy" }?.let { vm.setCategory(it.id, it.categoryId, true) } }
                Thread.sleep(800)
                withVm { it.closeSheet() }
                Thread.sleep(400)
                tapText("Amazon")
                Thread.sleep(800)
                tapTag("change_category")
                Thread.sleep(1200)
                shot("34_amazon_picker")
                // A rule made on purpose: all Amazon payments
                // By tag, so it works in every language
                tapTag("pick_${com.owl.tracker.core.Cat.GROCERIES}")
                Thread.sleep(800)
                shot("34c_one_or_all")
                // Review and choose: the list, then one payment sent somewhere else; then back to "All"
                tapTag("apply_review")
                Thread.sleep(1200)
                shot("34d_review_list")
                runCatching {
                    tapTag("apply_to_0")
                    Thread.sleep(1000)
                    shot("34e_review_pick")
                    tapTag("apply_pick_${com.owl.tracker.core.Cat.MEDICINES}")
                    Thread.sleep(800)
                    shot("34f_review_changed")
                }
                tapTag("apply_hide")
                Thread.sleep(600)
                tapTag("apply_all")
                Thread.sleep(1200)
                withVm { it.closeSheet(); it.go(com.owl.tracker.ui.Screen.RULES) }
                waitForTag("rule_amazon")
                // Let the "Rule saved" messages pass, so they don't cover the list
                runCatching { compose.waitUntil(15_000) { compose.onAllNodes(hasText("Rule saved: Amazon", substring = true)).fetchSemanticsNodes().isNotEmpty() } }
                runCatching { compose.waitUntil(15_000) { compose.onAllNodes(hasText("Rule saved", substring = true)).fetchSemanticsNodes().isEmpty() } }
                shot("37_rules")
                tapTag("rule_delete_amazon")
                Thread.sleep(1500)
                shot("38_rule_delete")
                // Delete it with its payments put back in Shopping, then split one order
                tapTag("rule_delete_confirm")
                Thread.sleep(800)
                withVm { it.back() }
                Thread.sleep(600)
                tapTag("tab_activity")
                tapText("Amazon")
                Thread.sleep(800)
                tapTag("split_open")
                waitForTag("split_amount_1")
                typeInto("split_amount_1", "499")
                Thread.sleep(1200)
                shot("35_split")
                tapTag("split_save")
                Thread.sleep(1500)
                shot("36_split_saved")
                withVm { it.closeSheet() }
                Thread.sleep(600)
            }
            section("reports") {
                nav(Screen.TOOLS)
                // Let the last messages ("Rule deleted…", "Split: …") pass, so they don't cover More or Reports
                runCatching {
                    compose.waitUntil(20_000) {
                        listOf("Rule deleted", "Split:").all { compose.onAllNodes(hasText(it, substring = true)).fetchSemanticsNodes().isEmpty() }
                    }
                }
                Thread.sleep(400)
                shot("40_more")
                nav(Screen.INSIGHTS)
                waitForTag("report_summary", 20_000)
                runCatching { tapTag("range_6") }
                shot("50_reports_top")
                runCatching { scrollTo(hasTestTag("income_expenses")) }
                shot("50a_income_expenses")
                runCatching { scrollTo(hasTestTag("pl_spending")) }
                shot("50b_income_expenses_list")
                runCatching { scrollTo(hasText("Each month")) }
                shot("50c_income_expenses_months")
                runCatching { scrollTo(hasTestTag("ways_to_save")) }
                shot("50d_ways_to_save")
                runCatching { scrollTo(hasTestTag("report_trend")) }
                runCatching { tapTag("bar_4") }   // open October, day by day
                Thread.sleep(1500)
                shot("50e_trend_drill")
                runCatching { tapTag("drill_up") }
                Thread.sleep(800)
                scrollTo(hasTestTag("report_categories"))
                shot("51_reports_categories")
                // A card just below the screen can be composed but not placed yet: bring it in by its key first
                runCatching { compose.onNodeWithTag("reports").performScrollToKey("category_trends") }
                    .onFailure { Log.w(TAG, "Trend by category: no card", it) }
                compose.waitForIdle()
                runCatching { scrollTo(hasTestTag("report_category_trends")) }
                Thread.sleep(1200)
                shot("51b_category_trends")
                runCatching { tapTag("trends_all") }
                Thread.sleep(600)
                shot("51c_category_trends_all")
                runCatching { compose.onNodeWithTag("reports").performScrollToKey("categories") }
                runCatching { scrollTo(hasTestTag("report_categories")) }
                runCatching { tapTag("cat_${Cat.SHOPPING}") }
                Thread.sleep(800)
                shot("52_reports_filtered")
                runCatching { tapTag("ring_merchant_amazon") }   // the third level: one merchant's payments
                Thread.sleep(1200)
                shot("52b_ring_merchant")
                withVm { it.reportBack() }
                Thread.sleep(600)
                runCatching { scrollTo(hasTestTag("report_filters")) }
                shot("53_reports_filtered_top")
                runCatching { tapTag("filter_category") } // clear the filter
                scrollTo(hasTestTag("report_merchants"))
                shot("54_reports_merchants")
                scrollTo(hasTestTag("report_weekdays"))
                shot("55_reports_weekdays")
                runCatching { scrollTo(hasTestTag("report_payments")) }
                shot("56_reports_payments")
                // Share a report: the sheet, and the page and workbook it makes (kept beside the captures)
                runCatching {
                    tapTag("share_report")
                    Thread.sleep(900)
                    shot("57_share_report")
                    tapTag("report_format_EXCEL")
                    Thread.sleep(400)
                    shot("57b_share_report_excel")
                    withVm { it.closeSheet() }
                }
                runCatching {
                    runBlocking {
                        val r = app.container.reports
                        val d = r.collect(com.owl.tracker.export.ReportPeriod.LAST_3_MONTHS, showAccounts = false)
                        File(out, "report.html").writeBytes(r.page(d))
                        File(out, "report.xlsx").writeBytes(r.excel(d))
                    }
                }
            }
            section("categories") {
                nav(Screen.CATEGORIES)
                shot("60_categories")
                runCatching { scrollTo(hasTestTag("category_group_${Cat.KIDS}"), below = 40f) }
                Thread.sleep(600)
                shot("60b_categories_kids")
                runCatching { scrollTo(hasTestTag("category_group_${Cat.HEALTH}"), below = 40f) }
                Thread.sleep(600)
                shot("60c_categories_health")
                runCatching { scrollTo(hasTestTag("category_group_${Cat.SHOPPING}"), below = 40f) }
                onAllNodes(hasContentDescription("Edit Food", substring = true))[0].performClick() // "Food & Dining"
                Thread.sleep(1000)
                shot("61_category_edit")
            }
            section("backup") {
                // The category editor is still open from the step before: close it first
                withVm { it.closeSheet(); it.dismissConfirm() }
                withVm { it.openBackup() }
                waitForTag("backup_screen", 20_000)
                shot("70_backup")
            }
            section("widgets") {
                // 1.9.51: the two widgets drawn as the home screen would, in each sky, hidden and shown
                val today = java.time.LocalDate.now()
                val period = com.owl.tracker.core.BudgetMath.periodFor(today, 1)
                fun snap(spent: Long, todaySpent: Long) = com.owl.tracker.nudge.MonthSnapshot(period, today, spent * 100, 135_000L * 100, todaySpent * 100, 2_181L * 100, 0, 0, emptyList(), null, false,
                    invested = 10_000L * 100, investGoal = 15_000L * 100)
                val day = period.dayNumber(today).toDouble() / period.days
                // 2.4: the owl's moods, from how far the month's spending is ahead of or behind the days
                fun at(f: Double) = snap((135_000 * f).toLong(), 1_200)
                val moods = listOf(
                    "proud" to at((day - 0.25).coerceAtLeast(0.02)), "happy" to at((day - 0.08).coerceAtLeast(0.03)), "calm" to at(day),
                    "anxious" to at((day + 0.2).coerceAtMost(0.88)), "worried" to at(0.95), "sad" to at(1.1), "angry" to at(1.4),
                )
                val times = listOf("morning" to 8, "day" to 13, "evening" to 18, "night" to 22)
                val dm = app.resources.displayMetrics
                fun render(views: android.widget.RemoteViews, wDp: Int, hDp: Int, name: String) {
                    instrumentation.runOnMainSync {
                        val frame = android.widget.FrameLayout(app)
                        val v = views.apply(app, frame)
                        val w = (wDp * dm.density).toInt(); val h = (hDp * dm.density).toInt()
                        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
                        v.layout(0, 0, w, h)
                        val pad = (12 * dm.density).toInt()
                        val bmp = Bitmap.createBitmap(w + 2 * pad, h + 2 * pad, Bitmap.Config.ARGB_8888)
                        val c = android.graphics.Canvas(bmp)
                        c.drawColor(0xFF2E3550.toInt())
                        c.translate(pad.toFloat(), pad.toFloat())
                        v.draw(c)
                        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    }
                }
                fun hour(h: Int) = today.atTime(h, 0)
                val calm = moods[2].second
                for ((name, sn) in moods) render(com.owl.tracker.nudge.OwlWidgets.budgetViews(app, sn, 0, now = hour(13)), 360, 160, "99w_widget_mood_$name")
                for ((name, h) in times) {
                    render(com.owl.tracker.nudge.OwlWidgets.budgetViews(app, calm, 0, now = hour(h)), 360, 160, "99w_widget_time_$name")
                    render(com.owl.tracker.nudge.OwlWidgets.todayViews(app, calm, 0, hour(h)), 170, 160, "99w_widget_today_$name")
                }
                render(com.owl.tracker.nudge.OwlWidgets.budgetViews(app, moods[6].second, 0, now = hour(22)), 360, 160, "99w_widget_mood_angry_night")
                com.owl.tracker.nudge.WidgetPrivacy.setAlwaysShow(app, 0, true)
                render(com.owl.tracker.nudge.OwlWidgets.budgetViews(app, calm, 0, now = hour(13)), 360, 160, "99w_widget_month_shown")
                // 1.9.53: each card of the month widget
                val x = com.owl.tracker.nudge.WidgetExtras(
                    listOf(Triple("Rent", today.plusDays(2), 1_800_000L), Triple("Netflix", today.plusDays(4), 64_900L), Triple("Groww SIP", today.plusDays(6), 1_000_000L)),
                    6, 1_000_000L,
                )
                for (shown in listOf(false, true)) {
                    com.owl.tracker.nudge.WidgetPrivacy.setAlwaysShow(app, 0, shown)
                    val how = if (shown) "shown" else "hidden"
                    for (c in com.owl.tracker.nudge.WidgetCard.entries) {
                        render(com.owl.tracker.nudge.OwlWidgets.budgetViews(app, calm, 0, x, c, now = hour(13)), 360, 160, "99w_widget_card_${c.key}_$how")
                    }
                }
                com.owl.tracker.nudge.WidgetPrivacy.forget(app, intArrayOf(0))
            }
            section("streaks") {
                nav(com.owl.tracker.ui.Screen.HOME)
                Thread.sleep(800)
                scrollTo(hasTestTag("cal_streak"), below = 40f)
                Thread.sleep(800)
                shot("94_home_streak")
                // 1.9.48: Good money moves, under the streak card
                runCatching { scrollTo(hasTestTag("cal_streak"), below = 40f); Thread.sleep(800); shot("94b_home_money_moves") }
                scrollTo(hasTestTag("cal_streak"), below = 40f)
                Thread.sleep(500)
                onNode(hasTestTag("cal_streak")).performClick()
                waitForTag("streaks_screen", 20_000)
                Thread.sleep(1000)
                shot("95_streaks")
                runCatching { scrollTo(hasTestTag("invest_streak"), below = 40f); Thread.sleep(800); shot("95b_streaks_investing") }
                nav(com.owl.tracker.ui.Screen.HOME)
                Thread.sleep(800)
            }
            section("check") {
                // "Was this right?" for a payment, as the Change button on its nudge opens it
                withVm { vm ->
                    val t = vm.periodTxns.value.first { it.direction == com.owl.tracker.core.Direction.DEBIT && it.parts.isEmpty() && it.merchantName.length < 14 }
                    vm.openSheet(com.owl.tracker.ui.Sheet.QuickCheck(t.id))
                }
                waitForTag("quick_check", 20_000)
                Thread.sleep(1200)
                shot("96_quick_check")
                withVm { it.closeSheet() }
                Thread.sleep(800)
            }
            section("plan") {
                // Bills coming up on Home, the Bills page, and a goal
                nav(com.owl.tracker.ui.Screen.HOME)
                Thread.sleep(1000)
                runCatching { scrollTo(hasTestTag("bills_card"), below = 40f); Thread.sleep(800); shot("97_home_bills") }
                nav(com.owl.tracker.ui.Screen.BILLS)
                waitForTag("bills_screen", 20_000)
                Thread.sleep(1000)
                shot("98_bills")
                // 1.9.41: the Bills tab with subscriptions added by hand, a yearly one due this month
                withVm { vm ->
                    val t = vm.today()
                    fun add(id: String, name: String, rs: Long, every: com.owl.tracker.core.Every, inDays: Long, how: com.owl.tracker.core.PaidHow, match: String = "", trial: Long? = null, cat: String = Cat.SUBSCRIPTIONS) =
                        vm.savePlanned(com.owl.tracker.core.PlannedPay(id, name, rs * 100, every, t.plusDays(inDays), how = how, categoryId = cat, match = match, trialEnds = trial?.let { t.plusDays(it) }), quiet = true)
                    add("cap-netflix", "Netflix", 649, com.owl.tracker.core.Every.MONTH, 3, com.owl.tracker.core.PaidHow.AUTOPAY, "netflix")
                    add("cap-prime", "Amazon Prime", 1499, com.owl.tracker.core.Every.YEAR, 5, com.owl.tracker.core.PaidHow.CARD, "primevideo")
                    add("cap-spotify", "Spotify", 139, com.owl.tracker.core.Every.MONTH, 12, com.owl.tracker.core.PaidHow.AUTOPAY, "spotify")
                    add("cap-swiggy", "Swiggy One", 300, com.owl.tracker.core.Every.QUARTER, 40, com.owl.tracker.core.PaidHow.CARD, cat = Cat.FOOD_DELIVERY)
                    add("cap-cult", "cult.fit", 999, com.owl.tracker.core.Every.MONTH, 6, com.owl.tracker.core.PaidHow.CARD, "cultfit", trial = 6, cat = Cat.SPORTS)
                    add("cap-hotstar", "JioHotstar", 0, com.owl.tracker.core.Every.MONTH, 9, com.owl.tracker.core.PaidHow.PLAN, "hotstar")
                }
                Thread.sleep(2500)
                nav(com.owl.tracker.ui.Screen.MORE)
                waitForTag("coming_up", 20_000)
                Thread.sleep(1000)
                quiet(); shot("98a_bills_coming_up")
                tapTag("bills_tab_subs")
                waitForTag("subs_summary", 20_000)
                Thread.sleep(1000)
                shot("98b_subscriptions")
                runCatching { scrollTo(hasTestTag("subs_list"), below = 40f); Thread.sleep(600); quiet(); shot("98c_subscriptions_list") }
                // 1.9.42: AutoPay messages (the user's own, masked) bring up news to answer, and the AutoPays list
                withVm { vm ->
                    val t = vm.today()
                    val now = System.currentTimeMillis()
                    val dd = java.time.format.DateTimeFormatter.ofPattern("dd-MM-yy")
                    vm.savePlanned(com.owl.tracker.core.PlannedPay("cap-gone", "Google One", 529_00, com.owl.tracker.core.Every.MONTH, t.plusDays(14), how = com.owl.tracker.core.PaidHow.AUTOPAY, match = "googleone"), quiet = true)
                    vm.noteMandateMessages(listOf(
                        com.owl.tracker.core.SmsMessage(-91, "VM-ICICIT-S", "We have activated Standing Instruction on ICICI Bank Credit Card XX01. Merchant: Mahindra Holidays Resorts Indi, Maximum Amount: INR 21467, Frequency: as_presented, Start Date: ${t.minusDays(2).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))}, End Date: 7/9/2027, Mandate ID: X. Call 1800 1080 for queries.", now - 2 * 86_400_000L),
                        com.owl.tracker.core.SmsMessage(-92, "AX-AXISBK-S", "For the upcoming mandate set for ${t.plusDays(3).format(dd)}, INR 1489.00 will be debited from your A/c towards Icici Prudential Life Insurance Company Limited for UPI Mandate, 0. To stop execution, pause mandate - Axis Bank", now - 86_400_000L),
                        com.owl.tracker.core.SmsMessage(-93, "AX-AXISBK-S", "Your UPI mandate has been successfully revoked towards Google Asia Pacific Pte.Ltd for INR 529.00 - Axis Bank", now - 3_600_000L),
                        com.owl.tracker.core.SmsMessage(-94, "VM-HDFCBK-S", "Your UPI AutoPay mandate has been successfully created towards Indian Clearing Corporation Ltd for INR 10000.00, monthly. - HDFC Bank", now - 5 * 86_400_000L),
                    ))
                }
                Thread.sleep(2500)
                nav(com.owl.tracker.ui.Screen.MORE)
                tapTag("bills_tab_subs")
                waitForTag("subs_summary", 20_000)
                Thread.sleep(1200)
                shot("98g_autopay_found")
                nav(com.owl.tracker.ui.Screen.MANDATES)
                waitForTag("mandates_screen", 20_000)
                Thread.sleep(1000)
                shot("98h_autopays")
                withVm { it.openSheet(com.owl.tracker.ui.Sheet.PlannedEdit(null, false)) }
                waitForTag("planned_name", 20_000)
                Thread.sleep(800)
                runCatching { tapTag("popular_netflix") }
                Thread.sleep(600)
                shot("98d_add_subscription")
                runCatching { scrollTo(hasTestTag("popular_ai"), below = 200f); Thread.sleep(600); shot("98d2_add_subscription_ai") }
                // 2.19: Claude, billed in dollars
                runCatching {
                    tapTag("popular_claude"); Thread.sleep(400)
                    tapTag("planned_currency"); Thread.sleep(500)
                    tapTag("currency_USD"); Thread.sleep(400)
                    compose.onNodeWithTag("planned_amount").performTextInput("20"); Thread.sleep(600)
                    runCatching { androidx.test.espresso.Espresso.closeSoftKeyboard() }
                    scrollTo(hasTestTag("planned_fx"), below = 200f); Thread.sleep(600)
                    shot("98d3_add_subscription_usd")
                }
                withVm { it.closeSheet() }
                Thread.sleep(600)
                nav(Screen.TOOLS)
                Thread.sleep(1000)
                shot("98e_settings_tools")
                nav(com.owl.tracker.ui.Screen.HOME)
                Thread.sleep(1200)
                runCatching { scrollTo(hasTestTag("set_aside"), below = 60f); Thread.sleep(600); shot("98f_home_set_aside") }
                nav(com.owl.tracker.ui.Screen.HOME)
                Thread.sleep(800)
                withVm { it.saveGoal(null, "Goa trip", "🏖️", 25_000_00L, java.time.LocalDate.now().plusMonths(4).withDayOfMonth(1)) }
                Thread.sleep(1200)
                withVm { vm -> vm.goals.value.firstOrNull()?.let { vm.addToGoal(it.id, 12_000_00L) } }
                Thread.sleep(800)
                withVm { it.saveGoal(null, "Emergency fund", "🛡️", 50_000_00L, java.time.LocalDate.now().plusMonths(7).withDayOfMonth(1)) }
                Thread.sleep(800)
                withVm { it.saveGoal(null, "New phone", "📱", 30_000_00L, null) }
                Thread.sleep(1200)
                withVm { vm -> vm.goals.value.forEach { g -> if (g.targetPaise == 50_000_00L) vm.addToGoal(g.id, 40_000_00L); if (g.targetPaise == 30_000_00L) vm.addToGoal(g.id, 6_500_00L) } }
                Thread.sleep(800)
                nav(com.owl.tracker.ui.Screen.GOALS)
                waitForTag("goals_screen", 20_000)
                quiet() // the "Goal added" notes gone: this one is a store screenshot
                shot("99b_goals")
                withVm { it.budgetsTab.value = 0 }
                withVm { vm -> vm.goals.value.forEach { vm.deleteGoal(it.id) } }
                nav(com.owl.tracker.ui.Screen.HOME)
                Thread.sleep(800)
            }
            section("monthly_report") {
                nav(com.owl.tracker.ui.Screen.SETTINGS)
                waitForTag("theme_choice", 20_000)
                runCatching { scrollTo(hasTestTag("report_settings"), below = 40f) }
                Thread.sleep(800)
                shot("99c_settings_report")
                nav(com.owl.tracker.ui.Screen.HOME)
                Thread.sleep(800)
                withVm { it.reportPreset = com.owl.tracker.export.ReportPeriod.LAST_MONTH; it.openSheet(com.owl.tracker.ui.Sheet.ShareReport) }
                Thread.sleep(1500)
                shot("99d_share_last_month")
                withVm { it.closeSheet() }
                Thread.sleep(600)
            }
            section("palettes") {
                // Every palette, light and dark: Home, its middle, and Budgets
                // The morning check-in on, so its bubble is seen in every palette and mode (12 Dec: buttons unreadable in dark)
                com.owl.tracker.ui.components.OwlCheckIn.setOn(app, true)
                for (p in com.owl.tracker.ui.theme.Palette.entries) for (mode in listOf(com.owl.tracker.data.ThemeMode.LIGHT, com.owl.tracker.data.ThemeMode.DARK)) {
                    withVm { it.setPalette(p); it.setTheme(mode) }
                    nav(com.owl.tracker.ui.Screen.HOME)
                    Thread.sleep(1500)
                    // The top of Home, header and all, then further down (the calendar, streak and bills)
                    runCatching { onAllNodes(hasTestTag("home"))[0].performScrollToIndex(0) }
                    Thread.sleep(800)
                    shot("pal_${p.key}_${mode.key}_1home")
                    runCatching { scrollTo(hasTestTag("month_calendar"), below = 40f) }
                    Thread.sleep(700)
                    shot("pal_${p.key}_${mode.key}_2home")
                    nav(com.owl.tracker.ui.Screen.BUDGETS)
                    Thread.sleep(1200)
                    shot("pal_${p.key}_${mode.key}_3budgets")
                    withVm { it.openSheet(com.owl.tracker.ui.Sheet.AddExpense) }
                    Thread.sleep(1200)
                    shot("pal_${p.key}_${mode.key}_4sheet")
                    withVm { it.closeSheet() }
                    Thread.sleep(500)
                    // More screens, to catch text that a palette makes hard to see
                    for ((n, screen) in listOf(
                        "5activity" to com.owl.tracker.ui.Screen.ACTIVITY, "6more" to com.owl.tracker.ui.Screen.MORE,
                        "7settings" to com.owl.tracker.ui.Screen.SETTINGS, "8reports" to com.owl.tracker.ui.Screen.INSIGHTS,
                        "9streaks" to com.owl.tracker.ui.Screen.STREAKS, "10goals" to com.owl.tracker.ui.Screen.GOALS,
                    )) {
                        nav(screen)
                        Thread.sleep(1300)
                        shot("pal_${p.key}_${mode.key}_$n")
                    }
                    // A payment's details
                    runCatching {
                        val id = runBlocking { app.container.repo.transactions(0L, Long.MAX_VALUE).first { it.amountPaise > 0 }.id }
                        withVm { it.openSheet(com.owl.tracker.ui.Sheet.TxnDetail(id)) }
                        Thread.sleep(1200)
                        shot("pal_${p.key}_${mode.key}_11detail")
                        withVm { it.closeSheet() }
                    }
                }
                com.owl.tracker.ui.components.OwlCheckIn.setOn(app, false)
                withVm { it.setPalette(com.owl.tracker.ui.theme.Palette.CREAM); it.setTheme(com.owl.tracker.data.ThemeMode.LIGHT) }
                nav(com.owl.tracker.ui.Screen.HOME)
                Thread.sleep(800)
            }
            section("recap") {
                // The month's recap: this month's cards, as they'd look on the 1st
                withVm { it.openRecap(it.period.value) }
                waitForTag("recap_intro", 20_000)
                Thread.sleep(1500)
                shot("90_recap_intro")
                onNode(hasTestTag("recap_next")).performClick(); Thread.sleep(1200)
                shot("91_recap_budget")
                onNode(hasTestTag("recap_next")).performClick(); Thread.sleep(1200)
                shot("92_recap_biggest_day")
                onNode(hasTestTag("recap_next")).performClick(); Thread.sleep(1200)
                onNode(hasTestTag("recap_next")).performClick(); Thread.sleep(1200)
                shot("93_recap_top_category")
                onNode(hasTestTag("recap_close")).performClick(); Thread.sleep(800)
            }
            section("owl_moments") {
                // The owl's reactions after adding a payment, a milestone, and the pictures to share
                nav(com.owl.tracker.ui.Screen.HOME)
                Thread.sleep(800)
                listOf(
                    Triple("97a_react_on_track", com.owl.tracker.ui.components.OwlMood.CHEERING, "Saved ₹240 · Food delivery" to "Nice! ₹1,077 left of today's ₹2,317"),
                    Triple("97b_react_big", com.owl.tracker.ui.components.OwlMood.WORRIED, "That's a big one · ₹1,900" to "Most of today's ₹2,317 share in one go. ₹417 left today."),
                    Triple("97c_react_over", com.owl.tracker.ui.components.OwlMood.SAD, "₹420 over today's share" to "Spread over 8 days, that's ₹53 less a day. Easy fix."),
                ).forEach { (name, m, words) ->
                    // The owl acts for seven seconds and the strip lasts four, so the clock is moved by hand:
                    // waiting for the act to finish would wait out the strip too
                    compose.mainClock.autoAdvance = false
                    try {
                        compose.runOnUiThread { ViewModelProvider(compose.activity)[AppViewModel::class.java].messages.tryEmit(com.owl.tracker.ui.UiMessage(words.first, "Undo", {}, m, words.second)) }
                        compose.mainClock.advanceTimeBy(1_100)
                        waitForTag("owl_reaction", 10_000)
                        compose.mainClock.advanceTimeBy(if (m == com.owl.tracker.ui.components.OwlMood.CHEERING) 350 else 1_200)
                        shot(name)
                        compose.mainClock.advanceTimeBy(8_000)
                    } finally {
                        compose.mainClock.autoAdvance = true
                    }
                    Thread.sleep(800)
                }
                // Mid-celebration, with the confetti still falling
                compose.mainClock.autoAdvance = false
                try {
                    compose.runOnUiThread {
                        ViewModelProvider(compose.activity)[AppViewModel::class.java].celebration.value = com.owl.tracker.ui.Celebration(
                            "7 days in a row!", "7 days in a row within your share.", "Thrifty owl", "🪙",
                            com.owl.tracker.ui.SharePicture.BadgeEarned("Thrifty owl", "🪙", "7 days in a row within your share"),
                        )
                    }
                    compose.mainClock.advanceTimeBy(600)
                    waitForTag("celebration", 20_000)
                    compose.mainClock.advanceTimeBy(500)
                    shot("97d_celebration")
                    compose.mainClock.advanceTimeBy(8_000)
                } finally {
                    compose.mainClock.autoAdvance = true
                }
                onNode(hasTestTag("celebration_share")).performClick()
                waitForTag("share_picture", 20_000)
                Thread.sleep(1200)
                shot("97e_share_badge")
                withVm { it.closeShare() }
                withVm { it.openRecap(it.period.value) }
                waitForTag("recap_intro", 20_000)
                onNode(hasTestTag("recap_share")).performClick()
                waitForTag("share_picture", 20_000)
                Thread.sleep(1200)
                shot("97f_share_month")
                withVm { it.closeShare(); it.closeRecap() }
                nav(com.owl.tracker.ui.Screen.SETTINGS)
                waitForTag("owl_reacts_choice", 20_000)
                scrollTo(hasTestTag("owl_reacts_choice"), below = 40f)
                Thread.sleep(800)
                shot("97g_settings_owl")
                nav(com.owl.tracker.ui.Screen.HOME)
            }
            section("salary") {
                // Salary day: a salary two days ago and on the same day last month, with a goal to put it in
                // (two days back keeps the day clear of the 27th–1st, where a month from the 1st already fits)
                com.owl.tracker.ui.AppViewModel.homeOffersOn = true
                runBlocking {
                    val repo = app.container.repo
                    val zone = app.container.clock.zone
                    var today = java.time.LocalDate.now()
                    withVm { today = it.today() }
                    val paid = today.minusDays(2)
                    listOf(paid, paid.minusMonths(1)).forEach { d ->
                        val at = d.atTime(10, 5).atZone(zone).toInstant().toEpochMilli()
                        repo.addManual(com.owl.tracker.sms.ImportEngine.manual(120_000_00, "ACME SOFTWARE", com.owl.tracker.core.Cat.INCOME, at, com.owl.tracker.core.Direction.CREDIT).copy(kind = com.owl.tracker.core.TxKind.SALARY))
                    }
                }
                withVm { if (it.goals.value.isEmpty()) it.saveGoal(null, "Goa trip", "🏖️", 50_000_00, null); it.loadSalaries() }
                nav(com.owl.tracker.ui.Screen.HOME)
                Thread.sleep(1500)
                withVm { it.loadSalaries() }
                waitForTag("salary_card", 20_000)
                scrollTo(hasTestTag("salary_card"), below = 60f)
                Thread.sleep(800)
                shot("98b_salary_card")
                com.owl.tracker.ui.AppViewModel.homeOffersOn = false
            }
            section("events") {
                // An event budget on now: its Home card, its page and the new-event sheet
                com.owl.tracker.ui.AppViewModel.homeOffersOn = true
                var today = java.time.LocalDate.now()
                withVm { today = it.today() }
                // Budgets → Events with none yet
                withVm { it.openEvents() }
                waitForTag("events_start_diwali", 20_000)
                Thread.sleep(800)
                shot("99a0_events_empty")
                withVm {
                    it.saveEvent(null, "diwali", "Diwali", today.minusDays(5), today.plusDays(2), 15_000_00,
                        com.owl.tracker.data.Events.template("diwali").categories.toSet() + com.owl.tracker.core.Cat.SHOPPING + com.owl.tracker.core.Cat.FOOD)
                }
                nav(com.owl.tracker.ui.Screen.HOME)
                Thread.sleep(1500)
                var id = ""
                withVm { id = it.events.value.firstOrNull()?.id ?: "" }
                waitForTag("event_card_$id", 20_000)
                scrollTo(hasTestTag("event_card_$id"), below = 60f)
                Thread.sleep(800)
                shot("99a_event_home")
                withVm { it.openEvent(id) }
                waitForTag("event_screen", 20_000)
                Thread.sleep(800)
                quiet(); shot("99b_event_screen")
                withVm { it.openEvents() }
                waitForTag("events_on_badge", 20_000)
                Thread.sleep(800)
                quiet(); shot("99b1_budgets_events")
                withVm { it.budgetsTab.value = 0 }
                withVm { it.openSheet(com.owl.tracker.ui.Sheet.EventEdit(null)) }
                waitForTag("event_template_diwali", 20_000)
                Thread.sleep(800)
                shot("99c_event_new")
                withVm { it.closeSheet(); it.deleteEvent(id) }
                // An event that ended yesterday: Home's wrap-up card
                withVm {
                    it.saveEvent(null, "diwali", "Diwali", today.minusDays(8), today.minusDays(1), 15_000_00,
                        com.owl.tracker.data.Events.template("diwali").categories.toSet() + com.owl.tracker.core.Cat.SHOPPING + com.owl.tracker.core.Cat.FOOD)
                }
                nav(com.owl.tracker.ui.Screen.HOME)
                Thread.sleep(1500)
                waitForTag("event_wrap", 20_000)
                scrollTo(hasTestTag("event_wrap"), below = 60f)
                Thread.sleep(800)
                shot("99d_event_wrap")
                withVm { v -> v.events.value.forEach { v.deleteEvent(it.id) } }
                com.owl.tracker.ui.AppViewModel.homeOffersOn = false
                nav(com.owl.tracker.ui.Screen.HOME)
            }
            section("household") {
                // The setup sheet, then a household of three: Home's card, and its own page
                Thread.sleep(5000) // let the last section's message go
                val H = com.owl.tracker.data.Households
                withVm { it.openSheet(com.owl.tracker.ui.Sheet.HouseSetup) }
                waitForTag("house_me", 20_000)
                onNode(hasTestTag("house_me")).performTextInput("Raj")
                Thread.sleep(800)
                shot("99e_house_setup")
                withVm { it.closeSheet() }
                var today = java.time.LocalDate.now()
                withVm { today = it.today() }
                val now = System.currentTimeMillis()
                val me = H.start(com.owl.tracker.i18n.tr("Our home"), "Raj", false, 60_000_00, now)
                runBlocking { app.container.repo.updateSettings { it.copy(household = H.toJson(me)) } }
                val invite = H.peek(H.invite(me)) as com.owl.tracker.data.HouseFile.Invite
                val C = com.owl.tracker.core.Cat
                fun days(vararg spend: Pair<String, Long>) = (0L until 20L).associate { d -> today.minusDays(d) to spend.associate { (c, r) -> c to r * 100 / 20 * (1 + d % 3) / 2 } }
                val priya = H.join(invite, "Priya", true)
                val amma = H.join(invite, "Amma", false)
                val pays = listOf("DMart" to 1840L, "Swiggy" to 420L, "Apollo Pharmacy" to 610L, "Big Basket" to 1290L, "Zomato" to 380L)
                    .mapIndexed { i, (m, r) -> com.owl.tracker.data.HousePayment(today.minusDays(i.toLong()), m, r * 100, if (i % 2 == 0) C.GROCERIES else C.FOOD) }
                withVm { it.openHouseBytes(H.update(priya, now - 86_400_000L, days(C.GROCERIES to 6200, C.FOOD to 3400, C.SHOPPING to 2800), emptyMap(), pays)) }
                Thread.sleep(1500)
                withVm { it.openHouseBytes(H.update(amma, now - 3 * 86_400_000L, days(C.GROCERIES to 4100, C.FOOD to 900), emptyMap(), emptyList())) }
                Thread.sleep(1500)
                nav(com.owl.tracker.ui.Screen.HOME)
                Thread.sleep(1500)
                waitForTag("house_card", 20_000)
                scrollTo(hasTestTag("house_card"), below = 60f)
                Thread.sleep(800)
                quiet(); shot("99f_house_home")
                nav(com.owl.tracker.ui.Screen.HOUSEHOLD)
                waitForTag("house_person_1", 20_000)
                withVm { it.houseAdded.value = "Priya" } // 1.9.47: the green note, as after opening her update
                onNode(hasTestTag("house_person_1")).performClick()
                Thread.sleep(800)
                quiet(); shot("99g_house_screen")
                runCatching { scrollTo(hasTestTag("house_send"), below = 200f) }
                Thread.sleep(800)
                shot("99h_house_send")
                runBlocking { app.container.repo.updateSettings { it.copy(household = "") } }
                nav(com.owl.tracker.ui.Screen.HOME)
            }
            section("settings") {
                nav(Screen.SETTINGS)
                waitForTag("theme_choice", 20_000)
                shot("75_settings")
                // The owl's nudge switches
                runCatching { scrollTo(hasTestTag("nudge_settings"), below = 40f) }
                Thread.sleep(500)
                shot("75c_settings_nudges")
                runCatching { scrollTo(hasTestTag("theme_choice"), below = 20f) }
                // Further down: the rescan, and erasing everything on this phone
                runCatching { scrollTo(hasText("Reset Owl Tracker", substring = true), below = 300f) }
                Thread.sleep(500)
                shot("75b_settings_reset")
                // 2.18: currency rates
                runCatching {
                    scrollTo(hasTestTag("settings_fx"), below = 120f); Thread.sleep(500); shot("75d_settings_currency")
                    tapTag("settings_fx"); Thread.sleep(1200); shot("75e_currency_rates")
                    withVm { it.closeSheet() }; Thread.sleep(600)
                }
                runCatching { scrollTo(hasTestTag("theme_choice"), below = 20f) }
                // The opposite of the phone's own mode, then back to following the phone
                val phoneDark = (app.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
                val flip = if (phoneDark) "theme_light" else "theme_dark"
                onNode(hasTestTag(flip)).performClick()
                Thread.sleep(1200)
                shot("76_settings_theme_flipped")
                onNode(hasTestTag("theme_system")).performClick()
                Thread.sleep(800)
            }
            // Round 27 B: budgets that are over, in one sheet
            section("over_sheet") {
                nav(Screen.HOME)
                withVm { it.openSheet(com.owl.tracker.ui.Sheet.OverBudget) }
                waitForTag("over_sheet", 20_000)
                Thread.sleep(800)
                shot("19_over_sheet")
                withVm { it.closeSheet() }
            }
            // Add expense: the When row, then the calendar for any past day
            section("add_expense_date") {
                nav(Screen.HOME)
                withVm { it.openSheet(com.owl.tracker.ui.Sheet.AddExpense) }
                waitForTag("add_pick_date", 20_000)
                Thread.sleep(800)
                shot("19b_add_expense")
                tapTag("add_pick_date")
                waitForTag("add_date_picker", 10_000)
                Thread.sleep(800)
                shot("19c_add_expense_calendar")
                runCatching { androidx.test.espresso.Espresso.pressBack() }
                withVm { it.closeSheet() }
            }
            // The subscription (₹99 a year, or ₹999 once): as a subscriber, then (forgetting it) after the trial
            section("subscription") {
                withVm { it.openUnlock() }
                waitForTag("unlock_done", 20_000)
                Thread.sleep(800)
                shot("80_subscribed")
                nav(Screen.HOME)
                app.getSharedPreferences(TrialClock.PREFS, Context.MODE_PRIVATE).edit()
                    .remove("subscription_confirmed_at").putBoolean("ever_subscribed", false).commit()
                compose.runOnUiThread { app.container.licence.setDebugTrialEnded(true) }
                Thread.sleep(800)
                shot("81_home_trial_ended")
                withVm { it.openUnlock() }
                waitForTag("unlock_ended", 20_000)
                Thread.sleep(3000)
                shot("82_subscribe")
                runCatching { scrollTo(hasTestTag("unlock_terms"), below = 200f) }
                Thread.sleep(500)
                shot("83_subscribe_terms")
                nav(Screen.HOME)
            }
            nav(Screen.HOME)
        }
        val files = out.listFiles()?.map { it.name }?.sorted().orEmpty()
        Log.i(TAG, "Saved ${files.size} screenshots in $out: $files")
        assertTrue("Only ${files.size} screenshots; failed sections: $failures", files.size >= 10)
    }

    /** Fills the SMS inbox for [smsDemo] ([prepare] does the work). The workflow then takes READ_SMS away again. */
    @Test
    fun seedInbox() {
        Log.i(TAG, "Demo inbox ready")
    }

    /**
     * The walkthrough for Google Play's SMS Permissions Declaration video: a new user goes from the
     * welcome screen through the disclosure, Android's own permission prompt and the import, then opens
     * a payment's original SMS. Saves a PNG at each step in sms-demo/, and in taps.txt where each tap
     * lands ("<shot> <x> <y>" in screen pixels), for tools/make_sms_demo_video.py.
     */
    @Test
    fun smsDemo() {
        assertTrue(
            "READ_SMS must not be granted yet, so Android's prompt shows",
            app.checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED,
        )
        with(compose) {
            waitForTag("get_started", 30_000)
            demoShot("d01_welcome", hasTestTag("get_started"))
            tapTag("get_started")

            waitForTag("allow_sms")
            demoShot("d02_disclosure", hasTestTag("allow_sms"))
            onNode(hasTestTag("allow_sms")).performClick()

            // Android's own permission prompt, tapped the way a person would
            val allow = waitForAllowButton(30_000)
            Thread.sleep(1000)
            val r = Rect().also { allow.getBoundsInScreen(it) }
            demoShot("d03_android_prompt", tap = r.centerX() to r.centerY())
            if (!allow.performAction(AccessibilityNodeInfo.ACTION_CLICK)) shell("input tap ${r.centerX()} ${r.centerY()}")

            waitForText("transactions from", timeoutMs = 90_000)
            demoShot("d04_choose_senders", hasTestTag("review_button"))
            tapTag("review_button")

            waitForTag("import_selected", 30_000)
            demoShot("d05_review", hasTestTag("import_selected"))
            tapTag("import_selected")

            waitForTag("import_continue", 90_000)
            demoShot("d06_saved", hasTestTag("import_continue"))
            tapTag("import_continue")

            val budgets = budgetsFromSpending()
            compose.waitForNode(hasTestTag("save_budgets") or hasTestTag("budget_input"), 30_000)
            if (exists(hasTestTag("save_budgets"))) {
                Thread.sleep(800)
                demoShot("d07_budget", hasTestTag("save_budgets"))
                tapTag("save_budgets")
            } else {
                typeInto("budget_input", (budgets.getValue(Schema.OVERALL) / 100).toString())
                demoShot("d07_budget", hasTestTag("save_budget"))
                tapTag("save_budget")
            }
            useBudgets(budgets)

            waitForTag("budget_hero", 30_000)
            demoShot("d08_home")

            tapTag("tab_activity")
            waitForText("Swiggy", timeoutMs = 20_000)
            demoShot("d09_activity", hasText("Swiggy"))
            tapText("Swiggy")
            Thread.sleep(1200)

            val viewSms = hasText("View original SMS", substring = true)
            demoShot("d10_payment", viewSms)
            onAllNodes(viewSms)[0].performClick()
            Thread.sleep(900)
            runCatching { onNode(hasTestTag("delete_txn")).performScrollTo() }
            demoShot("d11_original_sms")
            withVm { it.closeSheet() }
            Thread.sleep(600)

            nav(Screen.TOOLS)
            demoShot("d12_no_internet")
        }
    }

    /** Slow walk through the app for the promo video; the workflow records the screen meanwhile. */
    @Test
    fun tour() {
        with(compose) {
            waitForTag("budget_hero", 30_000)
            Thread.sleep(3500)
            swipeList(up = true); Thread.sleep(1800)
            swipeList(up = false); Thread.sleep(1200)

            tapTag("tab_budgets"); Thread.sleep(2800)

            tapTag("tab_activity"); Thread.sleep(1800)
            swipeList(up = true); Thread.sleep(1600)

            tapTag("tab_more"); Thread.sleep(1500)
            tapTag("open_tools"); Thread.sleep(800)
            tapText("Reports")
            waitForTag("report_summary", 20_000)
            runCatching { tapTag("range_6") }
            Thread.sleep(2600)
            swipeList(up = true); Thread.sleep(1800)
            runCatching { tapTag("cat_${Cat.SHOPPING}") }; Thread.sleep(2400)
            runCatching { tapTag("filter_category") }; Thread.sleep(1200)
            swipeList(up = true); Thread.sleep(1800)
            swipeList(up = true); Thread.sleep(2200)

            nav(Screen.TOOLS); Thread.sleep(900)
            tapText("Backup & restore"); Thread.sleep(2800)
            nav(Screen.HOME); Thread.sleep(3000)
        }
    }

    // ---- set-up ----

    /** For [smsDemo]: the app as [seedInbox] left it (not set up yet, demo inbox filled), unlocked, screenshots allowed. */
    private fun prepareSmsDemo() {
        val ctx = app
        ctx.getSharedPreferences(TrialClock.PREFS, Context.MODE_PRIVATE).edit().putLong("subscription_confirmed_at", System.currentTimeMillis()).putBoolean("ever_subscribed", true).commit()
        shell("settings put global sysui_demo_allowed 1")
        shell("am broadcast -a com.android.systemui.demo -e command enter")
        shell("am broadcast -a com.android.systemui.demo -e command clock -e hhmm 1030")
        shell("am broadcast -a com.android.systemui.demo -e command battery -e level 92 -e plugged false")
        shell("am broadcast -a com.android.systemui.demo -e command network -e wifi hide -e mobile show -e datatype none -e level 4")
        shell("am broadcast -a com.android.systemui.demo -e command notifications -e visible false")
        runBlocking { ctx.container.repo.updateSettings { it.copy(screenPrivacy = false) } }
        demoOut.listFiles()?.forEach { it.delete() }
    }

    private fun freshAppWithDemoInbox() {
        val ctx = app
        // Unlocked, so no trial banner on the screenshots. Written before the app's container (and its
        // licence) is first built. Never set outside this emulator-only test.
        ctx.getSharedPreferences(TrialClock.PREFS, Context.MODE_PRIVATE).edit().putLong("subscription_confirmed_at", System.currentTimeMillis()).putBoolean("ever_subscribed", true).commit()
        shell("settings put global sysui_demo_allowed 1")
        shell("am broadcast -a com.android.systemui.demo -e command enter")
        shell("am broadcast -a com.android.systemui.demo -e command clock -e hhmm 1030")
        shell("am broadcast -a com.android.systemui.demo -e command battery -e level 92 -e plugged false")
        shell("am broadcast -a com.android.systemui.demo -e command network -e wifi hide -e mobile show -e datatype none -e level 4")
        shell("am broadcast -a com.android.systemui.demo -e command notifications -e visible false")

        runBlocking { ctx.container.eraseEverything() }
        // FLAG_SECURE (the default) makes screenshots black.
        runBlocking { ctx.container.repo.updateSettings { it.copy(screenPrivacy = false) } }

        instrumentation.uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.READ_SMS)
        // Lets this app write to the SMS provider, as the default SMS app could. Emulator only.
        shell("appops set ${ctx.packageName} WRITE_SMS allow")
        val sms = Uri.parse("content://sms")
        val removed = runCatching { ctx.contentResolver.delete(sms, null, null) }.getOrDefault(-1)
        val messages = DemoInbox.messages(System.currentTimeMillis())
        var inserted = 0
        for (m in messages) {
            val v = ContentValues().apply {
                put("address", m.address); put("body", m.body); put("date", m.timestamp)
                put("date_sent", m.timestamp); put("read", 1); put("seen", 1); put("type", 1)
            }
            if (runCatching { ctx.contentResolver.insert(Uri.parse("content://sms/inbox"), v) }.getOrNull() != null) inserted++
        }
        val inInbox = runBlocking { AndroidSmsSource(ctx).read(0).size }
        Log.i(TAG, "Inbox: removed $removed, inserted $inserted of ${messages.size}, now holds $inInbox")
        assertTrue("The SMS provider ignored the demo messages ($inInbox in the inbox)", inInbox >= messages.size * 9 / 10)
        out.listFiles()?.forEach { it.delete() }
    }

    /**
     * Budgets that tell the same story whatever day the emulator thinks it is: overall on track,
     * Shopping over (festive season), Food close to its limit, the rest comfortable.
     */
    private fun budgetsFromSpending(): Map<String, Long> = runBlocking {
        val repo = app.container.repo
        val zone = java.time.ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val start = today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val cats = repo.categories().associateBy { it.id }
        // By group, as budgets are
        val tree = com.owl.tracker.data.CategoryTree(cats.values.toList())
        val spent = repo.transactions(start, System.currentTimeMillis())
            .filter { it.isSpending(cats[it.categoryId]) }
            .groupBy { tree.top(it.categoryId) }.mapValues { (_, l) -> l.sumOf { it.amountPaise } / 100.0 }
        val total = spent.values.sum()
        val elapsed = today.dayOfMonth.toDouble() / YearMonth.from(today).lengthOfMonth()
        fun up(x: Double, step: Int) = (ceil(x / step) * step).toLong().coerceAtLeast(step.toLong()) * 100
        fun down(x: Double, step: Int) = (floor(x / step) * step).toLong().coerceAtLeast(step.toLong()) * 100
        val b = linkedMapOf(Schema.OVERALL to up(total / elapsed * 1.12, 5000))
        spent[Cat.SHOPPING]?.let { b[Cat.SHOPPING] = down(it * 0.8, 500) }
        spent[Cat.FOOD]?.let { b[Cat.FOOD] = up(it / 0.82, 500) }
        spent[Cat.TRANSPORT]?.let { b[Cat.TRANSPORT] = up(it / 0.5, 500) }
        // 2.3: a monthly invest goal, so Home's invest ring has something to fill
        b[Schema.INVEST_GOAL] = 15_000_00L
        Log.i(TAG, "Month so far ${spent.mapValues { it.value.toLong() }}; budgets ${b.mapValues { it.value / 100 }}")
        b
    }

    // ---- helpers ----

    /** One group of screenshots. A failure is logged and the next group still runs. */
    private fun section(name: String, block: () -> Unit) {
        runCatching(block).onFailure { Log.e(TAG, "Section $name failed", it); failures += name }
    }

    private val failures = ArrayList<String>()

    private fun withVm(action: (AppViewModel) -> Unit) {
        compose.runOnUiThread { action(ViewModelProvider(compose.activity)[AppViewModel::class.java]) }
        compose.waitForIdle()
        Thread.sleep(500)
    }

    /** Straight to a screen, closing any sheet, the way the app's own navigation does. */
    private fun nav(s: Screen) = withVm { it.closeSheet(); it.dismissConfirm(); if (s == Screen.BUDGETS) it.budgetsTab.value = 0; if (s == Screen.MORE) it.billsTab.value = 0; it.go(s) }

    /** The capture's budgets, whatever the setup saved: the same story on every run. */
    private fun useBudgets(b: Map<String, Long>) = runBlocking {
        val repo = app.container.repo
        repo.observeBudgets().first().keys.filter { it !in b }.forEach { repo.setBudget(it, null) }
        b.forEach { (k, v) -> repo.setBudget(k, v) }
    }

    /** Waits (up to 40 s) until no note is showing at the bottom: queued notes show 4 s each. */
    private fun quiet() {
        runCatching { compose.waitUntil(40_000) { compose.onAllNodes(hasTestTag("snackbar")).fetchSemanticsNodes().none { it.children.isNotEmpty() } } }
        Thread.sleep(500)
    }

    private fun exists(m: SemanticsMatcher) = compose.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun shot(name: String, dir: File = out) {
        compose.waitForIdle()
        Thread.sleep(900)
        val bmp: Bitmap = instrumentation.uiAutomation.takeScreenshot() ?: error("No screenshot for $name")
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        Log.i(TAG, "Saved $name (${bmp.width}x${bmp.height})")
    }

    private val demoOut: File by lazy { File(app.getExternalFilesDir(null), "sms-demo").apply { mkdirs() } }

    /** A [smsDemo] screenshot, noting where the next tap lands: on [tapOn]'s centre, or at [tap]. */
    private fun demoShot(name: String, tapOn: SemanticsMatcher? = null, tap: Pair<Int, Int>? = null) {
        if (tapOn != null) runCatching { compose.onAllNodes(tapOn)[0].performScrollTo() }
        shot(name, demoOut)
        val at = tap ?: tapOn?.let { m ->
            runCatching {
                val n = compose.onAllNodes(m)[0].fetchSemanticsNode()
                val p = n.positionOnScreen
                (p.x + n.size.width / 2f).toInt() to (p.y + n.size.height / 2f).toInt()
            }.onFailure { Log.w(TAG, "No tap spot for $name", it) }.getOrNull()
        }
        if (at != null) File(demoOut, "taps.txt").appendText("$name ${at.first} ${at.second}\n")
    }

    /** The Allow button of Android's permission prompt, found through accessibility. */
    private fun waitForAllowButton(timeoutMs: Long): AccessibilityNodeInfo {
        val ua = instrumentation.uiAutomation
        ua.serviceInfo?.let { info ->
            info.flags = info.flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            ua.serviceInfo = info
        }
        val ids = listOf("com.android.permissioncontroller", "com.google.android.permissioncontroller", "com.android.packageinstaller")
            .map { "$it:id/permission_allow_button" }
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val roots = runCatching { ua.windows.mapNotNull { it.root } }.getOrDefault(emptyList()) + listOfNotNull(ua.rootInActiveWindow)
            for (root in roots) {
                for (id in ids) root.findAccessibilityNodeInfosByViewId(id).firstOrNull()?.let { return it }
                root.findAccessibilityNodeInfosByText("Allow")
                    .firstOrNull { it.isClickable && it.text?.toString().equals("Allow", ignoreCase = true) }
                    ?.let { return it }
            }
            Thread.sleep(300)
        }
        error("Android's permission prompt didn't appear")
    }

    /** Scrolls the screen's main list until the node matching [m] sits near the top. */
    /** Scrolls the longest list so the node sits [below] dp under the list's top edge. */
    /** Scrolls the page so [m] sits [below] dp from the top; with [both], back up too when it's lower than that. */
    private fun scrollTo(m: SemanticsMatcher, below: Float = 12f, both: Boolean = false) {
        compose.waitForNode(m, 15_000)
        runCatching { compose.onAllNodes(m)[0].performScrollTo() }
        compose.waitForIdle()
        runCatching {
            val target = compose.onAllNodes(m)[0].fetchSemanticsNode().boundsInRoot
            val lists = compose.onAllNodes(hasScrollAction())
            val nodes = lists.fetchSemanticsNodes()
            val i = nodes.indices.maxBy { nodes[it].boundsInRoot.height }
            val dy = target.top - nodes[i].boundsInRoot.top - below * compose.density.density
            if (dy > 1f || (both && dy < -1f)) lists[i].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dy) }
        }
        compose.waitForIdle()
    }

    private fun swipeList(up: Boolean) {
        val lists = compose.onAllNodes(hasScrollToNodeAction())
        val list = if (runCatching { lists.fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)) lists[0]
        else compose.onAllNodes(hasScrollAction())[0]
        runCatching {
            list.performTouchInput { if (up) swipeUp(startY = bottom * 0.8f, endY = bottom * 0.35f, durationMillis = 700) else swipeDown(startY = bottom * 0.3f, endY = bottom * 0.85f, durationMillis = 700) }
        }
        compose.waitForIdle()
    }

    private fun shell(cmd: String): String {
        val pfd: ParcelFileDescriptor = instrumentation.uiAutomation.executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().decodeToString() }.also {
            Log.i(TAG, "$ $cmd -> ${it.trim().take(200)}")
        }
    }

    private fun isEmulator(): Boolean =
        Build.FINGERPRINT.contains("generic") || Build.FINGERPRINT.contains("emulator") ||
            Build.MODEL.contains("sdk_gphone") || Build.MODEL.contains("Emulator") || Build.PRODUCT.contains("sdk")

    companion object {
        private const val TAG = "OwlStoreShots"
    }
}

private fun hasTestTagStartingWith(prefix: String) = SemanticsMatcher("TestTag starts with $prefix") {
    it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.startsWith(prefix) == true
}

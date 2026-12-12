package com.owl.tracker.update

import com.owl.tracker.i18n.tr
import android.app.Activity
import android.content.SharedPreferences
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What Home shows about a new version. */
sealed interface UpdateUi {
    data object None : UpdateUi

    /** A new version is on Google Play. [bytes] is its download size, 0 when Play didn't say. */
    data class Ready(val versionCode: Int, val bytes: Long) : UpdateUi

    data class Downloading(val percent: Int) : UpdateUi

    /** Downloaded; a restart installs it. */
    data object Downloaded : UpdateUi

    /** Restart was tapped: Google Play is installing (the app closes and reopens). */
    data object Installing : UpdateUi

    /**
     * Google Play couldn't finish the install from inside the app (it failed, or nothing happened): the update is
     * finished from Owl Tracker's page in the Play Store instead.
     */
    data object FinishInPlay : UpdateUi
}

/** What to do with Google Play's answer. Pure, so it can be tested without Play. */
object UpdatePolicy {
    /** Releases sent with this priority or more (`inAppUpdatePriority`, 0–5) get Google Play's full-screen update. */
    const val URGENT = 4

    enum class Action { NOTHING, CARD, FULL_SCREEN, DOWNLOADING, DOWNLOADED }

    fun decide(
        availability: Int,
        installStatus: Int,
        priority: Int,
        flexibleAllowed: Boolean,
        immediateAllowed: Boolean,
        versionCode: Int,
        putOffFor: Int,
    ): Action = when {
        installStatus == InstallStatus.DOWNLOADED -> Action.DOWNLOADED
        installStatus == InstallStatus.DOWNLOADING || installStatus == InstallStatus.PENDING -> Action.DOWNLOADING
        // An urgent update the person left halfway (the app was closed during it): carry on with it
        availability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS -> Action.FULL_SCREEN
        availability != UpdateAvailability.UPDATE_AVAILABLE -> Action.NOTHING
        priority >= URGENT && immediateAllowed -> Action.FULL_SCREEN
        // An urgent one shows the card even after "Later"; a normal one waits for the next version
        flexibleAllowed && (priority >= URGENT || versionCode != putOffFor) -> Action.CARD
        else -> Action.NOTHING
    }

    fun percent(done: Long, total: Long): Int = if (total <= 0) 0 else ((done * 100) / total).toInt().coerceIn(0, 100)
}

/**
 * New versions from Google Play, and What's new after one is installed.
 *
 * Talks to the Play Store app on the phone (like the payments); Owl Tracker itself still has no internet
 * access. [manager] is null where there is no Play (tests, or a copy not installed from Play): then nothing
 * is ever offered. Remembers in [prefs] (not the encrypted database, and not in backups): the version the
 * person put off with Later, and the last version whose What's new was seen.
 */
class AppUpdates(private val manager: AppUpdateManager?, private val prefs: SharedPreferences) {

    private val _state = MutableStateFlow<UpdateUi>(UpdateUi.None)
    val state: StateFlow<UpdateUi> = _state.asStateFlow()

    /** The version name whose What's new is on Home, or null. */
    private val _whatsNew = MutableStateFlow<String?>(null)
    val whatsNew: StateFlow<String?> = _whatsNew.asStateFlow()

    private var info: AppUpdateInfo? = null
    private var launcher: ActivityResultLauncher<IntentSenderRequest>? = null

    private val listener = InstallStateUpdatedListener { s ->
        val st = s.installStatus()
        if (_state.value == UpdateUi.Installing && (st == InstallStatus.FAILED || st == InstallStatus.CANCELED)) {
            finishInPlay(tr("install {0}", s.installErrorCode()))
            return@InstallStateUpdatedListener
        }
        _state.value = when (st) {
            InstallStatus.PENDING, InstallStatus.DOWNLOADING ->
                UpdateUi.Downloading(UpdatePolicy.percent(s.bytesDownloaded(), s.totalBytesToDownload()))
            InstallStatus.DOWNLOADED -> UpdateUi.Downloaded
            InstallStatus.INSTALLING -> UpdateUi.Installing
            InstallStatus.INSTALLED -> UpdateUi.None
            // Failed or cancelled: offer it again
            else -> (info?.let { UpdateUi.Ready(it.availableVersionCode(), it.totalBytesToDownload()) }) ?: UpdateUi.None
        }
    }

    /** Opens Owl Tracker's page in the Play Store (set by the activity). */
    private var openStore: (() -> Unit)? = null

    /** From the activity's onCreate: [launcher] opens Google Play's update screens, [openStore] the Play Store page. */
    fun attach(launcher: ActivityResultLauncher<IntentSenderRequest>, openStore: () -> Unit = {}) {
        this.launcher = launcher
        this.openStore = openStore
        runCatching { manager?.registerListener(listener) }
    }

    fun detach() {
        runCatching { manager?.unregisterListener(listener) }
        launcher = null
        openStore = null
    }

    /** Asks Google Play whether there's a newer version. Each time the app comes to the front. */
    fun check() {
        val m = manager ?: return
        runCatching { m.appUpdateInfo.addOnSuccessListener { apply(it) } }
    }

    private fun apply(i: AppUpdateInfo) {
        info = i
        val action = UpdatePolicy.decide(
            availability = i.updateAvailability(),
            installStatus = i.installStatus(),
            priority = i.updatePriority(),
            flexibleAllowed = i.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE),
            immediateAllowed = i.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE),
            versionCode = i.availableVersionCode(),
            putOffFor = prefs.getInt(PUT_OFF, -1),
        )
        // A restart that didn't take for this version: don't offer the in-app steps again, finish in the Play Store
        val failedHere = prefs.getInt(RESTART_FAILED, -1) == i.availableVersionCode()
        _state.value = when (action) {
            UpdatePolicy.Action.DOWNLOADED, UpdatePolicy.Action.CARD -> if (failedHere) UpdateUi.FinishInPlay
                else if (action == UpdatePolicy.Action.DOWNLOADED) UpdateUi.Downloaded
                else UpdateUi.Ready(i.availableVersionCode(), i.totalBytesToDownload())
            UpdatePolicy.Action.DOWNLOADING -> UpdateUi.Downloading(UpdatePolicy.percent(i.bytesDownloaded(), i.totalBytesToDownload()))
            UpdatePolicy.Action.FULL_SCREEN -> { start(AppUpdateType.IMMEDIATE); UpdateUi.None }
            UpdatePolicy.Action.NOTHING -> UpdateUi.None
        }
    }

    /** Update on the card: Google Play asks once, then downloads while the app stays in use. */
    fun update() = start(AppUpdateType.FLEXIBLE)

    private fun start(type: Int) {
        val i = info ?: run { lastStart = tr("no update info"); return }
        val l = launcher ?: run { lastStart = tr("no screen to start from"); return }
        lastStart = runCatching { manager?.startUpdateFlowForResult(i, l, AppUpdateOptions.defaultOptions(type)) }
            .fold({ tr("type {0} started: {1}", type, it) }, { tr("type {0} failed: {1}", type, it) })
        android.util.Log.i("OwlUpdate", lastStart.orEmpty())
    }

    /** What Google Play said to the last request to open its update screen (for tests and the log). */
    @Volatile internal var lastStart: String? = null
        private set

    /** The answer from Google Play's screen. Said no: the card stays (an urgent update asks again next time). */
    fun onResult(resultCode: Int) {
        if (resultCode != Activity.RESULT_OK) check()
    }

    /** Later on the card: hidden until the next version. */
    fun later() {
        (_state.value as? UpdateUi.Ready)?.let { prefs.edit().putInt(PUT_OFF, it.versionCode).apply() }
        _state.value = UpdateUi.None
    }

    /**
     * Restart to finish: Google Play installs the download and opens the app again. If Play says no, or nothing has
     * happened after [RESTART_WAIT_MS] (the app is still here), the update is finished in the Play Store instead,
     * so the card never just sits there. (22 Nov 2026: a download from an older closed-testing build did nothing.)
     */
    fun restart() {
        val m = manager ?: return
        _state.value = UpdateUi.Installing
        val task = runCatching { m.completeUpdate() }.getOrElse { finishInPlay(tr("completeUpdate threw: {0}", it)); return }
        task.addOnFailureListener { finishInPlay(tr("completeUpdate failed: {0}", it)) }
        main.postDelayed({ if (_state.value == UpdateUi.Installing) finishInPlay(tr("nothing happened")) }, RESTART_WAIT_MS)
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private fun finishInPlay(why: String) {
        android.util.Log.w("OwlUpdate", tr("Restart didn't finish the update ({0}); finishing in the Play Store", why))
        info?.let { prefs.edit().putInt(RESTART_FAILED, it.availableVersionCode()).apply() }
        _state.value = UpdateUi.FinishInPlay
        runCatching { openStore?.invoke() }
    }

    /** Open Google Play on the Finish in Google Play card. */
    fun openPlay() {
        runCatching { openStore?.invoke() }
    }

    /**
     * At start-up: shows What's new once for this version if it has notes and the person came from an
     * earlier one. A fresh install starts with nothing to catch up on.
     */
    fun startUp(versionCode: Int, versionName: String, updatedFromEarlier: Boolean) {
        val seen = prefs.getInt(SEEN, -1)
        val newHere = if (seen < 0) updatedFromEarlier else seen < versionCode
        if (newHere && WhatsNew.notes(versionName).isNotEmpty()) _whatsNew.value = versionName
        else markSeen(versionCode)
        this.versionCode = versionCode
    }

    private var versionCode = 0

    fun closeWhatsNew() {
        _whatsNew.value = null
        markSeen(versionCode)
    }

    private fun markSeen(code: Int) {
        if (prefs.getInt(SEEN, -1) != code) prefs.edit().putInt(SEEN, code).apply()
    }

    companion object {
        const val PREFS = "updates"
        private const val PUT_OFF = "put_off_version"
        private const val RESTART_FAILED = "restart_failed_version"
        const val RESTART_WAIT_MS = 8_000L
        private const val SEEN = "whats_new_seen"
    }
}

/** A few lines on what changed, shown once on Home after updating. Add an entry for each release worth telling. */
object WhatsNew {
    data class Item(val title: String, val line: String)

    private val NOTES: Map<String, List<Item>> = mapOf(
        "2.19" to listOf(
            Item(tr("Subscriptions in dollars"), tr("A subscription billed in USD or another currency, like Claude, can now be added in that currency: tap ₹ beside the amount to pick it. Its ₹ amount follows your rate in Settings → Currency rates, and its payments are matched by the dollar amount.")),
        ),
        "2.18" to listOf(
            Item(tr("Where it went, as jars and cards"), tr("Each category is now a jar that fills as you spend, with a dotted line for how far through the month you are and an arrow for its trend. The owl sits on the jar you pick, tells you what's happening, and hops across when you pick another. Below, swipe through a card a category: its last 6 months, how the month built up against its budget, and its biggest payees. Tap a card to open the category.")),
            Item(tr("Jars for a week or a day too"), tr("Pick Week, or a day on the calendar, and the same jars show that week or day. Each fills against its share of the month's budget, and rent, EMIs and other monthly bills against their whole month. A week's card shows its 7 days; a day's card shows its payments.")),
            Item(tr("Payments in dollars and other currencies"), tr("A card payment in USD, EUR, AED or another currency is now read and added at a rate built into the app. The owl asks once what your bank charged: type the ₹ amount or the rate, or say it looks right. Change the rates in Settings → Currency rates.")),
            Item(tr("AI tools in Subscriptions"), tr("ChatGPT, Claude, Gemini, Perplexity, Sarvam Indus, Copilot, Grok and more are now one tap away, and recognised in your payments. Free for now with a phone plan or an offer? Add the date, and the owl reminds you a week before it ends.")),
        ),
        "2.17" to listOf(
            Item(tr("Easier to read in dark mode"), tr("The owl's morning question now has buttons you can read in dark mode. The privacy policy also explains payment app notifications and household updates in full.")),
        ),
        "2.16" to listOf(
            Item(tr("Shared bills: your own amount"), tr("Besides ₹1,000, ₹1,500, ₹2,000 and ₹3,000, you can now type any amount from which the owl asks if a bill was split. Settings → Owl nudges → Shared bills → Your own.")),
        ),
        "2.15" to listOf(
            Item(tr("Payment notifications, read right"), tr("A notification that lists several payments is now read one line at a time, and \"sent ₹2 to you\" is money in, not out. Only payments of ₹500 or less come from notifications; bigger ones come from your bank's SMS. If an SMS and a notification for the same amount arrive within 2 minutes, they're one payment; a few minutes apart, the later one says Possible double so you can merge them. You can turn notification reading off in Settings → Payment app notifications, and the owl will ask each evening about small payments instead.")),
        ),
        "2.14" to listOf(
            Item(tr("Small payments, without an SMS"), tr("From 1 January, many banks stop sending an SMS for payments of ₹500 or less. Owl Tracker can now read the payment notifications from your UPI and bank apps instead, on your phone only; turn it on in Settings → Payment app notifications. If your bank balance falls by more than the payments seen, the owl tells you how much went without a message, so your month still adds up.")),
        ),
        "2.13" to listOf(
            Item(tr("Owl's notes fit"), tr("The owl's notes on Home are now as tall as the note you're on, so the calendar sits right under a short note. What's changing shows its biggest move in full and the rest one line each; tap one to open it. The household note says when the others last sent an update, with Send my update right there.")),
        ),
        "2.12" to listOf(
            Item(tr("Your bills, paid or not"), tr("When a bill you added is paid, the owl ticks it off quietly, and Bills shows the day it was paid. If a payment is the right amount near a bill's date but the payee doesn't say (a UPI ID or a bank code), the owl asks if it was that bill; say yes once and it knows next time. A few days after a bill's date with nothing seen, it asks if you paid another way. Settings → Owl nudges → Your bills, paid or not turns it off.")),
        ),
        "2.11" to listOf(
            Item(tr("Shared bills: only your share counts"), tr("After a bigger bill at a restaurant or a food app, the owl asks if it was shared. Split it, and only your share counts; the rest waits in To get back. When a friend pays you back, the owl asks if it's for that bill, and Home shows what's still owed. Settings → Owl nudges → Shared bills sets the amount, or turns it off.")),
            Item(tr("Toll trips counted once, for every bank"), tr("Toll messages like HDFC's \"Toll Paid! … Wallet Bal\" are now seen as paid from your FASTag balance: they show as trips under Tolls & FASTag, named after the plaza, and only your recharges count as spending. Ones already counted are fixed once.")),
        ),
        "2.10" to listOf(
            Item(tr("Tolls & FASTag"), tr("FASTag recharges, toll plazas and the NHAI annual pass now have their own category in Getting around. A toll paid from your FASTag balance shows as a trip but isn't counted again: the recharge from your bank already was.")),
        ),
        "2.9" to listOf(
            Item(tr("No payment left unsorted"), tr("If you open the app before the owl's notification comes, a payment it couldn't sort now waits in the owl's notes on Home, with two likely categories to pick from. To see the notification itself, use Settings → Owl nudges → Show me an example.")),
        ),
        "2.8" to listOf(
            Item(tr("A warmer welcome from the owl"), tr("New here? The owl now greets you at a doorway lit with diyas and explains each permission in plain words: what it reads, what it never opens, and why Android's SMS prompt says \"send\". A rangoli fills in as you set up, and you finish at your own tijori.")),
        ),
        "2.7" to listOf(
            Item(tr("One owl, on its branch"), tr("Home has one owl now, sitting on a branch above your budget card. Its face shows how the month is going, and it stays quiet unless you ask: tap the … to hear its one thing, or tap the owl to ask how you're doing, what you can spend today, where most went, or what's due soon. Tap the month at the top to jump to another one.")),
            Item(tr("A morning check-in, if you'd like one"), tr("Turn it on in Settings → Owl nudges: once a day the owl asks how you feel about money and answers with one easy step. Skip it any time.")),
        ),
        "2.6" to listOf(
            Item(tr("Owl's notes swipe again"), tr("Swiping through Owl's notes on Home no longer jumps back to the first note.")),
        ),
        "2.5" to listOf(
            Item(tr("The owl comes to Home"), tr("The owl now walks onto your budget card and stands over a ring, in the same mood as on the widget. Tap it to hear about the other ring. You can set your invest goal right from Home, and money put into goals is now teal, so purple only ever means investing. Widget lines no longer get cut off in longer languages.")),
            Item(tr("Sort a new payment right away"), tr("When a payment comes in that the owl can't put in a category, you get a notification within a minute or so, with likely categories as buttons and More… for the rest.")),
        ),
        "2.4" to listOf(
            Item(tr("The owl on your widgets shows how it feels"), tr("Instead of rain and storms, the owl now acts out how your month is going: proud, happy, calm, anxious, worried, sad or angry. The sky follows the clock too, from morning to a starry night.")),
        ),
        "2.3" to listOf(
            Item(tr("Investing, kept apart from spending"), tr("Home now has two rings: Spent, against your budget, and Invested, filling up towards a monthly invest goal you set in Budgets. Investments no longer count as spending. The invested amount stays hidden; tap the eye to see it for a few seconds. The month widget shows the invest ring inside the spending one, around the owl.")),
        ),
        "2.2" to listOf(
            Item(tr("Spent first, and a shorter card"), tr("The budget card now shows what you've spent as the big number, with what's left and the amount a day on one line. A category over its budget shows as one red label (with +2 or +3 when there are more), and the Over budget and Could save boxes are gone.")),
        ),
        "2.1" to listOf(
            Item(tr("A calmer budget card"), tr("The budget card now leads with what's left, says the amount a day once, and shows how the month is going and what's set aside for goals as two small labels. Your streak and what you've invested sit at the bottom of the calendar, and each opens its own page.")),
        ),
        // 2.0 (4 Dec): the tidy Home and goals that keep you on track, the same build as 1.9.55, named as a major release
        "2.0" to listOf(
            Item(tr("A tidier Home, and goals that keep you on track"), tr("Home now has one card of owl's notes you swipe through, the calendar folds the weeks to come, and the streak and good money moves sit side by side. Bills and goals live in their own tabs. Each goal shows this month's share and whether it's on track; what you put in comes off this month's budget, and the owl reminds you after salary day and on the 20th if a goal is behind.")),
        ),
        "1.9.55" to listOf(
            Item(tr("A tidier Home, and goals that keep you on track"), tr("Home now has one card of owl's notes you swipe through, the calendar folds the weeks to come, and the streak and good money moves sit side by side. Bills and goals live in their own tabs. Each goal shows this month's share and whether it's on track; what you put in comes off this month's budget, and the owl reminds you after salary day and on the 20th if a goal is behind.")),
        ),
        "1.9.53" to listOf(
            Item(tr("The owl comes alive on your home screen"), tr("The month widget now has four cards: the month, today, coming up and good money moves. Tap the arrow for the next one, and choose which cards to show when you add it. The owl blinks, dozes through the day, wakes in the evening, and hops when you add an expense; on a rainy month the rain really falls.")),
        ),
        "1.9.52" to listOf(
            Item(tr("A money garden for your investments"), tr("Investments no longer get rain or lightning on their calendar. Each day you invested grows a plant, bigger for more money, and the owl waters them as it walks. The ring now says how much went in, not a share of spending.")),
        ),
        "1.9.51" to listOf(
            Item(tr("The owl on your home screen"), tr("Both widgets are new: the month's weather with the owl in your budget ring, and the owl's note for today. Amounts are hidden by default; tap the eye to peek for a few seconds, or choose to show them when you add a widget.")),
        ),
        "1.9.50" to listOf(
            Item(tr("The owl's own little pictures"), tr("Streaks and Good money moves now use pictures from the owl's world: a feather on fire, a nest of golden eggs, a quiet night. They look the same on every phone, and the owl is always the owl.")),
        ),
        "1.9.49" to listOf(
            Item(tr("The owl starts from day 1"), tr("Open a category again the same day and the owl flies from day 1 straight to today. The full walk plays the first time each day, or whenever you tap the owl.")),
        ),
        "1.9.48" to listOf(
            Item(tr("Investing is a good money move"), tr("Investments no longer break your streak, a no-spend day or a day's share: they show in purple on the calendar but aren't spending. A new Good money moves card on Home cheers what went well this month, and Streaks has an investing streak.")),
        ),
        "1.9.47" to listOf(
            Item(tr("Household updates, phone to phone"), tr("In a shared household, send your update with Quick Share or Bluetooth straight from Owl Tracker, with no internet. Each person's last update shows at a glance, and on Sunday evening the owl reminds you if you haven't sent yours.")),
        ),
        "1.9.46" to listOf(
            Item(tr("The owl flies to the day you tap"), tr("Tap a day on a category's calendar and the owl flies straight there. Tap blank space to go back to the whole month, or tap the owl to watch the month again.")),
        ),
        "1.9.45" to listOf(
            Item(tr("The owl's walk, day by day"), tr("On a category's calendar the owl now lands only on the days you spent, says each day's amount, and stops a little longer on the bigger ones. A busy month takes about 20 seconds.")),
        ),
        "1.9.43" to listOf(
            Item(tr("Tap a day for its payments"), tr("Open a category on Home and tap any day with a mark on its calendar: the owl hops there and that day's payments show right under the calendar. Tap the cross to see the whole month again.")),
        ),
        "1.9.42" to listOf(
            Item(tr("Your AutoPays, from your bank messages"), tr("When your bank sets up an AutoPay or a standing instruction, says one will be debited, or cancels one, the owl brings it up in Bills: add it as a bill or subscription in one tap. Your AutoPays lists them all, with the most each can take.")),
            Item(tr("Investments sorted properly"), tr("Money to Groww, Zerodha, Upstox, Angel One and other brokers, mutual funds and clearing houses (like ICCL and BSE) now goes to Investments, including past payments that were in Others.")),
        ),
        "1.9.41" to listOf(
            Item(tr("Bills & subscriptions, a tab of their own"), tr("The More tab is now Bills: what's still to go out this month, your subscriptions and your bills. Settings, Reports, Backup and the rest are behind the gear at the top.")),
            Item(tr("Add any subscription"), tr("Add the ones your messages can't show: yearly plans, ones on someone else's card, free trials, and ones inside your phone plan (listed, not counted twice). The owl reminds you before each renews.")),
            Item(tr("Yearly plans, in their own month"), tr("A yearly plan counts in full in the month it renews. Ten days before, the owl says how much tighter that month will be, and Home sets it aside from what's left.")),
        ),
        "1.9.40" to listOf(
            Item(tr("Cleaner category icons"), tr("Every category now has a simple white icon on a circle in its own colour, in place of the emoji-like pictures.")),
            Item(tr("Gold coin stacks"), tr("Where it went now stacks gold coins, rose gold past the budget, with the amount over in red under each stack. The owl speaks in one line above the stacks.")),
            Item(tr("Your month, under the weather"), tr("Open a category on Home and its month shows as a calendar under the weather: sun when spending is down, clouds when steady, rain when rising, a storm when over. The owl hops day by day to today, and lightning strikes on a big-spend day.")),
        ),
        "1.9.39" to listOf(
            Item(tr("Goals in Budgets"), tr("Goals moved from More to Budgets, next to Events: a shelf of jars, each with + Put in, and the owl cheering the one closest to done.")),
        ),
        "1.9.38" to listOf(
            Item(tr("Coin stacks with the owl"), tr("Where it went on Home is now a row of coin stacks, one per category, with a dashed line at its budget. Coins past the line turn red, and the owl hops from stack to stack to tell you how each is doing.")),
            Item(tr("Event budgets in Budgets"), tr("Event budgets moved from More to Budgets: switch between Monthly and Events at the top.")),
        ),
        "1.9.37" to listOf(
            Item(tr("Shared household"), tr("See what your home spends together, with up to four people on their own phones. You swap a small locked file on WhatsApp or Quick Share: no account, no internet. Find it in More → Shared household.")),
        ),
        "1.9.36" to listOf(
            Item(tr("Event budgets"), tr("Give Diwali, a wedding or a trip its own budget and dates. Payments in its categories count toward it as well as your month, and you can move any payment in or out. Find it in More → Event budgets.")),
        ),
        "1.9.35" to listOf(
            Item(tr("Five more languages"), tr("Owl Tracker now speaks मराठी, বাংলা, தமிழ், తెలుగు and ಕನ್ನಡ too. Pick one on the first screen or in Settings → Appearance → Language.")),
        ),
        "1.9.34" to listOf(
            Item(tr("Salary day"), tr("When your salary comes in, the owl offers to put a tenth of it into a goal before the month takes it. If it comes on the same day each month, it offers to start your budget months then too.")),
        ),
        "1.9.33" to listOf(
            Item(tr("Owl Tracker in Hindi"), tr("Pick हिंदी on the first screen or in Settings → Appearance → Language. Every screen, notification and widget follows, with dates in Hindi; amounts stay in the usual digits. More languages are on the way.")),
        ),
        "1.9.32" to listOf(
            Item(tr("The owl reacts"), tr("Add a payment and the owl hops when you're on track, thinks it over after a big one, and tells you kindly when today goes past its share. Streaks, badges and goals get a little celebration. Choose Lively, Calm or Off in Settings → Appearance.")),
            Item(tr("Share your month, not your money"), tr("Share my month on the recap, or tap a badge you've earned, to make a picture of your wins: no-spend days, days within your share, badges. No amounts or percentages, ever.")),
        ),
        "1.9.31" to listOf(
            Item(tr("Pick your colours"), tr("Settings → Appearance now has five looks: Cream & Mango, Mango & Teal, Indigo & Saffron, Mint & Coral and Plum & Marigold, each in light and dark. Your widgets follow along.")),
        ),
        "1.9.30" to listOf(
            Item(tr("Your month, on a bigger screen"), tr("On the 2nd, the owl gets last month's report ready to dig into on a computer: an interactive web page for any browser, or an Excel workbook. Send it to yourself in one tap. Pick the kind in Settings → Monthly report.")),
        ),
        "1.9.29" to listOf(
            Item(tr("Bills coming up"), tr("EMIs, rent and subscriptions are found from payments that repeat, with their next date. Home shows the next few, and the owl reminds you two days before.")),
            Item(tr("Can I afford it?"), tr("Type an amount to see what it leaves for the rest of the month, the new amount a day, and the owl's verdict. On Home under Spent, and in More.")),
            Item(tr("Savings goals"), tr("Give what you're saving for a jar and fill it as you set money aside. At the start of a month, the owl offers what was left of the last one.")),
        ),
        "1.9.28" to listOf(
            Item(tr("Streaks and owl badges"), tr("See how many days in a row you've stayed within your daily share, right under the calendar. Tap it for your weeks, no-spend days and nine owl badges to earn.")),
            Item(tr("No-spend days"), tr("A day when nothing went out gets a star on the calendar, and the owl celebrates it the next morning.")),
            Item(tr("Was this right?"), tr("When a new payment comes in by SMS, confirm its category straight from the notification, or change it in one tap.")),
        ),
        "1.9.27" to listOf(
            Item(tr("The owl nudges you"), tr("A line each evening about today, a heads-up at 80% and 100% of your budget, and your week on Sundays. Turn each on or off in Settings → Owl nudges. All worked out on your phone.")),
            Item(tr("Widgets"), tr("Add Owl Tracker to your home screen: this month's ring and what's left, or today with a button to add cash. Amounts stay hidden while app lock is on.")),
            Item(tr("Your month, in a few cards"), tr("On the 1st, a recap of the month just ended: saved or over, your biggest day, top merchant and more. Share any card as a picture.")),
        ),
        "1.9.26" to listOf(
            Item(tr("Spent, clear as day"), tr("Home's budget card now shows what you spent as the big number. The ring goes round once for your budget; if you go past it, a red ring laps inside, and the middle says how many times over (like 1.3×) instead of a percentage.")),
            Item(tr("A warmer look"), tr("Headings and amounts use a new, softer typeface, so the numbers that matter stand out.")),
        ),
        "1.9.25" to listOf(
            Item(tr("A day, right on Home"), tr("Tap a day in the calendar and Where it went shows just that day: the orbit, the owl's mood and the list. Tap the day again, or ✕, for the whole month.")),
        ),
        "1.9.24" to listOf(
            Item(tr("Days that fill up"), tr("Each day in Home's calendar now fills like a glass with what you spent against your daily share, with the amount underneath (red if you went over). Tap a day to see its payments. The daily share now leaves out what EMIs and rent take.")),
            Item(tr("Investments count, in purple"), tr("Money you put into investments (SIPs, Groww, Zerodha and the like) now goes out of your budget like spending, marked in purple so you can see what's still yours.")),
        ),
        "1.9.23" to listOf(
            Item(tr("Add expenses for any day"), tr("Adding an expense by hand? Tap Pick a date and choose any day from the calendar, not just today or yesterday.")),
        ),
        "1.9.22" to listOf(
            Item(tr("Pay once, keep it for life"), tr("Owl Tracker is now ₹99 a year, or ₹999 once for a lifetime unlock with nothing more to pay. Already subscribed? You keep your price, and can switch to lifetime from More.")),
        ),
        "1.9.21" to listOf(
            Item(tr("Share a report"), tr("In Reports, tap Share to send your spending to family or open it on a computer: an interactive page with charts, a calendar and filters, or an Excel workbook. Card and account numbers are left out unless you choose.")),
        ),
        "1.9.20" to listOf(
            Item(tr("Review and choose"), tr("Moving a payment to another category? Tap Review and choose to see every payment from the same payee, tick the ones to move, and send any of them somewhere else.")),
        ),
        "1.9.19" to listOf(
            Item(tr("Choose the account"), tr("When a bank's message doesn't say which card or account paid, tap \"Paid from an account\" and pick it. Owl Tracker can use it for that bank's other such messages, and new ones.")),
        ),
        "1.9.18" to listOf(
            Item(tr("The orbit is your budget"), tr("Where it went is now one piece: how much went and what's left across the top, and the ring the bubbles ride on fills up as you spend your budget. Tap a bubble and the top shows that category, with Open.")),
        ),
        "1.9.17" to listOf(
            Item(tr("Your categories circle the owl"), tr("Where it went on Home is now an orbit: each category is a bubble circling the owl, bigger the more went there, with a ring showing its budget used. Over-budget ones glow red. Swipe to spin, tap one to see how it's doing, tap again to open it.")),
            Item(tr("Clearer locked switches"), tr("On a card bill payment or a transfer, Count as income is greyed out and says why, instead of looking like it should switch.")),
        ),
        "1.9.16" to listOf(
            Item(tr("A livelier owl"), tr("The owl beside the greeting on Home now blinks, looks around and waves now and then. Tap it and it waves back.")),
        ),
        "1.9.15" to listOf(
            Item(tr("Cabs & Bike Taxis"), tr("Uber, Ola, Rapido, Namma Yatri, BluSmart, inDrive and taxis now have their own category in Getting around. Daily Commute keeps buses, local trains and autos.")),
        ),
        "1.9.14" to listOf(
            Item(tr("Updates that always finish"), tr("If Restart to finish can't install an update, Owl Tracker now says so and takes you to its Play Store page to finish there, instead of doing nothing.")),
        ),
        "1.9.13" to listOf(
            Item(tr("New category pictures"), tr("Every category has a new, softer 3D picture: an auto rickshaw for getting around, a barber pole for the salon, a cricket bat for sports and more.")),
            Item(tr("Metro"), tr("Metro rides and metro card top-ups now have their own category in Getting around. Delhi, Namma, Mumbai, Hyderabad, Chennai, Kochi, Pune, Noida, Lucknow, Gujarat and Kolkata metros are sorted there by themselves.")),
        ),
        "1.9.12" to listOf(
            Item(tr("More for families with babies"), tr("Kids now has Baby Essentials, Daycare & Nanny, Kids' Health & Vaccines and Toys, and Kids' Shopping & Care is now Kids' Clothes. FirstCry, baby shops, creches and children's hospitals are sorted there by themselves.")),
        ),
        "1.9.11" to listOf(
            Item(tr("The owl in every category"), tr("Each category's picture now has the owl acting it out: eating noodles, pushing a trolley, driving, filling up, swinging a bat and more. Its face shows how the budget is going.")),
            Item(tr("Hello after unlocking"), tr("With the app lock on, the owl now says hello after you unlock. It also greets you when you come back after half an hour or more.")),
        ),
        "1.9.10" to listOf(
            Item(tr("The owl says hello"), tr("When you open Owl Tracker, the owl greets you in one of five ways: a blink, waking up, a look around, a wink at its coin or a wave.")),
        ),
        "1.9.9" to listOf(
            Item(tr("A shorter Home"), tr("The Recent list has moved off Home. Every payment is in Activity, one tap away.")),
        ),
        "1.9.8" to listOf(
            Item(tr("A new owl"), tr("The owl in Where it went is new: it hops and waves when you're on track, thinks when you're close, worries when spending runs fast and sheds a tear when a budget goes over.")),
            Item(tr("Every category at a glance"), tr("Beside the ring you now see a picture for each category. Tap one to see how it's doing.")),
        ),
        "1.9.7" to listOf(
            Item(tr("Where it went, side by side"), tr("The owl's ring now sits beside a card. Tap a slice and the card shows that category's picture, how much went there and how it's doing.")),
            Item(tr("No more picture row"), tr("This month in pictures is gone: the same pictures now show in Where it went, so Home is shorter.")),
        ),
        "1.9.6" to listOf(
            Item(tr("Now ₹50 a year"), tr("After the 7-day free trial, Owl Tracker is a ₹50-a-year subscription through Google Play. Manage or cancel it any time from More.")),
            Item(tr("A calmer Home"), tr("Budgets that are over now share one line on Home. Tap it, or the Over budget figure, to see them all with their buttons.")),
        ),
        "1.9.5" to listOf(
            Item(tr("Card bills add up right"), tr("A payment to your credit card no longer shows up as a refund on the next bill, and anything paid extra comes off it.")),
            Item(tr("Refund or payment? You choose"), tr("In Still to pay, tap Refunds and payments on this card to correct any that were read wrong.")),
            Item(tr("Just this one, or all?"), tr("Renaming a payment or changing its category now asks whether to change just that one. UPI payments with no shop name are no longer lumped together under the bank.")),
            Item(tr("Why a day is green"), tr("Tap a day in the calendar: a bar shows its everyday spending against the day's share, with EMIs and rent apart.")),
        ),
        "1.9.4" to listOf(
            Item(tr("Still to pay on credit cards"), tr("Open a credit card in Paid by: set its bill date, then mark a bill paid or add a part payment.")),
            Item(tr("Opens on This month"), tr("Where it went always starts on This month when you open the app.")),
            Item(tr("Updates, right here"), tr("When a new version is out, a card like this one lets you update without leaving the app.")),
        ),
    )

    fun notes(versionName: String): List<Item> = NOTES[versionName].orEmpty()
}

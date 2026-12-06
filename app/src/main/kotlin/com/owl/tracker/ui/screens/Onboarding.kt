package com.owl.tracker.ui.screens

import androidx.compose.material3.SegmentedButton
import com.owl.tracker.i18n.tr
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.owl.tracker.ui.AppViewModel
import com.owl.tracker.ui.Platform
import com.owl.tracker.ui.components.Gap
import com.owl.tracker.ui.components.IconTile
import com.owl.tracker.ui.components.InfoNote
import com.owl.tracker.ui.components.Panel
import com.owl.tracker.ui.theme.Ic
import com.owl.tracker.core.Money
import com.owl.tracker.ui.components.drawDiya

/** 2.8: the welcome's own light, warm look (the same in dark mode, so the festive colours always read). */
@Composable
private fun FestivePage(scroll: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit, bottom: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val F = com.owl.tracker.ui.components.Festive
    val scheme = MaterialTheme.colorScheme.copy(
        background = F.Cream, onBackground = F.Ink, surface = F.Cream, onSurface = F.Ink, onSurfaceVariant = F.Soft,
        primary = F.Button, onPrimary = Color.White, primaryContainer = Color(0xFFFFE3C2), onPrimaryContainer = F.Ink,
        outline = F.Faint, surfaceVariant = Color(0xFFFFEEDA),
    )
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        androidx.compose.material3.Surface(color = F.Cream, contentColor = F.Ink, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to F.Dawn, 0.28f to F.Cream))) {
                com.owl.tracker.ui.components.Toran()
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp), content = scroll,
                )
                Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally, content = bottom)
            }
        }
    }
}

/** The rangoli that fills in as setup goes on, with "Step n of 4" under it. */
@Composable
private fun SetupProgress(done: Int, label: String? = tr("Step {0} of {1}", done, 4)) {
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp).testTag("setup_progress_$done"), horizontalAlignment = Alignment.CenterHorizontally) {
        com.owl.tracker.ui.components.RangoliProgress(done)
        if (label != null) Text(label, style = MaterialTheme.typography.labelMedium, color = com.owl.tracker.ui.components.Festive.Soft)
    }
}

@Composable
private fun FestiveButton(text: String, tag: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag(tag),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = com.owl.tracker.ui.components.Festive.Button, contentColor = Color.White)) {
        Text(text, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun FestiveLink(text: String, tag: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag),
        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = com.owl.tracker.ui.components.Festive.Button)) {
        Text(text, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** A white card with a drawn picture on the left: how the owl explains each thing. */
@Composable
private fun OwlFact(title: String, body: String, titleColor: Color, picture: @Composable () -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.material3.Surface(shape = RoundedCornerShape(24.dp), color = Color.White, shadowElevation = 2.dp, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            picture()
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = titleColor)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = com.owl.tracker.ui.components.Festive.Soft)
            }
        }
    }
}

/** The owl with something to say beside it. */
@Composable
private fun OwlSays(text: String, mood: com.owl.tracker.nudge.WidgetMood = com.owl.tracker.nudge.WidgetMood.CALM, tag: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        com.owl.tracker.ui.components.FramedOwl(mood, Modifier.size(78.dp, 86.dp))
        androidx.compose.material3.Surface(shape = RoundedCornerShape(20.dp), color = Color.White, shadowElevation = 3.dp, modifier = Modifier.weight(1f).then(if (tag != null) Modifier.testTag(tag) else Modifier)) {
            Text(text, style = MaterialTheme.typography.titleSmall, color = Color(0xFF5A2F14), modifier = Modifier.padding(14.dp))
        }
    }
}

@Composable
fun WelcomeScreen(vm: AppViewModel) {
    val F = com.owl.tracker.ui.components.Festive
    FestivePage(scroll = {
        // The owl arrives at a doorway with lamps lit and footprints stepping in
        // A shorter doorway on short screens, so the title and every language still show without scrolling
        val short = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 800
        Box(Modifier.fillMaxWidth().height(if (short) 140.dp else 200.dp).testTag("welcome_door"), contentAlignment = Alignment.TopCenter) {
            com.owl.tracker.ui.components.Doorway(Modifier.fillMaxSize())
            com.owl.tracker.ui.components.FramedOwl(com.owl.tracker.nudge.WidgetMood.HAPPY,
                Modifier.padding(top = if (short) 12.dp else 30.dp).then(if (short) Modifier.size(66.dp, 73.dp) else Modifier.size(96.dp, 106.dp)))
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(tr("Shubh aarambh"), style = MaterialTheme.typography.titleLarge, color = F.Kumkum)
            Text(tr("Welcome home"), style = MaterialTheme.typography.headlineLarge, modifier = Modifier.semantics { heading() })
        }
        // The languages next, each in its own script, so anyone can find theirs before the rest
        LanguageChoice(vm)
        Text(
            tr("In many Indian homes the owl travels with Lakshmi and watches over the family's wealth. I'll watch over yours: quietly, and only on this phone."),
            style = MaterialTheme.typography.bodyLarge, color = F.Soft,
        )
        Promise(Ic.message, tr("Reads only bank, card and UPI SMS"), tr("OTPs and personal messages are ignored"))
        Promise(Ic.noNet, tr("No internet permission"), tr("Your data cannot leave this phone"))
        Promise(Ic.lock, tr("Encrypted and lockable"), tr("Stored with a key held in your phone's secure hardware"))
    }, bottom = {
        SetupProgress(0, label = null)
        FestiveButton(tr("Get started"), "get_started") { vm.go(com.owl.tracker.ui.Screen.DISCLOSURE) }
        FestiveLink(tr("Moving from another phone? Restore from a backup"), "welcome_restore") { vm.openBackup() }
    })
}

/**
 * The app's languages as a row of choices, each in its own script (English · हिंदी), so anyone can find theirs.
 * Picking one restarts the app in that language.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun LanguageChoice(vm: AppViewModel, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val langs = com.owl.tracker.i18n.I18n.languages
    // Three to a row: six languages (and more to come) don't fit one segmented row on a phone
    androidx.compose.foundation.layout.FlowRow(
        modifier.fillMaxWidth().testTag("language_choice"),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = 3,
    ) {
        langs.forEach { l ->
            val on = l.code == com.owl.tracker.i18n.I18n.lang
            androidx.compose.material3.Surface(
                selected = on,
                onClick = { vm.setLanguage(l.code) },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                color = if (on) c.primaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                contentColor = if (on) c.onPrimaryContainer else c.onSurface,
                border = androidx.compose.foundation.BorderStroke(1.dp, if (on) c.primaryContainer else c.outline),
                modifier = Modifier.weight(1f).heightIn(min = 44.dp).testTag("language_${l.code}")
                    .semantics { contentDescription = l.ownName + if (l.code != "en") " · " + l.englishName else "" },
            ) {
                Box(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                    com.owl.tracker.ui.components.FitText(l.ownName, minScale = 0.7f)
                }
            }
        }
        // keep the last row's buttons the same width as the others
        repeat((3 - langs.size % 3) % 3) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun Promise(icon: ImageVector, title: String, body: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconTile(icon, MaterialTheme.colorScheme.onPrimaryContainer, MaterialTheme.colorScheme.primaryContainer)
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Prominent disclosure required by Google Play before the system SMS prompt. Declining is a first-class
 * choice: the app works in manual mode. 2.8: the owl explains, with what it reads, what stays sealed and
 * where it all stays, and warns that Android's own prompt says "send and view".
 */
@Composable
fun DisclosureScreen(vm: AppViewModel, platform: Platform) {
    val F = com.owl.tracker.ui.components.Festive
    var denied by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.onSmsPermission(true) else denied = true
    }
    FestivePage(scroll = {
        OwlSays(tr("May I read your bank messages? Here's exactly what I do with them."), tag = "sms_owl")
        Text(tr("Read your bank SMS to track spending?"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        OwlFact(tr("I read"), tr("Debit and credit alerts from bank, card and wallet senders such as VM-HDFCBK-S"), F.Green, { com.owl.tracker.ui.components.Kalash() })
        OwlFact(tr("I never open"), tr("OTPs, offers, reminders, and every message from a person"), F.Kumkum, { com.owl.tracker.ui.components.SealedLetter() })
        OwlFact(tr("It stays home"), tr("Only the transactions you choose, encrypted on this phone. The app has no internet access."), F.Button, { com.owl.tracker.ui.components.Tijori() })
        androidx.compose.material3.Surface(shape = RoundedCornerShape(18.dp), color = Color(0xFFFFEEDA), modifier = Modifier.fillMaxWidth().testTag("sms_wording")) {
            Text(
                tr("Android will ask to let Owl Tracker \"send and view SMS messages\". That's its name for every SMS permission: I never send a message."),
                style = MaterialTheme.typography.bodyMedium, color = F.Button, modifier = Modifier.padding(14.dp),
            )
        }
        if (denied) {
            androidx.compose.material3.Surface(shape = RoundedCornerShape(24.dp), color = Color.White, shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth().testTag("sms_denied")) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        com.owl.tracker.ui.components.FramedOwl(com.owl.tracker.nudge.WidgetMood.CALM, Modifier.size(48.dp, 53.dp))
                        Text(tr("That's alright"), style = MaterialTheme.typography.titleLarge)
                    }
                    Text(tr("Add expenses with + and I'll still keep the month for you. If you change your mind, it's one switch in Settings."), style = MaterialTheme.typography.bodyMedium, color = F.Soft)
                    Text(
                        tr("If Android no longer shows the prompt, allow SMS in the app's settings: Permissions → SMS → Allow. ") +
                            tr("On some phones you first need ⋮ → Allow restricted settings."),
                        style = MaterialTheme.typography.bodySmall, color = F.Soft,
                    )
                    OutlinedButton(onClick = { platform.openAppSettings() }) { Text(tr("Open app settings")) }
                }
            }
        }
    }, bottom = {
        SetupProgress(1)
        FestiveButton(tr("Allow SMS access"), "allow_sms") {
            if (vm.smsPermissionGranted()) vm.onSmsPermission(true) else launcher.launch(Manifest.permission.READ_SMS)
        }
        FestiveLink(tr("Not now, add expenses manually"), "not_now") { vm.chooseManualMode() }
        FestiveLink(tr("Explore with sample data first"), "try_sample") { vm.startSampleImport() }
    })
}

/** 2.8, step 3 (Android 13+): the owl's bell, and what it rings for, before Android asks about notifications. */
@Composable
fun NudgesSetupScreen(vm: AppViewModel) {
    val F = com.owl.tracker.ui.components.Festive
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.nudgesSetupDone() }
    FestivePage(scroll = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Bottom) {
            com.owl.tracker.ui.components.FramedOwl(com.owl.tracker.nudge.WidgetMood.HAPPY, Modifier.size(96.dp, 106.dp))
            com.owl.tracker.ui.components.TempleBell(Modifier.padding(start = 12.dp, bottom = 30.dp), size = 64.dp, rope = true)
        }
        Text(tr("I'll ring only when it matters"), style = MaterialTheme.typography.headlineSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth().semantics { heading() })
        val bell: @Composable () -> Unit = { com.owl.tracker.ui.components.TempleBell(size = 36.dp) }
        OwlFact(tr("Bills"), tr("A heads-up before a bill or AutoPay is due"), F.Ink, bell)
        OwlFact(tr("Sort it now"), tr("A new payment I couldn't place, with quick choices"), F.Ink, bell)
        OwlFact(tr("Your budget"), tr("A heads-up at 80%, and your week on Sundays"), F.Ink, bell)
        androidx.compose.material3.Surface(shape = RoundedCornerShape(18.dp), color = Color(0xFFFFEEDA), modifier = Modifier.fillMaxWidth()) {
            Text(tr("No ads, ever. Each kind has its own switch in Settings."), style = MaterialTheme.typography.bodyMedium, color = F.Button,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(14.dp))
        }
    }, bottom = {
        SetupProgress(3)
        FestiveButton(tr("Allow nudges"), "setup_nudges_allow") {
            if (android.os.Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.nudgesSetupDone()
        }
        FestiveLink(tr("Not now"), "setup_nudges_later") { vm.nudgesSetupDone() }
    })
}

/** 2.8, the last step: the rangoli is complete and the tijori is ready, with app lock one switch away. */
@Composable
fun ReadyScreen(vm: AppViewModel, platform: Platform) {
    val F = com.owl.tracker.ui.components.Festive
    val budgets by vm.budgets.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    androidx.activity.compose.BackHandler { vm.setupDone() }
    FestivePage(scroll = {
        Box(Modifier.fillMaxWidth().height(250.dp), contentAlignment = Alignment.BottomCenter) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val u = 1.dp.toPx()
                drawDiya(androidx.compose.ui.geometry.Offset(size.width / 2 - 140 * u, size.height - 24 * u), 0.7f * u)
                drawDiya(androidx.compose.ui.geometry.Offset(size.width / 2 + 104 * u, size.height - 24 * u), 0.7f * u)
            }
            Box(contentAlignment = Alignment.TopCenter) {
                com.owl.tracker.ui.components.Tijori(Modifier.padding(top = 92.dp), size = 140.dp)
                Text(tr("Shubh labh"), style = MaterialTheme.typography.titleMedium, color = F.Brass2, modifier = Modifier.padding(top = 112.dp))
                com.owl.tracker.ui.components.FramedOwl(com.owl.tracker.nudge.WidgetMood.PROUD, Modifier.size(90.dp, 100.dp))
            }
        }
        com.owl.tracker.ui.components.RangoliProgress(4, modifier = Modifier.align(Alignment.CenterHorizontally).testTag("setup_progress_4"), width = 220.dp)
        Text(tr("Your tijori is ready"), style = MaterialTheme.typography.headlineMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth().semantics { heading() })
        val total = budgets[com.owl.tracker.data.Schema.OVERALL]
        Text(
            if (total != null && total > 0) tr("Your budget is set: {0} a month. I'll keep watch from my branch on Home.", Money.formatInr(total))
            else tr("I'll keep watch from my branch on Home."),
            style = MaterialTheme.typography.bodyLarge, color = F.Soft, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
        if (platform.canUseDeviceLock()) {
            androidx.compose.material3.Surface(shape = RoundedCornerShape(24.dp), color = Color.White, shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Lock it like a tijori"), style = MaterialTheme.typography.titleMedium)
                        Text(tr("Fingerprint, face or screen lock to open"), style = MaterialTheme.typography.bodyMedium, color = F.Soft)
                    }
                    androidx.compose.material3.Switch(
                        checked = settings?.appLock == true,
                        onCheckedChange = { on ->
                            if (on) platform.authenticate(tr("Turn on app lock"), tr("Confirm it's you"), onSuccess = { vm.setAppLock(true) }, onFail = { msg -> vm.messages.tryEmit(com.owl.tracker.ui.UiMessage(msg)) })
                            else vm.setAppLock(false)
                        },
                        modifier = Modifier.testTag("ready_lock"),
                    )
                }
            }
        }
    }, bottom = {
        Text(tr("All set"), style = MaterialTheme.typography.labelMedium, color = F.Soft)
        FestiveButton(tr("Go to Home"), "ready_home") { vm.setupDone() }
    })
}


@Composable
fun BudgetSetupScreen(vm: AppViewModel) {
    val hist by vm.monthHistory.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var oneTotal by rememberSaveable { mutableStateOf(false) }
    val h = hist
    Column(Modifier.fillMaxSize()) {
    if (settings?.onboarded == false) Box(Modifier.fillMaxWidth().padding(top = 8.dp)) { SetupProgress(2) }
    Box(Modifier.weight(1f).fillMaxWidth()) {
    when {
        // A moment while the months are added up
        h == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
        h.hasData && !oneTotal -> BudgetSlidersSetup(vm, h, onOneTotal = { oneTotal = true })
        else -> OneTotalSetup(vm, settings?.smsEnabled == false, h.takeIf { it.hasData }, onByCategory = { oneTotal = false })
    }
    }
    }
}

/** The single monthly amount: the only choice before there's a month to go by, or when you'd rather not split it up. */
@Composable
private fun OneTotalSetup(vm: AppViewModel, manual: Boolean, h: com.owl.tracker.ui.MonthHistory?, onByCategory: () -> Unit) {
    // With history, start from the usual month, rounded up to ₹1,000; else ₹75,000. Any amount, on a slider or typed
    val usual = h?.let { com.owl.tracker.core.Trends.usualMonth(it.totals) } ?: 0L
    var paise by rememberSaveable { mutableStateOf(if (usual > 0) (usual + 999_99) / 1_000_00 * 1_000_00 else 75_000_00L) }
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text(tr("Set a monthly budget"), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        Text(
            tr("Owl Tracker warns you early when you're spending faster than your budget allows. Change it any time."),
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        KidsQuestion(vm)
        Panel {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MonthBudgetPicker(h, h?.now?.values?.sum() ?: 0L, paise, "budget_input") { paise = it }
            }
        }
        if (manual) {
            InfoNote(tr("You're in manual mode: add expenses with + on the home screen. You can turn on SMS import later in Settings."))
        } else if (h == null) {
            SlidersComingNote()
        }
        Gap(8.dp)
        Button(
            onClick = { if (paise > 0) vm.finishOnboarding(paise) },
            enabled = paise > 0,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("save_budget"),
        ) { com.owl.tracker.ui.components.FitText(tr("Save budget · {0} a month", Money.formatInr(paise)), minScale = 0.8f, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        if (h != null) {
            androidx.compose.material3.TextButton(onClick = onByCategory, modifier = Modifier.fillMaxWidth().testTag("by_category")) {
                Text(tr("Set a budget for each category instead"))
            }
        }
    }
}

/**
 * Asked once, while setting up: someone who pays for children gets the Kids group (school fees, tuition, classes);
 * anyone else doesn't, and those payments go to Courses & Books or Sports & Fitness. Yes until answered.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun KidsQuestion(vm: AppViewModel, modifier: Modifier = Modifier) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val on = settings?.kids != false
    Panel(modifier = modifier.testTag("kids_question")) {
        Text(tr("Do you pay for children's school, classes or activities?"), style = MaterialTheme.typography.titleSmall)
        Text(
            if (on) tr("Yes: a Kids group keeps school fees, tuition and classes apart from yours.")
            else tr("No: no Kids categories. Turn them on any time in More › Categories."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Gap(10.dp)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(true to tr("Yes"), false to tr("No")).forEachIndexed { i, (v, label) ->
                SegmentedButton(
                    selected = on == v, onClick = { if (on != v) vm.setKids(v) },
                    shape = SegmentedButtonDefaults.itemShape(i, 2),
                    modifier = Modifier.testTag(if (v) "kids_yes" else "kids_no"),
                ) { Text(label) }
            }
        }
    }
}

@Composable
fun LockScreen(onUnlock: () -> Unit, canUseDeviceLock: Boolean, onFallbackUnlock: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) { if (canUseDeviceLock) onUnlock() }
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        com.owl.tracker.ui.components.OwlBadge(size = 80.dp)
        Gap(16.dp)
        Text(tr("Owl Tracker is locked"), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimary)
        Text(tr("Use your fingerprint, face or screen lock to open"), color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f))
        Gap(32.dp)
        Button(onClick = { if (canUseDeviceLock) onUnlock() else onFallbackUnlock() }, modifier = Modifier.testTag("unlock")) {
            Icon(Ic.finger, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text(tr("Unlock"))
        }
    }
}

@Composable
fun DbErrorScreen(vm: AppViewModel) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(tr("Your data can't be unlocked"), style = MaterialTheme.typography.headlineSmall)
        Text(
            tr("The key that protects Owl Tracker's encrypted data isn't available on this phone any more. ") +
                tr("This can happen after restoring the phone or clearing its secure storage. Your SMS inbox is untouched, ") +
                tr("so you can reset Owl Tracker and import again."),
            style = MaterialTheme.typography.bodyLarge,
        )
        Button(onClick = { vm.performReset() }) { Text(tr("Reset and start again")) }
    }
}

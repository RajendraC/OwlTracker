package com.owl.tracker.ui

import com.owl.tracker.i18n.tr
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import com.owl.tracker.ui.theme.clay
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.owl.tracker.ui.screens.ActivityScreen
import com.owl.tracker.ui.screens.AdjustBudgetsScreen
import com.owl.tracker.ui.screens.BudgetSetupScreen
import com.owl.tracker.ui.screens.BudgetsScreen
import com.owl.tracker.ui.screens.CategoriesScreen
import com.owl.tracker.ui.screens.DbErrorScreen
import com.owl.tracker.ui.screens.DisclosureScreen
import com.owl.tracker.ui.screens.HomeScreen
import com.owl.tracker.ui.screens.ImportFiltersScreen
import com.owl.tracker.ui.screens.ImportReviewScreen
import com.owl.tracker.ui.screens.ImportingScreen
import com.owl.tracker.ui.screens.ReportsScreen
import com.owl.tracker.ui.screens.RulesScreen
import com.owl.tracker.ui.screens.LockScreen
import com.owl.tracker.ui.screens.ToolsScreen
import com.owl.tracker.ui.screens.PrivacyScreen
import com.owl.tracker.ui.screens.SettingsScreen
import com.owl.tracker.ui.screens.SheetHost
import com.owl.tracker.ui.screens.UnlockScreen
import com.owl.tracker.ui.screens.BackupScreen
import com.owl.tracker.ui.screens.WelcomeScreen
import com.owl.tracker.ui.theme.Ic

@Composable
fun OwlTrackerRoot(vm: AppViewModel, platform: Platform) {
    androidx.compose.runtime.CompositionLocalProvider(
        // Everything drawn straight onto the background (lock screen included) gets the theme's text colour
        androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground,
    ) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            // Drawn afresh when the language changes under tests (outside tests the app restarts)
            val language by vm.languageVersion.collectAsStateWithLifecycle()
            val reacts by vm.settings.collectAsStateWithLifecycle()
            androidx.compose.runtime.CompositionLocalProvider(com.owl.tracker.ui.components.LocalOwlReacts provides (reacts?.owlReacts ?: "lively")) {
                androidx.compose.runtime.key(language) { RootContent(vm, platform) }
            }
        }
    }
}

@Composable
private fun RootContent(vm: AppViewModel, platform: Platform) {
    val screen by vm.screen.collectAsStateWithLifecycle()
    val locked by vm.locked.collectAsStateWithLifecycle()
    val confirm by vm.confirm.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    // The message on show, so an owl's reaction can be drawn as one
    var showing by remember { androidx.compose.runtime.mutableStateOf<UiMessage?>(null) }

    LaunchedEffect(vm) {
        vm.houseShares.collect {
            if (it.via == null || !platform.shareNearby(it.file, com.owl.tracker.data.Households.SEND_MIME, it.via == AppViewModel.NearbyShare.QUICK_SHARE))
                platform.shareFile(it.file, com.owl.tracker.data.Households.SEND_MIME, tr("Owl Tracker household"), tr("Send to your household"))
        }
    }
    LaunchedEffect(vm) { vm.reportShares.collect { r -> platform.shareFile(r.file, r.format.mime, tr("Owl Tracker report"), tr("Share the report")) } }

    LaunchedEffect(vm) {
        vm.messages.collect { m ->
            showing = m
            val r = snackbar.showSnackbar(m.text, m.actionLabel, withDismissAction = false, duration = if (m.action != null && m.owl == null) SnackbarDuration.Long else SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) m.action?.invoke()
        }
    }

    val sheet by vm.sheet.collectAsStateWithLifecycle()
    val atRoot = screen == null || screen == Screen.HOME || screen == Screen.WELCOME || screen == Screen.DB_ERROR
    // At the root screens the system handles Back (and closes the app), which keeps predictive back working.
    BackHandler(enabled = !locked && (sheet != null || confirm != null || !atRoot)) {
        vm.back()
    }

    if (locked) {
        LockScreen(onUnlock = {
            platform.authenticate(tr("Unlock Owl Tracker"), tr("Use your fingerprint, face or screen lock"), onSuccess = { vm.unlocked() }, onFail = { })
        }, canUseDeviceLock = platform.canUseDeviceLock(), onFallbackUnlock = { vm.unlocked() })
        return
    }

    val current = screen
    val tab = current?.tab
    // The month's recap, as a story above everything
    val recap by vm.recap.collectAsStateWithLifecycle()
    recap?.let { r -> com.owl.tracker.ui.screens.RecapStory(r, platform, vm::closeRecap, onShare = { vm.shareMonth(r) }) }
    // A milestone, and a picture to share (above the recap when shared from it)
    val celebration by vm.celebration.collectAsStateWithLifecycle()
    val settingsNow by vm.settings.collectAsStateWithLifecycle()
    celebration?.let { c ->
        com.owl.tracker.ui.screens.CelebrationScreen(c, still = settingsNow?.owlReacts == "calm" || !vm.motionOn(), onShare = { vm.openShare(c.share) }, onClose = { vm.closeCelebration() }, onYay = { vm.closeCelebration(happy = true) })
    }
    // Play's rating card, after a happy moment (the view model decides when)
    androidx.compose.runtime.LaunchedEffect(vm) { vm.askReview.collect { platform.askForReview() } }
    val picture by vm.sharePicture.collectAsStateWithLifecycle()
    picture?.let { com.owl.tracker.ui.screens.SharePictureDialog(it, platform, vm::closeShare) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        // Home's mango header runs up behind the status bar and draws its own room for it
        contentWindowInsets = if (current == Screen.HOME) {
            WindowInsets.systemBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
        } else {
            androidx.compose.material3.ScaffoldDefaults.contentWindowInsets
        },
        snackbarHost = {
            // Above the tab bar's + button, which stands up out of the bar
            SnackbarHost(snackbar, Modifier.padding(bottom = if (tab != null) 30.dp else 0.dp).testTag("snackbar")) { data ->
                val m = showing
                if (m?.owl != null && m.text == data.visuals.message) com.owl.tracker.ui.screens.OwlReactionBar(m, data)
                else androidx.compose.material3.Snackbar(data)
            }
        },
        bottomBar = { if (tab != null) MangoTabBar(vm, tab) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (current) {
                null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(32.dp)) }
                Screen.WELCOME -> WelcomeScreen(vm)
                Screen.DISCLOSURE -> DisclosureScreen(vm, platform)
                Screen.IMPORT_FILTERS -> ImportFiltersScreen(vm)
                Screen.IMPORT_REVIEW -> ImportReviewScreen(vm)
                Screen.IMPORTING -> ImportingScreen(vm)
                Screen.BUDGET_SETUP -> BudgetSetupScreen(vm)
                Screen.NUDGES_SETUP -> com.owl.tracker.ui.screens.NudgesSetupScreen(vm)
                Screen.READY -> com.owl.tracker.ui.screens.ReadyScreen(vm, platform)
                Screen.HOME -> HomeScreen(vm)
                Screen.ACTIVITY -> ActivityScreen(vm)
                Screen.BUDGETS -> BudgetsScreen(vm)
                Screen.MORE -> com.owl.tracker.ui.screens.BillsHubScreen(vm)
                Screen.TOOLS -> ToolsScreen(vm)
                Screen.MANDATES -> com.owl.tracker.ui.screens.MandatesScreen(vm)
                Screen.CATEGORIES -> CategoriesScreen(vm)
                Screen.SETTINGS -> SettingsScreen(vm, platform)
                Screen.INSIGHTS -> ReportsScreen(vm)
                Screen.PRIVACY -> PrivacyScreen(vm)
                Screen.STREAKS -> com.owl.tracker.ui.screens.StreaksScreen(vm)
                Screen.BILLS -> androidx.compose.runtime.LaunchedEffect(Unit) { vm.openBillsTab(2) }
                Screen.GOALS -> androidx.compose.runtime.LaunchedEffect(Unit) { vm.openGoals() }
                Screen.EVENTS -> androidx.compose.runtime.LaunchedEffect(Unit) { vm.openEvents() }
                Screen.EVENT -> com.owl.tracker.ui.screens.EventScreen(vm)
                Screen.HOUSEHOLD -> com.owl.tracker.ui.screens.HouseholdScreen(vm, platform)
                Screen.DB_ERROR -> DbErrorScreen(vm)
                Screen.UNLOCK -> UnlockScreen(vm, platform)
                Screen.BACKUP -> BackupScreen(vm, platform)
                Screen.RULES -> RulesScreen(vm)
                Screen.ADJUST_BUDGETS -> AdjustBudgetsScreen(vm)
            }
        }
        SheetHost(vm)
    }

    when (confirm) {
        ConfirmKind.DELETE -> {
            val d by vm.deleteUi.collectAsStateWithLifecycle()
            val n = d.selectedCount
            val what = when (d.option) {
                DeleteOption.OLDER_3 -> tr("Transactions older than 3 months")
                DeleteOption.OLDER_6 -> tr("Transactions older than 6 months")
                DeleteOption.ACCOUNT -> tr("All transactions from {0}", vm.senderName(d.group))
                DeleteOption.ALL_SMS -> tr("Every transaction imported from SMS")
            }
            AlertDialog(
                onDismissRequest = { vm.dismissConfirm() },
                icon = { Icon(Ic.trash, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                title = { Text(tr("Delete {0} {1}?", n, if (n == 1) tr("transaction") else tr("transactions"))) },
                text = {
                    Text(
                        tr("{0}, with their saved SMS copies, will be erased from Owl Tracker. This can't be undone.", what) + "\n\n" +
                            tr("Stays: manual entries, categories, rules and budgets. Your SMS inbox isn't touched.")
                    )
                },
                confirmButton = {
                    TextButton(onClick = { vm.confirmDelete() }, modifier = Modifier.testTag("confirm_delete")) {
                        Text(tr("Delete"), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.ExtraBold)
                    }
                },
                dismissButton = { TextButton(onClick = { vm.dismissConfirm() }) { Text(tr("Cancel")) } },
            )
        }
        ConfirmKind.RESET -> {
            val secure = platform.canUseDeviceLock()
            AlertDialog(
                onDismissRequest = { vm.dismissConfirm() },
                icon = { Icon(Ic.reset, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                title = { Text(tr("Reset Owl Tracker?")) },
                text = {
                    Text(
                        tr("This erases every transaction, saved SMS copy, category, rule, budget and setting, and destroys the encryption key. ") +
                            tr("It can't be undone.\n\nYour SMS inbox isn't touched. You can set Owl Tracker up again straight away.")
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (secure) platform.authenticate(tr("Confirm reset"), tr("Confirm it's you to erase Owl Tracker"), onSuccess = { vm.performReset() }, onFail = { })
                            else vm.performReset()
                        },
                        modifier = Modifier.testTag("confirm_reset"),
                    ) {
                        Text(if (secure) tr("Confirm it's you") else tr("Erase everything"), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.ExtraBold)
                    }
                },
                dismissButton = { TextButton(onClick = { vm.dismissConfirm() }) { Text(tr("Cancel")) } },
            )
        }
        null -> Unit
    }
}

private val TABS = listOf(
    Triple(Tab.HOME, tr("Home"), Screen.HOME),
    Triple(Tab.ACTIVITY, tr("Activity"), Screen.ACTIVITY),
    Triple(Tab.BUDGETS, tr("Budgets"), Screen.BUDGETS),
    Triple(Tab.MORE, tr("Bills"), Screen.MORE),
)

/**
 * The bottom bar, in clay: one moulded pill floating above the bottom edge, the open tab pressed into it, and the
 * glossy mango Add button rising out of its middle.
 */
@Composable
private fun MangoTabBar(vm: AppViewModel, current: Tab) {
    val brand = com.owl.tracker.ui.theme.LocalBrand.current
    val icons = mapOf(Tab.HOME to Ic.home, Tab.ACTIVITY to Ic.list, Tab.BUDGETS to Ic.wallet, Tab.MORE to Ic.calendar)
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
        com.owl.tracker.ui.theme.ClaySurface(RoundedCornerShape(30.dp), Modifier.fillMaxWidth(), color = brand.bar, elevation = 16.dp) {
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().height(70.dp).padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TABS.forEachIndexed { i, (t, label, target) ->
                    if (i == 2) androidx.compose.foundation.layout.Spacer(Modifier.width(78.dp))
                    val on = t == current
                    val tint by androidx.compose.animation.animateColorAsState(if (on) brand.barActive else brand.barIdle, label = "tab")
                    val shape = RoundedCornerShape(22.dp)
                    androidx.compose.foundation.layout.Column(
                        Modifier.weight(1f).fillMaxHeight().padding(horizontal = 2.dp)
                            .then(if (on) Modifier.clay(shape, brand.clay, brand.clay.pressed, pressed = true) else Modifier.clip(shape))
                            .selectable(selected = on, role = androidx.compose.ui.semantics.Role.Tab) {
                                if (target == Screen.ACTIVITY) vm.showActivity() else vm.go(target)
                            }
                            .testTag("tab_${t.name.lowercase()}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    ) {
                        Icon(icons.getValue(t), contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                        // Big text: the labels grow a little, then get smaller to fit, never "Activi / y"
                        com.owl.tracker.ui.components.CapFontScale(1.2f) {
                            com.owl.tracker.ui.components.FitText(
                                label, style = MaterialTheme.typography.labelMedium, color = tint, fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Bold,
                                minScale = 0.7f,
                            )
                        }
                    }
                }
            }
        }
        AddButton(
            onClick = { vm.openSheet(Sheet.AddExpense) },
            ring = brand.bar,
            modifier = Modifier.align(Alignment.TopCenter).offset(y = (-30).dp),
        )
    }
}

/** The Add button: a glossy mango ball with a highlight and its shadow, ringed in the bar's colour. */
@Composable
private fun AddButton(onClick: () -> Unit, ring: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    val brand = com.owl.tracker.ui.theme.LocalBrand.current
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.92f else 1f, label = "press")
    Box(
        modifier.size(74.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(14.dp, androidx.compose.foundation.shape.CircleShape, ambientColor = brand.add[2], spotColor = brand.add[2])
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(ring)
            .padding(5.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(com.owl.tracker.ui.theme.LocalBrand.current.add.let { a -> androidx.compose.runtime.remember(a) { com.owl.tracker.ui.theme.sphereBrush(a) } })
            .drawBehind {
                // Shade underneath and a bright spot up top, so it reads as a ball
                drawCircle(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0.55f to androidx.compose.ui.graphics.Color.Transparent,
                        1f to androidx.compose.ui.graphics.Color(0x66964600),
                    ),
                )
                drawOval(
                    androidx.compose.ui.graphics.Color.White.copy(alpha = 0.55f),
                    topLeft = androidx.compose.ui.geometry.Offset(size.width * 0.22f, size.height * 0.1f),
                    size = androidx.compose.ui.geometry.Size(size.width * 0.34f, size.height * 0.2f),
                )
            }
            .clickable(interactionSource = press, indication = androidx.compose.material3.ripple(), role = androidx.compose.ui.semantics.Role.Button, onClickLabel = tr("Add expense")) { onClick() }
            .semantics { contentDescription = tr("Add expense") }
            .testTag("add_expense"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Ic.plus, contentDescription = null, tint = brand.onAdd, modifier = Modifier.size(32.dp))
    }
}

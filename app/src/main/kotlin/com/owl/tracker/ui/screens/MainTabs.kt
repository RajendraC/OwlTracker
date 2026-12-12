package com.owl.tracker.ui.screens

import com.owl.tracker.i18n.tr
import com.owl.tracker.i18n.trn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.owl.tracker.core.BudgetState
import com.owl.tracker.core.Direction
import com.owl.tracker.core.Money
import com.owl.tracker.data.Category
import com.owl.tracker.data.Schema
import com.owl.tracker.data.Txn
import com.owl.tracker.licence.Access
import com.owl.tracker.licence.UnlockStore
import com.owl.tracker.ui.ActivityFilter
import com.owl.tracker.ui.AppViewModel
import com.owl.tracker.ui.Screen
import com.owl.tracker.ui.Sheet
import com.owl.tracker.ui.components.trendOf
import com.owl.tracker.ui.components.CategoryTile
import com.owl.tracker.ui.components.DayFilterBar
import com.owl.tracker.ui.components.Divider
import com.owl.tracker.ui.components.LevelLegend
import com.owl.tracker.ui.components.MonthCalendarCard
import com.owl.tracker.ui.components.WeekDaysRow
import com.owl.tracker.ui.components.Donut
import com.owl.tracker.ui.components.DonutSlice
import com.owl.tracker.ui.components.Dot
import com.owl.tracker.ui.components.Gap
import com.owl.tracker.ui.components.IconTile
import com.owl.tracker.ui.components.MerchantAvatar
import com.owl.tracker.ui.components.NavRow
import com.owl.tracker.ui.components.PaceBar
import com.owl.tracker.ui.components.Panel
import com.owl.tracker.ui.components.ScreenHeader
import com.owl.tracker.ui.components.SectionLabel
import com.owl.tracker.ui.components.StatusPill
import com.owl.tracker.ui.scene.CategoryScene
import com.owl.tracker.ui.scene.Scenes
import com.owl.tracker.ui.theme.Ic
import com.owl.tracker.ui.theme.LocalBrand
import com.owl.tracker.ui.theme.clay
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.translate
import com.owl.tracker.ui.theme.LocalStatusColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

// ======================= HOME =======================

/** A quiet reminder while the free trial runs. */
@Composable
private fun TrialBanner(daysLeft: Int, price: String, lifePrice: String, onUnlock: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primaryContainer)
            .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp).testTag("trial_banner"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Ic.calendar, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(tr("Free trial: {0} left", daysText(daysLeft)), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(tr("Then {0} a year, or {1} once", price, lifePrice), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        TextButton(onClick = onUnlock) { Text(tr("Unlock")) }
    }
}

/** After the trial, or when the subscription ended: read-only until a subscription starts or lifetime is bought. */
@Composable
private fun TrialEndedBanner(price: String, lifePrice: String, lapsed: Boolean, onUnlock: () -> Unit) {
    val sc = LocalStatusColors.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(sc.warnBg).padding(16.dp).testTag("trial_ended_banner")) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Ic.lock, contentDescription = null, tint = sc.warnFg, modifier = Modifier.size(22.dp))
            Column {
                Text(if (lapsed) tr("Your subscription has ended") else tr("Your free trial has ended"), style = MaterialTheme.typography.titleMedium, color = sc.warnFg)
                Text(
                    tr("You can still see everything here. Subscribe for {0} a year, or pay {1} once, to import new SMS, add expenses and change budgets.", price, lifePrice),
                    style = MaterialTheme.typography.bodySmall, color = sc.warnFg,
                )
            }
        }
        Gap(10.dp)
        Button(onClick = onUnlock, modifier = Modifier.fillMaxWidth().testTag("trial_ended_unlock")) { Text(tr("See ways to unlock")) }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(vm: AppViewModel) {
    val d by vm.dashboard.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val canForward by vm.canGoForward.collectAsStateWithLifecycle()
    val access by vm.access.collectAsStateWithLifecycle()
    val store by vm.store.collectAsStateWithLifecycle()
    val plan by vm.savingPlan.collectAsStateWithLifecycle()
    val monthTxns by vm.periodTxns.collectAsStateWithLifecycle()
    val mode by vm.homeMode.collectAsStateWithLifecycle()
    val weekView by vm.weekView.collectAsStateWithLifecycle()
    val canForwardWeek by vm.canGoForwardWeek.collectAsStateWithLifecycle()
    val hist by vm.monthHistory.collectAsStateWithLifecycle()
    val budgetMap by vm.budgets.collectAsStateWithLifecycle()
    val dash = d ?: return
    val catMap = cats.associateBy { it.id }
    val sc = LocalStatusColors.current
    val side = Modifier.padding(horizontal = 16.dp)
    val today = vm.today()

    // A week at a time, or the month with its calendar; either can be narrowed to one day
    val week = weekView.takeIf { mode == com.owl.tracker.ui.HomeMode.WEEK }
    val weekMode = mode == com.owl.tracker.ui.HomeMode.WEEK
    val scopeKey = if (weekMode) "w" + (week?.start ?: "") else "m" + dash.period.start
    var pickedIso by androidx.compose.runtime.saveable.rememberSaveable(scopeKey) { androidx.compose.runtime.mutableStateOf<String?>(null) }
    val picked = pickedIso?.let { LocalDate.parse(it) }
    fun pick(day: LocalDate) { pickedIso = if (pickedIso == day.toString()) null else day.toString() }
    val calendar = remember(dash, monthTxns, cats, weekMode) { if (weekMode) null else vm.monthCalendar(dash, monthTxns, cats) }
    val pickedTotal = picked?.let { p -> (week?.days ?: calendar?.rows?.flatMap { it.days }?.filterNotNull()).orEmpty().firstOrNull { it.date == p } }
    val baseTxns = if (weekMode) week?.txns.orEmpty() else monthTxns
    val txns = remember(baseTxns, picked) { if (picked == null) baseTxns else baseTxns.filter { vm.dateOf(it.occurredAt) == picked } }
    val wholeMonth = !weekMode && picked == null
    val ringKey = scopeKey + (pickedIso ?: "")

    // Drilling down on Home: a group, then one of its categories (or a category on its own), then one of its merchants
    // (back up with the arrow or the phone's Back)
    val tree = remember(cats) { com.owl.tracker.data.CategoryTree(cats) }
    var openGroup by androidx.compose.runtime.saveable.rememberSaveable(ringKey) { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var openCat by androidx.compose.runtime.saveable.rememberSaveable(ringKey) { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var openMerchant by androidx.compose.runtime.saveable.rememberSaveable(ringKey) { androidx.compose.runtime.mutableStateOf<String?>(null) }
    fun ringUp() { if (openMerchant != null) openMerchant = null else if (openCat != null) openCat = null else openGroup = null }
    androidx.activity.compose.BackHandler(enabled = openCat != null || openGroup != null) { ringUp() }
    // The Paid by tab: the card or account opened in it
    var openPaid by androidx.compose.runtime.saveable.rememberSaveable(ringKey) { androidx.compose.runtime.mutableStateOf<String?>(null) }
    val whereView by vm.whereView.collectAsStateWithLifecycle()
    val appUpdate by vm.appUpdate.collectAsStateWithLifecycle()
    val whatsNew by vm.whatsNew.collectAsStateWithLifecycle()
    var recapTick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val recapOffer = recapTick.let { vm.recapOffer(settings) }
    val streak by vm.streaks.collectAsStateWithLifecycle()
    var noSpendTick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val noSpendYesterday = noSpendTick.let { vm.noSpendYesterday(streak) }
    val showStreak = streak != null && calendar != null && dash.isCurrent
    val billsPic by vm.billsPicture.collectAsStateWithLifecycle()
    val dueSoon = remember(billsPic, today) { billsPic.dueBetween(today, today.plusDays(31)) }
    val goals by vm.goals.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(goals.size, settings?.budgetStartDay) { if (goals.isNotEmpty()) vm.loadLeftover() }
    var leftoverTick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var reportTick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val reportOffer = reportTick.let { vm.reportOffer(settings) }
    val leftover = leftoverTick.let { vm.leftoverOffer(settings, goals) }
    // Salary day: worked out when Home opens, and again when the card changes
    androidx.compose.runtime.LaunchedEffect(dash.period.start, settings?.budgetStartDay) { vm.loadSalaries() }
    val salaryTick by vm.salaryTick.collectAsStateWithLifecycle()
    val salary = salaryTick.let { if (dash.isCurrent) vm.salaryOffer(settings, goals) else null }
    // Event budgets: the ones on now or soon, a wrap-up after one ends, and an offer before Diwali or Christmas
    val eventMap by vm.eventStatus.collectAsStateWithLifecycle()
    val eventTick by vm.eventTick.collectAsStateWithLifecycle()
    val homeEvents = if (dash.isCurrent) vm.eventsOnHome(eventMap) else emptyList()
    val eventWrap = eventTick.let { if (dash.isCurrent) vm.eventWrap(eventMap, goals) else null }
    val festival = eventTick.let { if (dash.isCurrent) vm.festivalOffer(eventMap) else null }
    val houseNow by vm.houseView.collectAsStateWithLifecycle()
    val house = houseNow?.takeIf { dash.isCurrent }
    var askNudges by remember(settings?.onboarded) { androidx.compose.runtime.mutableStateOf(vm.askForNudges(settings)) }
    val paidTab = wholeMonth && whereView == "paid" && openGroup == null && openCat == null
    androidx.activity.compose.BackHandler(enabled = paidTab && openPaid != null) { openPaid = null }
    androidx.activity.compose.BackHandler(enabled = openCat == null && openGroup == null && picked != null) { pickedIso = null }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // What's changing: this month on Home, when the months behind it show something moving
    val changes = hist?.takeIf { wholeMonth && dash.isCurrent && it.hasData }
    val showChanges = remember(changes, cats) {
        val ok = cats.filter { it.countsAsSpend && !it.archived && it.parent == null }.map { it.id }.toSet()
        changes != null && com.owl.tracker.core.Trends.biggestMoves(changes.byCategory.filterKeys { it in ok }).isNotEmpty()
    }
    // 2.9: bank payments the owl couldn't sort, for when the app picked them up itself (no notification then)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var sortTick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val toSort by androidx.compose.runtime.produceState(emptyList<Pair<com.owl.tracker.data.Txn, List<com.owl.tracker.data.Category>>>(), dash, sortTick) {
        value = if (AppViewModel.homeOffersOn && dash.isCurrent && com.owl.tracker.nudge.Nudges.isOn(ctx, com.owl.tracker.nudge.Nudges.SORT))
            runCatching { com.owl.tracker.nudge.PaymentChecks.waiting(ctx) }.getOrDefault(emptyList()) else emptyList()
    }
    // 2.11: a bigger restaurant or food-app bill the app picked up itself: shared? And what friends owe you.
    val sharedAsk by androidx.compose.runtime.produceState(emptyList<com.owl.tracker.data.Txn>(), dash, sortTick) {
        value = if (AppViewModel.homeOffersOn && dash.isCurrent) runCatching { com.owl.tracker.nudge.SharedBills.waiting(ctx) }.getOrDefault(emptyList()) else emptyList()
    }
    val owed by androidx.compose.runtime.produceState(emptyList<com.owl.tracker.nudge.SharedBills.Bill>() to emptyList<com.owl.tracker.nudge.SharedBills.Match>(), dash, sortTick) {
        value = runCatching { com.owl.tracker.nudge.SharedBills.owed(ctx) to com.owl.tracker.nudge.SharedBills.paybacks(ctx) }.getOrDefault(emptyList<com.owl.tracker.nudge.SharedBills.Bill>() to emptyList())
    }
    // 2.14: money gone with no message for it; and, until answered, reading payment app notifications
    val resumeTick = rememberResumeTick()
    val noSmsGap by androidx.compose.runtime.produceState<com.owl.tracker.sms.NoSmsGap.Gap?>(null, dash, sortTick) {
        value = if (AppViewModel.homeOffersOn && dash.isCurrent) runCatching { com.owl.tracker.sms.NoSmsGap.now(ctx) }.getOrNull() else null
    }
    val askPayNotifs = androidx.compose.runtime.remember(sortTick, resumeTick) {
        AppViewModel.homeOffersOn && !com.owl.tracker.sms.PayNotifs.granted(ctx) && !com.owl.tracker.sms.PayNotifs.asked(ctx)
    }
    // 2.12: a payment that may be one of your bills; a bill gone past its date with nothing seen
    val billAsks by androidx.compose.runtime.produceState(emptyList<com.owl.tracker.nudge.BillChecks.Ask>(), dash, sortTick) {
        value = if (AppViewModel.homeOffersOn && dash.isCurrent) runCatching { com.owl.tracker.nudge.BillChecks.asks(ctx) }.getOrDefault(emptyList()) else emptyList()
    }
    val billMissed by androidx.compose.runtime.produceState(emptyList<com.owl.tracker.nudge.BillChecks.Missed>(), dash, sortTick) {
        value = if (AppViewModel.homeOffersOn && dash.isCurrent) runCatching { com.owl.tracker.nudge.BillChecks.missed(ctx) }.getOrDefault(emptyList()) else emptyList()
    }
    // 1.9.55: the small things in one card you swipe through, the most urgent first
    val notes = buildList {
        toSort.firstOrNull()?.let { (t, picks) -> add(OwlNote("sort") { m -> SortNote(vm, t, picks, toSort.size, { sortTick++ }, m) }) }
        noSmsGap?.let { g -> add(OwlNote("nosms_gap") { m -> NoSmsGapNote(vm, g, { sortTick++ }, m) }) }
        if (askPayNotifs) add(OwlNote("paynotifs") { m -> PayNotifsAskNote(vm, { sortTick++ }, m) })
        billMissed.firstOrNull()?.let { b -> add(OwlNote("bill_missed") { m -> MissedBillNote(vm, b, { sortTick++ }, m) }) }
        billAsks.firstOrNull()?.let { a -> add(OwlNote("bill_ask") { m -> BillAskNote(vm, a, { sortTick++ }, m) }) }
        sharedAsk.firstOrNull()?.let { t -> add(OwlNote("shared") { m -> SharedAskNote(vm, t, { sortTick++ }, m) }) }
        if (owed.first.isNotEmpty()) add(OwlNote("owed") { m -> OwedNote(vm, owed.first, owed.second, { sortTick++ }, m) })
        if (dash.isCurrent) dueSoon.filter { it.date == today || it.date == today.plusDays(1) }.take(2).forEach { b ->
            add(OwlNote("bill_${b.id}") { m -> BillDueNote(vm, b, today, m) })
        }
        if (dash.isCurrent) goals.filter { it.onTrack(dash.period.start, dash.period.endExclusive) == false }.take(2).forEach { g ->
            val still = g.stillThisMonth(dash.period.start, dash.period.endExclusive)
            if (still > 0) add(OwlNote("goal_${g.id}") { m -> GoalBehindNote(vm, g, still, m) })
        }
        // Salary day: put some aside, and start budget months then
        salary?.let { o -> add(OwlNote("salary") { m -> SalaryCard(vm, o, settings?.budgetStartDay ?: 1, m) }) }
        // Last month's leftover, offered to the first goal not yet full (once)
        leftover?.let { (p, left) ->
            val goal = goals.first { !it.done }
            add(OwlNote("leftover") { m ->
                LeftoverCard(com.owl.tracker.nudge.Nudges.monthName(p), left, goal, {
                    vm.dismissLeftover(p); leftoverTick++
                    vm.openSheet(Sheet.GoalAdd(goal.id, minOf(left, goal.targetPaise - goal.savedPaise)))
                }, { vm.dismissLeftover(p); leftoverTick++ }, m)
            })
        }
        // Android 13+: ask once whether the owl may nudge
        if (askNudges) add(OwlNote("nudge_ask") { m -> NudgeAskCard({ vm.nudgeAskDone(); askNudges = false }, m) })
        eventWrap?.let { w -> add(OwlNote("event_wrap") { m -> EventWrapCard(vm, w, m) }) }
        festival?.let { f -> add(OwlNote("festival") { m -> FestivalOfferCard(vm, f, m) }) }
        house?.let { v -> add(OwlNote("house") { m -> HouseHomeCard(vm, v, m) }) }
        // Nothing went out yesterday: a little celebration (once)
        noSpendYesterday?.let { d -> add(OwlNote("no_spend_yesterday") { m -> NoSpendCard(streak?.info?.noSpendThisMonth ?: 1, { vm.dismissNoSpend(d); noSpendTick++ }, m) }) }
        // The month just ended, in a few cards (its first week only); from the 2nd, last month's report
        recapOffer?.let { p -> add(OwlNote("recap_offer") { m -> RecapOfferCard(com.owl.tracker.nudge.Nudges.monthName(p), { vm.openRecap(p); recapTick++ }, { vm.dismissRecapOffer(p); recapTick++ }, m) }) }
        reportOffer?.let { month -> add(OwlNote("report_offer") { m -> ReportOfferCard(vm, month, { vm.shareMonthly(); reportTick++ }, { vm.reportOfferDone(); reportTick++ }, m) }) }
        // The categories that moved most over the last months
        if (showChanges && changes != null) add(OwlNote("changes") { m -> WhatsChangingCard(changes, cats, budgetMap, vm, m) })
    }
    // Where "Where it went" sits in the list, to scroll to it from the budget circle
    val whereIndex = 1 + (if (appUpdate != com.owl.tracker.update.UpdateUi.None) 1 else 0) + (if (whatsNew != null) 1 else 0) +
        (if (notes.isNotEmpty()) 1 else 0) + homeEvents.size +
        (if (access is Access.Trial || !access.canEdit) 1 else 0) +
        (if (settings?.sampleData == true) 1 else 0) + (if (settings?.smsEnabled == false && settings?.sampleData != true) 1 else 0) +
        (if (calendar != null) 1 else 0) +
        (if (pickedTotal != null && weekMode) 1 else 0)
    // The list runs up behind the status bar: once the header has gone, a band of the background colour keeps
    // the status bar readable, and a card scrolled to stops just below it
    val density = androidx.compose.ui.platform.LocalDensity.current
    val topInset = androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(density)
    var headerPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    fun openCategory(category: String?) {
        if (category != null) {
            val top = tree.top(category)
            when {
                top != category -> { openGroup = top; openCat = category }
                tree.isGroup(category) -> { openGroup = category; openCat = null }
                else -> { openGroup = null; openCat = category }
            }
            openMerchant = null
        }
        scope.launch { listState.animateScrollToItem(whereIndex, -(topInset + with(density) { 8.dp.roundToPx() })) }
    }
    // A split payment counts as its parts, each in its own category
    // 2.3: investing is kept apart: not in "Where it went" on Home (it has its own ring)
    val spending = remember(txns, catMap) { txns.flatMap { it.portions() }.filter { vm.counts(it, catMap) && !vm.investing(it, catMap) } }
    // Each category's merchants and their totals, biggest first
    val merchantsOf = remember(spending) {
        spending.groupBy { it.categoryId }.mapValues { (_, list) ->
            list.groupBy { it.merchantKey }
                .map { (k, l) -> com.owl.tracker.ui.components.RingMerchant(k, l.maxBy { it.occurredAt }.merchantName, l.sumOf { it.amountPaise }) }
                .sortedByDescending { it.paise }
        }
    }
    val ringMerchants = openCat?.let { merchantsOf[it] }.orEmpty()
    val ringPayments = if (openCat == null || openMerchant == null) emptyList() else
        txns.flatMap { it.portions() }.filter { it.categoryId == openCat && it.merchantKey == openMerchant }.sortedByDescending { it.occurredAt }
    val budgetOf = dash.categoryRows.associateBy { it.category.id }
    // "Where it went" for a week or a day: worked out from its own payments. By group, with what's inside each.
    val scopeRolled = remember(txns, cats, wholeMonth, dash) {
        if (wholeMonth) dash.byCategory to dash.children else com.owl.tracker.ui.rollUp(spending, cats)
    }
    val scopeCategories = scopeRolled.first
    val scopeChildren = scopeRolled.second
    val scopeSpent = scopeCategories.sumOf { it.paise }
    // A group's picture is drawn from the merchants of all its categories
    val merchantsOfGroup = remember(spending, tree) {
        spending.groupBy { tree.top(it.categoryId) }.mapValues { (_, list) ->
            list.groupBy { it.merchantKey }.map { (_, l) -> l.maxBy { it.occurredAt }.merchantName to l.sumOf { it.amountPaise } }.sortedByDescending { it.second }
        }
    }
    fun sceneFor(cat: Category, spent: Long) = Scenes.forCategory(
        cat, spent, budgetOf[cat.id]?.limit, dash.overall, dash.spent,
        if (tree.isGroup(cat.id)) merchantsOfGroup[cat.id].orEmpty() else merchantsOf[cat.id].orEmpty().map { it.name to it.paise },
    )

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag("home"), state = listState, contentPadding = PaddingValues(bottom = 44.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // The mango header, with the budget card resting on its lower edge
            item(key = "top") {
                Column {
                    HomeHeader(vm, dash, canForward, weekMode, week, canForwardWeek, Modifier.onSizeChanged { headerPx = it.height })
                    when {
                        !weekMode -> BudgetCard(vm, dash, plan, ::openCategory, Modifier.padding(horizontal = 14.dp).pullUp(76.dp))
                        week != null -> WeekCard(vm, week, picked, ::pick, Modifier.padding(horizontal = 14.dp).pullUp(76.dp))
                        // The week's payments are still being read
                        else -> com.owl.tracker.ui.theme.ClaySurface(RoundedCornerShape(36.dp), Modifier.padding(horizontal = 14.dp).pullUp(76.dp).fillMaxWidth().heightIn(min = 300.dp), elevation = 18.dp) {}
                    }
                }
            }

            // Under the budget card: a new version from Google Play, or What's new after updating
            if (appUpdate != com.owl.tracker.update.UpdateUi.None) item(key = "update") {
                UpdateCard(appUpdate, vm::updateNow, vm::updateLater, vm::restartToUpdate, side, onOpenPlay = vm::finishUpdateInPlay)
            }
            whatsNew?.let { v -> item(key = "whats_new") { WhatsNewCard(v, vm::closeWhatsNew, side) } }
            if (notes.isNotEmpty()) item(key = "owl_notes") { OwlNotes(notes) }
            homeEvents.forEach { st -> item(key = "event_${st.event.id}") { EventHomeCard(vm, st, side) } }

            when (val a = access) {
                is Access.Trial -> item { Box(side) { TrialBanner(a.daysLeft, store.price ?: UnlockStore.FALLBACK_PRICE, store.lifetimePrice ?: UnlockStore.FALLBACK_LIFETIME_PRICE) { vm.openUnlock() } } }
                Access.TrialEnded, Access.Lapsed -> item { Box(side) { TrialEndedBanner(store.price ?: UnlockStore.FALLBACK_PRICE, store.lifetimePrice ?: UnlockStore.FALLBACK_LIFETIME_PRICE, a == Access.Lapsed) { vm.openUnlock() } } }
                Access.Unlocked -> Unit
            }

            if (settings?.sampleData == true) item {
                Panel(modifier = side.testTag("sample_banner")) {
                    Text(tr("You're looking at sample data"), style = MaterialTheme.typography.titleSmall)
                    Text(
                        tr("These transactions are built-in examples. Reset Owl Tracker to start with your own SMS."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Gap(10.dp)
                    OutlinedButton(onClick = { vm.requestReset() }, modifier = Modifier.fillMaxWidth()) { Text(tr("Reset and use my SMS")) }
                }
            }

            if (settings?.smsEnabled == false && settings?.sampleData != true) item {
                Panel(modifier = side) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconTile(Ic.message, MaterialTheme.colorScheme.onSurfaceVariant, MaterialTheme.colorScheme.surfaceVariant)
                        Column(Modifier.weight(1f)) {
                            Text(tr("SMS import is off"), style = MaterialTheme.typography.titleSmall)
                            Text(tr("You're in manual mode. Add expenses with +, or turn on SMS import."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Gap(10.dp)
                    OutlinedButton(onClick = { vm.go(Screen.DISCLOSURE) }, modifier = Modifier.fillMaxWidth()) { Text(tr("Turn on SMS import")) }
                }
            }

            // Round 27 B: one slim line, not a card per budget; the line and the Over budget figure open the sheet with them all

            // After the alerts, the month as a calendar, a row a week: tap a day for its payments, a week's total for the week
            if (calendar != null) item(key = "calendar") {
                // A tap on a day narrows "Where it went" (owl, orbit and list) to that day; tap it again for the month
                // 2.1 (the user's option 1): the streak and what was invested are the calendar's last row, each to its own place
                val mm by vm.moneyMoves.collectAsStateWithLifecycle()
                MonthCalendarCard(calendar.title, calendar.rows, calendar.share, picked, today, ::pick, { start -> vm.openWeek(start) }, side, calendar.firstDay, calendar.setAside,
                    streakDays = streak?.takeIf { showStreak }?.info?.days, invested = 0,
                    onStreak = { vm.go(Screen.STREAKS) }, onInvested = { openCategory(com.owl.tracker.core.Cat.INVESTMENTS) })
            }

            // One day picked: everything below is about that day
            if (pickedTotal != null && weekMode) item(key = "day_filter") {
                DayFilterBar(
                    pickedTotal, txns.size, week?.share ?: calendar?.share, today, { pickedIso = null }, side,
                )
            }

            // Round 28 B6: no row of pictures; the picture shows in the card beside the ring when a slice is tapped

            // "Where it went": touch the ring, open a category, then a merchant's payments
            item(key = "where") {
                Box(side) {
                    if (scopeCategories.isEmpty()) {
                        Panel {
                            Text(tr("Where it went"), style = MaterialTheme.typography.titleMedium)
                            Text(
                                when {
                                    picked != null -> tr("Nothing spent on {0}.", com.owl.tracker.ui.components.dayTitle(picked))
                                    weekMode -> tr("Nothing spent this week.")
                                    else -> tr("Nothing spent yet this month.")
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        com.owl.tracker.ui.components.DrillRingCard(
                            title = when {
                                picked != null && !weekMode -> tr("Where it went")
                                picked != null -> tr("Where it went on {0}", com.owl.tracker.ui.components.dayTitle(picked))
                                weekMode -> tr("Where it went this week").takeIf { week?.isCurrent == true } ?: tr("Where it went that week")
                                else -> tr("Where it went")
                            },
                            categories = scopeCategories.map { cs ->
                                val row = budgetOf[cs.category.id].takeIf { wholeMonth }
                                val pct = (cs.paise * 100 / scopeSpent.coerceAtLeast(1)).toInt()
                                com.owl.tracker.ui.components.RingCategory(
                                    cs.category.id, cs.category.name, Color(cs.category.color), cs.paise,
                                    note = "$pct%" + when {
                                        row == null -> ""
                                        row.spent > row.limit -> tr(" · {0} over its budget", Money.formatInr(row.spent - row.limit))
                                        else -> tr(" · {0} left of {1}", Money.formatInr(row.limit - row.spent), Money.formatInr(row.limit))
                                    },
                                    warn = row != null && row.spent > row.limit,
                                    // A group: what it's made of, biggest first
                                    inside = scopeChildren[cs.category.id]?.takeIf { it.isNotEmpty() }?.let { list ->
                                        list.take(3).joinToString(" · ") { ch ->
                                            (if (ch.category.id == cs.category.id) tr("Not sorted") else ch.category.name) + " " + Money.formatShort(ch.paise)
                                        } + if (list.size > 3) tr(" · +{0} more", list.size - 3) else ""
                                    },
                                )
                            },
                            pickedCategory = openCat,
                            pickedMerchant = openMerchant,
                            pickedGroup = openGroup,
                            groups = scopeChildren.mapValues { (groupId, list) ->
                                list.map { cs ->
                                    val names = merchantsOf[cs.category.id].orEmpty().take(3).joinToString { it.name }
                                    if (cs.category.id == groupId) com.owl.tracker.ui.components.RingCategory(
                                        groupId, tr("Not sorted yet"), Color(0xFFB9A58F), cs.paise,
                                        note = names.ifEmpty { tr("Pick what these were") },
                                    ) else com.owl.tracker.ui.components.RingCategory(cs.category.id, cs.category.name, Color(cs.category.color), cs.paise, note = names.ifEmpty { null })
                                }
                            },
                            onUp = ::ringUp,
                            onSort = { groupId ->
                                txns.filter { it.categoryId == groupId && !it.isMoneyIn }.maxByOrNull { it.occurredAt }
                                    ?.let { vm.openSheet(Sheet.CategoryPick(it.id)) }
                            },
                            merchants = ringMerchants,
                            payments = ringPayments,
                            paymentCount = ringPayments.size,
                            sweepKey = ringKey,
                            appIcons = vm.appIcons,
                            catMap = catMap,
                            dayText = { t -> dayLabel(vm, vm.dateOf(t.occurredAt)) },
                            onCategory = { id ->
                                when {
                                    // A group: open it into its categories
                                    openGroup == null && openCat == null && scopeChildren.containsKey(id) -> openGroup = id
                                    // In an open group: one of its categories (or the payments not sorted yet)
                                    openGroup != null && openCat == null -> openCat = id
                                    else -> openCat = if (openCat == id) null else id
                                }
                                openMerchant = null
                            },
                            onMerchant = { k -> openMerchant = if (openMerchant == k) null else k },
                            onPayment = { t -> vm.openSheet(Sheet.TxnDetail(t.id)) },
                            headerAction = {
                                // One day picked from the calendar: a chip says which, and ✕ goes back to the month
                                if (picked != null && !weekMode) androidx.compose.material3.InputChip(
                                    selected = true, onClick = { pickedIso = null },
                                    label = { Text(com.owl.tracker.ui.components.dayTitle(picked), fontWeight = FontWeight.ExtraBold) },
                                    trailingIcon = { Icon(Ic.close, contentDescription = tr("Show the whole month"), modifier = Modifier.size(16.dp)) },
                                    modifier = Modifier.testTag("where_day"),
                                ) else TextButton(onClick = { vm.showActivity() }) { Text(tr("See all")) }
                            },
                            moods = remember(dash, budgetOf, scopeCategories, picked, week, calendar, pickedTotal) {
                                when {
                                    wholeMonth -> ringMoods(dash, budgetOf)
                                    // A day from the month's calendar: the owl weighs it like its glass, everyday spending
                                    // (EMIs and rent left out) against the day's share after EMIs and rent
                                    picked != null && calendar != null -> vm.dayShares(picked).let { (_, cats) ->
                                        val everyday = pickedTotal?.everydayPaise ?: scopeSpent
                                        scopeMoods(com.owl.tracker.ui.components.dayTitle(picked), everyday, scopeCategories, calendar.share.paise, cats, tr("the day"))
                                    }
                                    picked != null -> vm.dayShares(picked).let { (share, cats) ->
                                        scopeMoods(com.owl.tracker.ui.components.dayTitle(picked), scopeSpent, scopeCategories, share, cats, tr("the day"))
                                    }
                                    else -> scopeMoods(
                                        if (week?.isCurrent == true) tr("This week") else week?.label ?: "", scopeSpent, scopeCategories,
                                        week?.weekShare ?: 0L, week?.categoryShares.orEmpty(), tr("the week"),
                                    )
                                }
                            },
                            tiles = true,
                            sideBySide = true,
                            // 2.18 (the user's pick, 12 Dec): the whole month as jars with the owl, and a card a category
                            jars = if (!wholeMonth) {
                                // 2.18 (the user, 12 Dec): a week or a picked day as jars too, not coin stacks
                                val dayScope = picked != null
                                val start = picked ?: week?.start
                                if (start == null) null else {
                                    {
                                        val scope = if (dayScope) com.owl.tracker.ui.JarScope.DAY else com.owl.tracker.ui.JarScope.WEEK
                                        val day = when {
                                            dayScope -> 1
                                            week?.isCurrent == true -> (java.time.temporal.ChronoUnit.DAYS.between(start, today).toInt() + 1).coerceIn(1, 7)
                                            else -> 7
                                        }
                                        val shares = if (dayScope) vm.dayShares(start).second else week?.categoryShares.orEmpty()
                                        ScopeWhereJars(
                                            vm, scope, start, day, scopeCategories, scopeChildren, spending, shares, budgetMap, tree, catMap, ringKey,
                                            onOpen = { id ->
                                                if (scopeChildren.containsKey(id)) openGroup = id else openCat = id
                                                openMerchant = null
                                            },
                                        )
                                    }
                                }
                            } else {
                                {
                                    val cards = remember(scopeCategories, spending, txns, budgetOf, hist, dash, catMap) {
                                        val start = dash.period.start
                                        val days = java.time.temporal.ChronoUnit.DAYS.between(start, dash.period.endExclusive).toInt().coerceAtLeast(1)
                                        val day = if (dash.isCurrent) (java.time.temporal.ChronoUnit.DAYS.between(start, vm.today()).toInt() + 1).coerceIn(1, days) else days
                                        val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMM", com.owl.tracker.i18n.I18n.locale)
                                        val endLabel = dash.period.endExclusive.minusDays(1).format(fmt)
                                        val h = hist?.takeIf { it.hasData && dash.isCurrent }
                                        scopeCategories.map { cs ->
                                            val id = cs.category.id
                                            val group = tree.isGroup(id)
                                            val investment = cs.category.isInvestment
                                            val pool = if (investment) txns.flatMap { it.portions() }.filter { !it.isMoneyIn } else spending
                                            val pays = pool.filter { (if (group) tree.top(it.categoryId) else it.categoryId) == id }
                                            val daily = LongArray(days)
                                            pays.forEach { t ->
                                                val i = java.time.temporal.ChronoUnit.DAYS.between(start, vm.dateOf(t.occurredAt)).toInt()
                                                if (i in 0 until days) daily[i] += t.amountPaise
                                            }
                                            val payees = pays.groupBy { it.merchantKey }
                                                .map { (_, l) -> l.maxBy { it.occurredAt }.merchantName to l.sumOf { it.amountPaise } }
                                                .sortedByDescending { it.second }
                                            val limit = budgetOf[id]?.limit?.takeIf { it > 0 && !investment }
                                            val trend = h?.trendOf(id)
                                            val state = com.owl.tracker.ui.JarNotes.state(cs.paise, limit, day, days, investment)
                                            com.owl.tracker.ui.components.JarCard(
                                                id, cs.category.name, Color(cs.category.color), cs.paise, limit, state,
                                                daily.toList(), day, start.format(fmt), endLabel, payees.take(3),
                                                com.owl.tracker.ui.JarNotes.say(state, cs.paise, limit, day, days, endLabel, payees.firstOrNull(), trend?.second),
                                                com.owl.tracker.ui.JarNotes.mood(state, cs.paise, limit, trend?.second),
                                                trend?.first, trend?.second,
                                                inside = scopeChildren[id]?.takeIf { it.isNotEmpty() }?.let { list ->
                                                    list.take(3).joinToString(" · ") { ch ->
                                                        (if (ch.category.id == id) tr("Not sorted") else ch.category.name) + " " + Money.formatShort(ch.paise)
                                                    } + if (list.size > 3) tr(" · +{0} more", list.size - 3) else ""
                                                },
                                            )
                                        }.sortedWith(compareBy<com.owl.tracker.ui.components.JarCard>({
                                            when (it.state) {
                                                com.owl.tracker.ui.JarState.OVER -> 0; com.owl.tracker.ui.JarState.AHEAD -> 1
                                                else -> 2
                                            }
                                        }, { -it.paise }))
                                    }
                                    com.owl.tracker.ui.components.WhereJars(
                                        cards, hist?.takeIf { it.hasData && dash.isCurrent }, catMap, ringKey,
                                        onOpen = { id ->
                                            if (scopeChildren.containsKey(id)) openGroup = id else openCat = id
                                            openMerchant = null
                                        },
                                    )
                                }
                            },
                            // This month, with months behind it: small bars on every row and a 6 months tab
                            trends = hist?.takeIf { wholeMonth && dash.isCurrent && it.hasData }?.let { h ->
                                com.owl.tracker.ui.components.RingTrends(h, budgetMap, budgetMap[Schema.OVERALL], whereView == "six") { vm.setWhereSixMonths(it) }
                            },
                            // The whole month: a third tab, by the card or account it was paid from
                            paidBy = if (!wholeMonth) null else com.owl.tracker.ui.components.PaidByTab(
                                showing = whereView == "paid", opened = openPaid != null,
                                onShow = { on -> openPaid = null; vm.setWherePaidBy(on) },
                            ) {
                                val kinds = settings?.paidKinds.orEmpty()
                                val accounts = remember(txns, cats, kinds) { com.owl.tracker.ui.PaidBy.build(txns, cats, kinds) }
                                PaidByView(vm, accounts, openPaid, cats) { openPaid = it }
                            },
                            // The month's pictures say "of your month's budget", so they only show for the whole month
                            scene = if (!wholeMonth) null else { id ->
                                val cat = catMap[id]
                                // A group, a category on its own, or a category inside a group (not the payments not sorted yet)
                                val spent = dash.byCategory.firstOrNull { it.category.id == id }?.paise
                                    ?: dash.children.values.flatten().firstOrNull { it.category.id == id && id != openGroup }?.paise
                                if (cat != null && spent != null && !(openCat != null && openCat == openGroup)) {
                                    // 1.9.40: the month as a calendar under the weather, the owl walking it (was the category's picture)
                                    val limit = budgetOf[id]?.limit
                                    val today = if (dash.isCurrent) vm.today() else dash.period.endExclusive.minusDays(1)
                                    val wm = remember(id, spending, spent, limit, hist, today, cat.isInvestment) {
                                        val group = tree.isGroup(id)
                                        val daily = spending.filter { (if (group) tree.top(it.categoryId) else it.categoryId) == id }
                                            .groupBy { vm.dateOf(it.occurredAt) }.mapValues { (_, l) -> l.sumOf { it.amountPaise } }
                                        com.owl.tracker.ui.components.WeatherMonth.of(dash.period, today, daily, spent, limit, hist?.usual(id) ?: 0L, garden = cat.isInvestment)
                                    }
                                    // 1.9.43: a day with a mark picked shows that day's payments right under the calendar
                                    var calDay by remember(id, dash.period) { androidx.compose.runtime.mutableStateOf<LocalDate?>(null) }
                                    com.owl.tracker.ui.components.WeatherCalendar(
                                        id, cat.name, cat.icon, Color(cat.color), wm, spent, limit,
                                        picked = calDay, onPick = { calDay = it },
                                    )
                                    val day = calDay
                                    if (day != null) {
                                        val group = tree.isGroup(id)
                                        val dayPays = remember(id, day, spending) {
                                            spending.filter { (if (group) tree.top(it.categoryId) else it.categoryId) == id && vm.dateOf(it.occurredAt) == day }
                                                .sortedByDescending { it.occurredAt }
                                        }
                                        CalendarDayPayments(vm, day, dayPays, catMap) { calDay = null }
                                    }
                                }
                            },
                        )
                    }
                }
            }

            if (dash.reviewCount > 0) item {
                Panel(modifier = side, padding = 4.dp) {
                    NavRow(
                        Ic.info, tr("{0} {1} a quick look", dash.reviewCount, if (dash.reviewCount == 1) tr("transaction needs") else tr("transactions need")),
                        tr("Unsure matches wait here until you confirm"), iconTint = sc.warnFg, iconBg = sc.warnBg,
                    ) { vm.showActivity(filter = ActivityFilter.REVIEW) }
                }
            }


            // No Recent list on Home any more (the user, 20 Nov): every payment is in Activity. A week or a day still
            // lists its payments, as that view is about them.
            if (!wholeMonth) {
                // A day: every payment that day. A week: day by day, newest first.
                item(key = "payments_head") {
                    Column(side.testTag("day_payments")) {
                        Text(
                            when {
                                picked != null && txns.isEmpty() -> tr("Nothing on {0}", com.owl.tracker.ui.components.dayTitle(picked))
                                picked != null -> tr("Payments on {0}", com.owl.tracker.ui.components.dayTitle(picked))
                                else -> tr("Day by day")
                            },
                            style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp).semantics { heading() },
                        )
                        if (picked == null && txns.isEmpty()) {
                            Gap(8.dp)
                            Panel { Text(tr("No transactions this week."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
                val byDay = txns.groupBy { vm.dateOf(it.occurredAt) }.toSortedMap(compareByDescending<LocalDate> { it })
                byDay.forEach { (day, list) ->
                    if (picked == null) item(key = "day_head_$day") {
                        val spent = list.filter { vm.counts(it, catMap) }.sumOf { it.amountPaise }
                        Row(side.padding(start = 6.dp, end = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(dayLabel(vm, day), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                            Text(Money.formatInr(spent), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(list, key = { "pay_" + it.id }) { t ->
                        com.owl.tracker.ui.theme.ClaySurface(RoundedCornerShape(24.dp), side.fillMaxWidth(), elevation = 6.dp) {
                            Box(Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) { TxnRow(vm, t, catMap[t.categoryId], showDay = false) }
                        }
                    }
                }
            }

        }
        val covered by remember(headerPx, topInset) {
            androidx.compose.runtime.derivedStateOf {
                listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > (headerPx - topInset).coerceAtLeast(0)
            }
        }
        val scrim by androidx.compose.animation.core.animateFloatAsState(if (covered) 1f else 0f, label = "scrim")
        Box(
            Modifier.fillMaxWidth().windowInsetsTopHeight(androidx.compose.foundation.layout.WindowInsets.statusBars)
                .graphicsLayer { alpha = scrim }.background(MaterialTheme.colorScheme.background),
        )
    }
}


/** The day picked on a category's calendar: its total and payments, with a cross to go back to the whole month. */
@Composable
private fun CalendarDayPayments(vm: AppViewModel, day: LocalDate, pays: List<Txn>, catMap: Map<String, Category>, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 10.dp).testTag("cal_pick_payments")) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color(0xFF2B1A10)).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                com.owl.tracker.ui.components.dayTitle(day) + " · " + Money.formatInr(pays.sumOf { it.amountPaise }) + " · " +
                    trn(pays.size, "{0} payment", "{0} payments"),
                style = MaterialTheme.typography.labelLarge, color = Color(0xFFFFF3E0), modifier = Modifier.weight(1f).testTag("cal_pick_title"),
                maxLines = 2,
            )
            androidx.compose.material3.IconButton(onClick = onClose, modifier = Modifier.size(40.dp).testTag("cal_pick_close")) {
                Icon(Ic.close, contentDescription = tr("Show the whole month"), tint = Color(0xFFFFF3E0), modifier = Modifier.size(18.dp))
            }
        }
        pays.forEach { t -> TxnRow(vm, t, catMap[t.categoryId], showDay = false) }
    }
}


/** Lays the content out [by] higher than it would sit, and that much shorter, so it overlaps what's above. */
private fun Modifier.pullUp(by: androidx.compose.ui.unit.Dp) = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    val px = by.roundToPx()
    layout(p.width, (p.height - px).coerceAtLeast(0)) { p.place(0, -px) }
}

private fun greeting(): String = when (java.time.LocalTime.now().hour) {
    in 5..11 -> tr("Good morning")
    in 12..16 -> tr("Good afternoon")
    in 17..21 -> tr("Good evening")
    else -> tr("Hello")
}

/** Home's mango header: a greeting, the month, and the way to Reports. It runs up behind the status bar. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun HomeHeader(
    vm: AppViewModel, dash: com.owl.tracker.ui.Dashboard, canForward: Boolean, weekMode: Boolean, week: com.owl.tracker.ui.WeekView?,
    canForwardWeek: Boolean, modifier: Modifier = Modifier,
) {
    val brand = LocalBrand.current
    val dark = com.owl.tracker.ui.theme.LocalDarkTheme.current
    // Text straight on the header uses the header's own colours; anything on a clay pill (the Reports button,
    // the month picker, Month/Week) sits on the card colour, so it uses the card's text colours in every palette
    Box(modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(brand.header))) {
        // A soft sun in the corner
        androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
            val c = androidx.compose.ui.geometry.Offset(size.width - 24.dp.toPx(), 10.dp.toPx())
            val r = 150.dp.toPx()
            drawCircle(
                androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color.White.copy(alpha = if (dark) 0.10f else 0.75f), Color.White.copy(alpha = 0f)), c, r),
                r, c,
            )
            // Three layers of mango hills at the foot, each casting a soft shadow up onto the one behind
            val w = size.width
            val h = size.height
            val band = 92.dp.toPx()
            fun hill(top: Float, a: Float, b: Float, c2: Float) = androidx.compose.ui.graphics.Path().apply {
                val y0 = h - band
                moveTo(0f, y0 + band * top)
                cubicTo(w * 0.2f, y0 + band * (top - a), w * 0.38f, y0 + band * (top + b), w * 0.56f, y0 + band * (top - c2))
                cubicTo(w * 0.74f, y0 + band * (top - c2 - 0.08f), w * 0.88f, y0 + band * (top + 0.06f), w, y0 + band * (top - 0.04f))
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            listOf(hill(0.42f, 0.3f, 0.1f, 0.2f), hill(0.62f, 0.22f, 0.1f, 0.14f), hill(0.8f, 0.16f, 0.06f, 0.1f)).forEachIndexed { i, path ->
                for (k in 4 downTo 1) {
                    translate(top = -k * 1.2f.dp.toPx()) { drawPath(path, brand.clay.shadow.copy(alpha = 0.05f)) }
                }
                drawPath(path, brand.hills[i])
            }
        }
        // 2.7 (one owl on Home, 6 Dec): no round owl here any more (the owl sits on its branch above the card). The month is
        // the title: tap it for the months before; ‹ › step one at a time; Month | Week is a small switch beside them.
        Column(Modifier.statusBarsPadding().padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 96.dp)) {
            val forward = if (weekMode) canForwardWeek else canForward
            val unit = if (weekMode) "week" else "month"
            val periodText = if (weekMode) week?.label ?: "" else dash.label
            val subtitle = when {
                weekMode -> week?.title ?: tr("Week by week")
                !dash.isCurrent -> tr("Looking back")
                else -> tr("So far")
            }
            var months by remember { androidx.compose.runtime.mutableStateOf(false) }
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(greeting(), style = MaterialTheme.typography.labelLarge, color = brand.onHeaderSoft)
                    Row(
                        Modifier.clip(RoundedCornerShape(12.dp)).testTag("month_menu").then(if (!weekMode) Modifier.clickable(onClickLabel = tr("Pick a month")) { months = true } else Modifier),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        com.owl.tracker.ui.components.FirstThatFits(
                            shorterLabels(periodText), style = MaterialTheme.typography.headlineSmall, color = brand.onHeader,
                            modifier = Modifier.weight(1f, fill = false).semantics(mergeDescendants = true) { heading() }.testTag("period_label"),
                        )
                        if (!weekMode) Icon(Ic.chevDown, contentDescription = null, tint = brand.onHeader, modifier = Modifier.padding(start = 4.dp).size(22.dp))
                        androidx.compose.material3.DropdownMenu(expanded = months, onDismissRequest = { months = false }) {
                            vm.recentMonths().forEach { (off, label) ->
                                androidx.compose.material3.DropdownMenuItem(text = { Text(label) }, onClick = { months = false; vm.goToMonth(off) },
                                    modifier = Modifier.testTag("month_pick_${-off}"))
                            }
                        }
                    }
                }
                Box(
                    Modifier.size(48.dp).clay(CircleShape, brand.clay, elevation = 6.dp).clickable(onClickLabel = tr("Open Reports")) { vm.go(Screen.INSIGHTS) }
                        .semantics { contentDescription = tr("Reports") },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Ic.chart, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
                }
            }
            Gap(6.dp)
            androidx.compose.foundation.layout.FlowRow(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = brand.onHeaderSoft, modifier = Modifier.align(Alignment.CenterVertically).weight(1f))
                Row(Modifier.clay(RoundedCornerShape(22.dp), brand.clay, elevation = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (weekMode) vm.previousWeek() else vm.previousMonth() }, modifier = Modifier.size(40.dp).testTag("period_prev")) {
                        Icon(Ic.chevL, contentDescription = tr("Previous {0}", unit), tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { if (weekMode) vm.nextWeek() else vm.nextMonth() }, enabled = forward, modifier = Modifier.size(40.dp).testTag("period_next")) {
                        Icon(Ic.chevR, contentDescription = tr("Next {0}", unit), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (forward) 1f else 0.3f), modifier = Modifier.size(18.dp))
                    }
                }
                PeriodSwitch(weekMode, onMonth = { vm.showMonth() }, onWeek = { vm.showWeek() })
            }
        }
    }
}

/** "November 2026" → also "Nov 2026" and "Nov", for when the full name doesn't fit. Other labels as they are. */
internal fun shorterLabels(label: String): List<String> {
    val m = Regex("""^([A-Za-z]{4,}) (\d{4})$""").find(label) ?: return listOf(label)
    val (month, year) = m.destructured
    return listOf(label, "${month.take(3)} $year", month.take(3))
}

/** Budgets' Monthly | Events | Goals switch, like Home's Month | Week; a badge counts the events on now. */
@Composable
private fun BudgetsSwitch(tab: Int, eventsOn: Int, onPick: (Int) -> Unit) {
    val brand = LocalBrand.current
    Row(
        Modifier.fillMaxWidth().clay(RoundedCornerShape(24.dp), brand.clay, brand.clay.pressed, elevation = 0.dp, pressed = true).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        listOf(tr("Monthly") to "budgets_monthly", tr("Events") to "budgets_events", tr("Goals") to "budgets_goals").forEachIndexed { i, (label, tag) ->
            val on = i == tab
            Box(
                Modifier.weight(1f).heightIn(min = 42.dp)
                    .then(if (on) Modifier.clay(RoundedCornerShape(20.dp), brand.clay, elevation = 3.dp) else Modifier.clip(RoundedCornerShape(20.dp)))
                    .clickable { onPick(i) }
                    .semantics { selected = on; role = androidx.compose.ui.semantics.Role.Tab }
                    .testTag(tag).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    com.owl.tracker.ui.components.FitText(
                        label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), minScale = 0.75f, maxLines = 1,
                        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (i == 1 && eventsOn > 0) Text(
                        eventsOn.toString(), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold), color = Color.White,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFE8833A)).padding(horizontal = 6.dp, vertical = 1.dp).testTag("events_on_badge")
                            .semantics { contentDescription = tr("{0} on", eventsOn) },
                    )
                }
            }
        }
    }
}

/** Month or Week: two segments pressed into the header, the picked one raised. */
@Composable
private fun PeriodSwitch(isWeek: Boolean, onMonth: () -> Unit, onWeek: () -> Unit) {
    val brand = LocalBrand.current
    Row(
        Modifier.clay(RoundedCornerShape(24.dp), brand.clay, brand.clay.pressed, elevation = 0.dp, pressed = true).padding(4.dp)
            .semantics { contentDescription = tr("Show a month or a week") },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        listOf(tr("Month") to !isWeek, tr("Week") to isWeek).forEach { (label, on) ->
            Box(
                Modifier.heightIn(min = 40.dp)
                    .then(if (on) Modifier.clay(RoundedCornerShape(20.dp), brand.clay, elevation = 3.dp) else Modifier.clip(RoundedCornerShape(20.dp)))
                    .clickable(onClickLabel = tr("Show a {0}", label).lowercase().replaceFirstChar { it.uppercase() }) { if (label == tr("Week")) onWeek() else onMonth() }
                    .semantics { selected = on; role = androidx.compose.ui.semantics.Role.Tab }
                    .testTag("mode_${label.lowercase()}")
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The budget card. Spent is always the big number; the ring goes round once for the budget (green, mango from 80%)
 * and, past it, laps on the inside in red, so it never shows more than 100%. The middle says how much is used, or how
 * many times the budget went out ("2.8×"). A small tick marks where an even pace would be by today.
 */
@Composable
private fun BudgetCard(vm: AppViewModel, dash: com.owl.tracker.ui.Dashboard, plan: com.owl.tracker.ui.SavingPlan?, onOpen: (String?) -> Unit, modifier: Modifier = Modifier) {
    val sc = LocalStatusColors.current
    val brand = LocalBrand.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val status = dash.status
    val daysLeft = dash.period.days - dash.dayNumber
    fun days(n: Int) = if (n == 1) tr("1 day") else tr("{0} days", n)
    // 1.9.41: yearly (and 3- or 6-monthly) plans still to come this month are set aside from what's left
    val billsPic by vm.billsPicture.collectAsStateWithLifecycle()
    val aside = remember(billsPic, dash.period, dash.isCurrent) {
        if (!dash.isCurrent) emptyList() else billsPic.dueBetween(vm.today(), dash.period.endExclusive).filter { it.big && it.counted }
    }
    val asidePaise = aside.sumOf { it.paise }
    val openInvestGoal = { vm.openSheet(Sheet.BudgetEdit(Schema.INVEST_GOAL)) }
    Column(modifier.fillMaxWidth()) {
    // 2.5 (the user's option B, 5 Dec): the owl on the card's edge, in the month's mood (the widget's very owl)
    if (status != null) {
        val owlUsed = if (dash.overall > 0) (dash.spent + dash.setAside).toDouble() / dash.overall else 0.0
        val elapsed = if (dash.isCurrent) dash.dayNumber.toDouble() / dash.period.days else 1.0
        val mood = com.owl.tracker.nudge.WidgetMood.of(owlUsed, elapsed, dash.overall > 0)
        val leftNow = dash.overall - dash.spent - dash.setAside
        val perDayNow = status.safePerDayPaise.takeIf { it > 0 && daysLeft > 0 && dash.isCurrent }?.let { (it - asidePaise / daysLeft).coerceAtLeast(0) }
        val then = when {
            !dash.isCurrent && leftNow >= 0 -> tr("{0} saved", Money.formatInr(leftNow))
            perDayNow != null && perDayNow > 0 -> tr("{0} a day is yours.", Money.formatInr(perDayNow))
            else -> ""
        }
        val moodLine = when (mood) {
            com.owl.tracker.nudge.WidgetMood.PROUD -> tr("Look at you! {0}", "")
            com.owl.tracker.nudge.WidgetMood.HAPPY -> tr("Nicely on track. {0}", "")
            com.owl.tracker.nudge.WidgetMood.CALM -> tr("All steady. {0}", "")
            com.owl.tracker.nudge.WidgetMood.ANXIOUS -> tr("Spending a bit fast. Slow down?")
            com.owl.tracker.nudge.WidgetMood.WORRIED -> tr("Not much left. Careful now.")
            com.owl.tracker.nudge.WidgetMood.SAD -> tr("A little over. We'll make it up.")
            com.owl.tracker.nudge.WidgetMood.ANGRY -> tr("Way over! Pause the extras.")
        }.trim()
        // 2.7: the owl's words (it says the a-day amount only when asked, so nothing on Home says it twice)
        val got = if (dash.investGoal > 0) (dash.invested * 100 / dash.investGoal).toInt() else 0
        val investLine = when {
            dash.investGoal <= 0 -> null
            got >= 100 -> tr("Invest ring closed! Well done.")
            else -> tr("{0}% there! {1}% more closes your ring.", got, 100 - got)
        }
        val top = dash.byCategory.maxByOrNull { it.paise }
        val totalSpend = dash.byCategory.sumOf { it.paise }.coerceAtLeast(1)
        val biggest = top?.let { tr("{0} is your biggest spend.", it.category.name) }
        val soon = billsPic.dueBetween(vm.today(), vm.today().plusDays(7)).sortedBy { it.date }.take(2)
        fun whenDue(d: java.time.LocalDate) = when (d) {
            vm.today() -> tr("due today"); vm.today().plusDays(1) -> tr("due tomorrow")
            else -> tr("due {0}", d.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", com.owl.tracker.i18n.I18n.locale)))
        }
        val talk = com.owl.tracker.ui.components.OwlTalk(
            mood = mood,
            oneThing = listOfNotNull(moodLine, biggest).joinToString(" "),
            questions = listOf(
                tr("How am I doing?") to listOfNotNull(moodLine,
                    if (dash.overall > 0 && leftNow >= 0) tr("{0} left this month.", Money.formatInr(leftNow)) else if (dash.overall > 0) tr("Over by {0}", Money.formatInr(-leftNow)) + "." else null,
                    investLine).joinToString(" "),
                tr("Can I spend today?") to when {
                    dash.overall <= 0 -> tr("Set a budget and I can tell you.")
                    perDayNow != null && perDayNow > 0 -> tr("You can spend {0} today and still be on track.", Money.formatInr(perDayNow))
                    else -> tr("Best keep today light: the month's budget is used up.")
                },
                tr("Where did most go?") to (top?.let { tr("{0} took the most: {1}, {2}% of this month's spending.", it.category.name, Money.formatInr(it.paise), (it.paise * 100 / totalSpend).toInt()) }
                    ?: tr("Nothing spent yet this month.")),
                tr("Any bills soon?") to (if (soon.isEmpty()) tr("Nothing due in the next week.")
                    else soon.joinToString(" ") { tr("{0} {1} {2}.", it.name, Money.formatInr(it.paise), whenDue(it.date)) }),
            ),
            replyCalm = tr("Lovely. Keep it steady."),
            replyOkay = if (perDayNow != null && perDayNow > 0) tr("Fair enough. {0} a day keeps you on track.", Money.formatInr(perDayNow)) else tr("Fair enough. One day at a time."),
            replyTight = top?.let { tr("A bit tight is okay. One easy win: go easy on {0} this week.", it.category.name) } ?: tr("A bit tight is okay. One day at a time."),
        )
        com.owl.tracker.ui.components.OwlPerch(talk, vm.today())
    }
    com.owl.tracker.ui.theme.ClaySurface(RoundedCornerShape(36.dp), Modifier.fillMaxWidth().testTag("budget_hero"), elevation = 18.dp) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (status == null) {
                Column {
                    Text(tr("Spent this month"), style = MaterialTheme.typography.labelLarge, color = muted)
                    Text(Money.formatInr(dash.spent), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.testTag("spent_total"))
                    Text(if (dash.isCurrent) tr("Day {0} of {1}", dash.dayNumber, dash.period.days) else dash.label, style = MaterialTheme.typography.bodySmall, color = muted)
                }
                Button(onClick = { vm.openSheet(Sheet.BudgetEdit(Schema.OVERALL)) }, modifier = Modifier.fillMaxWidth()) { Text(tr("Set a monthly budget")) }
                return@Column
            }
            // 1.9.55: what went into goals this month is used up from the budget too (it isn't spending)
            val usedUp = dash.spent + dash.setAside
            val used = if (dash.overall > 0) usedUp.toDouble() / dash.overall else 0.0
            val over = usedUp - dash.overall
            val left = -over
            val pace = if (dash.isCurrent && used < 1) dash.dayNumber.toFloat() / dash.period.days else null
            val centre = if (used > 1) String.format(java.util.Locale.ROOT, "%.1f×", used) else "${(used * 100).toInt()}%"
            val centreSub = if (used > 1) tr("the budget") else tr("used")
            val perDay = status.safePerDayPaise.takeIf { it > 0 && daysLeft > 0 && dash.isCurrent }?.let { (it - asidePaise / daysLeft).coerceAtLeast(0) }
            val overRows = dash.categoryRows.filter { it.status.state == BudgetState.OVER }
                .sortedByDescending { it.spent - it.limit }
            // 2.2 (the user's option 1, 4 Dec): spent is the big number, the budget beside it; left and the a-day amount
            // on one small line; the state, a category over (+n for the rest) and the goals' set-aside as small pills;
            // "Save ₹x" as a link. No tiles, no over-budget row under the card.
            val (label, under) = when {
                over > 0 && dash.isCurrent -> tr("Spent this month") to tr("Over by {0}", Money.formatInr(over))
                over > 0 -> dash.label to tr("Went over by {0}", Money.formatInr(over))
                !dash.isCurrent -> dash.label to tr("{0} saved", Money.formatInr(left))
                perDay != null -> tr("Spent this month") to tr("{0} left · {1} a day", Money.formatInr(left), Money.formatInr(perDay))
                else -> tr("Spent this month") to tr("{0} left", Money.formatInr(left))
            }
            val state: Pair<String, BudgetState>? = when {
                overRows.isNotEmpty() || over > 0 -> null
                !dash.isCurrent -> null
                status.state == BudgetState.HEADS_UP && status.projectedPaise > dash.overall && status.safePerDayPaise > 0 -> tr("Faster than usual") to BudgetState.HEADS_UP
                status.state == BudgetState.HEADS_UP -> tr("Nearly there") to BudgetState.HEADS_UP
                else -> null
            }
            // 2.3 (the user's option A, 5 Dec): two rings, Spent (kept low) and Invested (filled towards the month's goal).
            // Investing is never spending; its amount stays hidden until the eye is tapped, and no income shows here.
            var peek by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
            androidx.compose.runtime.LaunchedEffect(peek) { if (peek) { kotlinx.coroutines.delay(10_000); peek = false } }
            val showInvest = dash.investGoal > 0 || dash.invested > 0
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    LapRing(used, pace, !dash.isCurrent, if (used > 1) centre else Money.formatInr(dash.spent),
                        if (used > 1) centreSub else if (dash.overall > 0) tr("of {0}", Money.formatShort(dash.overall)) else tr("spent"),
                        dash.period.start, Modifier.clickable(onClickLabel = tr("See where it went")) { onOpen(null) },
                        aside = if (dash.overall > 0) dash.setAside.toDouble() / dash.overall else 0.0, warn = state?.second == BudgetState.HEADS_UP)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (dash.isCurrent) tr("Spent") else label, style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp))
                                .clickable(onClickLabel = tr("See this month's payments")) { vm.showActivity(filter = com.owl.tracker.ui.ActivityFilter.SPENT) }
                                .padding(horizontal = 4.dp, vertical = 2.dp).testTag("figure_spent"))
                        IconButton(onClick = { vm.openSheet(Sheet.BudgetEdit(Schema.OVERALL)) }, modifier = Modifier.size(32.dp).testTag("edit_budget")) {
                            Icon(Ic.edit, contentDescription = tr("Edit the monthly budget"), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        }
                    }
                    if (dash.overall > 0) Text(under, style = MaterialTheme.typography.bodySmall, color = if (over > 0) sc.overFg else muted, maxLines = 2,
                        textAlign = TextAlign.Center, modifier = Modifier.testTag("budget_line"))
                }
                if (showInvest || dash.isCurrent) Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    InvestRing(dash.invested, dash.investGoal, peek, dash.period.start,
                        Modifier.clickable(onClickLabel = if (dash.investGoal > 0) tr("See your investments") else tr("Set a monthly invest goal")) {
                            if (dash.investGoal > 0) onOpen(com.owl.tracker.core.Cat.INVESTMENTS) else openInvestGoal()
                        })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Invested"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
                        if (dash.invested > 0) IconButton(onClick = { peek = !peek }, modifier = Modifier.size(32.dp).testTag("invest_eye")) {
                            Icon(if (peek) Ic.eyeOff else Ic.eye, contentDescription = if (peek) tr("Hide the amount") else tr("Show the amount for a few seconds"),
                                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        } else IconButton(onClick = { vm.openSheet(Sheet.BudgetEdit(Schema.INVEST_GOAL)) }, modifier = Modifier.size(32.dp).testTag("edit_invest_goal")) {
                            Icon(Ic.edit, contentDescription = tr("Set a monthly invest goal"), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        }
                    }
                    val mm by vm.moneyMoves.collectAsStateWithLifecycle()
                    val months = if (dash.isCurrent) mm?.investMonths ?: 0 else 0
                    // 2.5: with no goal yet, the line sets one (Home's own way in; the eye takes the pencil's place once money's in)
                    if (dash.investGoal <= 0) Text(
                        tr("Set a monthly goal") + " ›", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                        color = com.owl.tracker.ui.components.INVESTED, textAlign = TextAlign.Center,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = tr("Set a monthly invest goal")) { openInvestGoal() }
                            .padding(horizontal = 6.dp, vertical = 3.dp).testTag("invest_line"),
                    ) else Text(
                        when {
                            months >= 2 -> tr("{0} months in a row", months)
                            dash.invested >= dash.investGoal -> tr("Goal reached")
                            else -> tr("This month")
                        },
                        style = MaterialTheme.typography.bodySmall, color = muted, textAlign = TextAlign.Center, modifier = Modifier.testTag("invest_line"),
                    )
                }
            }
            if (asidePaise > 0 && dash.overall > 0) Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(sc.bg(BudgetState.HEADS_UP)).padding(horizontal = 12.dp, vertical = 8.dp).testTag("set_aside"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (aside.size == 1) tr("Set aside for {0}, due {1}: {2}. A tighter month.", aside[0].name, aside[0].date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", com.owl.tracker.i18n.I18n.locale)), Money.formatInr(asidePaise))
                    else tr("Set aside for {0} plans that aren't monthly: {1}. A tighter month.", aside.size, Money.formatInr(asidePaise)),
                    color = sc.fg(BudgetState.HEADS_UP), style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                )
            }
            val save = plan?.monthlyPaise?.takeIf { it > 0 && dash.isCurrent }
            if (state != null || overRows.isNotEmpty() || dash.setAside > 0 || save != null) Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.layout.FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (overRows.isNotEmpty()) Row(
                        Modifier.clip(RoundedCornerShape(50)).background(sc.overBg)
                            .clickable(onClickLabel = if (overRows.size == 1) tr("Open {0}", overRows[0].category.name) else tr("See the budgets that are over")) {
                                if (overRows.size == 1) onOpen(overRows[0].category.id) else vm.openSheet(Sheet.OverBudget)
                            }.padding(horizontal = 10.dp, vertical = 5.dp).testTag("figure_over"),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(tr("{0} over", overRows[0].category.name), color = sc.overFg, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold), maxLines = 1)
                        if (overRows.size > 1) Text("+${overRows.size - 1}", color = Color.White, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(sc.overFg).padding(horizontal = 5.dp).testTag("figure_badge"))
                        Icon(Ic.chevR, contentDescription = null, tint = sc.overFg, modifier = Modifier.size(12.dp))
                    }
                    if (state != null) Text(
                        state.first, color = sc.fg(state.second), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold), maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(sc.bg(state.second)).padding(horizontal = 10.dp, vertical = 5.dp).testTag("budget_state"),
                    )
                    if (dash.setAside > 0) Text(
                        tr("{0} to goals", Money.formatInr(dash.setAside)), color = com.owl.tracker.ui.components.GOALS, maxLines = 1,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(com.owl.tracker.ui.components.GOALS.copy(alpha = 0.12f))
                            .clickable(onClickLabel = tr("See your goals")) { vm.openGoals() }.padding(horizontal = 10.dp, vertical = 5.dp).testTag("goal_set_aside"),
                    )
                }
                if (save != null) Text(
                    tr("Save {0}", Money.formatInr(save)) + " ›", color = sc.okFg, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = tr("See the ways to save")) { vm.openWaysToSave() }
                        .padding(horizontal = 6.dp, vertical = 5.dp).testTag("figure_save"),
                )
            }
        }
    }
    }
}

/**
 * The budget as a ring that laps: the outer ring fills once for the budget (green, then mango from 80%; green for a
 * finished month that stayed within it); past the budget, an inner red ring laps once more, and again brighter past
 * twice. [pace] puts a tick where an even pace would be by today.
 */
@Composable
private fun LapRing(used: Double, pace: Float?, finished: Boolean, centre: String, centreSub: String, period: LocalDate, modifier: Modifier = Modifier, aside: Double = 0.0, warn: Boolean = false) {
    val sc = LocalStatusColors.current
    val track = sc.track
    // Deep enough to show on light cards in every palette
    val green = sc.ring
    val mango = com.owl.tracker.ui.components.RING_MANGO
    val red = com.owl.tracker.ui.components.RING_RED
    val redLight = Color(0xFFFF6B6B)
    val tick = MaterialTheme.colorScheme.onSurface
    val grow = com.owl.tracker.ui.components.growIn(period, 1100)
    val outerColor = if ((used < 0.8 && !warn) || (finished && used <= 1)) green else mango
    Box(
        modifier.size(132.dp).clip(CircleShape).testTag("budget_ring").semantics {
            contentDescription = if (used > 1) tr("Spent {0} the budget", centre) else tr("{0} of the budget used", centre)
        }.drawBehind {
            val ow = 15.dp.toPx()
            val r = size.minDimension / 2f - ow / 2f - 2.dp.toPx()
            val tl = Offset(center.x - r, center.y - r)
            val sz = androidx.compose.ui.geometry.Size(2 * r, 2 * r)
            drawArc(track, 0f, 360f, false, tl, sz, style = Stroke(ow))
            val outer = (used.coerceIn(0.0, 1.0) * 360 * grow).toFloat()
            if (outer > 0f) drawArc(outerColor, -90f, outer, false, tl, sz, style = Stroke(ow, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            // 2.1: the goals' set-aside, the last part of what's used (2.5: in teal, so purple only means investing)
            if (aside > 0 && used <= 1.0 && outer > 0f) {
                val a = (aside.coerceAtMost(used) * 360 * grow).toFloat()
                drawArc(com.owl.tracker.ui.components.GOALS, -90f + outer - a, a, false, tl, sz, style = Stroke(ow))
            }
            if (used > 1) {
                val iw = 11.dp.toPx()
                val ir = r - ow / 2f - iw / 2f - 3.dp.toPx()
                val itl = Offset(center.x - ir, center.y - ir)
                val isz = androidx.compose.ui.geometry.Size(2 * ir, 2 * ir)
                drawArc(track, 0f, 360f, false, itl, isz, style = Stroke(iw))
                val past = (used - 1) * grow
                if (past > 1) drawArc(red, 0f, 360f, false, itl, isz, style = Stroke(iw))
                val lap = (if (past > 1) (past - 1).coerceAtMost(1.0) else past) * 360
                drawArc(redLight, -90f, lap.toFloat().coerceAtMost(359.5f), false, itl, isz, style = Stroke(iw, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }
            if (pace != null) {
                val a = Math.toRadians((pace * 360 - 90).toDouble())
                val r0 = r - ow / 2f - 3.dp.toPx(); val r1 = r + ow / 2f + 3.dp.toPx()
                drawLine(tick, Offset(center.x + r0 * kotlin.math.cos(a).toFloat(), center.y + r0 * kotlin.math.sin(a).toFloat()),
                    Offset(center.x + r1 * kotlin.math.cos(a).toFloat(), center.y + r1 * kotlin.math.sin(a).toFloat()), 2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(if (used > 1) 66.dp else 84.dp)) {
            com.owl.tracker.ui.components.FitText(centre, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, minScale = 0.6f, modifier = Modifier.testTag("ring_centre_value"))
            // Big text: "the budget" wraps onto two lines rather than being cut
            com.owl.tracker.ui.components.CapFontScale(1.3f) {
                Text(centreSub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2, lineHeight = MaterialTheme.typography.labelSmall.fontSize)
            }
        }
    }
}

/**
 * 2.3: the invest ring: fills towards the month's goal. Its amount is hidden ("₹••,•••") unless [shown]; with no goal
 * it shows how much went in (hidden too) and asks for a goal.
 */
@Composable
private fun InvestRing(invested: Long, goal: Long, shown: Boolean, period: LocalDate, modifier: Modifier = Modifier) {
    val purple = com.owl.tracker.ui.components.INVESTED
    val grow = com.owl.tracker.ui.components.growIn(period, 1100)
    val frac = if (goal > 0) (invested.toDouble() / goal).coerceIn(0.0, 1.0) else 0.0
    // A fixed mask, so not even the number of digits shows
    val amount = if (shown) Money.formatInr(invested) else "₹••,•••"
    Box(
        modifier.size(132.dp).clip(CircleShape).testTag("invest_ring").semantics {
            contentDescription = if (goal > 0) tr("Invest ring {0}% full", (frac * 100).toInt()) else tr("No invest goal yet")
        }.drawBehind {
            val ow = 15.dp.toPx()
            val r = size.minDimension / 2f - ow / 2f - 2.dp.toPx()
            val tl = Offset(center.x - r, center.y - r)
            val sz = androidx.compose.ui.geometry.Size(2 * r, 2 * r)
            drawArc(purple.copy(alpha = 0.14f), 0f, 360f, false, tl, sz, style = Stroke(ow))
            val a = (frac * 360 * grow).toFloat()
            if (a > 0f) drawArc(purple, -90f, a.coerceAtMost(359.5f), false, tl, sz, style = Stroke(ow, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(84.dp)) {
            if (invested > 0 || goal > 0) com.owl.tracker.ui.components.FitText(amount, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, minScale = 0.6f,
                modifier = Modifier.testTag("invest_amount"))
            else Icon(Ic.plus, contentDescription = null, tint = purple, modifier = Modifier.size(28.dp))
            com.owl.tracker.ui.components.CapFontScale(1.3f) {
                Text(if (goal > 0) tr("{0}% of goal", (frac * 100).toInt()) else if (invested > 0) tr("no goal yet") else tr("Set a goal"),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 2,
                    lineHeight = MaterialTheme.typography.labelSmall.fontSize)
            }
        }
    }
}

/** The line icon standing in for a figure's old 3D picture (1.9.40: badges, not emoji-like pictures). */
private fun figureGlyph(art: Int) = when (art) {
    com.owl.tracker.R.drawable.soft3d_piggy -> Ic.jar to Color(0xFF3F8A3A)
    com.owl.tracker.R.drawable.soft3d_calendar -> Ic.calendar to Color(0xFF2A6FB5)
    com.owl.tracker.R.drawable.soft3d_wallet -> Ic.wallet to Color(0xFF7552C4)
    else -> Ic.chart to Color(0xFF9E740C)
}

/** One figure under the budget: its label, value, colours, picture, and what a tap opens (null: nothing). */
private class Figure(
    val label: String, val value: String, val bg: Color, val fg: Color, val art: Int?, val tag: String,
    val clickLabel: String?, val onClick: (() -> Unit)?,
) {
    /** A count shown in place of the chevron (how many budgets are over). */
    var badge: Int? = null
    /** The category whose badge stands in for [art]. */
    var cat: com.owl.tracker.data.Category? = null
}

/**
 * The figures as three small tiles in a row when their words fit, else as full-width rows one under the other (big
 * text, narrow phones, lakh-size amounts). The tiles never cut a label or an amount.
 */
@Composable
private fun Figures(figures: List<Figure>) {
    val labelStyle = MaterialTheme.typography.labelSmall
    val valueStyle = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val d = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().testTag("figures")) {
        val tileText = (maxWidth - 8.dp * (figures.size - 1)) / figures.size - 22.dp
        fun width(t: String, st: androidx.compose.ui.text.TextStyle) = with(d) { measurer.measure(t, st, maxLines = 1, softWrap = false).size.width.toDp() }
        val tiles = figures.all { f ->
            width(f.label, labelStyle) * 0.85f <= tileText &&
                f.value.split(' ').all { w -> width(w, valueStyle) * 0.72f <= tileText }
        }
        if (tiles) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Max)) {
                figures.forEach { FigureTile(it, labelStyle, valueStyle, Modifier.weight(1f).fillMaxHeight()) }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { figures.forEach { FigureRow(it, labelStyle, valueStyle) } }
        }
    }
}

@Composable
private fun Modifier.figureSurface(f: Figure, shape: RoundedCornerShape): Modifier {
    val colors = LocalBrand.current.clay
    return this.clay(shape, colors, f.bg.compositeOver(colors.surface), elevation = 4.dp)
        .then(if (f.onClick != null) Modifier.clip(shape).clickable(onClickLabel = f.clickLabel, onClick = f.onClick) else Modifier)
        .testTag(f.tag)
}

@Composable
private fun FigureTile(f: Figure, labelStyle: androidx.compose.ui.text.TextStyle, valueStyle: androidx.compose.ui.text.TextStyle, modifier: Modifier) {
    Column(modifier.figureSurface(f, RoundedCornerShape(20.dp)).padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            f.cat?.let { com.owl.tracker.ui.components.CategoryTile(it, 24.dp) }
            if (f.cat == null && f.art != null) com.owl.tracker.ui.components.GlyphBadge(figureGlyph(f.art).first, figureGlyph(f.art).second, 24.dp)
            else Spacer(Modifier.height(24.dp))
            Spacer(Modifier.weight(1f))
            if (f.badge != null) {
                androidx.compose.foundation.layout.Box(
                    Modifier.sizeIn(minWidth = 22.dp, minHeight = 22.dp).clip(RoundedCornerShape(11.dp)).background(f.fg).padding(horizontal = 6.dp).testTag("figure_badge"),
                    contentAlignment = Alignment.Center,
                ) { Text("${f.badge}", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold), color = f.bg) }
            } else if (f.onClick != null) Icon(Ic.chevR, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
        }
        Gap(2.dp)
        com.owl.tracker.ui.components.FitText(f.label, style = labelStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, minScale = 0.85f)
        com.owl.tracker.ui.components.FitText(
            f.value, style = valueStyle, color = f.fg, minScale = 0.72f, maxLines = if (' ' in f.value) 2 else 1,
            modifier = if (f.tag == "figure_spent") Modifier.testTag("spent_total") else Modifier,
        )
    }
}

@Composable
private fun FigureRow(f: Figure, labelStyle: androidx.compose.ui.text.TextStyle, valueStyle: androidx.compose.ui.text.TextStyle) {
    Row(
        Modifier.fillMaxWidth().figureSurface(f, RoundedCornerShape(18.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        f.cat?.let { com.owl.tracker.ui.components.CategoryTile(it, 28.dp) }
        if (f.cat == null && f.art != null) com.owl.tracker.ui.components.GlyphBadge(figureGlyph(f.art).first, figureGlyph(f.art).second, 28.dp)
        com.owl.tracker.ui.components.SideOrStacked(
            Modifier.weight(1f),
            start = { Text(f.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            end = {
                Text(f.value, style = valueStyle, color = f.fg, modifier = if (f.tag == "figure_spent") Modifier.testTag("spent_total") else Modifier)
            },
        )
        if (f.onClick != null) Icon(Ic.chevR, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
    }
}

/**
 * The week card: what went out this week, against the same days of the week before (EMIs and rent left out), the
 * seven days as coloured circles to tap, and what's left of the month.
 */
@Composable
private fun WeekCard(vm: AppViewModel, week: com.owl.tracker.ui.WeekView, picked: LocalDate?, onPick: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    val sc = LocalStatusColors.current
    val brand = LocalBrand.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val today = vm.today()
    com.owl.tracker.ui.theme.ClaySurface(RoundedCornerShape(36.dp), modifier.fillMaxWidth().testTag("week_card"), elevation = 18.dp) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val c = week.compare
            val pct = c?.percent
            val cmpColor = when {
                pct == null -> muted
                pct < -1 -> sc.okFg
                pct > 1 -> sc.overFg
                else -> muted
            }
            Row(Modifier.padding(horizontal = 2.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(if (week.isCurrent) tr("Spent this week") else tr("Spent that week"), style = MaterialTheme.typography.labelLarge, color = muted)
                    Text(Money.formatInr(week.spent), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.testTag("week_total"))
                    val count = week.txns.count { !it.isMoneyIn }
                    Text(
                        if (week.fixed > 0) tr("Everyday {0} · EMIs and rent {1}", Money.formatInr(week.spent - week.fixed), Money.formatInr(week.fixed))
                        else "${trn(count, "{0} payment", "{0} payments")}",
                        style = MaterialTheme.typography.bodySmall, color = muted,
                    )
                    if (c != null) {
                        val than = if (c.days < 7) {
                            val from = week.start.minusDays(7)
                            val short = { d: LocalDate -> d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, com.owl.tracker.i18n.I18n.locale) }
                            if (c.days == 1) tr("last {0}", short(from)) else tr("{0}–{1} last week", short(from), short(from.plusDays(c.days - 1L)))
                        } else tr("the week before")
                        val lead = if (week.fixed > 0) tr("Leaving out EMIs and rent, ") else ""
                        Text(
                            when {
                                pct == null -> tr("Nothing everyday spent {0}", than)
                                pct < -1 -> tr("{0}{1}% less than {2} ({3})", lead, -pct, than, Money.formatInr(c.beforePaise))
                                pct > 1 -> tr("{0}{1}% more than {2} ({3})", lead, pct, than, Money.formatInr(c.beforePaise))
                                else -> tr("{0}about the same as {1}", lead, than)
                            }.replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = cmpColor,
                            modifier = Modifier.testTag("week_compare"),
                        )
                    }
                }
                if (pct != null) {
                    Text(
                        when { pct < -1 -> "↓ ${-pct}%"; pct > 1 -> "↑ $pct%"; else -> tr("≈ same") },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), color = cmpColor,
                        modifier = Modifier.clay(RoundedCornerShape(14.dp), brand.clay, brand.clay.pressed, elevation = 0.dp, pressed = true)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            WeekDaysRow(week.days, picked, today, week.share.fromBudget, onPick)
            LevelLegend(week.share, Modifier.padding(horizontal = 2.dp))
            val passed = week.days.filter { !it.date.isAfter(today) }
            val biggest = passed.maxByOrNull { it.paise }
            Figures(
                listOf(
                    Figure(tr("Daily average"), Money.formatInr(week.spent / passed.size.coerceAtLeast(1)), brand.spentBg, MaterialTheme.colorScheme.onSurface,
                        com.owl.tracker.R.drawable.soft3d_coins, "figure_week_average", null, null),
                    Figure(
                        tr("Biggest day"),
                        if (biggest == null || biggest.paise == 0L) tr("None yet")
                        else biggest.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, com.owl.tracker.i18n.I18n.locale) + " " + Money.formatShort(biggest.paise),
                        brand.spentBg, MaterialTheme.colorScheme.onSurface, com.owl.tracker.R.drawable.soft3d_wallet, "figure_week_biggest", tr("Show that day"),
                        biggest?.takeIf { it.paise > 0 }?.let { b -> { onPick(b.date) } },
                    ),
                ),
            )
            week.monthLeft?.let { left ->
                Row(
                    Modifier.fillMaxWidth().clay(RoundedCornerShape(20.dp), brand.clay, brand.clay.pressed, elevation = 0.dp, pressed = true)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    com.owl.tracker.ui.components.GlyphBadge(Ic.jar, if (left >= 0) Color(0xFF3F8A3A) else Color(0xFFD9412C), 34.dp)
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (left >= 0) tr("{0} left in {1}", Money.formatInr(left), week.monthName) else tr("{0} over budget in {1}", Money.formatInr(-left), week.monthName),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold), color = if (left >= 0) MaterialTheme.colorScheme.onSurface else sc.overFg,
                            modifier = Modifier.testTag("week_month_left"),
                        )
                        Text(
                            if (left > 0 && week.daysLeft > 0) tr("About {0} a day for the next {1} {2}", Money.formatInr(week.safePerDay), week.daysLeft, if (week.daysLeft == 1) tr("day") else tr("days"))
                            else if (left > 0) tr("The budget month ends today") else tr("Every rupee from here adds to it"),
                            style = MaterialTheme.typography.bodySmall, color = muted,
                        )
                    }
                }
            }
        }
    }
}

/** What the owl says about a week or a day: against its share of the month's budget, and each category against its share. */
private fun scopeMoods(
    title: String, spent: Long, byCategory: List<com.owl.tracker.ui.CategorySpend>, share: Long, categoryShares: Map<String, Long>, span: String,
): com.owl.tracker.ui.components.RingMoods {
    val inr = { p: Long -> Money.formatInr(p) }
    val line = when {
        share <= 0 -> tr("Set a month budget and I'll keep watch")
        spent <= share -> tr("{0} left of {1}'s {2} share", inr(share - spent), span, inr(share))
        else -> tr("{0} over {1}'s {2} share", inr(spent - share), span, inr(share))
    }
    val cats = byCategory.associate { cs ->
        val lim = categoryShares[cs.category.id]?.takeIf { it > 0 }
        val l = when {
            lim == null -> tr("Give it a budget in Budgets and I'll keep watch")
            cs.paise <= lim -> tr("{0} left of its {1} for {2}", inr(lim - cs.paise), inr(lim), span)
            else -> tr("{0} over its {1} for {2}", inr(cs.paise - lim), inr(lim), span)
        }
        cs.category.id to com.owl.tracker.ui.components.OwlSay(com.owl.tracker.ui.components.OwlMood.of(cs.paise, lim), "${cs.category.name} · ${inr(cs.paise)}", l)
    }
    return com.owl.tracker.ui.components.RingMoods(
        com.owl.tracker.ui.components.OwlSay(com.owl.tracker.ui.components.OwlMood.of(spent, share.takeIf { it > 0 }), "$title · ${inr(spent)}", line), cats,
        use = byCategory.mapNotNull { cs -> categoryShares[cs.category.id]?.takeIf { it > 0 }?.let { cs.category.id to cs.paise.toFloat() / it } }.toMap(),
        spent = spent, budget = share.coerceAtLeast(0),
    )
}


/**
 * The budget circle, split into the categories the money went to (in their colours). Slide a finger
 * round it to see each one in the middle; tap one to open it in "Where it went" just below, or tap
 * the middle for the whole breakdown. Over budget, a red inner ring shows by how much.
 */
/** Last month's report, ready to look through on a computer (2nd to 7th). */
@Composable
private fun ReportOfferCard(vm: AppViewModel, month: String, onShare: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val excel = remember { com.owl.tracker.nudge.Nudges.reportExcel(context) }
    com.owl.tracker.ui.theme.ClaySurface(RoundedCornerShape(26.dp), modifier.fillMaxWidth().testTag("report_offer"), elevation = 10.dp) {
        Column(Modifier.padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("📊", fontSize = androidx.compose.ui.unit.TextUnit(28f, androidx.compose.ui.unit.TextUnitType.Sp))
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(tr("Your {0} report is ready", month), style = MaterialTheme.typography.titleLarge)
                    Text(
                        tr("Dig into your spending on a computer: ") +
                            (if (excel) tr("an Excel workbook for your own sums.") else tr("an interactive web page with charts, filters and every payment, in any browser.")) +
                            tr(" Send it to yourself by email or Drive."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onClose, modifier = Modifier.testTag("report_offer_close")) { Icon(Ic.close, contentDescription = tr("Not now")) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onShare, modifier = Modifier.testTag("report_offer_share")) { Text(tr("Get the report")) }
                TextButton(onClick = { vm.reportPreset = com.owl.tracker.export.ReportPeriod.LAST_MONTH; vm.openSheet(Sheet.ShareReport) }) { Text(tr("More choices")) }
            }
        }
    }
}

/** The month just ended, in a few cards: shown on Home in the new month's first week. */
@Composable
private fun RecapOfferCard(month: String, onOpen: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color(0xFF3A1C0C), Color(0xFF8A3E12), Color(0xFFE08A12))))
            .clickable(onClickLabel = tr("Open the recap"), onClick = onOpen).padding(start = 18.dp, end = 6.dp, top = 14.dp, bottom = 14.dp).testTag("recap_offer"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(tr("Your {0} recap is ready", month), color = Color.White, style = MaterialTheme.typography.titleLarge)
            Text(tr("Your month in a few cards: saved, biggest day, top merchant"), color = Color(0xFFFFE3B0), style = MaterialTheme.typography.bodySmall)
        }
        IconButton(onClick = onClose, modifier = Modifier.testTag("recap_offer_close")) { Icon(Ic.close, contentDescription = tr("Not now"), tint = Color.White) }
    }
}

/** Android 13+: ask once whether the owl may nudge. Not now puts it away for good (Settings has the switches). */
@Composable
private fun NudgeAskCard(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { onDone() }
    com.owl.tracker.ui.theme.ClaySurface(RoundedCornerShape(26.dp), modifier.fillMaxWidth().testTag("nudge_ask"), elevation = 10.dp) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                com.owl.tracker.ui.components.MoodOwl(com.owl.tracker.ui.components.OwlMood.HAPPY, 52.dp)
                Column(Modifier.weight(1f)) {
                    Text(tr("Let the owl nudge you"), style = MaterialTheme.typography.titleLarge)
                    Text(tr("A line each evening, a heads-up at 80% of your budget, your week on Sundays. Worked out on your phone; nothing is sent."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) }, modifier = Modifier.testTag("nudge_ask_allow")) { Text(tr("Allow nudges")) }
                TextButton(onClick = onDone, modifier = Modifier.testTag("nudge_ask_later")) { Text(tr("Not now")) }
            }
        }
    }
}

/** Home's nudge: how much could be saved a month, and the biggest way to do it. Hidden until next month with ×. */
@Composable
private fun SavingNudge(vm: AppViewModel, plan: com.owl.tracker.ui.SavingPlan) {
    val tip = plan.tips.first()
    Panel(modifier = Modifier.testTag("saving_nudge")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(Ic.bulb, MaterialTheme.colorScheme.onPrimaryContainer, MaterialTheme.colorScheme.primaryContainer)
            Column(Modifier.weight(1f)) {
                Text(tr("Ways to save"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    tr("Save about {0} a month", Money.formatInr(plan.monthlyPaise)),
                    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("saving_total"),
                )
            }
            IconButton(onClick = { vm.hideSavingTips() }, modifier = Modifier.testTag("saving_hide")) {
                Icon(Ic.close, contentDescription = tr("Hide saving tips until next month"), modifier = Modifier.size(18.dp))
            }
        }
        Gap(10.dp)
        Text(tip.title, style = MaterialTheme.typography.titleSmall)
        Text(tip.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Gap(4.dp)
        TextButton(onClick = { vm.openWaysToSave() }, modifier = Modifier.testTag("saving_more")) {
            Text(if (plan.tips.size > 1) tr("See all {0} ways to save", plan.tips.size) else tr("See it in Reports"))
        }
    }
}

private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM", com.owl.tracker.i18n.I18n.locale)
private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", com.owl.tracker.i18n.I18n.locale)

fun dayLabel(vm: AppViewModel, d: LocalDate): String = when (d) {
    vm.today() -> tr("Today")
    vm.today().minusDays(1) -> tr("Yesterday")
    else -> d.format(dayFmt)
}

/** A small purple tag on money put into investments: it went out of the budget, and it's still yours. */
@Composable
private fun InvestmentTag() {
    Text(
        tr("Investment"),
        Modifier.clip(RoundedCornerShape(50)).background(com.owl.tracker.ui.components.INVESTED.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 2.dp).testTag("investment_tag"),
        style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold, color = com.owl.tracker.ui.components.INVESTED, maxLines = 1,
    )
}

/** 2.15: maybe the same payment seen twice (an SMS and a notification minutes apart). */
@Composable
fun DoubleBadge() {
    val sc = com.owl.tracker.ui.theme.LocalStatusColors.current
    Text(
        tr("Possible double"),
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
        color = sc.warnFg, maxLines = 1,
        modifier = Modifier.background(sc.warnBg, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp).testTag("double_badge"),
    )
}

@Composable
fun TxnRow(vm: AppViewModel, t: Txn, category: Category?, showDay: Boolean) {
    val counted = t.isSpending(category)
    val invested = t.isInvested(category)
    val credit = t.direction == Direction.CREDIT
    val whenText = if (showDay) dayLabel(vm, vm.dateOf(t.occurredAt))
    else java.time.Instant.ofEpochMilli(t.occurredAt).atZone(java.time.ZoneId.systemDefault()).format(timeFmt)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable { vm.openSheet(Sheet.TxnDetail(t.id)) }.padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MerchantAvatar(vm.appIcons, t.merchantPackage, t.merchantName, category)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(t.merchantName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (t.needsReview) UnsureBadge()
                if (invested) InvestmentTag()
                val doubles by vm.possibleDoubles.collectAsStateWithLifecycle()
                if (t.id in doubles) DoubleBadge()
            }
            // A split payment names its parts; one part of it (in a category's list) says what it's part of
            val what = when {
                t.isSplit && t.isPortion -> tr("{0} · part of {1}", category?.name ?: tr("Others"), Money.formatInr(t.parts.sumOf { it.paise }))
                t.isSplit -> tr("Split: ") + t.parts.joinToString(" + ") { vm.categoryName(it.categoryId) }
                else -> category?.name ?: tr("Others")
            }
            Text(
                "$what · $whenText" + (t.fx?.let { " · " + it.label } ?: "") + when {
                    t.excluded -> tr(" · not counted")
                    credit -> tr(" · money in")
                    else -> ""
                },
                // Two lines at most, so big text still shows the day or time
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (com.owl.tracker.ui.components.textScaleAtLeast(1.3f)) 2 else 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            (if (t.fx?.confirmed == false) "≈ " else "") + (if (credit) "+" else "−") + Money.formatInr(t.amountPaise),
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = com.owl.tracker.ui.theme.LocalDisplayFont.current, fontWeight = FontWeight.Bold),
            color = when {
                credit -> MaterialTheme.colorScheme.primary
                invested -> com.owl.tracker.ui.components.INVESTED
                counted -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

// ======================= ACTIVITY =======================

@Composable
fun ActivityScreen(vm: AppViewModel) {
    val list by vm.activity.collectAsStateWithLifecycle()
    val q by vm.query.collectAsStateWithLifecycle()
    val filter by vm.activityFilter.collectAsStateWithLifecycle()
    val catFilter by vm.categoryFilter.collectAsStateWithLifecycle()
    val dayFilter by vm.dayFilter.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val d by vm.dashboard.collectAsStateWithLifecycle()
    val catMap = cats.associateBy { it.id }
    val groups = list.groupBy { vm.dateOf(it.occurredAt) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(tr("Activity"), "${d?.label ?: ""} · ${trn(list.size, "{0} transaction", "{0} transactions")}")
        OutlinedTextField(
            value = q, onValueChange = { vm.query.value = it },
            placeholder = { Text(tr("Search merchant, category or note")) },
            leadingIcon = { Icon(Ic.search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("search"),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dayFilter?.let { day ->
                InputChip(selected = true, onClick = { vm.dayFilter.value = null }, label = { Text(com.owl.tracker.ui.components.dayTitle(day)) },
                    trailingIcon = { Icon(Ic.close, contentDescription = tr("Show every day"), modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("activity_day"))
            }
            catFilter?.let { id ->
                InputChip(selected = true, onClick = { vm.categoryFilter.value = null }, label = { Text(catMap[id]?.name ?: tr("Category")) },
                    trailingIcon = { Icon(Ic.close, contentDescription = tr("Remove category filter"), modifier = Modifier.size(16.dp)) })
            }
            FilterChip(filter == ActivityFilter.ALL, { vm.activityFilter.value = ActivityFilter.ALL }, { Text(tr("All")) })
            FilterChip(filter == ActivityFilter.SPENT, { vm.activityFilter.value = ActivityFilter.SPENT }, { Text(tr("Spent")) })
            FilterChip(filter == ActivityFilter.RECEIVED, { vm.activityFilter.value = ActivityFilter.RECEIVED }, { Text(tr("Received")) })
            FilterChip(filter == ActivityFilter.REVIEW, { vm.activityFilter.value = ActivityFilter.REVIEW }, { Text(tr("Needs review")) })
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 44.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (list.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Ic.search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
                    Gap(8.dp)
                    Text(tr("No transactions match"), style = MaterialTheme.typography.titleMedium)
                    Text(tr("Try another search or filter."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            groups.forEach { (day, txns) ->
                item(key = "d$day") {
                    val total = txns.filter { vm.counts(it, catMap) }.sumOf { it.amountPaise }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                        Text(dayLabel(vm, day), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        val invested = txns.filter { it.isInvested(catMap[it.categoryId]) }.sumOf { it.amountPaise }
                        if (total > 0) Text(
                            androidx.compose.ui.text.buildAnnotatedString {
                                append(if (invested > 0) tr("{0} out", Money.formatInr(total)) else tr("{0} spent", Money.formatInr(total)))
                                if (invested > 0) { pushStyle(androidx.compose.ui.text.SpanStyle(color = com.owl.tracker.ui.components.INVESTED)); append(tr(" · {0} invested", Money.formatInr(invested))); pop() }
                            },
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item(key = "g$day") {
                    Panel(padding = 8.dp) {
                        txns.forEachIndexed { i, t ->
                            if (i > 0) Divider()
                            TxnRow(vm, t, catMap[t.categoryId], showDay = false)
                        }
                    }
                }
            }
        }
    }
}

// ======================= BUDGETS =======================

@Composable
fun BudgetsScreen(vm: AppViewModel) {
    val d by vm.dashboard.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val dash = d ?: return
    val sc = LocalStatusColors.current
    val pace = dash.dayNumber.toDouble() / dash.period.days
    val startDay = settings?.budgetStartDay ?: 1
    val tab by vm.budgetsTab.collectAsStateWithLifecycle()
    val events by vm.events.collectAsStateWithLifecycle()
    val eventsOn = events.count { it.hasStarted(vm.today()) && !it.isOver(vm.today()) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 44.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenHeader(tr("Budgets"), when (tab) {
                1 -> tr("Festivals, weddings, trips")
                2 -> tr("Money set aside for something")
                else -> "${dash.label} · " + if (dash.isCurrent) tr("{0} days left", dash.period.days - dash.dayNumber) else "ended"
            })
        }
        item { BudgetsSwitch(tab, eventsOn) { vm.budgetsTab.value = it } }
        if (tab == 1) {
            item { EventsTab(vm) }
            return@LazyColumn
        }
        if (tab == 2) {
            item { GoalsTab(vm) }
            return@LazyColumn
        }
        item {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Monthly budget"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            if (dash.overall > 0) tr("{0} of {1}", Money.formatInr(dash.spent), Money.formatInr(dash.overall)) else tr("Not set"),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                    OutlinedButton(onClick = { vm.openSheet(Sheet.BudgetEdit(Schema.OVERALL)) }, modifier = Modifier.testTag("edit_month_budget")) {
                        Text(if (dash.overall > 0) tr("Edit") else tr("Set"))
                    }
                }
                dash.status?.let { s ->
                    Gap(12.dp)
                    PaceBar(s.fraction, pace, sc.ring(s.state, sc.ring))
                    Gap(8.dp)
                    StatusPill(s.state)
                }
                Gap(12.dp)
                // Every category's budget at once, with the last six months on each slider
                androidx.compose.material3.FilledTonalButton(
                    onClick = { vm.go(Screen.ADJUST_BUDGETS) },
                    modifier = Modifier.fillMaxWidth().testTag("adjust_budgets"),
                ) {
                    Icon(Ic.sliders, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    com.owl.tracker.ui.components.FitText(tr("Adjust budgets with sliders"), minScale = 0.85f, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
        // 2.3: the invest goal sits next to the spending budget, kept apart from it (a percentage only: amounts stay private)
        item {
            Panel(Modifier.testTag("invest_goal_panel")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Monthly invest goal"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            if (dash.investGoal > 0) tr("{0}% of goal", (dash.invested * 100 / dash.investGoal).coerceAtMost(999)) else tr("Not set"),
                            style = MaterialTheme.typography.titleLarge, color = if (dash.investGoal > 0) com.owl.tracker.ui.components.INVESTED else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(tr("Kept apart from spending"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = { vm.openSheet(Sheet.BudgetEdit(Schema.INVEST_GOAL)) }, modifier = Modifier.testTag("edit_invest_goal_budgets")) {
                        Text(if (dash.investGoal > 0) tr("Edit") else tr("Set"))
                    }
                }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(width = 2.dp, height = 14.dp).background(MaterialTheme.colorScheme.onSurface))
                Text(tr("The marker shows where an even pace would put you today"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (dash.categoryRows.isNotEmpty()) {
            item { SectionLabel(tr("By group")) }
            item {
                Panel(padding = 12.dp) {
                    dash.categoryRows.forEachIndexed { i, r ->
                        if (i > 0) Divider()
                        Column(Modifier.fillMaxWidth().clickable { vm.openSheet(Sheet.BudgetEdit(r.category.id)) }.padding(vertical = 10.dp).testTag("budget_row_${r.category.id}")) {
                            // The status beside the name when there's room, else under it
                            com.owl.tracker.ui.components.SideOrStacked(
                                Modifier.fillMaxWidth(), stackedGap = 6.dp,
                                start = {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        CategoryTile(r.category, 36.dp)
                                        Column {
                                            Text(r.category.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            Text(tr("{0} of {1}", Money.formatInr(r.spent), Money.formatInr(r.limit)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                },
                                end = { StatusPill(r.status.state) },
                            )
                            Gap(8.dp)
                            PaceBar(r.status.fraction, pace, sc.ring(r.status.state, Color(r.category.color)), height = 8.dp)
                            insideLine(dash, r.category.id)?.let {
                                Gap(6.dp)
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("inside_${r.category.id}"))
                            }
                        }
                    }
                }
            }
        }
        item { SectionLabel(tr("No budget yet")) }
        item {
            Text(
                tr("Budgets are for a whole group: Shopping covers Fashion & Clothing, Phones & Electronics and the rest, so a phone bought once a year doesn't need one of its own."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
        item {
            Panel(padding = 12.dp) {
                dash.unbudgeted.forEachIndexed { i, cs ->
                    if (i > 0) Divider()
                    // The whole row opens the budget's slider, as "Set" does
                    Row(
                        Modifier.fillMaxWidth().clickable { vm.openSheet(Sheet.BudgetEdit(cs.category.id)) }.padding(vertical = 8.dp).testTag("set_budget_${cs.category.id}"),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CategoryTile(cs.category, 36.dp)
                        Column(Modifier.weight(1f)) {
                            Text(cs.category.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(if (cs.paise > 0) tr("{0} spent this month", Money.formatInr(cs.paise)) else tr("Nothing spent yet"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            insideLine(dash, cs.category.id)?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("inside_${cs.category.id}"))
                            }
                        }
                        TextButton(onClick = { vm.openSheet(Sheet.BudgetEdit(cs.category.id)) }) { Text(tr("Set")) }
                    }
                }
            }
        }
        item {
            Panel(padding = 4.dp) {
                NavRow(Ic.calendar, tr("Budget month starts on the {0}", ordinal(startDay)), tr("Tap to match it to your salary day")) {
                    val next = listOf(1, 5, 10, 25).let { opts -> opts[(opts.indexOf(startDay) + 1).mod(opts.size)] }
                    vm.setStartDay(next)
                }
            }
        }
    }
}

/** What a group's spending is made of this month: "Daily Commute ₹38,906 · Car & Bike ₹2,600", biggest first. */
private fun insideLine(dash: com.owl.tracker.ui.Dashboard, groupId: String): String? {
    val list = dash.children[groupId]?.takeIf { it.isNotEmpty() } ?: return null
    return list.take(3).joinToString(" · ") { cs ->
        (if (cs.category.id == groupId) tr("Not sorted") else cs.category.name) + " " + Money.formatInr(cs.paise)
    } + if (list.size > 3) tr(" · +{0} more", list.size - 3) else ""
}

/** 1st, 2nd, 25th in English; other languages write the day as a number (their texts add the word for "date"). */
fun ordinal(n: Int): String = n.toString() + if (com.owl.tracker.i18n.I18n.lang != "en") "" else when {
    n % 100 in 11..13 -> "th"
    n % 10 == 1 -> "st"
    n % 10 == 2 -> "nd"
    n % 10 == 3 -> "rd"
    else -> "th"
}


/** What the owl in "Where it went" says: about the month against its budget, and each category against its own. */
private fun ringMoods(dash: com.owl.tracker.ui.Dashboard, budgetOf: Map<String, com.owl.tracker.ui.CategoryBudgetRow>): com.owl.tracker.ui.components.RingMoods {
    val inr = { p: Long -> Money.formatInr(p) }
    val month = (if (dash.isCurrent) tr("This month") else dash.label) + " · " + inr(dash.spent)
    val monthLine = when {
        dash.overall <= 0 -> tr("Set a month budget and I'll keep watch")
        dash.spent <= dash.overall -> tr("{0} left of {1}", inr(dash.overall - dash.spent), inr(dash.overall))
        else -> tr("{0} over the {1} budget", inr(dash.spent - dash.overall), inr(dash.overall))
    }
    val cats = dash.byCategory.associate { cs ->
        val row = budgetOf[cs.category.id]
        val line = when {
            row == null || row.limit <= 0 -> tr("Give it a budget in Budgets and I'll keep watch")
            row.spent <= row.limit -> tr("{0} left of {1}", inr(row.limit - row.spent), inr(row.limit))
            else -> tr("{0} over its {1} budget", inr(row.spent - row.limit), inr(row.limit))
        }
        cs.category.id to com.owl.tracker.ui.components.OwlSay(
            com.owl.tracker.ui.components.OwlMood.of(row?.spent ?: cs.paise, row?.limit), "${cs.category.name} · ${inr(cs.paise)}", line,
        )
    }
    // How much of each category's own budget is used, for the ring round its bubble
    val use = dash.byCategory.mapNotNull { cs ->
        budgetOf[cs.category.id]?.takeIf { it.limit > 0 }?.let { cs.category.id to it.spent.toFloat() / it.limit }
    }.toMap()
    return com.owl.tracker.ui.components.RingMoods(
        com.owl.tracker.ui.components.OwlSay(com.owl.tracker.ui.components.OwlMood.of(dash.spent, dash.overall.takeIf { it > 0 }), month, monthLine), cats, use,
        spent = dash.spent, budget = dash.overall.coerceAtLeast(0),
    )
}

/** 2.18: "Where it went" for a week or a picked day, as jars and cards (see [com.owl.tracker.ui.ScopeJars]). */
@Composable
private fun ScopeWhereJars(
    vm: AppViewModel,
    scope: com.owl.tracker.ui.JarScope,
    start: LocalDate,
    day: Int,
    categories: List<com.owl.tracker.ui.CategorySpend>,
    children: Map<String, List<com.owl.tracker.ui.CategorySpend>>,
    spending: List<Txn>,
    shares: Map<String, Long>,
    monthBudgets: Map<String, Long>,
    tree: com.owl.tracker.data.CategoryTree,
    catMap: Map<String, Category>,
    sweepKey: Any?,
    onOpen: (String) -> Unit,
) {
    val end = start.plusDays(if (scope == com.owl.tracker.ui.JarScope.WEEK) 7 else 1)
    val flow = remember(start, end) { vm.windowTxns(start.minusDays(com.owl.tracker.ui.ScopeJars.LOOK_BACK_DAYS), end) }
    val window by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    val windowSpend = remember(window, catMap) { window.flatMap { it.portions() }.filter { vm.counts(it, catMap) && !vm.investing(it, catMap) } }
    val timeFmt = remember { java.time.format.DateTimeFormatter.ofPattern("h:mm a", com.owl.tracker.i18n.I18n.locale) }
    val narrow = remember { com.owl.tracker.ui.ScopeJars.NARROW_DAY }
    val cards = remember(scope, start, day, categories, children, spending, windowSpend, shares, monthBudgets, tree) {
        com.owl.tracker.ui.ScopeJars.cards(
            scope, start, day, categories, children, spending, windowSpend, shares, monthBudgets, tree,
            dateOf = { vm.dateOf(it) },
            timeOf = { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).format(timeFmt) },
            dayLabel = { it.format(narrow) },
        )
    }
    com.owl.tracker.ui.components.WhereJars(cards, null, catMap, sweepKey, onOpen)
}

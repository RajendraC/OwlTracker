package com.owl.tracker.ui

import com.owl.tracker.i18n.tr
import com.owl.tracker.ui.components.LaunchAct
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.owl.tracker.AppContainer
import com.owl.tracker.data.AppSettings
import com.owl.tracker.data.Category
import com.owl.tracker.data.CategoryTree
import com.owl.tracker.data.Repository
import com.owl.tracker.data.Schema
import com.owl.tracker.data.Txn
import com.owl.tracker.backup.BackupCodec
import com.owl.tracker.backup.BackupContent
import com.owl.tracker.backup.BackupException
import com.owl.tracker.backup.BackupHeader
import com.owl.tracker.licence.Access
import com.owl.tracker.licence.StoreState
import com.owl.tracker.sms.ImportEngine
import com.owl.tracker.core.BudgetMath
import com.owl.tracker.core.BudgetPeriod
import com.owl.tracker.core.BudgetState
import com.owl.tracker.core.BudgetStatus
import com.owl.tracker.core.Direction
import com.owl.tracker.core.ImportFilters
import com.owl.tracker.core.Institutions
import com.owl.tracker.core.Money
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class Tab { HOME, ACTIVITY, BUDGETS, MORE }

/** An owl badge: earned or still to earn. */
data class Badge(val id: String, val name: String, val earnedText: String, val howTo: String, val earned: Boolean)

/** A built-in category's name in the app's language (a name someone typed has no translation and stays). */
fun categoryLabel(name: String): String = tr(name)

/** A badge's picture, on the Streaks page and in pictures to share. */
fun badgeEmoji(id: String) = when (id) {
    "wise_start" -> "🦉"; "thrifty" -> "🪙"; "on_target" -> "🎯"; "saver" -> "🌱"; "zero_day" -> "🌟"
    "sorted" -> "🧹"; "steady" -> "🏔️"; "two_months" -> "✌️"; "investor" -> "📈"; else -> "⭐"
}

/** Streaks and badges together. */
data class Streak(val info: com.owl.tracker.core.StreakInfo, val badges: List<Badge>)

/**
 * 1.9.48, "Good money moves" on Home: only the good things this budget month. [investMonths]: budget months in a
 * row with an investment (this one if it has one, else up to last month), oldest to newest in [lastMonths].
 */
data class MoneyMoves(
    val investedPaise: Long,
    val topInvestments: List<Pair<String, Long>>,
    val incomePaise: Long,
    val investMonths: Int,
    val bestInvestMonths: Int,
    val lastMonths: List<Pair<com.owl.tracker.core.BudgetPeriod, Boolean>>,
    val goal: com.owl.tracker.data.Goal?,
    val noSpendDays: Int,
) {
    val any: Boolean get() = investedPaise > 0 || investMonths > 1 || goal != null || noSpendDays > 0
}

/** A month's recap: the story of cards shown on its first days, built on the phone from that month's payments. */
data class Recap(
    val month: String, val previousMonth: String, val period: BudgetPeriod, val spent: Long, val budget: Long, val payments: Int,
    val biggestDay: LocalDate?, val biggestDayPaise: Long, val biggestDayMerchant: String?,
    val topMerchant: String?, val topMerchantCount: Int, val topMerchantPaise: Long,
    val topCategory: Category?, val topCategoryPaise: Long,
    val noSpendDays: Int, val daysWithinShare: Int, val days: Int, val invested: Long, val previousSpent: Long,
)

enum class Screen(val tab: Tab? = null) {
    WELCOME, DISCLOSURE, IMPORT_FILTERS, IMPORT_REVIEW, IMPORTING, BUDGET_SETUP, NUDGES_SETUP, READY,
    HOME(Tab.HOME), ACTIVITY(Tab.ACTIVITY), BUDGETS(Tab.BUDGETS), MORE(Tab.MORE),
    TOOLS, MANDATES, CATEGORIES, SETTINGS, INSIGHTS, PRIVACY, DB_ERROR, UNLOCK, BACKUP, RULES, ADJUST_BUDGETS, STREAKS, BILLS, GOALS, EVENTS, EVENT, HOUSEHOLD,
}

sealed interface Sheet {
    data class TxnDetail(val id: Long) : Sheet
    data class CategoryPick(val txId: Long) : Sheet
    /** "Was this right?" for a new payment: its category, or one of a few others, in one tap. */
    data class QuickCheck(val txId: Long) : Sheet
    /** 2.11: a bill shared with friends: how many people, and (if you like) who. */
    data class SharedBill(val txId: Long) : Sheet
    /** A new savings goal, or changing one ([id]). */
    data class GoalEdit(val id: String?) : Sheet
    /** A subscription or bill added by hand, or changing one ([id]); [bill] for a new bill. */
    data class PlannedEdit(val id: String?, val bill: Boolean) : Sheet
    /** Putting money into a goal's jar ([suggest]: an amount to offer, like last month's leftover). */
    data class GoalAdd(val id: String, val suggest: Long = 0) : Sheet
    /** A new event budget (Diwali, a wedding, a trip), or changing one ([id]). */
    data class EventEdit(val id: String?) : Sheet
    /** Starting a household, or joining one from an invite that was opened. */
    data object HouseSetup : Sheet
    /** 2.14: reading payment app notifications, for payments banks no longer text about. */
    data object PayNotifs : Sheet
    /** 2.18: rates for payments in another currency (built-in, or the user's own). */
    data object FxRates : Sheet
    data class Split(val txId: Long) : Sheet
    data class Rename(val txId: Long) : Sheet
    data class MerchantIcon(val txId: Long) : Sheet
    /** Which card or account a payment came from, when its SMS didn't say (or said wrong). */
    data class AccountPick(val txId: Long) : Sheet
    /** Share a report: period, page or Excel, with or without card and account numbers. */
    data object ShareReport : Sheet
    data class BudgetEdit(val key: String) : Sheet
    /** [inGroup]: a new category starts in this group. */
    data class CategoryEdit(val id: String?, val inGroup: String? = null) : Sheet
    data object AddExpense : Sheet
    data object DeleteData : Sheet
    data object Skipped : Sheet
    /** Every category budget that is over, with its buttons (opened from Home's one-line note or the Over budget figure). */
    data object OverBudget : Sheet
}

enum class ConfirmKind { DELETE, RESET }
enum class ImportMode { ONBOARDING, SETTINGS }
enum class ReviewChip { ALL, OUT, IN, UNSURE }
enum class DeleteOption { OLDER_3, OLDER_6, ACCOUNT, ALL_SMS }
enum class ActivityFilter { ALL, SPENT, RECEIVED, REVIEW }

/**
 * A short message at the bottom of the screen. With [owl], the owl reacts in it: [text] is the title and [line]
 * the line under it; [still] shows only its face (the "Calm" setting).
 */
class UiMessage(
    val text: String, val actionLabel: String? = null, val action: (() -> Unit)? = null,
    val owl: com.owl.tracker.ui.components.OwlMood? = null, val line: String? = null, val still: Boolean = false,
)

/** A milestone the owl celebrates full screen, once: a badge earned or a goal saved up. */
data class Celebration(val title: String, val line: String, val badgeName: String, val emoji: String, val share: SharePicture)

/**
 * A picture to share, made on the phone. None of them carries a rupee amount or a percentage: only wins (days,
 * badges, a goal reached), the app's name and where to get it.
 */
sealed interface SharePicture {
    /** A month's wins. [under] true under budget, false over, null without a budget; [lessThanBefore] spent less than [previousMonth]. */
    data class Month(
        val month: String, val previousMonth: String, val under: Boolean?, val daysWithinShare: Int, val days: Int,
        val noSpendDays: Int, val lessThanBefore: Boolean, val badges: Int,
    ) : SharePicture
    data class BadgeEarned(val name: String, val emoji: String, val what: String) : SharePicture
    data class GoalReached(val name: String, val emoji: String) : SharePicture
}

data class CategorySpend(val category: Category, val paise: Long)
data class CategoryBudgetRow(val category: Category, val spent: Long, val limit: Long, val status: BudgetStatus)
data class OverItem(
    val title: String, val subtitle: String, val categoryId: String?, val budgetKey: String,
    val name: String = "", val spent: Long = 0L, val limit: Long = 0L, val daysLeftText: String = "",
)

data class Dashboard(
    val period: BudgetPeriod,
    val label: String,
    val isCurrent: Boolean,
    val dayNumber: Int,
    val spent: Long,
    val overall: Long,
    val status: BudgetStatus?,
    val byCategory: List<CategorySpend>,
    val recent: List<Txn>,
    val reviewCount: Int,
    val over: List<OverItem>,
    val categoryRows: List<CategoryBudgetRow>,
    val unbudgeted: List<CategorySpend>,
    /**
     * What's inside each group in [byCategory], biggest first: its categories, and the group itself for payments not
     * sorted yet (an Amazon order). Groups only; categories on their own aren't here.
     */
    val children: Map<String, List<CategorySpend>> = emptyMap(),
    /** 1.9.55: put into goals this month: not spending, but set aside from the budget (lowers what's left). */
    val setAside: Long = 0,
    /** 2.3: invested this month: money out, but apart from spending and the budget (its own ring on Home). */
    val invested: Long = 0,
    /** 2.3: the month's invest goal (0: none set). */
    val investGoal: Long = 0,
)

/**
 * Spending by group (and categories on their own), and what's inside each group: Home's ring, budgets and the week
 * are by group. [spends]: payments that count as spending, split ones as their parts.
 */
fun rollUp(spends: List<Txn>, cats: List<Category>): Pair<List<CategorySpend>, Map<String, List<CategorySpend>>> {
    val tree = com.owl.tracker.data.CategoryTree(cats)
    val byLeaf = spends.groupBy { it.categoryId }.mapValues { (_, l) -> l.sumOf { it.amountPaise } }.filterValues { it > 0 }
    val tops = byLeaf.entries.groupBy({ tree.top(it.key) }, { it.value }).mapValues { it.value.sum() }
    val byTop = tops.mapNotNull { (id, v) -> tree.byId[id]?.let { CategorySpend(it, v) } }.sortedByDescending { it.paise }
    val children = byLeaf.entries.groupBy { tree.top(it.key) }.filterKeys { tree.isGroup(it) }
        .mapValues { (_, l) -> l.mapNotNull { (id, v) -> tree.byId[id]?.let { CategorySpend(it, v) } }.sortedByDescending { it.paise } }
    return byTop to children
}


data class ImportUi(
    val mode: ImportMode = ImportMode.ONBOARDING,
    val scanning: Boolean = false,
    val scan: ImportEngine.Scan? = null,
    val draft: ImportFilters = ImportFilters(),
    val wordInput: String = "",
    val reviewOff: Set<Long> = emptySet(),
    val monthsOff: Set<YearMonth> = emptySet(),
    val chip: ReviewChip = ReviewChip.ALL,
    val running: Boolean = false,
    val progress: Float = 0f,
    val result: ImportEngine.Result? = null,
    /** Importing the built-in sample messages instead of the inbox. */
    val sample: Boolean = false,
)

/** The Backup & restore screen. Passwords live only here, in memory, while the screen is open. */
data class BackupUi(
    val protect: Boolean = true,
    val password: String = "",
    val confirm: String = "",
    /** What's running right now ("Encrypting your backup…"); null when idle. */
    val working: String? = null,
    val exported: String? = null,
    val fileName: String? = null,
    val header: BackupHeader? = null,
    val restorePassword: String = "",
    /** The unlocked, checked backup, ready to restore. */
    val content: BackupContent? = null,
    val replace: Boolean = false,
    val error: String? = null,
    val restored: Repository.RestoreCounts? = null,
) {
    val passwordProblem: String?
        get() = when {
            !protect -> null
            password.length < BackupCodec.MIN_PASSWORD -> tr("Use at least {0} characters", BackupCodec.MIN_PASSWORD)
            confirm != password -> tr("The two passwords don't match")
            else -> null
        }
}

data class DeleteUi(
    val option: DeleteOption = DeleteOption.OLDER_3,
    val group: String? = null,
    val stopImporting: Boolean = true,
    val counts: Map<DeleteOption, Int> = emptyMap(),
    val groups: List<Pair<String, Int>> = emptyList(),
) {
    val selectedCount: Int get() = counts[option] ?: 0
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(private val c: AppContainer) : ViewModel() {

    private val repo = c.repo
    private val engine = c.importEngine
    private val zone: ZoneId get() = c.clock.zone
    fun today(): LocalDate = LocalDate.now(c.clock)
    fun nowMillis(): Long = c.clock.millis()

    /** A new version from Google Play (the card on Home), and What's new after updating. */
    val appUpdate get() = c.updates.state
    val whatsNew get() = c.updates.whatsNew
    fun updateNow() = c.updates.update()
    fun updateLater() = c.updates.later()
    fun restartToUpdate() = c.updates.restart()
    fun finishUpdateInPlay() = c.updates.openPlay()
    fun closeWhatsNew() = c.updates.closeWhatsNew()
    val timeZone: ZoneId get() = zone
    fun now(): Long = c.clock.millis()
    val appIcons get() = c.appIcons

    // ---------------- navigation ----------------

    private val _screen = MutableStateFlow<Screen?>(null)
    val screen: StateFlow<Screen?> = _screen.asStateFlow()
    private val history = ArrayDeque<Screen>()

    private val _sheet = MutableStateFlow<Sheet?>(null)
    val sheet: StateFlow<Sheet?> = _sheet.asStateFlow()

    private val _confirm = MutableStateFlow<ConfirmKind?>(null)
    val confirm: StateFlow<ConfirmKind?> = _confirm.asStateFlow()

    val messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8)
    val locked = MutableStateFlow(false)
    private var backgroundAt: Long? = null

    fun go(s: Screen) {
        val cur = _screen.value
        if (cur != null && cur != s) {
            if (s.tab != null) history.clear()
            else if (cur != Screen.IMPORTING) history.addLast(cur)
        }
        _screen.value = s
    }

    /** Returns false when there is nowhere to go back to, so the system can close the app. */
    fun back(): Boolean {
        if (_confirm.value != null) { _confirm.value = null; return true }
        if (_sheet.value != null) { closeSheet(); return true }
        val cur = _screen.value ?: return false
        if (cur == Screen.IMPORTING) return true
        if (history.isNotEmpty()) { _screen.value = history.removeLast(); return true }
        if (cur.tab != null && cur != Screen.HOME) { _screen.value = Screen.HOME; return true }
        return false
    }

    fun openSheet(s: Sheet) {
        val edits = s is Sheet.AddExpense || s is Sheet.BudgetEdit || s is Sheet.CategoryEdit || s is Sheet.CategoryPick ||
            s is Sheet.Rename || s is Sheet.MerchantIcon
        if (edits && !editable()) return
        _sheet.value = s
    }
    fun closeSheet() { _sheet.value = null }
    fun dismissConfirm() { _confirm.value = null }

    private fun say(text: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        messages.tryEmit(UiMessage(text, actionLabel, action))
    }

    // ---------------- data ----------------

    val settings: StateFlow<AppSettings?> = repo.observeSettings()
        .catch { _screen.value = Screen.DB_ERROR }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** 2.15: payments that may be another one seen twice: each one's id to the other's. */
    val possibleDoubles: StateFlow<Map<Long, Long>> = settings.map { st -> com.owl.tracker.data.Doubles.parse(st?.possibleDoubles.orEmpty()).toMap() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Categories as saved (English names for the built-in ones). */
    private val savedCategories: StateFlow<List<Category>> = repo.observeCategories()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Bumped when the language changes under tests (outside tests the app restarts instead). */
    val languageVersion = MutableStateFlow(0)

    /** Categories as shown: built-in names in the app's language; names people typed stay as typed. */
    val categories: StateFlow<List<Category>> = combine(savedCategories, languageVersion) { list, _ -> list }
        .map { list -> if (com.owl.tracker.i18n.I18n.lang == "en") list else list.map { it.copy(name = categoryLabel(it.name)) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val budgets: StateFlow<Map<String, Long>> = repo.observeBudgets()
        .catch { emit(emptyMap()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val storage: StateFlow<Repository.Storage> = repo.observeStorage()
        .catch { emit(Repository.Storage(0, null, emptyMap())) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Repository.Storage(0, null, emptyMap()))

    val ruleCount: StateFlow<Int> = repo.observeRuleCount().catch { emit(0) }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    private val monthOffset = MutableStateFlow(0)

    val period: StateFlow<BudgetPeriod> = combine(settings, monthOffset) { s, off -> periodAt(s?.budgetStartDay ?: 1, off) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, periodAt(1, 0))

    val canGoForward: StateFlow<Boolean> = monthOffset.map { it < 0 }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun previousMonth() = monthOffset.update { (it - 1).coerceAtLeast(-24) }
    fun nextMonth() = monthOffset.update { (it + 1).coerceAtMost(0) }

    /** 2.7: straight to a month from Home's title (0 this month, -1 the one before…). */
    fun goToMonth(offset: Int) { monthOffset.value = offset.coerceIn(-24, 0) }

    /** 2.7: the last [count] months for Home's month list: (offset, label), this month first. */
    fun recentMonths(count: Int = 13): List<Pair<Int, String>> =
        (0 downTo -(count - 1)).map { it to periodLabel(periodAt(settings.value?.budgetStartDay ?: 1, it)) }

    val periodTxns: StateFlow<List<Txn>> = period
        .flatMapLatest { p -> repo.observeTransactions(startMs(p.start), startMs(p.endExclusive)) }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val dashboard: StateFlow<Dashboard?> by lazy {
        combine(periodTxns, categories, budgets, period, goals) { t, cats, b, p, g -> buildDashboard(t, cats, b, p, com.owl.tracker.data.Goals.setAside(g, p.start, p.endExclusive)) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    }

    // ---------------- Home: a month or a week ----------------

    val homeMode = MutableStateFlow(HomeMode.MONTH)
    private val weekStart = MutableStateFlow(com.owl.tracker.core.Weeks.startOf(today()))

    val canGoForwardWeek: StateFlow<Boolean> = weekStart.map { it.isBefore(com.owl.tracker.core.Weeks.startOf(today())) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Week view: this week if the month on screen is the current one, else that month's last week. */
    fun showWeek() {
        val p = period.value
        val t = today()
        weekStart.value = com.owl.tracker.core.Weeks.startOf(if (p.contains(t)) t else p.endExclusive.minusDays(1))
        homeMode.value = HomeMode.WEEK
    }

    /** A week from the month's calendar. */
    fun openWeek(start: LocalDate) {
        val current = com.owl.tracker.core.Weeks.startOf(today())
        weekStart.value = com.owl.tracker.core.Weeks.startOf(start).let { if (it.isAfter(current)) current else it }
        homeMode.value = HomeMode.WEEK
    }

    /** Month view: the budget month the week on screen ends in (or today, for this week). */
    fun showMonth() {
        val t = today()
        val day = weekStart.value.plusDays(6).let { if (it.isAfter(t)) t else it }
        val startDay = settings.value?.budgetStartDay ?: 1
        var p = BudgetMath.periodFor(t, startDay)
        var off = 0
        while (!p.contains(day) && off > -24) { p = p.previous(startDay); off-- }
        monthOffset.value = off
        homeMode.value = HomeMode.MONTH
    }

    private fun earlier(a: LocalDate, b: LocalDate): LocalDate = if (a.isBefore(b)) a else b

    fun previousWeek() = weekStart.update { if (it.isAfter(today().minusYears(2))) it.minusDays(7) else it }
    fun nextWeek() = weekStart.update { if (it.isBefore(com.owl.tracker.core.Weeks.startOf(today()))) it.plusDays(7) else it }

    /**
     * The week's transactions and the four weeks before (for the comparison, and a usual day when there's no budget),
     * reaching back to the start of the week's budget month for what's left this month. Only read in week view.
     */
    private val weekWindow: StateFlow<Pair<LocalDate?, List<Txn>>> = combine(homeMode, weekStart, settings) { m, s, st ->
        if (m == HomeMode.WEEK) s to (st?.budgetStartDay ?: 1) else null
    }
        .distinctUntilChanged()
        .flatMapLatest { key ->
            val window: Flow<Pair<LocalDate?, List<Txn>>> = if (key == null) kotlinx.coroutines.flow.flowOf(null to emptyList())
            else {
                val (s, startDay) = key
                val from = earlier(s.minusDays(28), BudgetMath.periodFor(earlier(s.plusDays(6), today()), startDay).start)
                repo.observeTransactions(startMs(from), startMs(s.plusDays(7))).map { s to it }
            }
            window
        }
        .catch { emit(null to emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null to emptyList())

    val weekView: StateFlow<WeekView?> = combine(weekWindow, categories, budgets, settings, weekStart) { (s, t), cats, b, st, ws ->
        if (s == null || s != ws) null else buildWeekView(s, t, cats, b, st?.budgetStartDay ?: 1)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private fun spendsOf(txns: List<Txn>, catMap: Map<String, Category>) = txns.flatMap { it.portions() }.filter { counts(it, catMap) }
        .map { com.owl.tracker.core.DaySpend(dateOf(it.occurredAt), it.amountPaise, it.categoryId in FIXED_CATEGORIES, catMap[it.categoryId]?.isInvestment == true) }

    private fun buildWeekView(start: LocalDate, window: List<Txn>, cats: List<Category>, budgets: Map<String, Long>, startDay: Int): WeekView {
        val w = com.owl.tracker.core.Weeks
        val catMap = cats.associateBy { it.id }
        val today = today()
        val end = start.plusDays(7)
        val spends = spendsOf(window, catMap)
        // EMIs and rent are left out of the days, so their part of the budget is set aside before sharing it out
        val overall = w.everydayBudget(budgets[Schema.OVERALL] ?: 0L, FIXED_CATEGORIES.sumOf { budgets[it] ?: 0L }, spends.filter { it.fixed }.sumOf { it.paise })
        val usual = w.usualDay(spends, start.minusDays(28), start).takeIf { it > 0 }
            ?: w.usualDay(spends, start, earlier(end, today.plusDays(1)))
        val share = if (overall > 0) DayShare(w.dailyShare(overall, BudgetMath.periodFor(earlier(end.minusDays(1), today), startDay).days), true) else DayShare(usual, false)
        val shareOf: (LocalDate) -> Long = if (overall > 0) { d -> w.dailyShare(overall, BudgetMath.periodFor(d, startDay).days) } else { _ -> usual }
        val days = w.totals(w.daysOf(start), spends, today, shareOf)
        val inWeek = window.filter { val d = dateOf(it.occurredAt); !d.isBefore(start) && d.isBefore(end) }
        val counted = inWeek.flatMap { it.portions() }.filter { counts(it, catMap) }
        val byCategory = rollUp(counted, cats).first
        val periodDays = BudgetMath.periodFor(earlier(end.minusDays(1), today), startDay).days
        val isCurrent = !today.isBefore(start) && today.isBefore(end)
        val mon = { d: LocalDate -> d.format(SHORT) }
        val title = when {
            isCurrent -> tr("This week so far")
            start == w.startOf(today).minusDays(7) -> tr("Last week")
            else -> tr("Week of {0}", mon(start))
        }
        // What's left this budget month, as the month card would say it
        var monthLeft: Long? = null
        var safe = 0L
        var daysLeft = 0
        val month = BudgetMath.periodFor(today, startDay)
        if (isCurrent && overall > 0) {
            val spentMonth = spends.filter { month.contains(it.date) }.sumOf { it.paise }
            val status = BudgetMath.status(spentMonth, overall, month.dayNumber(today), month.days)
            monthLeft = overall - spentMonth
            safe = status.safePerDayPaise
            daysLeft = month.days - month.dayNumber(today)
        }
        return WeekView(
            start = start, label = w.label(start), title = title, isCurrent = isCurrent, days = days, txns = inWeek,
            spent = counted.sumOf { it.amountPaise }, fixed = counted.filter { it.categoryId in FIXED_CATEGORIES }.sumOf { it.amountPaise },
            compare = w.compare(start, spends, today), share = share, byCategory = byCategory,
            weekShare = if (overall > 0) overall * 7 / periodDays else 0L,
            categoryShares = budgets.filterKeys { it != Schema.OVERALL && it != Schema.INVEST_GOAL }.mapValues { it.value * 7 / periodDays },
            monthLeft = monthLeft, safePerDay = safe, daysLeft = daysLeft,
            monthName = if (month.start.dayOfMonth == 1) month.start.format(DateTimeFormatter.ofPattern("MMMM", com.owl.tracker.i18n.I18n.locale)) else tr("this budget month"),
        )
    }

    /** The budget month on screen as a calendar, a row a week, each day coloured against its share of the budget. */
    fun monthCalendar(dash: Dashboard, txns: List<Txn>, cats: List<Category>): MonthCalendar {
        val w = com.owl.tracker.core.Weeks
        val catMap = cats.associateBy { it.id }
        val today = today()
        val p = dash.period
        val spends = spendsOf(txns, catMap)
        // EMIs and rent are left out of the days, so their part of the budget is set aside before sharing it out
        // 1.9.55: money set aside for goals comes off the budget before it's shared out
        val everyday = w.everydayBudget(dash.overall - dash.setAside, FIXED_CATEGORIES.sumOf { budgets.value[it] ?: 0L }, spends.filter { it.fixed }.sumOf { it.paise })
        val share = if (dash.overall > 0) DayShare(w.dailyShare(everyday, p.days), true)
        else DayShare(w.usualDay(spends, p.start, earlier(p.endExclusive, today.plusDays(1))), false)
        val title = if (p.start.dayOfMonth == 1) p.start.format(DateTimeFormatter.ofPattern("MMMM", com.owl.tracker.i18n.I18n.locale)) else dash.label
        return MonthCalendar(w.calendar(p.start, p.endExclusive, spends, today) { share.paise }, share, title, firstPaymentDay.value,
            com.owl.tracker.data.Goals.setAsideByDay(goals.value, p.start, p.endExclusive))
    }

    // ---------------- Streaks, badges and no-spend days ----------------

    /** "Good money moves" this budget month (see [MoneyMoves]); works with or without a budget. */
    val moneyMoves: StateFlow<MoneyMoves?> by lazy {
        combine(streakTxns, categories, settings, goals, firstPaymentDay) { txns, cats, s, gs, first ->
            if (s == null) return@combine null
            val catMap = cats.associateBy { it.id }
            val today = today()
            val period = BudgetMath.periodFor(today, s.budgetStartDay)
            fun inP(t: Txn, p: com.owl.tracker.core.BudgetPeriod) = dateOf(t.occurredAt).let { !it.isBefore(p.start) && it.isBefore(p.endExclusive) }
            val parts = txns.flatMap { it.portions() }
            val invested = parts.filter { it.isInvested(catMap[it.categoryId]) }
            val now = invested.filter { inP(it, period) }
            val top = now.groupBy { it.merchantName.ifBlank { tr("Investments") } }.mapValues { (_, l) -> l.sumOf { it.amountPaise } }
                .entries.sortedByDescending { it.value }.take(2).map { it.key to it.value }
            val income = parts.filter { it.isIncome(catMap[it.categoryId]) && inP(it, period) }.sumOf { it.amountPaise }
            val periods = generateSequence(period) { it.previous(s.budgetStartDay) }.take(13).toList()
            val has = periods.map { p -> invested.any { inP(it, p) } }
            var run = 0
            for (i in (if (has[0]) 0 else 1) until has.size) { if (has[i]) run++ else break }
            var best = 0; var r = 0
            for (h in has.reversed()) { if (h) { r++; best = maxOf(best, r) } else r = 0 }
            val everyday = parts.filter { counts(it, catMap) && it.categoryId !in FIXED_CATEGORIES && catMap[it.categoryId]?.isInvestment != true }
                .groupBy { dateOf(it.occurredAt) }.mapValues { (_, l) -> l.sumOf { it.amountPaise } }
            val noSpend = generateSequence(maxOf(period.start, first ?: today)) { it.plusDays(1) }
                .takeWhile { it.isBefore(today) && it.isBefore(period.endExclusive) }.count { (everyday[it] ?: 0L) == 0L }
            MoneyMoves(
                now.sumOf { it.amountPaise }, top, income, run, maxOf(best, run),
                periods.take(5).reversed().zip(has.take(5).reversed()),
                gs.filter { it.savedPaise > 0 && !it.done }.maxByOrNull { it.fraction },
                if (first == null) 0 else noSpend,
            )
        }.catch { emit(null) }.stateIn(viewModelScope, SharingStarted.Lazily, null)
    }

    /** The first day with a recorded payment: days before it are neither no-spend days nor streak days. */
    val firstPaymentDay: StateFlow<LocalDate?> = repo.observeStorage()
        .map { runCatching { repo.earliestTransaction()?.let { ms -> dateOf(ms) } }.getOrNull() }
        .catch { emit(null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The last 400 days of payments, for streaks and badges. */
    private val streakTxns: StateFlow<List<Txn>> = repo.observeTransactions(startMs(today().minusDays(400)), startMs(today().plusDays(1)))
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    /**
     * Streaks against today's share (the budget after EMIs and rent, over this month's days; the same share is
     * used for earlier days), and the badges earned. Null without a monthly budget.
     */
    val streaks: StateFlow<Streak?> = combine(streakTxns, categories, budgets, settings, firstPaymentDay) { txns, cats, b, s, first ->
        val overall = b[Schema.OVERALL] ?: 0L
        if (overall <= 0 || s == null) return@combine null
        val catMap = cats.associateBy { it.id }
        val today = today()
        val period = BudgetMath.periodFor(today, s.budgetStartDay)
        val counted = txns.flatMap { it.portions() }.filter { counts(it, catMap) }
        val inMonth = counted.filter { val d = dateOf(it.occurredAt); !d.isBefore(period.start) && d.isBefore(period.endExclusive) }
        val everydayBudget = com.owl.tracker.core.Weeks.everydayBudget(overall, FIXED_CATEGORIES.sumOf { b[it] ?: 0L }, inMonth.filter { it.categoryId in FIXED_CATEGORIES }.sumOf { it.amountPaise })
        val share = com.owl.tracker.core.Weeks.dailyShare(everydayBudget, period.days)
        // 1.9.48: investing is good money management, not spending: it never breaks a streak or a no-spend day
        val everyday = counted.filter { it.categoryId !in FIXED_CATEGORIES && catMap[it.categoryId]?.isInvestment != true }.groupBy { dateOf(it.occurredAt) }.mapValues { (_, l) -> l.sumOf { it.amountPaise } }
        val months = generateSequence(period.previous(s.budgetStartDay)) { it.previous(s.budgetStartDay) }.take(12)
            .takeWhile { first != null && it.endExclusive.isAfter(first) }.toList()
        val info = com.owl.tracker.core.Streaks.compute(everyday, share, first, today, period, months)
        // Finished months within the budget, newest first
        val monthSpent = months.map { m -> counted.filter { val d = dateOf(it.occurredAt); !d.isBefore(m.start) && d.isBefore(m.endExclusive) }.sumOf { it.amountPaise } }
        val under = monthSpent.map { it in 1..overall }
        val twoInARow = under.zipWithNext().any { (a, c) -> a && c }
        val invested = counted.any { catMap[it.categoryId]?.isInvestment == true }
        val reviewLeft = txns.count { it.needsReview }
        val badges = listOf(
            Badge("wise_start", tr("Wise start"), tr("A month of tracking"), tr("Track your spending for a month"), first != null && !first.isAfter(today.minusDays(30))),
            Badge("thrifty", tr("Thrifty owl"), tr("7 days in a row within your share"), tr("7 days in a row within your share"), info.bestDays >= 7),
            Badge("on_target", tr("On target"), tr("3 weeks in a row within budget"), tr("3 weeks in a row within budget"), info.bestWeeks >= 3),
            Badge("saver", tr("Saver"), tr("A month under budget"), tr("Finish a month under budget"), under.any { it }),
            Badge("zero_day", tr("Zero day"), tr("5 no-spend days in a month"), tr("5 no-spend days in one month"), info.bestNoSpendMonth >= 5),
            Badge("sorted", tr("Sorted owl"), tr("Nothing left to sort"), tr("Sort every payment"), reviewLeft == 0 && txns.size >= 30),
            Badge("steady", tr("Steady"), tr("30 days in a row within your share"), tr("30 days in a row within your share"), info.bestDays >= 30),
            Badge("two_months", tr("Two in a row"), tr("Two months under budget in a row"), tr("Two months under budget in a row"), twoInARow),
            Badge("investor", tr("Investor"), tr("Put money into investments"), tr("Put money into investments"), invested),
        )
        Streak(info, badges)
    }.catch { emit(null) }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    // ---------------- Bills coming up ----------------

    /** Repeating payments found in the last 400 days, minus the ones the user stopped tracking. */
    val bills: StateFlow<List<com.owl.tracker.core.RecurringBill>> = combine(streakTxns, categories, settings) { txns, cats, s ->
        val catMap = cats.associateBy { it.id }
        val ignored = runCatching { org.json.JSONArray(s?.ignoredBills ?: "[]").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } }.getOrDefault(emptySet())
        val seen = txns.filter { it.isSpending(catMap[it.categoryId]) && it.parts.isEmpty() }
            .map { com.owl.tracker.core.Seen(it.merchantKey, it.merchantName, dateOf(it.occurredAt), it.amountPaise, it.categoryId) }
        com.owl.tracker.core.Recurring.detect(seen, today()).filter { it.key !in ignored }
    }.catch { emit(emptyList()) }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    fun stopTrackingBill(key: String, name: String) = viewModelScope.launch {
        repo.updateSettings { s ->
            val a = runCatching { org.json.JSONArray(s.ignoredBills) }.getOrDefault(org.json.JSONArray())
            s.copy(ignoredBills = a.put(key).toString())
        }
        say(tr("{0} won't be shown as a bill any more", name))
    }

    // ---------------- Subscriptions and bills added by hand (1.9.41) ----------------

    val plannedState: StateFlow<com.owl.tracker.data.PlannedState> = settings.map { com.owl.tracker.data.PlannedStore.fromJson(it?.planned) }
        .stateIn(viewModelScope, SharingStarted.Lazily, com.owl.tracker.data.PlannedState())

    /** The Bills tab's picture: what the user added, what was found, nothing twice. */
    /** Every AutoPay the bank messages told of, where it stands today (1.9.42). */
    val mandates: StateFlow<List<com.owl.tracker.core.MandateState>> = settings.map { com.owl.tracker.core.MandateState.fold(com.owl.tracker.data.MandateStore.fromJson(it?.mandates), today()) }
        .catch { emit(emptyList()) }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val billsPicture: StateFlow<BillsPicture> = combine(plannedState, bills, streakTxns, categories, mandates) { ps, found, txns, cats, ms ->
        val catMap = cats.associateBy { it.id }
        val paid = txns.filter { it.isSpending(catMap[it.categoryId]) }.map { com.owl.tracker.core.PaidSeen(it.merchantKey, it.merchantName, dateOf(it.occurredAt), it.amountPaise, it.fx) }
        BillsPicture.of(ps.items, ps.notSubs, found, paid, today(), ms, ps.dismissed)
    }.catch { emit(BillsPicture(emptyList(), emptyMap(), emptyList(), emptyList())) }
        .stateIn(viewModelScope, SharingStarted.Lazily, BillsPicture(emptyList(), emptyMap(), emptyList(), emptyList()))

    /** Which part of the Bills tab is showing: 0 Coming up, 1 Subscriptions, 2 Bills. */
    val billsTab = MutableStateFlow(0)
    fun openBillsTab(i: Int) { billsTab.value = i; go(Screen.MORE) }

    private fun changePlanned(transform: (com.owl.tracker.data.PlannedState) -> com.owl.tracker.data.PlannedState) = viewModelScope.launch {
        repo.updateSettings { s -> s.copy(planned = com.owl.tracker.data.PlannedStore.toJson(transform(com.owl.tracker.data.PlannedStore.fromJson(s.planned)))) }
    }

    fun savePlanned(p: com.owl.tracker.core.PlannedPay, quiet: Boolean = false) {
        if (p.name.isBlank()) return
        _sheet.value = null
        changePlanned { st -> st.copy(items = if (st.items.any { it.id == p.id }) st.items.map { if (it.id == p.id) p else it } else st.items + p) }
        if (!quiet) say(if (p.bill) tr("{0} added to your bills", p.name) else tr("{0} added to your subscriptions", p.name))
    }

    fun deletePlanned(id: String) {
        val name = plannedState.value.items.firstOrNull { it.id == id }?.name ?: return
        _sheet.value = null
        changePlanned { st -> st.copy(items = st.items.filterNot { it.id == id }) }
        say(tr("{0} removed", name))
    }

    /** "Looks like a subscription?" → Add: from the repeating payment, with its amount, gap and next date. */
    fun addFoundAsSubscription(b: com.owl.tracker.core.RecurringBill) = savePlanned(
        com.owl.tracker.core.PlannedPay(
            id = java.util.UUID.randomUUID().toString().take(13), name = b.name, paise = b.paise,
            every = when (b.everyDays) { in 85..95 -> com.owl.tracker.core.Every.QUARTER; in 170..190 -> com.owl.tracker.core.Every.HALF; in 350..380 -> com.owl.tracker.core.Every.YEAR; else -> com.owl.tracker.core.Every.MONTH },
            next = b.next, how = com.owl.tracker.core.PaidHow.OTHER, categoryId = b.categoryId, match = b.key,
        ),
    )

    /** Reads AutoPay news from [messages] (the sync does this for the inbox; the store pictures and tests use it directly). */
    fun noteMandateMessages(messages: List<com.owl.tracker.core.SmsMessage>) = viewModelScope.launch {
        val seen = messages.mapNotNull { com.owl.tracker.core.Mandates.parse(it, zone) }
        repo.updateSettings { st -> st.copy(mandates = com.owl.tracker.data.MandateStore.merge(st.mandates, seen)) }
    }

    /** An AutoPay message's news answered "Not now" or "Keep it": it isn't brought up again. */
    fun dismissMandateNews(id: String) = changePlanned { st -> st.copy(dismissed = st.dismissed + id) }

    /** "Add as a bill" / "Add as subscription" on an AutoPay message: added with what the message said, ready to change. */
    fun addFromMandate(n: MandateNews, bill: Boolean) {
        val m = n.mandate
        val every = when (m.every) { "yearly" -> com.owl.tracker.core.Every.YEAR; "every 6 months" -> com.owl.tracker.core.Every.HALF; "every 3 months" -> com.owl.tracker.core.Every.QUARTER; else -> com.owl.tracker.core.Every.MONTH }
        val t = today()
        var next = m.nextOn ?: m.start ?: t.plusMonths(1)
        var guard = 0
        while (next.isBefore(t) && guard++ < 200) next = com.owl.tracker.core.Planned.advance(next, every)
        val known = com.owl.tracker.core.MerchantRegistry.match(m.payee, null)
        val p = com.owl.tracker.core.PlannedPay(
            id = java.util.UUID.randomUUID().toString().take(13), name = m.payee, paise = m.nextPaise ?: m.maxPaise, every = every, next = next, bill = bill,
            how = if (m.onCard) com.owl.tracker.core.PaidHow.CARD else com.owl.tracker.core.PaidHow.AUTOPAY,
            categoryId = if (bill) n.categoryId else if (n.categoryId == com.owl.tracker.core.Cat.BILLS) com.owl.tracker.core.Cat.SUBSCRIPTIONS else n.categoryId,
            match = known?.key ?: "", askUse = !bill,
        )
        changePlanned { st -> st.copy(items = st.items + p, dismissed = st.dismissed + n.id) }
        say(if (bill) tr("{0} added to your bills", p.name) else tr("{0} added to your subscriptions", p.name))
    }

    /** "Remove it" on a cancelled AutoPay: the subscription or bill it paid comes off the list. */
    fun removeForCancelledMandate(n: MandateNews) {
        val item = n.item ?: return
        changePlanned { st -> st.copy(items = st.items.filterNot { it.id == item.id }, dismissed = st.dismissed + n.id) }
        say(tr("{0} removed", item.name))
    }

    fun notASubscription(key: String, name: String) {
        changePlanned { st -> st.copy(notSubs = st.notSubs + key) }
        say(tr("{0} stays a bill, not a subscription", name))
    }

    // ---------------- Savings goals ----------------

    val goals: StateFlow<List<com.owl.tracker.data.Goal>> = settings.map { com.owl.tracker.data.Goals.fromJson(it?.goals) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private fun saveGoals(transform: (List<com.owl.tracker.data.Goal>) -> List<com.owl.tracker.data.Goal>) = viewModelScope.launch {
        repo.updateSettings { s -> s.copy(goals = com.owl.tracker.data.Goals.toJson(transform(com.owl.tracker.data.Goals.fromJson(s.goals)))) }
    }

    fun saveGoal(id: String?, name: String, emoji: String, targetPaise: Long, by: LocalDate?) {
        if (name.isBlank() || targetPaise <= 0) return
        saveGoals { list ->
            if (id == null) {
                if (list.size >= com.owl.tracker.data.Goals.MAX) list
                else list + com.owl.tracker.data.Goal(java.util.UUID.randomUUID().toString().take(12), name.trim().take(40), emoji, targetPaise, 0, by)
            } else list.map { if (it.id == id) it.copy(name = name.trim().take(40), emoji = emoji, targetPaise = targetPaise, by = by) else it }
        }
        _sheet.value = null
        say(if (id == null) tr("Goal added: {0}", name.trim()) else tr("Goal saved"))
    }

    fun addToGoal(id: String, paise: Long) {
        if (paise <= 0) return
        val g = goals.value.firstOrNull { it.id == id } ?: return
        // 1.9.55: dated, so it comes off this budget month's money
        val day = today()
        saveGoals { list -> list.map { if (it.id == id) it.copy(savedPaise = it.savedPaise + paise, puts = (it.puts.filter { p -> p.first.isAfter(day.minusDays(400)) } + (day to paise)).takeLast(com.owl.tracker.data.Goals.MAX_PUTS)) else it } }
        _sheet.value = null
        val total = g.savedPaise + paise
        if (total >= g.targetPaise && !g.done && settings.value?.owlReacts != "off") {
            celebration.value = Celebration(tr("{0}: done!", g.name), tr("You've set aside all {0}. Treat yourself.", Money.formatInr(g.targetPaise)), tr("Goal reached"), g.emoji, SharePicture.GoalReached(g.name, g.emoji))
        } else say(if (total >= g.targetPaise) tr("🎉 {0} is fully saved!", g.name) else tr("{0} set aside for {1}", Money.formatInr(paise), g.name))
    }

    fun deleteGoal(id: String) {
        val g = goals.value.firstOrNull { it.id == id } ?: return
        saveGoals { list -> list.filter { it.id != id } }
        _sheet.value = null
        say(tr("Removed {0}", g.name))
    }

    // ---------------- Event budgets ----------------

    val events: StateFlow<List<com.owl.tracker.data.EventBudget>> = settings.map { com.owl.tracker.data.Events.fromJson(it?.events) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** An event with what it has gathered so far. */
    data class EventStatus(val event: com.owl.tracker.data.EventBudget, val spend: com.owl.tracker.data.EventSpend)

    /** Every event's spending, kept up to date as payments come in or move. */
    val eventStatus: StateFlow<Map<String, EventStatus>> = events
        .flatMapLatest { list ->
            if (list.isEmpty()) kotlinx.coroutines.flow.flowOf(emptyMap())
            else combine(repo.observeTransactions(startMs(list.minOf { it.start }), startMs(list.maxOf { it.end }.plusDays(1))), categories) { txns, cats ->
                val tree = CategoryTree(cats)
                list.associate { e -> e.id to EventStatus(e, com.owl.tracker.data.Events.spend(e, txns, tree) { dateOf(it.occurredAt) }) }
            }
        }
        .catch { emit(emptyMap()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())


    /** Budgets' tab: 0 Monthly, 1 Events (1.9.38), 2 Goals (1.9.39); both moved here from More. */
    val budgetsTab = MutableStateFlow(0)

    fun openEvents() { budgetsTab.value = 1; go(Screen.BUDGETS) }

    fun openGoals() { budgetsTab.value = 2; go(Screen.BUDGETS) }

    /** The event the Event screen shows. */
    val shownEvent = MutableStateFlow<String?>(null)

    fun openEvent(id: String) { shownEvent.value = id; go(Screen.EVENT) }

    private fun saveEvents(transform: (List<com.owl.tracker.data.EventBudget>) -> List<com.owl.tracker.data.EventBudget>) = viewModelScope.launch {
        repo.updateSettings { s -> s.copy(events = com.owl.tracker.data.Events.toJson(transform(com.owl.tracker.data.Events.fromJson(s.events)))) }
    }

    // ---- Shared household (1.9.37) ----

    val household: StateFlow<com.owl.tracker.data.Household?> = settings
        .map { com.owl.tracker.data.Households.fromJson(it?.household) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** What I spent each day of the last [Households.DAYS] days, by category group (what an update carries). */
    private val myHouseDays: StateFlow<Pair<Map<LocalDate, Map<String, Long>>, List<com.owl.tracker.data.HousePayment>>> = household
        .map { it != null }
        .distinctUntilChanged()
        .flatMapLatest { on ->
            if (!on) kotlinx.coroutines.flow.flowOf(emptyMap<LocalDate, Map<String, Long>>() to emptyList())
            else combine(repo.observeTransactions(startMs(today().minusDays(com.owl.tracker.data.Households.DAYS)), startMs(today().plusDays(1))), categories) { txns, cats ->
                houseDays(txns, CategoryTree(cats))
            }
        }
        .catch { emit(emptyMap<LocalDate, Map<String, Long>>() to emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap<LocalDate, Map<String, Long>>() to emptyList())

    /** What [txns] spent each day by category group, and as payments (what an update carries). */
    private fun houseDays(txns: List<Txn>, tree: CategoryTree): Pair<Map<LocalDate, Map<String, Long>>, List<com.owl.tracker.data.HousePayment>> {
        val days = mutableMapOf<LocalDate, MutableMap<String, Long>>()
        val payments = mutableListOf<com.owl.tracker.data.HousePayment>()
        txns.forEach { t ->
            val day = dateOf(t.occurredAt)
            t.portions().filter { it.isSpending(tree.byId[it.categoryId]) }.forEach { p ->
                val top = tree.top(p.categoryId)
                val m = days.getOrPut(day) { mutableMapOf() }
                m[top] = (m[top] ?: 0) + p.amountPaise
                payments += com.owl.tracker.data.HousePayment(day, t.merchantName, p.amountPaise, top)
            }
        }
        return days.mapValues { it.value.toMap() } to payments.sortedByDescending { it.date }
    }

    /** One person's share of this month's household spending. */
    data class HousePerson(val id: String, val name: String, val me: Boolean, val totalPaise: Long, val byGroup: Map<String, Long>, val updatedAt: Long, val sharesAll: Boolean, val names: Map<String, String>)
    data class HouseView(val h: com.owl.tracker.data.Household, val period: BudgetPeriod, val people: List<HousePerson>, val totalPaise: Long, val byGroup: List<Pair<String, Long>>)

    val houseView: StateFlow<HouseView?> = combine(household, myHouseDays, settings) { h, mine, s ->
        if (h == null || s == null) return@combine null
        val period = BudgetMath.periodFor(today(), s.budgetStartDay)
        val until = period.endExclusive.minusDays(1)
        fun between(days: Map<LocalDate, Map<String, Long>>) = days.filterKeys { period.contains(it) }.values.flatMap { it.entries }
            .groupBy({ it.key }, { it.value }).mapValues { (_, v) -> v.sum() }
        val me = between(mine.first).let { HousePerson(h.meId, h.meName, true, it.values.sum(), it, h.lastSentAt, h.shareAll, emptyMap()) }
        val others = h.others.map { m -> com.owl.tracker.data.Households.spentBetween(m, period.start, until).let { HousePerson(m.id, m.name, false, it.values.sum(), it, m.updatedAt, m.sharesAll, m.names) } }
        val people = listOf(me) + others
        val byGroup = people.flatMap { it.byGroup.entries }.groupBy({ it.key }, { it.value }).mapValues { (_, v) -> v.sum() }.toList().sortedByDescending { it.second }
        HouseView(h, period, people, people.sumOf { it.totalPaise }, byGroup)
    }.catch { emit(null) }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** A member's payments, for the household screen (only from people who share every payment). */
    fun housePayments(id: String): List<com.owl.tracker.data.HousePayment> {
        val h = household.value ?: return emptyList()
        val period = houseView.value?.period ?: return emptyList()
        val list = if (id == h.meId) myHouseDays.value.second else h.others.firstOrNull { it.id == id }?.payments ?: emptyList()
        return list.filter { period.contains(it.date) }.sortedByDescending { it.date }
    }

    /** An invite that was opened, waiting for the person to join with their name. */
    val pendingInvite = MutableStateFlow<com.owl.tracker.data.HouseFile.Invite?>(null)

    /** Household files (invites and updates) ready for the share sheet. */
    /** A household file to hand over: by Quick Share or Bluetooth straight away (1.9.47), or through the share sheet. */
    data class HouseShare(val file: java.io.File, val via: NearbyShare?)
    enum class NearbyShare { QUICK_SHARE, BLUETOOTH }
    val houseShares = MutableSharedFlow<HouseShare>(extraBufferCapacity = 1)
    /** How the next household file goes: set by the button pressed. */
    private var houseVia: NearbyShare? = null

    private suspend fun writeHouse(h: com.owl.tracker.data.Household?) = repo.updateSettings { it.copy(household = com.owl.tracker.data.Households.toJson(h)) }

    /** Changes the stored household in one step on the database thread, so two quick changes can't undo each other. */
    private suspend fun changeHouse(change: (com.owl.tracker.data.Household) -> com.owl.tracker.data.Household) = repo.updateSettings { s ->
        val cur = com.owl.tracker.data.Households.fromJson(s.household) ?: return@updateSettings s
        s.copy(household = com.owl.tracker.data.Households.toJson(change(cur)))
    }

    private fun houseFileName(h: com.owl.tracker.data.Household, kind: String): String {
        val safe = { x: String -> x.filter { it.isLetterOrDigit() || it == ' ' }.trim().replace(' ', '-').ifEmpty { "home" }.take(24) }
        return "owl-${safe(h.name)}-${safe(h.meName)}-$kind-${today()}.owlhome"
    }

    private suspend fun shareHouse(bytes: ByteArray, name: String) {
        runCatching { c.reports.writeForSharing(bytes, name) }
            .onSuccess { houseShares.tryEmit(HouseShare(it, houseVia)); houseVia = null }
            .onFailure { say(tr("Couldn't prepare the file.")) }
    }

    fun startHousehold(name: String, meName: String, shareAll: Boolean, budgetPaise: Long) = viewModelScope.launch {
        if (household.value != null) return@launch
        val h = com.owl.tracker.data.Households.start(name, meName, shareAll, budgetPaise, c.clock.millis())
        writeHouse(h)
        _sheet.value = null
        go(Screen.HOUSEHOLD)
        shareHouse(com.owl.tracker.data.Households.invite(h), houseFileName(h, "invite"))
    }

    /** Sends the invite again (to the next person). */
    fun shareInvite() = viewModelScope.launch {
        val h = household.value ?: return@launch
        if (h.others.size >= com.owl.tracker.data.Households.MAX_PEOPLE - 1) { say(tr("A household is up to {0} people.", com.owl.tracker.data.Households.MAX_PEOPLE.toString())); return@launch }
        shareHouse(com.owl.tracker.data.Households.invite(h), houseFileName(h, "invite"))
    }

    fun joinHousehold(meName: String, shareAll: Boolean) = viewModelScope.launch {
        val invite = pendingInvite.value ?: return@launch
        if (household.value != null) return@launch
        val h = com.owl.tracker.data.Households.join(invite, meName, shareAll)
        writeHouse(h)
        pendingInvite.value = null
        _sheet.value = null
        go(Screen.HOUSEHOLD)
        // The first update tells the others who joined
        sendHouseUpdate(h)
    }

    fun sendHouseUpdate(via: NearbyShare? = null) = viewModelScope.launch { household.value?.let { houseVia = via; sendHouseUpdate(it) } }

    private suspend fun sendHouseUpdate(h: com.owl.tracker.data.Household) {
        val now = c.clock.millis()
        val tree = CategoryTree(categories.value)
        val txns = runCatching { repo.transactions(startMs(today().minusDays(com.owl.tracker.data.Households.DAYS)), startMs(today().plusDays(1))) }.getOrDefault(emptyList())
        val (days, payments) = houseDays(txns, tree)
        val names = days.values.flatMap { it.keys }.toSet().mapNotNull { id -> tree.byId[id]?.takeIf { !it.isSystem }?.let { id to it.name } }.toMap()
        val bytes = com.owl.tracker.data.Households.update(h, now, days, names, payments)
        changeHouse { it.copy(lastSentAt = now) }
        shareHouse(bytes, houseFileName(h, "update"))
    }

    /** A household file opened from another app, or picked in the app. */
    fun openHouseFile(uri: android.net.Uri) = viewModelScope.launch {
        val bytes = runCatching { c.backups.read(uri) }.getOrNull()
        if (bytes == null) { say(tr("Couldn't open that file.")); return@launch }
        openHouseBytes(bytes)
    }

    fun openHouseBytes(bytes: ByteArray) = viewModelScope.launch {
        val problemText = ::houseProblemText
        val file = try { com.owl.tracker.data.Households.peek(bytes) } catch (e: com.owl.tracker.data.HouseholdException) { say(problemText(e.problem)); return@launch }
        val h = household.value
        when (file) {
            is com.owl.tracker.data.HouseFile.Invite -> when {
                h == null -> { pendingInvite.value = file; _sheet.value = Sheet.HouseSetup }
                h.id == file.id -> { go(Screen.HOUSEHOLD); say(tr("You're already in {0}.", h.name)) }
                else -> say(tr("You're already in a household. Leave {0} first to join another.", h.name))
            }
            is com.owl.tracker.data.HouseFile.Update -> {
                if (h == null) { say(tr("Join the household first: open the invite you were sent.")); return@launch }
                var problem: com.owl.tracker.data.HouseholdException.Problem? = null
                var same = false
                var who = ""
                changeHouse { cur ->
                    try {
                        val updated = com.owl.tracker.data.Households.apply(cur, file, today())
                        same = updated == cur
                        who = updated.others.maxByOrNull { it.updatedAt }?.name ?: ""
                        updated
                    } catch (e: com.owl.tracker.data.HouseholdException) { problem = e.problem; cur }
                }
                problem?.let { say(problemText(it)); return@launch }
                go(Screen.HOUSEHOLD)
                if (!same) houseAdded.value = who
                say(if (same) tr("You already have this update.") else tr("Added {0}'s spending.", who))
            }
        }
    }

    private fun houseProblemText(p: com.owl.tracker.data.HouseholdException.Problem): String = when (p) {
        com.owl.tracker.data.HouseholdException.Problem.NOT_HOUSEHOLD -> tr("That isn't an Owl Tracker household file.")
        com.owl.tracker.data.HouseholdException.Problem.OTHER_HOUSEHOLD -> tr("That update is from a different household.")
        com.owl.tracker.data.HouseholdException.Problem.DAMAGED -> tr("That file is damaged or from a different household.")
        com.owl.tracker.data.HouseholdException.Problem.TOO_NEW -> tr("That file is from a newer Owl Tracker. Update the app, then open it again.")
        com.owl.tracker.data.HouseholdException.Problem.FULL -> tr("A household is up to {0} people.", com.owl.tracker.data.Households.MAX_PEOPLE.toString())
        com.owl.tracker.data.HouseholdException.Problem.OWN -> tr("That's your own update. Send it to the others in your household.")
    }

    fun setHouseBudget(paise: Long) = viewModelScope.launch {
        if (household.value == null) return@launch
        changeHouse { it.copy(budgetPaise = paise.coerceAtLeast(0), budgetAt = c.clock.millis()) }
        say(tr("Household budget saved. It reaches the others with your next update."))
    }

    fun setHouseShareAll(all: Boolean) = viewModelScope.launch {
        changeHouse { it.copy(shareAll = all) }
    }

    fun removeHouseMember(id: String) = viewModelScope.launch {
        changeHouse { h -> h.copy(others = h.others.filterNot { it.id == id }) }
    }

    fun leaveHousehold() = viewModelScope.launch {
        writeHouse(null)
        go(Screen.TOOLS)
        say(tr("You left the household. Its spending was removed from this phone."))
    }

    /** Home: the household card, with "send an update" pressed on after a week without one. */
    /** 1.9.47: whose update was just added, for the green note on the household screen (until it's left). */
    val houseAdded = MutableStateFlow<String?>(null)

    fun houseUpdateDue(h: com.owl.tracker.data.Household): Boolean = c.clock.millis() - h.lastSentAt > 7L * 24 * 60 * 60 * 1000

    fun saveEvent(id: String?, template: String, name: String, start: LocalDate, end: LocalDate, budgetPaise: Long, categories: Set<String>) {
        if (name.isBlank() || budgetPaise <= 0 || end.isBefore(start) || categories.isEmpty()) return
        val emoji = com.owl.tracker.data.Events.template(template).emoji
        saveEvents { list ->
            if (id == null) {
                if (list.size >= com.owl.tracker.data.Events.MAX) list
                else list + com.owl.tracker.data.EventBudget(java.util.UUID.randomUUID().toString().take(12), template, name.trim().take(40), emoji, start, end, budgetPaise, categories)
            } else list.map { if (it.id == id) it.copy(template = template, name = name.trim().take(40), emoji = emoji, start = start, end = end, budgetPaise = budgetPaise, categories = categories) else it }
        }
        _sheet.value = null
        say(if (id == null) tr("{0} budget started", name.trim()) else tr("Event saved"))
    }

    fun deleteEvent(id: String) {
        val e = events.value.firstOrNull { it.id == id } ?: return
        saveEvents { list -> list.filter { it.id != id } }
        _sheet.value = null
        if (shownEvent.value == id) back()
        say(tr("Removed {0}", e.name))
    }

    /** Events whose dates include payment [t]: the ones its detail offers to move it in or out of. */
    fun eventsFor(t: Txn): List<com.owl.tracker.data.EventBudget> {
        val day = dateOf(t.occurredAt)
        return if (t.isMoneyIn) emptyList() else events.value.filter { it.covers(day) }
    }

    fun inEvent(e: com.owl.tracker.data.EventBudget, t: Txn): Boolean =
        com.owl.tracker.data.Events.contains(e, t, CategoryTree(categories.value), dateOf(t.occurredAt))

    fun setInEvent(eventId: String, t: Txn, inIt: Boolean) {
        val tree = CategoryTree(categories.value)
        saveEvents { list -> list.map { if (it.id == eventId) com.owl.tracker.data.Events.move(it, t, inIt, tree) else it } }
        events.value.firstOrNull { it.id == eventId }?.let { say(if (inIt) tr("Added to {0}", it.name) else tr("Taken out of {0}", it.name)) }
    }

    /** Home: events on now or starting within two weeks, soonest first. */
    fun eventsOnHome(map: Map<String, EventStatus>): List<EventStatus> {
        val t = today()
        return map.values.filter { !it.event.isOver(t) && !it.event.start.isAfter(t.plusDays(14)) }.sortedBy { it.event.start }
    }

    /** What an event that ended in the last week came to, once, for Home's wrap-up card. */
    data class EventWrap(val status: EventStatus, val before: Long?, val goal: com.owl.tracker.data.Goal?)

    fun eventWrap(map: Map<String, EventStatus>, goals: List<com.owl.tracker.data.Goal>): EventWrap? {
        if (!homeOffersOn) return null
        val t = today()
        val done = map.values.filter { it.event.isOver(t) && !it.event.end.isBefore(t.minusDays(7)) && !nudgePrefs.getBoolean("event_done_${it.event.id}", false) }
            .maxByOrNull { it.event.end } ?: return null
        val before = map.values.filter { it.event.template == done.event.template && it.event.template != "other" && it.event.end.isBefore(done.event.start) }
            .maxByOrNull { it.event.end }?.spend?.totalPaise
        return EventWrap(done, before, goals.firstOrNull { !it.done })
    }

    fun closeEventWrap(id: String) { nudgePrefs.edit().putBoolean("event_done_$id", true).apply(); eventTick.value++ }

    /** Bumped when Home's event cards change without the events themselves changing. */
    val eventTick = MutableStateFlow(0)

    /** A festival coming up, to offer its own budget: its template and how many days away it is. */
    data class FestivalOffer(val template: String, val start: LocalDate, val daysAway: Int)

    /**
     * Within three weeks of Diwali or Christmas, with no event for it yet: an offer to give it a budget (once a
     * festival, and never with sample data).
     */
    fun festivalOffer(map: Map<String, EventStatus>): FestivalOffer? {
        if (!homeOffersOn || settings.value?.sampleData != false) return null
        val t = today()
        return listOf("diwali", "christmas").firstNotNullOfOrNull { key ->
            val (start, end) = com.owl.tracker.data.Events.suggestDates(key, t)
            val main = if (key == "diwali") start.plusDays(7) else start.plusDays(7)
            val away = java.time.temporal.ChronoUnit.DAYS.between(t, main).toInt()
            val have = map.values.any { it.event.template == key && !it.event.end.isBefore(start) && !it.event.start.isAfter(end) }
            if (away in 0..21 && !have && !nudgePrefs.getBoolean("festival_${key}_${main.year}", false)) FestivalOffer(key, start, away) else null
        }
    }

    fun closeFestival(f: FestivalOffer) {
        nudgePrefs.edit().putBoolean("festival_${f.template}_${f.start.plusDays(7).year}", true).apply(); eventTick.value++
    }

    /** The new-event sheet opens on this template once (from the festival offer). */
    var eventTemplate: String? = null

    fun startFestival(f: FestivalOffer) { closeFestival(f); eventTemplate = f.template; openSheet(Sheet.EventEdit(null)) }

    /** What the person spent on the last event of [template] that has ended, for the new-event sheet. */
    fun lastSpentOn(template: String): Long? = eventStatus.value.values
        .filter { it.event.template == template && template != "other" && it.event.isOver(today()) }
        .maxByOrNull { it.event.end }?.spend?.totalPaise

    /**
     * In the new month's first week: what was left of last month's budget, to offer to a goal (once). Null without
     * goals, a budget, or anything left over.
     */
    fun leftoverOffer(s: AppSettings?, goals: List<com.owl.tracker.data.Goal>): Pair<BudgetPeriod, Long>? {
        if (!homeOffersOn || s == null || goals.none { !it.done }) return null
        val now = BudgetMath.periodFor(today(), s.budgetStartDay)
        if (now.dayNumber(today()) > 7) return null
        val last = now.previous(s.budgetStartDay)
        if (nudgePrefs.getBoolean("leftover_seen_${last.start}", false)) return null
        return last to (leftoverCache[last.start] ?: return null)
    }

    private val leftoverCache = java.util.concurrent.ConcurrentHashMap<LocalDate, Long>()

    /** Works out last month's leftover once, for [leftoverOffer]. */
    fun loadLeftover() = viewModelScope.launch {
        val s = settings.value ?: return@launch
        val last = BudgetMath.periodFor(today(), s.budgetStartDay).previous(s.budgetStartDay)
        if (leftoverCache.containsKey(last.start)) return@launch
        val overall = budgets.value[Schema.OVERALL] ?: return@launch
        val catMap = categories.value.associateBy { it.id }
        val spent = repo.transactions(startMs(last.start), startMs(last.endExclusive)).flatMap { it.portions() }.filter { counts(it, catMap) }.sumOf { it.amountPaise }
        val left = overall - spent
        if (left > 0 && spent > 0) leftoverCache[last.start] = left
    }

    fun dismissLeftover(p: BudgetPeriod) = nudgePrefs.edit().putBoolean("leftover_seen_${p.start}", true).apply()

    /** Yesterday, if nothing went out (for Home's little celebration), and not yet put away. */
    fun noSpendYesterday(st: Streak?): LocalDate? {
        if (!homeOffersOn || st == null) return null
        val y = st.info.lastSeven.getOrNull(5) ?: return null
        return y.first.takeIf { y.second == com.owl.tracker.core.DayMark.NO_SPEND && !nudgePrefs.getBoolean("nospend_seen_${it}", false) }
    }

    fun dismissNoSpend(d: LocalDate) = nudgePrefs.edit().putBoolean("nospend_seen_$d", true).apply()

    /** A day's share of the month's budget and of each category's budget, for the owl when one day is picked. */
    fun dayShares(day: LocalDate): Pair<Long, Map<String, Long>> {
        val b = budgets.value
        val days = BudgetMath.periodFor(day, settings.value?.budgetStartDay ?: 1).days
        return (b[Schema.OVERALL] ?: 0L) / days to b.filterKeys { it != Schema.OVERALL && it != Schema.INVEST_GOAL }.mapValues { it.value / days }
    }

    fun txnFlow(id: Long): Flow<Txn?> = repo.observeTransaction(id)

    /** 2.18: every payment from [from] to [to] (exclusive), for a week's or a day's jars and what a usual one is. */
    fun windowTxns(from: LocalDate, to: LocalDate): Flow<List<Txn>> =
        repo.observeTransactions(startMs(from), startMs(to)).catch { emit(emptyList()) }

    // Activity tab
    val query = MutableStateFlow("")
    val activityFilter = MutableStateFlow(ActivityFilter.ALL)
    val categoryFilter = MutableStateFlow<String?>(null)
    /** One day picked from Home's calendar: Activity shows only its payments. */
    val dayFilter = MutableStateFlow<LocalDate?>(null)

    val activity: StateFlow<List<Txn>> = combine(combine(periodTxns, dayFilter) { t, d -> if (d == null) t else t.filter { dateOf(it.occurredAt) == d } }, query, activityFilter, categoryFilter, categories) { txns, q, f, cf, cats ->
        val names = cats.associate { it.id to it.name.lowercase() }
        val tree = com.owl.tracker.data.CategoryTree(cats)
        // A group picked: everything in it
        val needle = q.trim().lowercase()
        txns.filter { t ->
            (f != ActivityFilter.SPENT || t.direction == Direction.DEBIT) &&
                (f != ActivityFilter.RECEIVED || t.direction == Direction.CREDIT) &&
                (f != ActivityFilter.REVIEW || t.needsReview) &&
                (cf == null || tree.top(t.categoryId) == cf || t.categoryId == cf || t.parts.any { it.categoryId == cf || tree.top(it.categoryId) == cf }) &&
                (needle.isEmpty() || t.merchantName.lowercase().contains(needle) || (names[t.categoryId] ?: "").contains(needle) ||
                    t.parts.any { (names[it.categoryId] ?: "").contains(needle) } ||
                    (t.note ?: "").lowercase().contains(needle))
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Activity with only [day]'s payments, from a tap on Home's calendar. */
    fun showActivityDay(day: LocalDate) {
        showActivity()
        dayFilter.value = day
    }

    fun showActivity(category: String? = null, filter: ActivityFilter = ActivityFilter.ALL) {
        dayFilter.value = null
        categoryFilter.value = category
        activityFilter.value = filter
        query.value = ""
        go(Screen.ACTIVITY)
    }

    // Reports
    val reportRange = MutableStateFlow(ReportRange.ONE)
    val reportFilter = MutableStateFlow(ReportFilter())

    val report: StateFlow<Report?> = combine(settings, budgets, reportRange) { s, b, r -> Triple(s?.budgetStartDay ?: 1, b[Schema.OVERALL] ?: 0L, r) }
        .distinctUntilChanged()
        .flatMapLatest { (startDay, budget, range) ->
            val periods = (range.months - 1 downTo 0).map { periodAt(startDay, -it) }
            val previous = (2 * range.months - 1 downTo range.months).map { periodAt(startDay, -it) }
            combine(
                repo.observeTransactions(startMs(previous.first().start), startMs(periods.last().endExclusive)),
                reportFilter,
                categories,
            ) { txns, filter, cats ->
                ReportBuilder.build(txns, cats, periods, previous, budget, range, filter, today(), zone) as Report?
            }.flowOn(Dispatchers.Default)
        }
        .catch { emit(null) }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    /** Ways to save, from the last 3 budget months and this one; for Home and Reports. */
    val savingPlan: StateFlow<SavingPlan?> = settings.map { it?.budgetStartDay ?: 1 }
        .distinctUntilChanged()
        .flatMapLatest { startDay ->
            val current = periodAt(startDay, 0)
            val history = (SavingTips.HISTORY_MONTHS downTo 1).map { periodAt(startDay, -it) }
            combine(repo.observeTransactions(startMs(history.first().start), startMs(current.endExclusive)), categories) { txns, cats ->
                SavingTips.build(txns, cats, history, current, today(), zone) as SavingPlan?
            }.flowOn(Dispatchers.Default)
        }
        .catch { emit(null) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * The last six complete budget months and this one, by category: what the budget sliders start from and Reports'
     * trend by category draws. Null while loading; [MonthHistory.EMPTY] if it can't be read.
     */
    val monthHistory: StateFlow<MonthHistory?> = settings.map { it?.budgetStartDay ?: 1 }
        .distinctUntilChanged()
        .flatMapLatest { startDay ->
            val current = periodAt(startDay, 0)
            val months = (com.owl.tracker.core.Trends.MONTHS downTo 1).map { periodAt(startDay, -it) }
            combine(repo.observeTransactions(startMs(months.first().start), startMs(current.endExclusive)), categories) { txns, cats ->
                // One bad read shouldn't end the flow: the next change tries again
                runCatching { MonthHistory.build(txns, cats, months, current, zone) }
                    .onFailure { android.util.Log.w("OwlHistory", tr("Couldn't add up the months"), it) }
                    .getOrDefault(MonthHistory.EMPTY) as MonthHistory?
            }.flowOn(Dispatchers.Default)
        }
        .catch { android.util.Log.w("OwlHistory", tr("Month history stopped"), it); emit(MonthHistory.EMPTY) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** First-time setup with the sliders: the month budget is the total of the categories; ₹0 means no budget. */
    fun finishOnboardingWithBudgets(values: Map<String, Long>) = viewModelScope.launch {
        writeBudgets(values)
        repo.updateSettings { it.copy(onboarded = true) }
        history.clear()
        _screen.value = afterBudgetSetup()
    }

    /**
     * 2.8: after the budget, the welcome's last two steps: the owl's bell (Android 13+, while notifications aren't
     * allowed) and "Your tijori is ready". Off under tests unless turned on (they go straight to Home).
     */
    private fun afterBudgetSetup(): Screen = when {
        !homeOffersOn -> Screen.HOME
        android.os.Build.VERSION.SDK_INT >= 33 && !com.owl.tracker.nudge.Nudges.allowed(c.context) && !nudgePrefs.getBoolean("ask_done", false) -> Screen.NUDGES_SETUP
        else -> Screen.READY
    }

    /** The bell step answered (either way): Home won't ask again; on to the last step. */
    fun nudgesSetupDone() { nudgeAskDone(); _screen.value = Screen.READY }

    /** The last step of the welcome: on to Home. */
    fun setupDone() { history.clear(); _screen.value = Screen.HOME }

    /** Budgets → Adjust budgets: the same, then back to Budgets. */
    fun saveBudgets(values: Map<String, Long>) = viewModelScope.launch {
        if (!editable()) return@launch
        val total = writeBudgets(values)
        back()
        say(tr("Budgets saved · {0} a month", Money.formatInr(total)))
    }

    private suspend fun writeBudgets(values: Map<String, Long>): Long {
        val total = values.values.filter { it > 0 }.sum()
        values.forEach { (id, v) -> repo.setBudget(id, v.takeIf { it > 0 }) }
        repo.setBudget(Schema.OVERALL, total.takeIf { it > 0 })
        return total
    }

    /** True while the user has hidden saving tips from Home for this budget month. */
    fun tipsHidden(s: AppSettings?): Boolean = (s?.tipsHiddenUntil ?: 0) > startMs(today())

    fun hideSavingTips() = viewModelScope.launch {
        val until = startMs(periodAt(settings.value?.budgetStartDay ?: 1, 0).endExclusive)
        repo.updateSettings { it.copy(tipsHiddenUntil = until) }
        say(tr("Saving tips hidden until next month. They're always in Reports."))
    }

    /** Set by [openWaysToSave]: Reports scrolls to that card once, then clears it. */
    val reportScrollTo = MutableStateFlow<String?>(null)

    /** Reports for this month with nothing picked, scrolled to Ways to save (from Home's "Could save" and nudge). */
    // ---------------- The month's recap, and opening from nudges and widgets ----------------

    /** The recap being shown (a story of cards), or null. */
    val recap = MutableStateFlow<Recap?>(null)

    private val nudgePrefs get() = com.owl.tracker.nudge.Nudges.prefs(c.context)

    /** The month just ended, while its recap is new (the first week of the next) and not yet seen or put away. */
    fun recapOffer(settings: AppSettings?): BudgetPeriod? {
        val s = settings ?: return null
        if (!homeOffersOn || !s.onboarded) return null
        val now = BudgetMath.periodFor(today(), s.budgetStartDay)
        if (now.dayNumber(today()) > 7) return null
        val last = now.previous(s.budgetStartDay)
        return last.takeIf { !nudgePrefs.getBoolean("recap_seen_${it.start}", false) }
    }

    /** Android 13+: whether to ask, on Home, if the owl may nudge (once; never again after Not now). */
    fun askForNudges(settings: AppSettings?): Boolean =
        homeOffersOn && settings?.onboarded == true && android.os.Build.VERSION.SDK_INT >= 33 &&
            !com.owl.tracker.nudge.Nudges.allowed(c.context) && !nudgePrefs.getBoolean("ask_done", false)

    fun nudgeAskDone() = nudgePrefs.edit().putBoolean("ask_done", true).apply()

    fun dismissRecapOffer(p: BudgetPeriod) = nudgePrefs.edit().putBoolean("recap_seen_${p.start}", true).apply()

    /** Opens the recap of [p] (by default the month just ended). */
    fun openRecap(p: BudgetPeriod? = null) {
        viewModelScope.launch {
            val start = settings.value?.budgetStartDay ?: 1
            val period = p ?: BudgetMath.periodFor(today(), start).previous(start)
            runCatching { recap.value = buildRecap(period, start) }
            dismissRecapOffer(period)
        }
    }

    fun closeRecap() {
        val r = recap.value
        recap.value = null
        // A month that came in under budget is a good moment for Play's rating card
        if (r != null && r.budget > 0 && r.spent <= r.budget) happyMoment()
    }

    /** From a nudge or a widget. */
    fun openFromOutside(what: String) {
        // "check:<id>": the Change button on a new payment's nudge
        what.removePrefix("check:").toLongOrNull()?.takeIf { what.startsWith("check:") }?.let { id ->
            go(Screen.HOME); openSheet(Sheet.QuickCheck(id)); return
        }
        // "share:<id>": a shared-bill nudge, tapped for more people or names
        what.removePrefix("share:").toLongOrNull()?.takeIf { what.startsWith("share:") }?.let { id ->
            go(Screen.HOME); openSheet(Sheet.SharedBill(id)); return
        }
        when (what) {
            com.owl.tracker.nudge.Nudges.OPEN_BUDGETS -> go(Screen.BUDGETS)
            com.owl.tracker.nudge.Nudges.OPEN_ADD -> { go(Screen.HOME); openSheet(Sheet.AddExpense) }
            com.owl.tracker.nudge.Nudges.OPEN_RECAP -> { go(Screen.HOME); openRecap() }
            com.owl.tracker.nudge.Nudges.OPEN_ACTIVITY -> showActivity()
            com.owl.tracker.nudge.Nudges.OPEN_BILLS -> openBillsTab(0)
            com.owl.tracker.nudge.Nudges.OPEN_SUBS -> openBillsTab(1)
            com.owl.tracker.nudge.Nudges.OPEN_GOALS -> openGoals()
            com.owl.tracker.nudge.Nudges.OPEN_HOUSE -> if (household.value != null) go(Screen.HOUSEHOLD) else go(Screen.HOME)
            com.owl.tracker.nudge.Nudges.OPEN_REPORT -> { go(Screen.HOME); reportPreset = com.owl.tracker.export.ReportPeriod.LAST_MONTH; openSheet(Sheet.ShareReport) }
            com.owl.tracker.nudge.Nudges.OPEN_REPORT_SHARE -> { go(Screen.HOME); shareMonthly() }
            else -> go(Screen.HOME)
        }
    }

    private suspend fun buildRecap(p: BudgetPeriod, startDay: Int): Recap {
        val cats = repo.categories()
        val catMap = cats.associateBy { it.id }
        val txns = repo.transactions(startMs(p.start), startMs(p.endExclusive))
        val counted = txns.flatMap { it.portions() }.filter { counts(it, catMap) }
        // 2.3: investing is kept apart from spending: its own ring, never in the budget's spent
        fun investing(t: Txn) = catMap[t.categoryId]?.let { c -> c.isInvestment || catMap[c.parent]?.isInvestment == true } == true
        val invested = counted.filter { investing(it) }.sumOf { it.amountPaise }
        val spent = counted.sumOf { it.amountPaise } - invested
        val budget = repo.budgets()[Schema.OVERALL] ?: 0L
        val byDay = counted.groupBy { dateOf(it.occurredAt) }
        val biggest = byDay.maxByOrNull { (_, l) -> l.sumOf { it.amountPaise } }
        val biggestMerchant = biggest?.value?.maxByOrNull { it.amountPaise }?.merchantName
        val merchants = counted.filter { it.merchantKey.isNotBlank() }.groupBy { it.merchantKey }
        val top = merchants.maxByOrNull { (_, l) -> l.sumOf { it.amountPaise } }?.value
        val tree = com.owl.tracker.data.CategoryTree(cats)
        val byTop = counted.groupBy { tree.top(it.categoryId) }.mapValues { (_, l) -> l.sumOf { it.amountPaise } }
        val topCat = byTop.maxByOrNull { it.value }
        val lastDay = minOf(p.endExclusive.minusDays(1), today())
        val allDays = generateSequence(p.start) { it.plusDays(1) }.takeWhile { !it.isAfter(lastDay) }.toList()
        val fixedSpent = counted.filter { it.categoryId in FIXED_CATEGORIES }.sumOf { it.amountPaise }
        val share = com.owl.tracker.core.Weeks.dailyShare(
            com.owl.tracker.core.Weeks.everydayBudget(budget, FIXED_CATEGORIES.sumOf { repo.budgets()[it] ?: 0L }, fixedSpent), p.days,
        )
        val everydayByDay = allDays.associateWith { d -> byDay[d].orEmpty().filter { it.categoryId !in FIXED_CATEGORIES }.sumOf { it.amountPaise } }
        val previous = p.previous(startDay)
        val prevSpent = repo.transactions(startMs(previous.start), startMs(previous.endExclusive))
            .flatMap { it.portions() }.filter { counts(it, catMap) }.sumOf { it.amountPaise }
        return Recap(
            month = com.owl.tracker.nudge.Nudges.monthName(p), previousMonth = com.owl.tracker.nudge.Nudges.monthName(previous),
            period = p, spent = spent, budget = budget, payments = counted.size,
            biggestDay = biggest?.key, biggestDayPaise = biggest?.value?.sumOf { it.amountPaise } ?: 0, biggestDayMerchant = biggestMerchant,
            topMerchant = top?.first()?.merchantName, topMerchantCount = top?.size ?: 0, topMerchantPaise = top?.sumOf { it.amountPaise } ?: 0,
            topCategory = topCat?.key?.let { catMap[it] }, topCategoryPaise = topCat?.value ?: 0,
            noSpendDays = everydayByDay.count { it.value == 0L }, daysWithinShare = if (share > 0) everydayByDay.count { it.value <= share } else 0,
            days = allDays.size, invested = counted.filter { catMap[it.categoryId]?.isInvestment == true }.sumOf { it.amountPaise },
            previousSpent = prevSpent,
        )
    }

    fun openWaysToSave() {
        reportRange.value = ReportRange.ONE
        reportFilter.value = ReportFilter()
        reportScrollTo.value = "ways"
        go(Screen.INSIGHTS)
    }

    /**
     * Home's Where it went tab: "month", "six" or "paid". Kept while the app is open, so leaving Home and coming back
     * keeps it, but the app always opens on This month.
     */
    private val _whereView = MutableStateFlow("month")
    val whereView: StateFlow<String> = _whereView.asStateFlow()

    /** Where it went: this month or six months. */
    fun setWhereSixMonths(on: Boolean) { _whereView.value = if (on) "six" else "month" }

    /** Where it went's Paid by tab; turning it off shows This month. */
    fun setWherePaidBy(on: Boolean) { _whereView.value = if (on) "paid" else "month" }

    /** A credit card's billing cycle; null forgets it. */
    fun setCardCycle(label: String, cycle: CardCycle?) = viewModelScope.launch {
        repo.updateSettings { s ->
            val m = CardBills.cyclesFromJson(s.cardCycles)
            s.copy(cardCycles = CardBills.cyclesToJson(if (cycle == null) m - label else m + (label to cycle)))
        }
        say(if (cycle == null) tr("Billing cycle removed") else tr("Billing cycle saved: bill on {0}", cycle.dayWords))
    }

    /** Takes back "paid in full" on a card's bill dated [bill]. */
    fun unmarkCardPaid(label: String, bill: LocalDate) {
        val idx = CardBills.paymentsFromJson(settings.value?.cardPayments)[label].orEmpty().indexOfLast { it.full && it.bill == bill }
        if (idx >= 0) removeCardPayment(label, idx)
    }

    /** Records a payment towards a card's bill dated [bill]: [paise], or the whole bill when [full]. */
    fun addCardPayment(label: String, bill: LocalDate, paise: Long, full: Boolean) = viewModelScope.launch {
        repo.updateSettings { s ->
            val m = CardBills.paymentsFromJson(s.cardPayments)
            val list = m[label].orEmpty().filter { it.bill.isAfter(bill.minusYears(1)) } + CardPayment(bill, paise, now(), full)
            s.copy(cardPayments = CardBills.paymentsToJson(m + (label to list)))
        }
        say(if (full) tr("Marked as paid in full") else tr("Payment of {0} added", Money.formatInr(paise)))
    }

    /** Takes back a payment the user recorded ([index] in the card's list). */
    fun removeCardPayment(label: String, index: Int) = viewModelScope.launch {
        repo.updateSettings { s ->
            val m = CardBills.paymentsFromJson(s.cardPayments)
            val list = m[label].orEmpty().filterIndexed { i, _ -> i != index }
            s.copy(cardPayments = CardBills.paymentsToJson(if (list.isEmpty()) m - label else m + (label to list)))
        }
    }

    /**
     * A credit on a credit card counts as a bill payment ([payment] true) or a refund (false); null goes back to
     * what the app works out from the SMS.
     */
    fun setCardCreditKind(txnId: Long, payment: Boolean?) = viewModelScope.launch {
        repo.updateSettings { s ->
            val m = CardBills.creditKindsFromJson(s.cardCreditKinds)
            s.copy(cardCreditKinds = CardBills.creditKindsToJson(if (payment == null) m - txnId else m + (txnId to payment)))
        }
        say(when (payment) { true -> tr("Counted as a bill payment"); false -> tr("Counted as a refund"); null -> tr("Back to what the SMS says") })
    }

    /** Every payment from [from] to now, for a card's bills (they can reach back two months). */
    suspend fun txnsSince(from: LocalDate): List<Txn> =
        repo.transactions(from.atStartOfDay(zone).toInstant().toEpochMilli(), now() + 1)

    /**
     * Sets what a card or account is (credit card, debit card or bank account), for all its payments; null goes back to
     * what the app worked out from its SMS.
     */
    fun setPaidKind(label: String, kind: com.owl.tracker.ui.PaidKind?) = viewModelScope.launch {
        repo.updateSettings { s -> s.copy(paidKinds = if (kind == null) s.paidKinds - label else s.paidKinds + (label to kind.key)) }
        say(if (kind == null) tr("{0}: back to automatic", label) else tr("{0} is now a {1}", label, kind.label.lowercase()))
    }

    /** Home's "What's changing" → All: Reports, scrolled to the trend by category. */
    fun openCategoryTrends() {
        reportRange.value = ReportRange.ONE
        reportFilter.value = ReportFilter()
        reportScrollTo.value = "trends"
        go(Screen.INSIGHTS)
    }

    fun setReportRange(r: ReportRange) {
        reportRange.value = r
        reportFilter.update { it.copy(bucket = null, day = null) }
    }

    /** Tapping a bar, slice, merchant or weekday picks it; tapping it again lets go. */
    fun tapReportBucket(i: Int) = reportFilter.update { it.copy(bucket = if (it.bucket == i) null else i, day = null) }
    /** Inside a drilled-into month: picks one of its days, or lets go. */
    fun tapReportDay(i: Int) = reportFilter.update { it.copy(day = if (it.day == i) null else i) }
    fun tapReportCategory(id: String) = reportFilter.update { it.copy(categoryId = if (it.categoryId == id) null else id) }
    fun tapReportMerchant(key: String) = reportFilter.update { it.copy(merchantKey = if (it.merchantKey == key) null else key) }
    fun tapReportWeekday(d: java.time.DayOfWeek) = reportFilter.update { it.copy(weekday = if (it.weekday == d) null else d) }

    /** Back inside Reports: up one level of what was opened or picked: merchant, category, day, month, weekday. */
    fun reportBack() = reportFilter.update { f ->
        when {
            f.merchantKey != null -> f.copy(merchantKey = null)
            f.categoryId != null -> f.copy(categoryId = null)
            f.day != null -> f.copy(day = null)
            f.bucket != null -> f.copy(bucket = null)
            else -> f.copy(weekday = null)
        }
    }

    fun clearReportFilter(kind: FilterKind? = null) = reportFilter.update {
        when (kind) {
            null -> ReportFilter()
            FilterKind.BUCKET -> it.copy(bucket = null, day = null)
            FilterKind.DAY -> it.copy(day = null)
            FilterKind.CATEGORY -> it.copy(categoryId = null)
            FilterKind.MERCHANT -> it.copy(merchantKey = null)
            FilterKind.WEEKDAY -> it.copy(weekday = null)
        }
    }

    // ---------------- backup & restore ----------------

    val backupUi = MutableStateFlow(BackupUi())

    /** Backup files to hand to the share sheet; the screen passes them to the platform. */
    val shareRequests = MutableSharedFlow<java.io.File>(extraBufferCapacity = 1)

    private var pickedBytes: ByteArray? = null

    fun backupFileName(): String = c.backups.fileName()

    fun openBackup() {
        backupUi.value = BackupUi()
        pickedBytes = null
        go(Screen.BACKUP)
    }

    fun setBackupProtect(on: Boolean) = backupUi.update { it.copy(protect = on, error = null) }
    fun setBackupPassword(s: String) = backupUi.update { it.copy(password = s, error = null) }
    fun setBackupConfirm(s: String) = backupUi.update { it.copy(confirm = s, error = null) }
    fun setRestorePassword(s: String) = backupUi.update { it.copy(restorePassword = s, error = null) }
    fun setRestoreReplace(on: Boolean) = backupUi.update { it.copy(replace = on) }

    private suspend fun buildBackup(): ByteArray? {
        val ui = backupUi.value
        if (ui.passwordProblem != null) return null
        val pw = if (ui.protect) ui.password.toCharArray() else null
        backupUi.update { it.copy(working = if (pw != null) tr("Encrypting your backup\u2026") else tr("Preparing your backup\u2026"), error = null, exported = null) }
        return try {
            c.backups.build(pw)
        } catch (e: Exception) {
            backupUi.update { it.copy(working = null, error = tr("Couldn't make the backup. Please try again.")) }
            null
        } finally {
            pw?.fill(' ')
        }
    }

    /** "Save to a file": [uri] is the file the person just created in Android's picker. */
    fun exportTo(uri: android.net.Uri) = viewModelScope.launch {
        val bytes = buildBackup() ?: return@launch
        runCatching { c.backups.write(uri, bytes) }
            .onSuccess {
                backupUi.update { it.copy(working = null, exported = tr("Backup saved. Keep it somewhere safe, or send it to your other phone.")) }
                say(tr("Backup saved"))
            }
            .onFailure { backupUi.update { it.copy(working = null, error = tr("Couldn't save there. Try another folder.")) } }
    }

    // ---------------- sharing a report ----------------

    /** A report made for the share sheet or a file: [file] is ready, or [error] says why not. */
    data class ReportShare(val file: java.io.File, val format: com.owl.tracker.export.ReportFormat)

    val reportShares = MutableSharedFlow<ReportShare>(extraBufferCapacity = 1)
    val reportWorking = MutableStateFlow(false)
    private var reportBytes: ByteArray? = null

    private suspend fun makeReport(period: com.owl.tracker.export.ReportPeriod, format: com.owl.tracker.export.ReportFormat, showAccounts: Boolean): Pair<ByteArray, String>? {
        reportWorking.value = true
        return try {
            val d = c.reports.collect(period, showAccounts)
            val bytes = if (format == com.owl.tracker.export.ReportFormat.PAGE) c.reports.page(d) else c.reports.excel(d)
            bytes to c.reports.fileName(d, format)
        } catch (e: Exception) {
            say(tr("Couldn't make the report. Please try again."))
            null
        } finally {
            reportWorking.value = false
        }
    }

    /** The period the next Share a report sheet starts on (Last month, from the monthly nudge), used once. */
    var reportPreset: com.owl.tracker.export.ReportPeriod? = null

    /** Last month's report, in the kind chosen in Settings, straight to the share sheet. */
    fun shareMonthly() {
        val excel = com.owl.tracker.nudge.Nudges.reportExcel(c.context)
        shareReport(com.owl.tracker.export.ReportPeriod.LAST_MONTH, if (excel) com.owl.tracker.export.ReportFormat.EXCEL else com.owl.tracker.export.ReportFormat.PAGE, false)
        reportOfferDone()
    }

    /** From the 2nd to the 7th: last month's report, offered on Home (once; × or sharing puts it away). */
    fun reportOffer(settings: AppSettings?): String? {
        val s = settings ?: return null
        if (!homeOffersOn || !s.onboarded || !com.owl.tracker.nudge.Nudges.isOn(c.context, com.owl.tracker.nudge.Nudges.REPORT)) return null
        val now = BudgetMath.periodFor(today(), s.budgetStartDay)
        if (now.dayNumber(today()) !in 2..7) return null
        val last = now.previous(s.budgetStartDay)
        if (nudgePrefs.getBoolean("report_seen_${last.start}", false)) return null
        return com.owl.tracker.nudge.Nudges.monthName(last)
    }

    fun reportOfferDone() {
        val s = settings.value ?: return
        val last = BudgetMath.periodFor(today(), s.budgetStartDay).previous(s.budgetStartDay)
        nudgePrefs.edit().putBoolean("report_seen_${last.start}", true).apply()
    }

    /** Makes the report and opens the share sheet (WhatsApp, email, Drive…). */
    fun shareReport(period: com.owl.tracker.export.ReportPeriod, format: com.owl.tracker.export.ReportFormat, showAccounts: Boolean) = viewModelScope.launch {
        val (bytes, name) = makeReport(period, format, showAccounts) ?: return@launch
        runCatching { c.reports.writeForSharing(bytes, name) }
            .onSuccess { reportShares.tryEmit(ReportShare(it, format)) }
            .onFailure { say(tr("Couldn't prepare the report for sharing.")) }
    }

    /** The file name for "Save to a file", made ready before Android's picker opens. */
    suspend fun prepareReport(period: com.owl.tracker.export.ReportPeriod, format: com.owl.tracker.export.ReportFormat, showAccounts: Boolean): String? {
        val (bytes, name) = makeReport(period, format, showAccounts) ?: return null
        reportBytes = bytes
        return name
    }

    /** [uri]: the file the person just created in Android's picker. */
    fun saveReport(uri: android.net.Uri) = viewModelScope.launch {
        val bytes = reportBytes ?: return@launch
        runCatching { c.reports.write(uri, bytes) }
            .onSuccess { reportBytes = null; say(tr("Report saved")) }
            .onFailure { say(tr("Couldn't save there. Try another folder.")) }
    }

    /** "Share": makes a copy and opens the share sheet. */
    fun shareBackup() = viewModelScope.launch {
        val bytes = buildBackup() ?: return@launch
        runCatching { c.backups.writeForSharing(bytes) }
            .onSuccess { file ->
                backupUi.update { it.copy(working = null, exported = tr("Choose where to send your backup.")) }
                shareRequests.tryEmit(file)
            }
            .onFailure { backupUi.update { it.copy(working = null, error = tr("Couldn't prepare the backup for sharing.")) } }
    }

    /** A file picked to restore from. A readable backup is checked straight away; an encrypted one waits for its password. */
    fun pickBackup(uri: android.net.Uri) = viewModelScope.launch {
        pickedBytes = null
        backupUi.update { BackupUi(protect = it.protect, password = it.password, confirm = it.confirm, working = tr("Reading the file\u2026")) }
        val name = c.backups.displayName(uri)
        val bytes = try {
            c.backups.read(uri)
        } catch (e: BackupException) {
            backupUi.update { it.copy(working = null, fileName = name, error = backupProblemText(e.problem)) }
            return@launch
        } catch (e: Exception) {
            backupUi.update { it.copy(working = null, fileName = name, error = tr("Couldn't open that file.")) }
            return@launch
        }
        val header = try {
            BackupCodec.peek(bytes)
        } catch (e: BackupException) {
            backupUi.update { it.copy(working = null, fileName = name, error = backupProblemText(e.problem)) }
            return@launch
        }
        pickedBytes = bytes
        backupUi.update { it.copy(working = null, fileName = name, header = header) }
        if (!header.encrypted) unlockBackup()
    }

    /** Opens the picked file with the typed password (if any) and checks every entry. */
    fun unlockBackup() = viewModelScope.launch {
        val bytes = pickedBytes ?: return@launch
        val encrypted = backupUi.value.header?.encrypted == true
        val pw = backupUi.value.restorePassword.toCharArray().takeIf { encrypted && it.isNotEmpty() }
        if (encrypted && pw == null) {
            backupUi.update { it.copy(error = backupProblemText(BackupException.Problem.NEEDS_PASSWORD)) }
            return@launch
        }
        backupUi.update { it.copy(working = if (encrypted) tr("Unlocking\u2026") else tr("Checking the backup\u2026"), error = null) }
        try {
            val content = withContext(Dispatchers.Default) { BackupCodec.decode(bytes, pw, now()) }
            backupUi.update { it.copy(working = null, content = content, restorePassword = "") }
        } catch (e: BackupException) {
            backupUi.update { it.copy(working = null, error = backupProblemText(e.problem)) }
        } finally {
            pw?.fill(' ')
        }
    }

    fun restoreBackup() = viewModelScope.launch {
        val content = backupUi.value.content ?: return@launch
        if (!editable()) return@launch
        val s = settings.value
        val newPhone = s?.onboarded != true
        // A phone that's new, or only showing the built-in examples, gets the backup instead.
        val replace = backupUi.value.replace || newPhone || s?.sampleData == true
        backupUi.update { it.copy(working = tr("Restoring\u2026"), error = null) }
        val result = try {
            repo.restore(content, replace = replace, finishOnboarding = newPhone)
        } catch (e: Exception) {
            backupUi.update { it.copy(working = null, error = tr("Couldn't restore. Nothing was changed.")) }
            return@launch
        }
        pickedBytes = null
        backupUi.update { it.copy(working = null, content = null, header = null, fileName = null, restored = result) }
        say(
            tr("Restored {0} {1}", result.added, if (result.added == 1) tr("payment") else tr("payments")) +
                if (result.skipped > 0) tr(" ({0} already here)", result.skipped) else "",
        )
        if (newPhone) {
            history.clear()
            _screen.value = Screen.HOME
        }
    }

    private fun backupProblemText(p: BackupException.Problem): String = when (p) {
        BackupException.Problem.NOT_A_BACKUP -> tr("That file isn't an Owl Tracker backup.")
        BackupException.Problem.NEWER_VERSION -> tr("This backup was made by a newer Owl Tracker. Update the app, then try again.")
        BackupException.Problem.NEEDS_PASSWORD -> tr("This backup is password protected. Enter its password.")
        BackupException.Problem.WRONG_PASSWORD -> tr("That password doesn't open this backup.")
        BackupException.Problem.DAMAGED -> tr("This backup is damaged or was changed, so it can't be restored.")
        BackupException.Problem.TOO_LARGE -> tr("That file is too large to be an Owl Tracker backup.")
    }

    // ---------------- free trial & unlock ----------------

    /** Trial (days left), unlocked, or trial ended (read-only). */
    val access: StateFlow<Access> = c.licence.access

    /** Google Play's side: price, pending payment, problems. */
    val store: StateFlow<StoreState> = c.licence.store.state

    /** The lifetime unlock is bought (Play said so, now or before). */
    val lifetime: StateFlow<Boolean> = c.licence.lifetime

    fun openUnlock() = go(Screen.UNLOCK)

    /** "Restore purchase": asks Google Play again which purchases this account has. */
    fun restorePurchase() {
        c.licence.refresh()
        say(tr("Checking Google Play for your purchase\u2026"))
    }

    /** Debug builds only: end the trial now to see read-only mode and the unlock screen. */
    val canSimulateTrialEnd: Boolean get() = c.licence.trial.isDebuggable
    val debugTrialEnded = MutableStateFlow(c.licence.trial.debugEnded)

    fun setDebugTrialEnded(ended: Boolean) {
        c.licence.setDebugTrialEnded(ended)
        debugTrialEnded.value = ended
    }

    /**
     * The read-only gate. After the trial, until the unlock is bought, anything that adds or changes
     * data sends the person to the unlock screen instead. Viewing, deleting and resetting always work.
     */
    private fun editable(): Boolean {
        if (c.licence.current().canEdit) return true
        _sheet.value = null
        go(Screen.UNLOCK)
        say(tr("Unlock Owl Tracker to add or change anything"))
        return false
    }

    // ---------------- startup, lock, sync ----------------

    /** Where the database key lives, worked out once off the main thread (Keystore calls are slow). */
    val keyProtection = MutableStateFlow(tr("Checking\u2026"))

    init {
        viewModelScope.launch {
            try {
                repo.open()
            } catch (e: Throwable) {
                _screen.value = Screen.DB_ERROR
                return@launch
            }
            launch(Dispatchers.IO) { keyProtection.value = runCatching { c.keyProtection() }.getOrDefault(tr("Android Keystore")) }
            c.licence.refresh()
            launch { runCatching { c.backups.cleanUpShared() } }
            val s = repo.settings()
            if (s.appLock) locked.value = true
            _screen.value = if (s.onboarded) Screen.HOME else Screen.WELCOME
            if (s.onboarded) syncQuietly()
        }
    }

    /**
     * The owl's hello (one of five acts, at random): when the app starts, and when it comes back after
     * [GREET_AFTER_MS] away. Shown once the app lock (if any) has been passed; [greeted] clears it.
     */
    val greeting = MutableStateFlow(if (greetingsOn) LaunchAct.entries.random() else null)
    fun greeted() { greeting.value = null }

    fun onAppBackground() { backgroundAt = now() }

    fun onAppForeground() {
        val s = settings.value ?: return
        val at = backgroundAt
        if (s.appLock && at != null && now() - at > LOCK_AFTER_MS) locked.value = true
        if (greetingsOn && at != null && now() - at > GREET_AFTER_MS) greeting.value = LaunchAct.entries.random()
        backgroundAt = null
        c.licence.refresh()
        if (s.onboarded && !locked.value) syncQuietly()
    }

    fun lockNow() { if (settings.value?.appLock == true) locked.value = true }
    fun unlocked() { locked.value = false }

    fun setAppLock(on: Boolean) = viewModelScope.launch {
        repo.updateSettings { it.copy(appLock = on) }
        say(if (on) tr("App lock on. Owl Tracker locks a minute after you leave it.") else tr("App lock off"))
    }

    fun setScreenPrivacy(on: Boolean) = viewModelScope.launch { repo.updateSettings { it.copy(screenPrivacy = on) } }

    fun setTheme(mode: com.owl.tracker.data.ThemeMode) = viewModelScope.launch { repo.updateSettings { it.copy(theme = mode) } }

    fun setPalette(p: com.owl.tracker.ui.theme.Palette) = viewModelScope.launch { repo.updateSettings { it.copy(palette = p.key) } }

    fun setStartDay(day: Int) = viewModelScope.launch {
        repo.updateSettings { it.copy(budgetStartDay = day.coerceIn(1, 28)) }
        monthOffset.value = 0
    }

    private fun syncQuietly() = viewModelScope.launch {
        // Reminders older versions counted as spending are removed even when the app is read-only: it's a fix, not an edit
        val gone = runCatching { engine.dropReminders() }.getOrDefault(0)
        // So is sorting payments into new categories, once: stays into Holiday, then into each group's finer categories
        val before = settings.value?.categoriesVersion ?: runCatching { repo.settings().categoriesVersion }.getOrDefault(ImportEngine.CATEGORIES_VERSION)
        val sorted = runCatching { engine.sortIntoNewCategories() }.getOrDefault(0)
        if (sorted > 0) say(
            when {
                before >= 2 -> tr("{0} {1} sorted into the new categories: Fashion & Clothing, Daily Commute and more", sorted, if (sorted == 1) tr("payment") else tr("payments"))
                sorted == 1 -> tr("1 payment moved to the new categories, like Holiday")
                else -> tr("{0} payments moved to the new categories, like Holiday", sorted)
            },
        )
        // And giving payments that named only a UPI ID their own payee, once (they were all named after the bank)
        val separated = runCatching { engine.separateUpiPayees() }.getOrDefault(0)
        if (separated > 0) say(
            tr("{0} UPI {1} with no shop name had been grouped under the bank's name. ", separated, if (separated == 1) tr("payment") else tr("payments")) +
                tr("Each is now its own, so rename them one at a time."),
        )
        if (gone > 0) say(if (gone == 1) tr("Removed 1 payment reminder that was counted as spending") else tr("Removed {0} payment reminders that were counted as spending", gone))
        if (c.licence.current().canEdit) runCatching { engine.syncNew() }
        // Payments seen in the app aren't asked about later by a nudge
        runCatching { com.owl.tracker.nudge.PaymentChecks.markSeen(c.context) }
    }

    fun rescan() = viewModelScope.launch {
        if (!editable()) return@launch
        val s = settings.value
        if (s == null || !s.smsEnabled || !c.sms.hasPermission()) { say(tr("Turn on SMS access first")); return@launch }
        val n = runCatching { engine.syncNew() }.getOrDefault(0)
        runCatching { com.owl.tracker.nudge.PaymentChecks.markSeen(c.context) }
        say(if (n == 0) tr("Scanned your inbox: no new transactions") else tr("Added {0} new {1}", n, if (n == 1) tr("transaction") else tr("transactions")))
    }

    fun smsPermissionGranted(): Boolean = c.sms.hasPermission()

    // ---------------- onboarding & import ----------------

    val importUi = MutableStateFlow(ImportUi())

    fun chooseManualMode() = viewModelScope.launch {
        repo.updateSettings { it.copy(smsEnabled = false) }
        val s = repo.settings()
        if (s.onboarded) {
            _screen.value = Screen.SETTINGS
            say(tr("SMS import is off. You can still add expenses yourself."))
        } else {
            // No snackbar here: it would sit over the Save button. The budget screen explains manual mode.
            go(Screen.BUDGET_SETUP)
        }
    }

    fun onSmsPermission(granted: Boolean) {
        if (granted) startImport(if (settings.value?.onboarded == true) ImportMode.SETTINGS else ImportMode.ONBOARDING)
        else {
            chooseManualMode()
        }
    }

    /** "Explore with sample data": the normal import flow, fed with built-in example messages. */
    fun startSampleImport() = startImport(ImportMode.ONBOARDING, sample = true)

    fun startImport(mode: ImportMode, sample: Boolean = false) {
        if (!editable()) return
        val current = settings.value?.filters ?: ImportFilters()
        importUi.value = ImportUi(mode = mode, scanning = true, draft = current, sample = sample)
        go(Screen.IMPORT_FILTERS)
        viewModelScope.launch {
            val scan = runCatching { engine.scan(sample = sample) }.getOrElse { ImportEngine.Scan(emptyList(), emptyList(), emptyList()) }
            importUi.update { ui ->
                // Unrecognised senders start switched off, but when they are all the inbox has, a
                // first-time import would select nothing. Switch them on; they are flagged Unsure.
                val onlyUnrecognised = scan.groups.isNotEmpty() && scan.groups.all { it.id == Institutions.UNRECOGNISED }
                val draft = if (mode == ImportMode.ONBOARDING && onlyUnrecognised) {
                    ui.draft.copy(disabledSenders = ui.draft.disabledSenders - Institutions.UNRECOGNISED)
                } else ui.draft
                ui.copy(scanning = false, scan = scan, draft = draft)
            }
        }
    }

    fun updateDraft(transform: (ImportFilters) -> ImportFilters) = importUi.update { it.copy(draft = transform(it.draft)) }
    fun setWordInput(s: String) = importUi.update { it.copy(wordInput = s) }

    fun addSkipWord() {
        val ui = importUi.value
        val w = ui.wordInput.trim()
        when {
            w.isEmpty() -> say(tr("Type a word or phrase first"))
            ui.draft.skipWords.any { it.equals(w, ignoreCase = true) } -> say(tr("“{0}” is already on the list", w))
            else -> importUi.update { it.copy(draft = it.draft.copy(skipWords = it.draft.skipWords + w), wordInput = "") }
        }
    }

    fun removeSkipWord(w: String) = updateDraft { it.copy(skipWords = it.skipWords - w) }

    fun toggleSender(group: String) = updateDraft { f ->
        f.copy(disabledSenders = if (group in f.disabledSenders) f.disabledSenders - group else f.disabledSenders + group)
    }

    fun selectable(): List<ImportEngine.Candidate> {
        val ui = importUi.value
        val scan = ui.scan ?: return emptyList()
        return engine.selectable(scan, ui.draft)
    }

    fun monthOf(cand: ImportEngine.Candidate): YearMonth = engine.monthOf(cand)
    fun messagesFor(group: String): Int = importUi.value.scan?.let { engine.messagesInRange(it, importUi.value.draft, group) } ?: 0
    fun ignoredCount(): Int = importUi.value.scan?.let { engine.ignoredInRange(it, importUi.value.draft) } ?: 0

    fun skipped(): List<ImportEngine.Skipped> = importUi.value.scan?.let { engine.skippedInRange(it, importUi.value.draft) }.orEmpty()

    /** The skipped list as text to share for support, with long digit runs (account, card, phone, reference numbers) hidden. */
    fun skippedReport(): String {
        val items = skipped()
        val fmt = DateTimeFormatter.ofPattern("d MMM yyyy", com.owl.tracker.i18n.I18n.locale)
        return buildString {
            append(tr("Owl Tracker skipped {0} messages\n", items.size))
            items.groupBy { it.reason }.toSortedMap(compareBy<com.owl.tracker.core.RejectReason> { SKIP_ORDER.indexOf(it) }).forEach { (reason, list) ->
                append("\n== ${skipLabel(reason)} (${list.size})\n")
                if (reason == com.owl.tracker.core.RejectReason.PERSONAL_SENDER) return@forEach
                list.take(30).forEach { sk ->
                    append("- ").append(sk.sender ?: "?").append(" · ").append(dateOf(sk.timestamp).format(fmt))
                    sk.body?.let { append("\n  ").append(maskDigits(it.replace('\n', ' '))) }
                    append('\n')
                }
                if (list.size > 30) append(tr("  …and {0} more\n", list.size - 30))
            }
        }
    }

    fun toReview() {
        if (selectable().isEmpty()) { say(tr("Nothing to import yet. Scroll up to tick a sender, or continue without importing.")); return }
        importUi.update { it.copy(chip = ReviewChip.ALL) }
        go(Screen.IMPORT_REVIEW)
    }

    fun setChip(chip: ReviewChip) = importUi.update { it.copy(chip = chip) }

    fun toggleReview(smsId: Long) = importUi.update { ui ->
        ui.copy(reviewOff = if (smsId in ui.reviewOff) ui.reviewOff - smsId else ui.reviewOff + smsId)
    }

    fun toggleMonth(m: YearMonth) = importUi.update { ui ->
        ui.copy(monthsOff = if (m in ui.monthsOff) ui.monthsOff - m else ui.monthsOff + m)
    }

    /** Select or clear every transaction in [smsIds]. */
    fun setReviewed(smsIds: Collection<Long>, selected: Boolean) = importUi.update { ui ->
        ui.copy(reviewOff = if (selected) ui.reviewOff - smsIds.toSet() else ui.reviewOff + smsIds)
    }

    fun chosenForImport(withReview: Boolean): List<ImportEngine.Candidate> {
        val ui = importUi.value
        val all = selectable()
        return if (!withReview) all else all.filter { it.smsId !in ui.reviewOff && engine.monthOf(it) !in ui.monthsOff }
    }

    fun runImport(withReview: Boolean) {
        if (!editable()) return
        val ui = importUi.value
        val all = selectable()
        val chosen = chosenForImport(withReview)
        if (chosen.isEmpty() && ui.mode == ImportMode.ONBOARDING) { say(tr("Tick at least one transaction")); return }
        importUi.update { it.copy(running = true, progress = 0f, result = null) }
        _screen.value = Screen.IMPORTING
        viewModelScope.launch {
            val result = runCatching {
                engine.commit(chosen, ui.draft, all.size - chosen.size, replaceRange = ui.mode == ImportMode.SETTINGS, sample = ui.sample) { p ->
                    importUi.update { it.copy(progress = p) }
                }
            }.getOrElse {
                say(tr("Import stopped: {0}", it.message ?: tr("unknown error")))
                ImportEngine.Result(0, 0, 0, 0, 0, emptyMap())
            }
            importUi.update { it.copy(running = false, progress = 1f, result = result) }
        }
    }

    fun finishImport() {
        val mode = importUi.value.mode
        history.clear()
        if (mode == ImportMode.ONBOARDING) {
            _screen.value = if (budgets.value[Schema.OVERALL] != null && settings.value?.onboarded == true) Screen.HOME else Screen.BUDGET_SETUP
        } else {
            history.addLast(Screen.MORE); history.addLast(Screen.TOOLS)
            _screen.value = Screen.SETTINGS
            say(tr("Re-import complete"))
        }
    }

    fun saveFiltersOnly() = viewModelScope.launch {
        val f = importUi.value.draft
        repo.updateSettings { it.copy(filters = f) }
        history.clear(); history.addLast(Screen.MORE); history.addLast(Screen.TOOLS)
        _screen.value = Screen.SETTINGS
        say(tr("Saved. New messages will follow these filters."))
    }

    fun finishOnboarding(budgetPaise: Long) = viewModelScope.launch {
        repo.setBudget(Schema.OVERALL, budgetPaise)
        repo.updateSettings { it.copy(onboarded = true) }
        history.clear()
        _screen.value = afterBudgetSetup()
    }

    // ---------------- transactions ----------------

    fun setCategory(txId: Long, categoryId: String, remember: Boolean) = viewModelScope.launch {
        if (!editable()) return@launch
        val t = repo.transaction(txId) ?: return@launch
        val n = repo.setCategory(txId, categoryId, remember)
        val name = categories.value.firstOrNull { it.id == categoryId }?.name ?: "category"
        _sheet.value = Sheet.TxnDetail(txId)
        say(if (remember) tr("Rule saved: {0} → {1}", t.merchantName, name) + (if (n > 1) tr(" ({0} updated)", n) else "") else tr("Moved to {0}", name))
    }

    /** 2.14: what went without a message, added as one payment (Others), so the month adds up. */
    fun addNoSmsGap(paise: Long, done: () -> Unit = {}) = viewModelScope.launch {
        if (!editable()) return@launch
        val row = com.owl.tracker.sms.ImportEngine.manual(paise, tr("Small payments (no SMS)"), com.owl.tracker.core.Cat.OTHERS, c.clock.millis())
            .copy(merchantKey = com.owl.tracker.sms.NoSmsGap.KEY, accountLabel = null)
        c.repo.addManual(row)
        say(tr("Added. Tap it in Activity to change its category."))
        done()
    }

    /** 2.12: "Yes, it's the bill": that payee is this bill's from now on. */
    fun confirmBill(billId: String, txId: Long, done: () -> Unit = {}) = viewModelScope.launch {
        if (!editable()) return@launch
        com.owl.tracker.nudge.BillChecks.confirm(c.context, billId, txId)
        say(tr("Got it. I'll know it next time."))
        done()
    }

    /** 2.12: not that bill: not asked about this payment again. */
    fun notThisBill(txId: Long, done: () -> Unit = {}) { com.owl.tracker.nudge.BillChecks.notThisBill(c.context, txId); done() }

    /** 2.12: a bill gone past its date: "Paid another way" or "Not yet". */
    fun billPaidElsewhere(key: String, done: () -> Unit = {}) { com.owl.tracker.nudge.BillChecks.paidElsewhere(c.context, key); done() }
    fun billNotYet(key: String, done: () -> Unit = {}) {
        com.owl.tracker.nudge.BillChecks.notYet(c.context, key)
        say(tr("I'll ask again in two days."))
        done()
    }

    /** 2.11: a bill shared between [people] (you too); [names] are the friends', any blank. */
    fun splitShared(txId: Long, people: Int, names: List<String?> = emptyList(), done: () -> Unit = {}) = viewModelScope.launch {
        if (!editable()) return@launch
        if (com.owl.tracker.nudge.SharedBills.split(c.context, txId, people, names)) {
            val b = com.owl.tracker.nudge.SharedBills.bills(c.context).firstOrNull { it.txId == txId }
            if (b != null) say(tr("Your share {0} counts. {1} to get back.", Money.formatInr(b.mine), Money.formatInr(b.owed)))
        }
        androidx.core.app.NotificationManagerCompat.from(c.context).cancel(com.owl.tracker.nudge.PaymentChecks.shareId(txId))
        runCatching { com.owl.tracker.nudge.OwlWidgets.refresh(c.context) }
        done()
    }

    /** 2.11: "Just me": not asked about this payment, nor this place, again. */
    fun sharedJustMe(txId: Long, done: () -> Unit = {}) = viewModelScope.launch {
        repo.transaction(txId)?.let { com.owl.tracker.nudge.SharedBills.justMe(c.context, it) }
        androidx.core.app.NotificationManagerCompat.from(c.context).cancel(com.owl.tracker.nudge.PaymentChecks.shareId(txId))
        done()
    }

    /** 2.11: not shared after all: back into one category, nothing to get back. */
    fun unsplitShared(txId: Long, done: () -> Unit = {}) = viewModelScope.launch {
        if (!editable()) return@launch
        com.owl.tracker.nudge.SharedBills.unsplit(c.context, txId)
        done()
    }

    /** 2.11: a friend's share paid back (or not, to undo); with [creditTxId], that money in is the payback. */
    fun sharePaid(billTx: Long, index: Int, paid: Boolean, creditTxId: Long? = null, name: String? = null, done: () -> Unit = {}) = viewModelScope.launch {
        if (!editable()) return@launch
        com.owl.tracker.nudge.SharedBills.markPaid(c.context, billTx, index, paid, creditTxId, name)
        if (creditTxId != null) androidx.core.app.NotificationManagerCompat.from(c.context).cancel(com.owl.tracker.nudge.PaymentChecks.paybackId(creditTxId))
        if (paid) say(tr("Marked paid back"))
        done()
    }

    /** 2.11: that money in isn't a share paid back. */
    fun notPayback(creditTxId: Long, done: () -> Unit = {}) {
        com.owl.tracker.nudge.SharedBills.notPayback(c.context, creditTxId)
        androidx.core.app.NotificationManagerCompat.from(c.context).cancel(com.owl.tracker.nudge.PaymentChecks.paybackId(creditTxId))
        done()
    }

    /** 2.9: sorted from the owl's note on Home (this payment only, as from the notification). */
    fun sortInto(txId: Long, categoryId: String, done: () -> Unit = {}) = viewModelScope.launch {
        if (!editable()) return@launch
        repo.setCategory(txId, categoryId, false)
        androidx.core.app.NotificationManagerCompat.from(c.context).cancel(com.owl.tracker.nudge.PaymentChecks.SORT_BASE + 1 + (txId % 100_000).toInt())
        val name = categories.value.firstOrNull { it.id == categoryId }?.name ?: categoryId
        say(tr("Moved to {0}", name))
        runCatching { com.owl.tracker.nudge.OwlWidgets.refresh(c.context) }
        done()
    }

    /** 2.9: "Keep in Others": the owl stops asking about this payment. */
    fun keepInOthers(txId: Long, done: () -> Unit = {}) {
        com.owl.tracker.nudge.PaymentChecks.keep(c.context, txId)
        androidx.core.app.NotificationManagerCompat.from(c.context).cancel(com.owl.tracker.nudge.PaymentChecks.SORT_BASE + 1 + (txId % 100_000).toInt())
        done()
    }

    /** 2.9, Settings: send the sort-it-now notification for the newest unsorted payment, to see how it looks. */
    fun showSortExample() = viewModelScope.launch {
        when (runCatching { com.owl.tracker.nudge.PaymentChecks.showExample(c.context) }.getOrDefault(com.owl.tracker.nudge.PaymentChecks.Example.NOTHING_TO_SORT)) {
            com.owl.tracker.nudge.PaymentChecks.Example.SENT -> say(tr("Sent. Look in your notifications."))
            com.owl.tracker.nudge.PaymentChecks.Example.NOT_ALLOWED -> say(tr("Allow nudges first, then try again."))
            com.owl.tracker.nudge.PaymentChecks.Example.OFF -> say(tr("Turn on \"New payments with no category\" first."))
            com.owl.tracker.nudge.PaymentChecks.Example.NOTHING_TO_SORT -> say(tr("Nothing needs a category right now. The example uses a bank payment that landed in Others."))
        }
    }

    fun sameMerchantCount(txId: Long): Flow<Int> = repo.observeSameMerchantCount(txId)

    /** For "Was this right?": the payment's own category first, then the three used most in the last three months. */
    suspend fun checkChoices(txId: Long): List<Category> {
        val t = repo.transaction(txId) ?: return emptyList()
        val cats = categories.value.ifEmpty { repo.categories() }
        val byId = cats.associateBy { it.id }
        val recent = repo.transactions(startMs(today().minusDays(90)), startMs(today().plusDays(1)))
        val used = recent.filter { it.direction == com.owl.tracker.core.Direction.DEBIT }.groupingBy { it.categoryId }.eachCount()
            .entries.sortedByDescending { it.value }.mapNotNull { byId[it.key] }
            .filter { it.id != t.categoryId && it.countsAsSpend && !it.archived }
        val fallback = com.owl.tracker.data.CategoryTree(cats).spendTops.filter { it.id != t.categoryId }
        return listOfNotNull(byId[t.categoryId]) + (used + fallback).distinctBy { it.id }.take(3)
    }

    /** The answer to "Was this right?": the same category confirms it; another moves it (and, if asked, all from that merchant). */
    fun checkAnswer(txId: Long, categoryId: String, remember: Boolean) = viewModelScope.launch {
        if (!editable()) return@launch
        val t = repo.transaction(txId) ?: return@launch
        val name = categories.value.firstOrNull { it.id == categoryId }?.name ?: "category"
        if (categoryId == t.categoryId && !remember) {
            repo.confirmReview(txId)
            say(tr("Thanks: {0} stays in {1}", t.merchantName, name))
        } else {
            val n = repo.setCategory(txId, categoryId, remember)
            say(if (remember) tr("Done: {0} always goes to {1}", t.merchantName, name) + (if (n > 1) tr(" ({0} updated)", n) else "") else tr("Moved to {0}", name))
        }
        _sheet.value = null
    }

    suspend fun sameMerchant(txId: Long): List<Txn> = repo.sameMerchant(txId)

    /** The payments ticked in "Review and choose", each to its own category; [newOnesTo]: also for new ones. */
    fun moveChosen(txId: Long, moves: Map<Long, String>, newOnesTo: String?) = viewModelScope.launch {
        if (!editable()) return@launch
        val t = repo.transaction(txId) ?: return@launch
        val n = repo.moveChosen(txId, moves, newOnesTo)
        _sheet.value = Sheet.TxnDetail(txId)
        val where = moves.values.distinct().map { categoryName(it) }
        say(
            (if (n == 1) tr("Moved 1 payment") else tr("Moved {0} payments", n)) + tr(" to ") + where.joinToString(tr(" and ")) +
                (newOnesTo?.let { tr(" · new ones from {0} too", t.merchantName) } ?: ""),
        )
    }

    fun categoryName(id: String): String = categories.value.firstOrNull { it.id == id }?.name ?: tr("Others")

    // ---------------- splitting a payment ----------------

    /** Splits a payment into [parts] (two or more, adding up to its amount). */
    fun saveSplit(txId: Long, parts: List<com.owl.tracker.data.TxnPart>) = viewModelScope.launch {
        if (!editable()) return@launch
        if (!repo.setParts(txId, parts)) { say(tr("The parts need to add up to the payment")); return@launch }
        _sheet.value = Sheet.TxnDetail(txId)
        say(tr("Split: ") + parts.joinToString(tr(" and ")) { categoryName(it.categoryId) })
    }

    /** Joins a split payment back into one category (its biggest part's). */
    fun joinSplit(txId: Long) = viewModelScope.launch {
        if (!editable()) return@launch
        repo.setParts(txId, emptyList())
        _sheet.value = Sheet.TxnDetail(txId)
        val t = repo.transaction(txId)
        say(tr("Joined back into ") + (t?.let { categoryName(it.categoryId) } ?: tr("one category")))
    }

    // ---------------- rules ----------------

    val rules: StateFlow<List<com.owl.tracker.data.RuleInfo>> = repo.observeRules().catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    /** What deleting a rule could put back: each covered payment and the category it would usually get. */
    data class RuleDeletePlan(val rule: com.owl.tracker.data.RuleInfo, val moves: Map<Long, String>, val mainCategory: String?)

    suspend fun planRuleDelete(rule: com.owl.tracker.data.RuleInfo): RuleDeletePlan {
        val moves = engine.usualCategories(rule)
        val main = moves.values.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        return RuleDeletePlan(rule, moves, main?.let { categoryName(it) })
    }

    fun deleteRule(plan: RuleDeletePlan, putBack: Boolean) = viewModelScope.launch {
        if (!editable()) return@launch
        val before = repo.deleteRule(plan.rule, if (putBack) plan.moves else emptyMap())
        val label = "${plan.rule.name} → ${categoryName(plan.rule.categoryId)}"
        say(
            if (before.isNotEmpty()) tr("Rule deleted · {0} {1} put back", before.size, if (before.size == 1) tr("payment") else tr("payments")) else tr("Deleted the rule {0}", label),
            tr("Undo"),
        ) { viewModelScope.launch { repo.restoreRule(plan.rule, before) } }
    }

    /** Renames a payment, or every payment from its merchant (and new ones from it) when [all]. */
    fun renameTxn(txId: Long, name: String, all: Boolean) = viewModelScope.launch {
        if (!editable()) return@launch
        val clean = name.trim()
        if (clean.isEmpty()) { say(tr("Give it a name")); return@launch }
        val n = repo.renameMerchant(txId, clean, all)
        _sheet.value = Sheet.TxnDetail(txId)
        say(if (all && n > 1) tr("Renamed {0} payments to {1}", n, clean) else tr("Renamed to {0}", clean))
    }

    /** Recognised apps installed on this phone, for choosing a merchant's icon. */
    suspend fun pickableApps(): List<com.owl.tracker.KnownApp> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.appIcons.pickableApps() }

    /** A picture (a small square PNG) as the icon for this payment's merchant, now and for future payments. */
    fun setMerchantPicture(txId: Long, png: ByteArray) = viewModelScope.launch {
        if (!editable()) return@launch
        val n = runCatching { repo.setMerchantPicture(txId, png) }.getOrElse { say(tr("That picture couldn't be used")); return@launch }
        _sheet.value = Sheet.TxnDetail(txId)
        say(if (n > 1) tr("Picture set for {0} payments", n) else tr("Picture set"))
    }

    fun pictureNotOpened() = say(tr("That picture couldn't be opened. Try a PNG, JPEG or screenshot."))

    /** [logo]: null = automatic, "" = no app icon, else a recognised app's package. */
    fun setMerchantIcon(txId: Long, logo: String?) = viewModelScope.launch {
        if (!editable()) return@launch
        repo.setMerchantLogo(txId, logo)
        _sheet.value = Sheet.TxnDetail(txId)
        say(
            when (logo) {
                null -> tr("Icon set to automatic")
                "" -> tr("App icon removed")
                else -> tr("Icon updated")
            }
        )
    }

    fun setNote(txId: Long, note: String) = viewModelScope.launch { if (editable()) repo.setNote(txId, note) }
    suspend fun knownAccounts(): List<com.owl.tracker.data.KnownAccount> = repo.knownAccounts()
    suspend fun withoutAccount(senderGroup: String): Int = repo.countWithoutAccount(senderGroup)

    /**
     * The card or account a payment came from ([label]; null: not sure). With [forBank], also every other payment from
     * the same bank's messages that didn't say which, and new ones.
     */
    fun setAccount(txId: Long, label: String?, forBank: Boolean) = viewModelScope.launch {
        if (!editable()) return@launch
        val tx = repo.transaction(txId) ?: return@launch
        val bank = tx.senderGroup?.takeIf { it != com.owl.tracker.core.Institutions.UNRECOGNISED }
        repo.setAccount(txId, label)
        var others = 0
        if (bank != null) {
            if (label != null && forBank) {
                others = repo.setAccountWhereMissing(bank, label)
                repo.updateSettings { s -> s.copy(accountFor = s.accountFor + (bank to label)) }
            } else if (label == null || repo.settings().accountFor[bank] == tx.accountLabel) {
                repo.updateSettings { s -> s.copy(accountFor = s.accountFor - bank) }
            }
        }
        _sheet.value = Sheet.TxnDetail(txId)
        say(
            when {
                label == null -> tr("Account cleared")
                others > 0 -> tr("{0} · this and {1} more {2} payments", label, others, com.owl.tracker.core.Institutions.nameFor(bank))
                else -> tr("Paid from {0}", label)
            },
        )
    }

    fun setExcluded(txId: Long, excluded: Boolean) = viewModelScope.launch { if (editable()) repo.setExcluded(txId, excluded) }

    /** 2.15: "Merge": one payment, the bank SMS's if there is one. */
    fun mergeDouble(txId: Long, other: Long) = viewModelScope.launch {
        if (!editable()) return@launch
        val kept = repo.mergeDouble(other, txId) ?: return@launch
        if (kept != txId) closeSheet()
        say(tr("Merged into one payment"))
    }

    /** 2.15: "Not a double": both stay. */
    fun keepBoth(txId: Long) = viewModelScope.launch {
        if (!editable()) return@launch
        repo.keepBoth(txId)
        say(tr("Kept both"))
    }

    /** 2.18: the ₹ amount the bank charged for a payment in another currency. */
    fun setForeignInr(txId: Long, paise: Long) = viewModelScope.launch {
        if (!editable() || paise <= 0) return@launch
        if (repo.setForeignAmount(txId, paise, confirmed = true)) say(tr("Saved {0}", Money.formatInr(paise, showPaise = paise % 100 != 0L)))
    }

    /** 2.18: the rate the bank used for a payment in another currency; its ₹ amount is worked out from it. */
    fun setForeignRate(txId: Long, ratePaise: Long) = viewModelScope.launch {
        if (!editable() || ratePaise <= 0) return@launch
        val fx = repo.transaction(txId)?.fx ?: return@launch
        val paise = com.owl.tracker.core.Fx.toPaise(fx.cents, ratePaise)
        if (repo.setForeignAmount(txId, paise, confirmed = true)) say(tr("Saved {0}", Money.formatInr(paise, showPaise = paise % 100 != 0L)))
    }

    /** 2.18: "Looks right": the estimate at the rate in use is the ₹ amount. */
    fun confirmForeign(txId: Long) = viewModelScope.launch {
        if (!editable()) return@launch
        val t = repo.transaction(txId) ?: return@launch
        val fx = t.fx ?: return@launch
        repo.setForeignAmount(txId, t.amountPaise - fx.feePaise, confirmed = true)
        say(tr("Confirmed"))
    }

    /**
     * 2.18: the user's own rate for a currency (null: back to the built-in one). Payments whose ₹ amount is still an
     * estimate are worked out again at it; ones already confirmed keep theirs.
     */
    fun setDefaultRate(code: String, ratePaise: Long?) = viewModelScope.launch {
        if (!editable()) return@launch
        repo.updateSettings { s ->
            s.copy(fxRates = if (ratePaise == null || ratePaise <= 0) s.fxRates - code else s.fxRates + (code to ratePaise))
        }
        val rates = repo.settings().rates
        repo.repriceForeign(rates)
        // Subscriptions billed in it too: their ₹ amount at the new rate
        repo.updateSettings { s ->
            val st = com.owl.tracker.data.PlannedStore.fromJson(s.planned)
            if (st.items.none { it.fx?.code == code }) s
            else s.copy(planned = com.owl.tracker.data.PlannedStore.toJson(st.copy(items = st.items.map { p ->
                val f = p.fx
                if (f?.code == code) p.copy(paise = com.owl.tracker.core.Fx.toPaise(f.cents, rates[code] ?: return@map p)) else p
            })))
        }
        say(tr("{0} rate saved", code))
    }

    fun confirmReview(txId: Long) = viewModelScope.launch {
        if (!editable()) return@launch
        repo.confirmReview(txId)
        say(tr("Confirmed"))
    }

    fun deleteTxn(txId: Long) = viewModelScope.launch {
        val t = repo.deleteTransaction(txId) ?: return@launch
        closeSheet()
        say(tr("Transaction deleted"), tr("Undo")) { viewModelScope.launch { repo.restoreTransaction(t); say(tr("Transaction restored")) } }
    }

    fun addManual(amountPaise: Long, merchant: String, categoryId: String, daysAgo: Int) = viewModelScope.launch {
        if (!editable()) return@launch
        val day = today().minusDays(daysAgo.toLong())
        val at = if (daysAgo == 0) now() else day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val todayBefore = if (daysAgo == 0) everydayToday() else 0L
        val id = repo.addManual(ImportEngine.manual(amountPaise, merchant, categoryId, at))
        // 1.9.53: the owl on the month widget hops and waves when you're back on the home screen
        runCatching { com.owl.tracker.nudge.WidgetOwl.cheer(c.context) }
        closeSheet()
        val name = categories.value.firstOrNull { it.id == categoryId }?.name ?: ""
        val plain = tr("Added {0} to {1}", Money.formatInr(amountPaise), name) + when (daysAgo) {
            0 -> ""
            1 -> tr(" for yesterday")
            else -> tr(" on ") + day.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", com.owl.tracker.i18n.I18n.locale))
        }
        val undo: () -> Unit = { viewModelScope.launch { if (id > 0) repo.deleteTransaction(id); say(tr("Removed {0} from {1}", Money.formatInr(amountPaise), name)) } }
        val reacts = settings.value?.owlReacts ?: "lively"
        if (daysAgo != 0 || reacts == "off") { say(plain); return@launch }
        val counted = categories.value.firstOrNull { it.id == categoryId }?.let { c -> c.countsAsSpend } ?: true
        val share = todayShare()
        val after = everydayToday()
        val strongKey = "owl_strong_${today()}"
        val kind = com.owl.tracker.core.OwlReaction.pick(
            amountPaise, todayBefore, after, share, setAside = categoryId in FIXED_CATEGORIES || !counted,
            strongShownToday = nudgePrefs.getBoolean(strongKey, false),
        )
        val still = reacts == "calm" || !motionOn()
        val head = tr("Saved {0} · {1}", Money.formatInr(amountPaise), name)
        val msg = when (kind) {
            com.owl.tracker.core.OwlReaction.ON_TRACK -> UiMessage(head, tr("Undo"), undo, com.owl.tracker.ui.components.OwlMood.CHEERING,
                tr("Nice! {0} left of today's {1}", Money.formatInr(share - after), Money.formatInr(share)), still)
            com.owl.tracker.core.OwlReaction.BIG -> UiMessage(tr("That's a big one · {0}", Money.formatInr(amountPaise)), tr("Undo"), undo, com.owl.tracker.ui.components.OwlMood.WORRIED,
                tr("Most of today's {0} share in one go. {1} left today.", Money.formatInr(share), Money.formatInr(share - after)), still)
            com.owl.tracker.core.OwlReaction.OVER -> {
                val p = BudgetMath.periodFor(today(), settings.value?.budgetStartDay ?: 1)
                val left = p.days - p.dayNumber(today())
                val each = com.owl.tracker.core.OwlReaction.lessEachDay(after - share, left)
                UiMessage(tr("{0} over today's share", Money.formatInr(after - share)), tr("Undo"), undo, com.owl.tracker.ui.components.OwlMood.SAD,
                    if (each > 0) tr("Spread over {0} {1}, that's {2} less a day. Easy fix.", left, if (left == 1) tr("day") else tr("days"), Money.formatInr(each)) else tr("A fresh budget month starts tomorrow."), still)
            }
            com.owl.tracker.core.OwlReaction.PLAIN -> null
        }
        if (kind == com.owl.tracker.core.OwlReaction.BIG || kind == com.owl.tracker.core.OwlReaction.OVER) nudgePrefs.edit().putBoolean(strongKey, true).apply()
        if (msg == null) say(plain) else messages.tryEmit(msg)
    }

    /** Today's everyday spending so far (EMIs, rent and, since 1.9.48, investments left out), for the owl's reaction. */
    private suspend fun everydayToday(): Long {
        val catMap = categories.value.associateBy { it.id }
        return repo.transactions(startMs(today()), startMs(today().plusDays(1))).flatMap { it.portions() }
            .filter { counts(it, catMap) && it.categoryId !in FIXED_CATEGORIES && catMap[it.categoryId]?.isInvestment != true }.sumOf { it.amountPaise }
    }

    /** Today's share of the budget after EMIs and rent are set aside, as Home's calendar works it out; 0 without a budget. */
    private suspend fun todayShare(): Long {
        val overall = budgets.value[Schema.OVERALL] ?: return 0L
        if (overall <= 0) return 0L
        val p = BudgetMath.periodFor(today(), settings.value?.budgetStartDay ?: 1)
        val catMap = categories.value.associateBy { it.id }
        val fixedSpent = repo.transactions(startMs(p.start), startMs(p.endExclusive)).flatMap { it.portions() }
            .filter { counts(it, catMap) && it.categoryId in FIXED_CATEGORIES }.sumOf { it.amountPaise }
        val w = com.owl.tracker.core.Weeks
        val aside = com.owl.tracker.data.Goals.setAside(goals.value, p.start, p.endExclusive)
        return w.dailyShare(w.everydayBudget(overall - aside, FIXED_CATEGORIES.sumOf { budgets.value[it] ?: 0L }, fixedSpent), p.days)
    }

    /**
     * Switches the app's language. The app starts again, so every screen, notification and widget is in the new
     * language at once.
     */
    fun setLanguage(code: String) {
        if (code == com.owl.tracker.i18n.I18n.lang || com.owl.tracker.i18n.I18n.languages.none { it.code == code }) return
        com.owl.tracker.i18n.I18n.load(c.context, code)
        if (runningTests()) { languageVersion.value++; return }
        // Widgets redrawn in the new language before the app starts again
        kotlinx.coroutines.runBlocking { runCatching { com.owl.tracker.nudge.OwlWidgets.refresh(c.context) } }
        val again = c.context.packageManager.getLaunchIntentForPackage(c.context.packageName)
            ?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (again != null) { c.context.startActivity(again); Runtime.getRuntime().exit(0) }
    }

    fun setOwlReacts(how: String) = viewModelScope.launch {
        if (how in setOf("lively", "calm", "off")) repo.updateSettings { it.copy(owlReacts = how) }
    }

    // ---------------- Milestones and pictures to share ----------------

    /** The milestone being celebrated full screen, if any. */
    val celebration = MutableStateFlow<Celebration?>(null)
    /** [happy]: closed with Yay!, a good moment for Play's rating card. */
    fun closeCelebration(happy: Boolean = false) { celebration.value = null; if (happy) happyMoment() }

    /** Asks Root to show Play's rating card. */
    val askReview = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /**
     * After a happy moment (a milestone, a month under budget): Play's rating card, to someone who has used the app
     * for a week with 30 payments or more, at most every four months. Play may still choose not to show it.
     */
    fun happyMoment() = viewModelScope.launch {
        if (runningTests()) return@launch
        val s = settings.value ?: return@launch
        val now = System.currentTimeMillis()
        val first = runCatching { c.context.packageManager.getPackageInfo(c.context.packageName, 0).firstInstallTime }.getOrDefault(now)
        val last = nudgePrefs.getLong("review_asked", 0L).takeIf { it > 0 }
        val payments = runCatching { repo.maxTransactionId().toInt() }.getOrDefault(0)
        if (com.owl.tracker.core.ReviewAsk.shouldAsk(first, now, payments, last, s.sampleData)) {
            nudgePrefs.edit().putLong("review_asked", now).apply()
            askReview.tryEmit(Unit)
        }
    }

    // ---------------- Salary day ----------------

    /** The salary just in, a tenth of it to set aside, the goal to put it in, and a budget-month start to suggest. */
    data class SalaryOffer(val salary: com.owl.tracker.core.SalarySeen, val setAside: Long, val goal: com.owl.tracker.data.Goal?, val suggestDay: Int?)

    private val salaries = MutableStateFlow<List<com.owl.tracker.core.SalarySeen>>(emptyList())
    /** Bumped when the salary card changes, so Home asks again. */
    val salaryTick = MutableStateFlow(0)

    /** Salary credits of the last 100 days, for the salary card. */
    fun loadSalaries() = viewModelScope.launch {
        salaries.value = runCatching {
            repo.transactions(startMs(today().minusDays(100)), startMs(today().plusDays(1)))
                .filter { it.kind == com.owl.tracker.core.TxKind.SALARY && it.direction == com.owl.tracker.core.Direction.CREDIT }
                .map { com.owl.tracker.core.SalarySeen(java.time.Instant.ofEpochMilli(it.occurredAt).atZone(zone).toLocalDate(), it.amountPaise) }
        }.getOrDefault(emptyList())
        salaryTick.value++
    }

    /** Home's salary card: for three days after a salary comes in, until put aside or closed. */
    fun salaryOffer(s: AppSettings?, goals: List<com.owl.tracker.data.Goal>): SalaryOffer? {
        if (!homeOffersOn || s == null || s.sampleData) return null
        val seen = salaries.value
        val latest = com.owl.tracker.core.Salary.latest(seen, today()) ?: return null
        if (nudgePrefs.getBoolean("salary_seen_${latest.date}", false)) return null
        val day = com.owl.tracker.core.Salary.suggestStartDay(seen, s.budgetStartDay)?.takeUnless { nudgePrefs.getBoolean("salary_day_no", false) }
        return SalaryOffer(latest, com.owl.tracker.core.Salary.setAside(latest.paise), goals.firstOrNull { !it.done }, day)
    }

    fun dismissSalary(d: LocalDate) { nudgePrefs.edit().putBoolean("salary_seen_$d", true).apply(); salaryTick.value++ }

    /** Budget months from the salary day ([day]), or never ask again (null). */
    fun answerSalaryDay(day: Int?) {
        if (day != null) setStartDay(day) else nudgePrefs.edit().putBoolean("salary_day_no", true).apply()
        if (day != null) say(tr("Budget months now start on the {0}", day))
        salaryTick.value++
    }

    /** The picture being previewed before sharing, if any. */
    val sharePicture = MutableStateFlow<SharePicture?>(null)
    fun openShare(p: SharePicture) { celebration.value = null; sharePicture.value = p }
    fun closeShare() { sharePicture.value = null }

    /** The month in [r] as wins only, for "Share my month". */
    fun shareMonth(r: Recap) = openShare(SharePicture.Month(
        month = r.month, previousMonth = r.previousMonth,
        under = if (r.budget > 0) r.spent <= r.budget else null,
        daysWithinShare = r.daysWithinShare, days = r.days, noSpendDays = r.noSpendDays,
        lessThanBefore = r.previousSpent > 0 && r.spent < r.previousSpent,
        badges = streaks.value?.badges?.count { it.earned } ?: 0,
    ))

    fun shareBadge(b: Badge) = openShare(SharePicture.BadgeEarned(b.name, badgeEmoji(b.id), b.earnedText))

    /**
     * Badges earned since the owl last looked. The first look after updating only notes what's already earned, so
     * nobody gets a pile of celebrations for old badges.
     */
    private fun checkNewBadges(st: Streak) {
        val prefs = nudgePrefs
        val earned = st.badges.filter { it.earned }
        val known = prefs.getStringSet("celebrated_badges", null)
        if (known == null) { prefs.edit().putStringSet("celebrated_badges", earned.map { it.id }.toSet()).apply(); return }
        val fresh = earned.firstOrNull { it.id !in known } ?: return
        prefs.edit().putStringSet("celebrated_badges", known + fresh.id).apply()
        if (!celebrationsOn || settings.value?.owlReacts == "off" || settings.value?.sampleData == true) return
        celebration.value = Celebration(
            title = when (fresh.id) { "thrifty" -> tr("7 days in a row!"); "steady" -> tr("30 days in a row!"); "saver" -> tr("A month under budget!"); "two_months" -> tr("Two months in a row!"); else -> tr("New badge!") },
            line = fresh.earnedText + ".", badgeName = fresh.name, emoji = badgeEmoji(fresh.id),
            share = SharePicture.BadgeEarned(fresh.name, badgeEmoji(fresh.id), fresh.earnedText),
        )
    }

    // Placed after the flows it uses, so they exist when it starts
    init {
        viewModelScope.launch { streaks.collect { st -> if (st != null) runCatching { checkNewBadges(st) } } }
    }

    /** False when the phone's "Remove animations" is on: the owl then shows only its face. */
    fun motionOn(): Boolean = runCatching {
        android.provider.Settings.Global.getFloat(c.context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }.getOrDefault(true)

    // ---------------- budgets & categories ----------------

    fun saveBudget(key: String, paise: Long?) = viewModelScope.launch {
        if (!editable()) return@launch
        repo.setBudget(key, paise)
        closeSheet()
        if (key == Schema.INVEST_GOAL) { say(if (paise == null || paise <= 0) tr("Invest goal removed") else tr("Invest goal saved")); return@launch }
        val what = if (key == Schema.OVERALL) tr("Budget") else tr("{0} budget", categoryName(key))
        say(if (paise == null || paise <= 0) tr("{0} removed", what) else if (key == Schema.OVERALL) tr("Budget set to {0}", Money.formatInr(paise)) else tr("{0}: {1} a month", what, Money.formatInr(paise)))
    }

    /** From the month budget's sheet: every category with its slider. */
    fun openAdjustBudgets() {
        closeSheet()
        go(Screen.ADJUST_BUDGETS)
    }

    /** [parent]: the group to put it in, or null for a category on its own. */
    fun saveCategory(id: String?, name: String, icon: String, color: Long, countsAsSpend: Boolean, parent: String? = null) = viewModelScope.launch {
        if (!editable()) return@launch
        if (name.isBlank()) { say(tr("Give the category a name")); return@launch }
        // A built-in name left as shown (translated) is saved as it was, so it follows the language
        val saved = id?.let { i -> savedCategories.value.firstOrNull { it.id == i }?.name }
        val keep = if (saved != null && categoryLabel(saved) == name.trim()) saved else name.trim()
        repo.saveCategory(id, keep, icon, color, countsAsSpend, parent)
        closeSheet()
        say(if (id == null) tr("{0} added", name.trim()) else tr("Category updated"))
    }

    /** Kids categories on or off (More › Categories, and the question at setup). */
    fun setKids(on: Boolean) = viewModelScope.launch {
        if (!editable()) return@launch
        val moved = repo.setKids(on)
        say(
            if (on) tr("Kids categories are on")
            else tr("Kids categories are off") + if (moved > 0) tr(" · {0} {1} moved", moved, if (moved == 1) tr("payment") else tr("payments")) else "",
        )
    }

    fun archiveCategory(id: String) = viewModelScope.launch {
        if (!editable()) return@launch
        if (id == com.owl.tracker.core.Cat.OTHERS || id == com.owl.tracker.core.Cat.INCOME) { say(tr("This category can't be archived")); return@launch }
        val name = categories.value.firstOrNull { it.id == id }?.name ?: tr("Category")
        val moved = repo.archiveCategory(id)
        closeSheet()
        say(tr("{0} archived", name) + if (moved > 0) tr(" · {0} moved to Others", moved) else "")
    }

    // ---------------- delete & reset ----------------

    val deleteUi = MutableStateFlow(DeleteUi())

    fun openDelete() {
        _sheet.value = Sheet.DeleteData
        refreshDeleteCounts()
    }

    private fun cutoff(months: Long) = startMs(today().minusMonths(months))

    private fun refreshDeleteCounts() = viewModelScope.launch {
        val groups = storage.value.bySenderGroup.entries.sortedByDescending { it.value }.map { it.key to it.value }
        val group = deleteUi.value.group?.takeIf { g -> groups.any { it.first == g } } ?: groups.firstOrNull()?.first
        val counts = mapOf(
            DeleteOption.OLDER_3 to repo.countSmsBefore(cutoff(3)),
            DeleteOption.OLDER_6 to repo.countSmsBefore(cutoff(6)),
            DeleteOption.ACCOUNT to (group?.let { repo.countSmsInGroup(it) } ?: 0),
            DeleteOption.ALL_SMS to repo.countAllSms(),
        )
        deleteUi.update { it.copy(counts = counts, groups = groups, group = group) }
    }

    fun setDeleteOption(o: DeleteOption) { deleteUi.update { it.copy(option = o) }; refreshDeleteCounts() }
    fun setDeleteGroup(g: String) { deleteUi.update { it.copy(group = g) }; refreshDeleteCounts() }
    fun setStopImporting(on: Boolean) = deleteUi.update { it.copy(stopImporting = on) }

    fun requestDelete() {
        if (deleteUi.value.selectedCount == 0) { say(tr("Nothing to delete for this choice")); return }
        _confirm.value = ConfirmKind.DELETE
    }

    fun confirmDelete() = viewModelScope.launch {
        val d = deleteUi.value
        val n = when (d.option) {
            DeleteOption.OLDER_3 -> repo.deleteSmsBefore(cutoff(3))
            DeleteOption.OLDER_6 -> repo.deleteSmsBefore(cutoff(6))
            DeleteOption.ACCOUNT -> d.group?.let { g ->
                val removed = repo.deleteSmsInGroup(g)
                if (d.stopImporting) repo.updateSettings { s -> s.copy(filters = s.filters.copy(disabledSenders = s.filters.disabledSenders + g)) }
                removed
            } ?: 0
            DeleteOption.ALL_SMS -> repo.deleteAllSms()
        }
        _confirm.value = null
        closeSheet()
        say(tr("Deleted {0} {1}", n, if (n == 1) tr("transaction") else tr("transactions")))
    }

    fun requestReset() { _confirm.value = ConfirmKind.RESET }

    /** Erases the database and its key, then starts again at the welcome screen. */
    fun performReset() = viewModelScope.launch {
        _confirm.value = null
        _sheet.value = null
        c.eraseEverything()
        importUi.value = ImportUi()
        deleteUi.value = DeleteUi()
        monthOffset.value = 0
        homeMode.value = HomeMode.MONTH
        locked.value = false
        history.clear()
        _screen.value = Screen.WELCOME
        say(tr("Owl Tracker was reset. Everything it stored on this phone is gone."))
    }

    // ---------------- helpers ----------------

    fun startMs(d: LocalDate): Long = d.atStartOfDay(zone).toInstant().toEpochMilli()

    fun dateOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    fun periodAt(startDay: Int, offset: Int): BudgetPeriod {
        var p = BudgetMath.periodFor(today(), startDay)
        repeat(-offset) { p = p.previous(startDay) }
        return p
    }

    fun periodLabel(p: BudgetPeriod): String =
        if (p.start.dayOfMonth == 1) p.start.format(DateTimeFormatter.ofPattern("MMMM yyyy", com.owl.tracker.i18n.I18n.locale))
        else p.start.format(SHORT) + " – " + p.endExclusive.minusDays(1).format(SHORT)

    /** Money out that counts as spending. Money in never does (see [Txn.isSpending]). */
    fun counts(t: Txn, cats: Map<String, Category>): Boolean = t.isSpending(cats[t.categoryId])

    /** 2.3: money put into an investment (its category, or one inside an investment group). */
    fun investing(t: Txn, cats: Map<String, Category>): Boolean =
        cats[t.categoryId]?.let { c -> c.isInvestment || cats[c.parent]?.isInvestment == true } == true

    private fun buildDashboard(txns: List<Txn>, cats: List<Category>, budgets: Map<String, Long>, p: BudgetPeriod, setAside: Long = 0): Dashboard {
        val catMap = cats.associateBy { it.id }
        val today = today()
        val isCurrent = p.contains(today)
        val dayNumber = if (isCurrent) p.dayNumber(today) else p.days
        // A split payment counts as its parts, each in its own category
        val counted = txns.flatMap { it.portions() }.filter { counts(it, catMap) }
        // 2.3: investing is kept apart from spending: its own ring, never in the budget's spent
        fun investing(t: Txn) = catMap[t.categoryId]?.let { c -> c.isInvestment || catMap[c.parent]?.isInvestment == true } == true
        val invested = counted.filter { investing(it) }.sumOf { it.amountPaise }
        val spent = counted.sumOf { it.amountPaise } - invested
        // By group: a budget, a slice of the ring and a row are a group (or a category on its own)
        val (byCategory, children) = rollUp(counted.filterNot { investing(it) }, cats)
        val byCat = rollUp(counted, cats).first.associate { it.category.id to it.paise }
        val overall = budgets[Schema.OVERALL] ?: 0L
        // Money set aside for goals is used up from the budget, though it isn't spending
        val status = if (overall > 0) BudgetMath.status(spent + setAside, overall, dayNumber, p.days) else null
        val rows = budgets.filterKeys { it != Schema.OVERALL && it != Schema.INVEST_GOAL }.mapNotNull { (id, lim) ->
            val cat = catMap[id]?.takeIf { !it.archived && it.parent == null } ?: return@mapNotNull null
            val sp = byCat[id] ?: 0L
            CategoryBudgetRow(cat, sp, lim, BudgetMath.status(sp, lim, dayNumber, p.days))
        }.sortedByDescending { it.spent.toDouble() / it.limit }
        val unbudgeted = com.owl.tracker.data.CategoryTree(cats).spendTops.filter { budgets[it.id] == null }.map { CategorySpend(it, byCat[it.id] ?: 0L) }
        val daysLeftText = if (isCurrent) tr("{0} days left this month", p.days - dayNumber) else tr("This budget month has ended")
        // Category budgets that are over. The month itself being over is said once, in the budget card's own line.
        val over = buildList {
            rows.filter { it.status.state == BudgetState.OVER }.forEach {
                add(OverItem(
                    tr("{0} over on {1}", Money.formatInr(it.spent - it.limit), it.category.name), tr("{0} spent of {1} · {2}", Money.formatInr(it.spent), Money.formatInr(it.limit), daysLeftText),
                    it.category.id, it.category.id, it.category.name, it.spent, it.limit, daysLeftText,
                ))
            }
        }
        return Dashboard(
            period = p, label = periodLabel(p), isCurrent = isCurrent, dayNumber = dayNumber, spent = spent, overall = overall, status = status, setAside = setAside,
            invested = invested, investGoal = budgets[Schema.INVEST_GOAL] ?: 0L,
            byCategory = byCategory, recent = txns.take(5), reviewCount = txns.count { it.needsReview }, over = over,
            categoryRows = rows, unbudgeted = unbudgeted, children = children,
        )
    }

    fun senderName(group: String?): String = Institutions.nameFor(group)

    companion object {
        const val LOCK_AFTER_MS = 60_000L

        /** Away this long, the owl says hello again when you come back. */
        const val GREET_AFTER_MS = 30 * 60_000L

        /**
         * The owl's hello is off under tests (Robolectric, or the instrumented tests on emulators), so their first
         * screen is the app itself; a test can switch it back on.
         */
        @Volatile internal var greetingsOn = !runningTests()

        /** Home's "allow nudges" and recap cards are off under tests too (they'd move everything down); a test can turn them on. */
        @Volatile internal var homeOffersOn = !runningTests()

        /** The owl's full-screen milestones are off under tests too, unless a test turns them on. */
        @Volatile internal var celebrationsOn = !runningTests()

        private fun runningTests(): Boolean =
            android.os.Build.FINGERPRINT == "robolectric" ||
                runCatching { Class.forName("androidx.test.platform.app.InstrumentationRegistry"); true }.getOrDefault(false)

        /** Most useful first: messages that may be real transactions the parser missed. */
        val SKIP_ORDER = listOf(
            com.owl.tracker.core.RejectReason.NO_AMOUNT, com.owl.tracker.core.RejectReason.NOT_A_TRANSACTION,
            com.owl.tracker.core.RejectReason.FUTURE_OR_REMINDER, com.owl.tracker.core.RejectReason.REQUEST,
            com.owl.tracker.core.RejectReason.FAILED, com.owl.tracker.core.RejectReason.PROMOTIONAL,
            com.owl.tracker.core.RejectReason.GOVERNMENT, com.owl.tracker.core.RejectReason.OTP,
            com.owl.tracker.core.RejectReason.PERSONAL_SENDER,
        )

        fun skipLabel(r: com.owl.tracker.core.RejectReason): String = when (r) {
            com.owl.tracker.core.RejectReason.NO_AMOUNT -> tr("No amount found")
            com.owl.tracker.core.RejectReason.NOT_A_TRANSACTION -> tr("No money moved (no debit or credit wording)")
            com.owl.tracker.core.RejectReason.FUTURE_OR_REMINDER -> tr("Reminders and scheduled payments")
            com.owl.tracker.core.RejectReason.REQUEST -> tr("Payment requests")
            com.owl.tracker.core.RejectReason.FAILED -> tr("Failed or declined payments")
            com.owl.tracker.core.RejectReason.PROMOTIONAL -> tr("Promotions and offers")
            com.owl.tracker.core.RejectReason.GOVERNMENT -> tr("Government messages")
            com.owl.tracker.core.RejectReason.OTP -> tr("OTPs and codes (text hidden)")
            com.owl.tracker.core.RejectReason.PERSONAL_SENDER -> tr("Messages from people (never shown)")
        }

        private val LONG_DIGITS = Regex("""\d{4,}""")

        /** 4821 -> ##21, 629112345678 -> ##########78. Amounts like 1,240.00 keep their digits. */
        fun maskDigits(s: String): String = LONG_DIGITS.replace(s) { m -> "#".repeat(m.value.length - 2) + m.value.takeLast(2) }
        private val SHORT = DateTimeFormatter.ofPattern("d MMM", com.owl.tracker.i18n.I18n.locale)
    }
}

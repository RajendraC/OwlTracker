package com.owl.tracker.ui.screens

import com.owl.tracker.i18n.tr
import androidx.compose.foundation.background
import com.owl.tracker.ui.Screen
import com.owl.tracker.i18n.trn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.owl.tracker.core.DayMark
import com.owl.tracker.core.Money
import com.owl.tracker.ui.AppViewModel
import com.owl.tracker.ui.Badge
import com.owl.tracker.ui.badgeEmoji
import com.owl.tracker.ui.Streak
import com.owl.tracker.ui.components.ScreenHeader
import com.owl.tracker.ui.theme.ClaySurface
import com.owl.tracker.ui.theme.Ic
import java.time.format.TextStyle
import java.util.Locale

private val Green = Color(0xFF4CB86B)
private val Red = Color(0xFFD63B41)
private val Purple = Color(0xFF7B5CD6)
private val Gold = Color(0xFFFFB21A)


/** The last seven days as dots: green within the share, red over, a star for no-spend days, today still open. */
@Composable
private fun WeekDots(st: Streak) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        st.info.lastSeven.forEach { (d, mark) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val (bg, text) = when (mark) {
                    DayMark.WITHIN -> Green to "✓"
                    DayMark.OVER -> Red to "✕"
                    DayMark.NO_SPEND -> Purple to "★"
                    DayMark.TODAY -> (if (st.info.todayWithin) Gold.copy(alpha = 0.45f) else Red.copy(alpha = 0.35f)) to "·"
                    DayMark.BEFORE -> MaterialTheme.colorScheme.surfaceVariant to ""
                }
                Box(Modifier.size(32.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
                    Text(text, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                }
                Text(d.dayOfWeek.getDisplayName(TextStyle.NARROW, com.owl.tracker.i18n.I18n.locale), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun dayWord(n: Int) = if (n == 1) tr("day") else tr("days")

/** Home: days in a row within the share, the last seven days, and how many badges. Opens the Streaks page. */
@Composable
fun StreakCard(st: Streak, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    ClaySurface(RoundedCornerShape(30.dp), modifier.fillMaxWidth(), elevation = 12.dp) {
        Column(Modifier.clickable(onClickLabel = tr("See your streaks and badges"), onClick = onOpen).testTag("streak_card").padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // 1.9.50: the owl family's feather on fire, in place of an emoji
                com.owl.tracker.ui.components.FeatherFlame(52.dp, lively = st.info.days > 0)
                Column(Modifier.weight(1f)) {
                    if (st.info.days > 0) {
                        // The count big, the words beside it: no more "7 days in a / row"
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.semantics(mergeDescendants = true) {}.testTag("streak_days")) {
                            Text("${st.info.days}", style = MaterialTheme.typography.displaySmall)
                            Text(tr("{0} in a row", dayWord(st.info.days)), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 6.dp))
                        }
                    } else Text(tr("Start a streak today"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("streak_days"))
                    Text(tr("within your {0} daily share", Money.formatInr(st.info.share)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val earned = st.badges.count { it.earned }
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(com.owl.tracker.ui.components.OwlInk.Cream).padding(start = 5.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    com.owl.tracker.ui.components.FeatherCrest(20.dp)
                    Text(tr("{0} of {1}", earned, st.badges.size), style = MaterialTheme.typography.labelLarge, color = com.owl.tracker.ui.components.OwlInk.Brown)
                }
                Icon(Ic.chevR, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            WeekDots(st)
        }
    }
}

/** Home, the day after a no-spend day: a small celebration, put away with ×. */
@Composable
fun NoSpendCard(countThisMonth: Int, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brush.horizontalGradient(listOf(Color(0xFFF1EAFB), Color(0xFFFFF4DA))))
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp).testTag("no_spend_card"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("🌟", fontSize = 30.sp)
        Column(Modifier.weight(1f)) {
            Text(tr("Yesterday was a no-spend day!"), style = MaterialTheme.typography.titleMedium, color = Color(0xFF4A2F9A))
            Text(
                tr("Nothing went out. That's {0} this month", yourNth(countThisMonth)) + if (countThisMonth < 5) "; 5 earns the Zero day badge." else ".",
                style = MaterialTheme.typography.bodySmall, color = Color(0xFF5B4A7A),
            )
        }
        IconButton(onClick = onClose, modifier = Modifier.testTag("no_spend_close")) { Icon(Ic.close, contentDescription = tr("Put away")) }
    }
}

private fun yourNth(n: Int) = when {
    n % 100 in 11..13 -> tr("your {0}th", n)
    n % 10 == 1 -> if (n == 1) tr("your first") else tr("your {0}st", n)
    n % 10 == 2 -> tr("your {0}nd", n)
    n % 10 == 3 -> tr("your {0}rd", n)
    else -> tr("your {0}th", n)
}

/** The Streaks page: the streak, weeks, no-spend days, and every badge (earned or how to earn it). */
@Composable
fun StreaksScreen(vm: AppViewModel) {
    val st by vm.streaks.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp).testTag("streaks_screen"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ScreenHeader(tr("Your streaks"), onBack = { vm.back() })
        val s = st
        if (s == null) {
            Text(tr("Set a monthly budget and the owl will count the days you stay within your daily share."), style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        ClaySurface(RoundedCornerShape(30.dp), Modifier.fillMaxWidth(), elevation = 12.dp) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (s.info.days > 0) "🔥" else "🌱", fontSize = 52.sp)
                    Column {
                        Text("${s.info.days} ${dayWord(s.info.days)}", style = MaterialTheme.typography.displaySmall)
                        Text(tr("in a row within your {0} daily share", Money.formatInr(s.info.share)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                WeekDots(s)
                Text(
                    if (s.info.todayWithin) tr("Keep today under {0} to make it {1}.", Money.formatInr(s.info.share), s.info.days + 1) else tr("Today's gone past the share; a new streak starts tomorrow."),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat(tr("Weeks within budget"), tr("{0} in a row", s.info.weeks), tr("best {0}", s.info.bestWeeks), Modifier.weight(1f))
            Stat(tr("Longest streak"), "${s.info.bestDays} ${dayWord(s.info.bestDays)}", null, Modifier.weight(1f))
        }
        Stat(tr("No-spend days this month"), "🌟 ${s.info.noSpendThisMonth}", tr("Days when nothing went out"), Modifier.fillMaxWidth())
        InvestingStreak(vm)
        Text(tr("Owl badges · {0} of {1}", s.badges.count { it.earned }, s.badges.size), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 6.dp))
        if (s.badges.any { it.earned }) Text(tr("Tap a badge you've earned to share it"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        s.badges.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { b -> BadgeTile(b, Modifier.weight(1f), onShare = if (b.earned) ({ vm.shareBadge(b) }) else null) }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, sub: String?, modifier: Modifier = Modifier) {
    ClaySurface(RoundedCornerShape(24.dp), modifier, elevation = 8.dp) {
        Column(Modifier.padding(14.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge)
            sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun BadgeTile(b: Badge, modifier: Modifier = Modifier, onShare: (() -> Unit)? = null) {
    val tap = if (onShare != null) Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClickLabel = tr("Share this badge"), onClick = onShare) else Modifier
    Column(modifier.then(tap).testTag("badge_${b.id}").alpha(if (b.earned) 1f else 0.5f).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(72.dp).clip(CircleShape)
                .background(if (b.earned) Brush.radialGradient(listOf(Color(0xFFFFE08A), Gold, Color(0xFFC9700A))) else Brush.radialGradient(listOf(Color(0xFFEFE3D3), Color(0xFFE0CDB6)))),
            contentAlignment = Alignment.Center,
        ) { com.owl.tracker.ui.components.Glyph(badgeEmoji(b.id), 34.dp) }
        Text(b.name, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        Text(if (b.earned) b.earnedText else b.howTo, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}


/** 1.9.48, on Home: this month's good money moves, only what happened; nothing at all when nothing did. */
@Composable
fun MoneyMovesCard(vm: AppViewModel, modifier: Modifier = Modifier) {
    val mm by vm.moneyMoves.collectAsStateWithLifecycle()
    val m = mm?.takeIf { it.any } ?: return
    val purple = androidx.compose.ui.graphics.Color(0xFF6B5BD2)
    val green = androidx.compose.ui.graphics.Color(0xFF2E7D5B)
    val amber = androidx.compose.ui.graphics.Color(0xFFB26A00)
    ClaySurface(RoundedCornerShape(30.dp), modifier.fillMaxWidth(), elevation = 12.dp) {
        Column(Modifier.clickable(onClickLabel = tr("See your streaks and badges")) { vm.go(Screen.STREAKS) }.testTag("money_moves").padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                com.owl.tracker.ui.components.ProudOwl(54.dp, lively = true)
                Column(Modifier.weight(1f)) {
                    Text(tr("Good money moves"), style = MaterialTheme.typography.titleLarge)
                    Text(tr("This month · the owl is proud"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Ic.chevR, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            @Composable
            fun Move(tag: String, icon: @Composable () -> Unit, tint: androidx.compose.ui.graphics.Color, title: String, sub: String?, pill: String? = null) {
                Row(Modifier.fillMaxWidth().testTag(tag), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    icon()
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleSmall)
                        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                    if (pill != null) Text(pill, style = MaterialTheme.typography.labelMedium, color = tint,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(tint.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 4.dp))
                }
            }
            // The share of income goes on the line under, so the title has the whole width with the biggest text
            if (m.investedPaise > 0) Move(
                "moves_invested", { com.owl.tracker.ui.components.NestEgg(40.dp) }, purple, tr("Invested {0}", Money.formatInr(m.investedPaise)),
                (listOfNotNull(if (m.incomePaise > 0) tr("{0}% of income", (m.investedPaise * 100 / m.incomePaise).toInt()) else null) +
                    m.topInvestments.map { (n, p) -> n + " " + Money.formatInr(p) }).joinToString(" · "),
            )
            if (m.investMonths > 1) Move(
                "moves_invest_streak", { com.owl.tracker.ui.components.GrowingEggs(40.dp) }, purple, tr("Investing {0} months in a row", m.investMonths),
                if (m.investMonths >= m.bestInvestMonths) tr("Your best run so far") else tr("Best: {0} months", m.bestInvestMonths),
            )
            m.goal?.let { g -> Move("moves_goal", { Box(Modifier.size(40.dp).clip(RoundedCornerShape(50)).background(green.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) { com.owl.tracker.ui.components.Glyph(g.emoji.ifBlank { "🐷" }, 18.dp) } }, green, tr("Saving for {0}", g.name), tr("{0}% of the way there", (g.fraction * 100).toInt())) }
            if (m.noSpendDays > 0) Move("moves_no_spend", { com.owl.tracker.ui.components.QuietNight(40.dp, lively = true) }, amber, trn(m.noSpendDays, "{0} no-spend day", "{0} no-spend days"), tr("Investing doesn't count as spending"))
        }
    }
}

/** 1.9.48, on Streaks: budget months in a row with an investment, and the last five months. */
@Composable
fun InvestingStreak(vm: AppViewModel) {
    val mm by vm.moneyMoves.collectAsStateWithLifecycle()
    val m = mm ?: return
    if (m.lastMonths.none { it.second }) return
    val purple = androidx.compose.ui.graphics.Color(0xFF6B5BD2)
    ClaySurface(RoundedCornerShape(24.dp), Modifier.fillMaxWidth(), elevation = 8.dp) {
        Column(Modifier.padding(16.dp).testTag("invest_streak"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Investing streak"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(tr("Best: {0} months", m.bestInvestMonths), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(trn(m.investMonths, "{0} month", "{0} months"), style = MaterialTheme.typography.headlineMedium)
            Text(tr("A month counts when anything goes into investments"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // 1.9.50: a nest for each month, golden eggs when something went into investments; this month's pop in
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                m.lastMonths.forEachIndexed { i, (p, on) ->
                    val pop = remember { androidx.compose.animation.core.Animatable(if (i == m.lastMonths.lastIndex) 0f else 1f) }
                    LaunchedEffect(Unit) { pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 300f)) }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        com.owl.tracker.ui.components.NestEgg(54.dp, eggs = pop.value, empty = !on, background = false)
                        Text(p.start.month.getDisplayName(java.time.format.TextStyle.SHORT, com.owl.tracker.i18n.I18n.locale),
                            style = if (i == m.lastMonths.lastIndex) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
                            color = if (i == m.lastMonths.lastIndex) com.owl.tracker.ui.components.OwlInk.Brown else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

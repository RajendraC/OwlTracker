package com.owl.tracker.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.owl.tracker.core.Money
import com.owl.tracker.core.PaymentNotifications
import com.owl.tracker.i18n.tr
import com.owl.tracker.sms.NoSmsGap
import com.owl.tracker.sms.PayNotifs
import com.owl.tracker.ui.AppViewModel
import com.owl.tracker.ui.components.OwlMark
import com.owl.tracker.ui.components.SwitchRow

private val GAP_TEAL = Color(0xFF1F7A6E)

/** Changes each time the screen comes back (from Android's settings, say), to look again at what was allowed. */
@Composable
fun rememberResumeTick(): Int {
    val owner = LocalLifecycleOwner.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    return tick
}

/**
 * 2.14: why the app would read payment notifications, what it reads and what it never does, before Android's own
 * Notification access screen (which says the app could read every notification).
 */
@Composable
fun PayNotifsSheet(vm: AppViewModel) {
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    val granted = remember(tick) { PayNotifs.granted(ctx) }
    var on by remember(tick) { androidx.compose.runtime.mutableStateOf(PayNotifs.isOn(ctx)) }
    Column(Modifier.testTag("paynotifs_sheet"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OwlMark(48.dp)
            Text(tr("Payments banks no longer text about"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        }
        Text(
            tr("From 1 January, many banks don't send an SMS for payments of ₹500 or less. To keep counting them, I can read the payment notifications from your UPI and bank apps."),
            style = MaterialTheme.typography.bodyMedium,
        )
        Promise(tr("I read"), tr("Payment notifications from {0} and your bank's app.", PaymentNotifications.APPS.filter { it.bankSender == null }.take(4).joinToString(", ") { it.name }))
        Promise(tr("I never read"), tr("Chats, OTPs, or any other app's notifications."))
        Promise(tr("It stays home"), tr("Each payment and the notification's words are kept on this phone, like an SMS. Nothing is sent anywhere."))
        if (granted) {
            SwitchRow(
                tr("Read payment app notifications"),
                if (PayNotifs.count(ctx) > 0) com.owl.tracker.i18n.trn(PayNotifs.count(ctx), "{0} payment read so far", "{0} payments read so far") else tr("On. New payments show up as they happen."),
                on, { v -> on = v; PayNotifs.setOn(ctx, v); com.owl.tracker.nudge.SmallPaysWorker.schedule(ctx) }, modifier = Modifier.testTag("paynotifs_switch"),
            )
            Text(tr("Only payments of ₹500 or less are added. Bigger ones come from your bank's SMS."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // 2.15: until 1 Jan banks still text about small payments: how the notifications compare with their SMS
            val app = ctx.applicationContext as? com.owl.tracker.OwlTrackerApp
            val score by androidx.compose.runtime.produceState<com.owl.tracker.core.NotificationCheck.Score?>(null, tick) { value = app?.let { runCatching { PayNotifs.check(it) }.getOrNull() } }
            score?.takeIf { it.checked > 0 }?.let { sc ->
                Text(
                    tr("Checked against SMS: {0} matched, {1} differed, {2} missed", sc.matched, sc.differed, sc.missed),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("paynotifs_check"),
                )
            }
            if (!on) SmallPaysAsk()
            TextButton(onClick = { PayNotifs.openSettings(ctx) }, modifier = Modifier.testTag("paynotifs_android")) { Text(tr("Turn off in Android settings")) }
        } else {
            Text(
                tr("Android will say I could read all your notifications. I only look at the payment apps above."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = { PayNotifs.setAsked(ctx); PayNotifs.openSettings(ctx) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("paynotifs_allow")) {
                Text(tr("Allow in Settings"))
            }
            TextButton(onClick = { PayNotifs.setAsked(ctx); vm.closeSheet() }, modifier = Modifier.fillMaxWidth().testTag("paynotifs_later")) { Text(tr("Not now")) }
        }
    }
}

/** 2.15: with reading turned off, an evening question about small payments instead, at the hour picked. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmallPaysAsk() {
    val ctx = LocalContext.current
    var ask by remember { androidx.compose.runtime.mutableStateOf(com.owl.tracker.nudge.Nudges.isOn(ctx, com.owl.tracker.nudge.Nudges.SMALL)) }
    var hour by remember { mutableIntStateOf(PayNotifs.askHour(ctx)) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SwitchRow(
            tr("Ask me each evening"),
            tr("\"Any small payments today without an SMS?\" Add them in a tap."),
            ask, { v -> ask = v; com.owl.tracker.nudge.Nudges.setOn(ctx, com.owl.tracker.nudge.Nudges.SMALL, v); com.owl.tracker.nudge.SmallPaysWorker.schedule(ctx) },
            modifier = Modifier.testTag("smallpays_switch"),
        )
        if (ask) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(20, 21, 22).forEach { h ->
                androidx.compose.material3.FilterChip(
                    selected = hour == h,
                    onClick = { hour = h; PayNotifs.setAskHour(ctx, h); com.owl.tracker.nudge.SmallPaysWorker.schedule(ctx, replace = true) },
                    label = { Text(java.time.LocalTime.of(h, 0).format(java.time.format.DateTimeFormatter.ofPattern("h a", com.owl.tracker.i18n.I18n.locale))) },
                    modifier = Modifier.testTag("smallpays_$h"),
                )
            }
        }
    }
}

@Composable
private fun Promise(head: String, body: String) {
    Column {
        Text(head, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 2.14, Home: before 1 Jan and after, until answered: "Let me read your payment apps' notifications". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PayNotifsAskNote(vm: AppViewModel, done: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    NoteCard("note_paynotifs", tr("Small UPI payments, from 1 Jan"), tr("₹500 and less"),
        tr("Banks stop texting about these. Let me read your payment apps' notifications, so I can still count them."), GAP_TEAL, modifier) {
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = { vm.openSheet(com.owl.tracker.ui.Sheet.PayNotifs) }, modifier = Modifier.testTag("note_paynotifs_show")) { Text(tr("Show me"), maxLines = 1) }
            OutlinedButton(onClick = { PayNotifs.setAsked(ctx); done() }, modifier = Modifier.testTag("note_paynotifs_later")) { Text(tr("Not now"), maxLines = 1) }
        }
    }
}

/** 2.14, Home: "₹1,240 went without a message": the balance fell more than the payments seen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NoSmsGapNote(vm: AppViewModel, g: NoSmsGap.Gap, done: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    NoteCard("note_gap", tr("Went without a message"), Money.formatInr(g.paise),
        tr("{0}, this month. Your balance fell more than the payments I saw: likely small UPI payments your bank no longer texts about.", g.account), GAP_TEAL, modifier) {
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = { vm.addNoSmsGap(g.paise, done) }, modifier = Modifier.testTag("note_gap_add")) { Text(tr("Add as one payment"), maxLines = 1) }
            OutlinedButton(onClick = { NoSmsGap.notNow(ctx, g); done() }, modifier = Modifier.testTag("note_gap_later")) { Text(tr("Not now"), maxLines = 1) }
        }
        if (!PayNotifs.granted(ctx)) {
            TextButton(onClick = { vm.openSheet(com.owl.tracker.ui.Sheet.PayNotifs) }, modifier = Modifier.testTag("note_gap_notifs")) { Text(tr("Catch them as they happen ›")) }
        }
    }
}

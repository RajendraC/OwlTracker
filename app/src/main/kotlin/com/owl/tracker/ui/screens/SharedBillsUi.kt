package com.owl.tracker.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.owl.tracker.core.Money
import com.owl.tracker.data.Txn
import com.owl.tracker.i18n.tr
import com.owl.tracker.nudge.SharedBills
import com.owl.tracker.ui.AppViewModel

private val SHARE_AMBER = Color(0xFFB26A00)
private val SHARE_GREEN = Color(0xFF28965A)

/**
 * 2.11: a bill shared with friends. How many people (you too), and who if you like: your share stays in the bill's
 * category and counts; the friends' shares go to To get back, which never counts.
 */
@Composable
fun SharedBillSheet(vm: AppViewModel, txId: Long) {
    val txFlow = remember(txId) { vm.txnFlow(txId) }
    val t by txFlow.collectAsStateWithLifecycle(initialValue = null)
    val tx = t ?: return
    var people by rememberSaveable(txId) { mutableIntStateOf(3) }
    val names = remember(txId) { mutableStateListOf<String>() }
    while (names.size < people - 1) names.add("")
    val (mine, friends) = SharedBills.shares(tx.amountPaise, people)
    Column(Modifier.testTag("shared_sheet"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(tr("Shared with friends?"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(tx.merchantName, style = MaterialTheme.typography.titleLarge)
        Text("−" + Money.formatInr(tx.amountPaise), style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold))
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Shared between"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                FilledTonalIconButton(onClick = { if (people > 2) people-- }, modifier = Modifier.testTag("shared_less")) { Text("−", style = MaterialTheme.typography.titleLarge) }
                Text("$people", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 12.dp).testTag("shared_people"))
                FilledTonalIconButton(onClick = { if (people < 20) people++ }, modifier = Modifier.testTag("shared_more")) { Text("+", style = MaterialTheme.typography.titleLarge) }
            }
        }
        ShareLine(tr("Your share"), tr("{0} · counted", vm.categoryName(tx.categoryId)), Money.formatInr(mine), SHARE_GREEN, "shared_mine")
        ShareLine(tr("To get back"), tr("{0} friends · not counted", people - 1), Money.formatInr(friends.sum()), SHARE_AMBER, "shared_back")
        Text(tr("Who? (optional)"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (i in 0 until people - 1) {
            OutlinedTextField(
                value = names.getOrElse(i) { "" }, onValueChange = { v -> if (i < names.size) names[i] = v.take(30) },
                label = { Text(tr("Friend {0} · {1}", i + 1, Money.formatInr(friends[i]))) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("shared_name_$i"),
            )
        }
        Button(onClick = { vm.splitShared(txId, people, names.take(people - 1)) { vm.closeSheet() } }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("shared_done")) {
            Text(tr("Split {0} ways", people))
        }
        TextButton(onClick = { vm.sharedJustMe(txId) { vm.closeSheet() } }, modifier = Modifier.fillMaxWidth().testTag("shared_just_me")) { Text(tr("Just me")) }
    }
}

@Composable
private fun ShareLine(label: String, sub: String, amount: String, color: Color, tag: String) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth().testTag(tag)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(4.dp), color = color, modifier = Modifier.size(6.dp, 40.dp)) {}
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(label, style = MaterialTheme.typography.titleSmall)
                Text(sub, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = color)
            }
            Text(amount, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
        }
    }
}

/** 2.11, Home: a bigger bill the app picked up itself (no notification then): shared? */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SharedAskNote(vm: AppViewModel, t: Txn, done: () -> Unit, modifier: Modifier = Modifier) {
    NoteCard("note_shared", tr("Shared with friends?"), "${t.merchantName} · ${Money.formatInr(t.amountPaise)}",
        tr("Only your share counts. The rest waits in To get back till friends pay you."), SHARE_AMBER, modifier) {
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (n in 2..3) Button(onClick = { vm.splitShared(t.id, n, emptyList(), done) }, modifier = Modifier.testTag("note_shared_$n")) { Text(tr("Split {0}", n), maxLines = 1) }
            OutlinedButton(onClick = { vm.openSheet(com.owl.tracker.ui.Sheet.SharedBill(t.id)) }, modifier = Modifier.testTag("note_shared_more")) { Text(tr("More…"), maxLines = 1) }
        }
        Text(tr("Just me"), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { vm.sharedJustMe(t.id, done) }.padding(vertical = 6.dp).testTag("note_shared_just_me"))
    }
}

/**
 * 2.11, Home: what friends owe you, bill by bill, till it's all back. Tap a friend to mark their share paid back (or
 * not); money in that looks like a share is offered first.
 */
@Composable
fun OwedNote(vm: AppViewModel, owed: List<SharedBills.Bill>, paybacks: List<SharedBills.Match>, done: () -> Unit, modifier: Modifier = Modifier) {
    val total = owed.sumOf { it.owed }
    val sub = if (owed.size == 1) {
        val b = owed[0]
        val paid = b.shares.count { it.paid }
        if (paid == 0) tr("{0} · {1} shares to get back", b.merchant, b.shares.size) else tr("{0} · {1} of {2} paid back", b.merchant, paid, b.shares.size)
    } else tr("From {0} shared bills", owed.size)
    NoteCard("note_owed", tr("Friends owe you"), Money.formatInr(total), sub, SHARE_AMBER, modifier) {
        paybacks.firstOrNull()?.let { m ->
            Surface(shape = RoundedCornerShape(16.dp), color = Color(0x1A28965A), modifier = Modifier.fillMaxWidth().testTag("note_payback")) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("{0} from {1}: for {2}?", Money.formatInr(m.credit.amountPaise), m.credit.merchantName.ifBlank { tr("a friend") }, m.bill.merchant), style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.sharePaid(m.bill.txId, m.index, true, m.credit.id, m.credit.merchantName, done) }, modifier = Modifier.testTag("note_payback_yes")) { Text(tr("Yes, paid back")) }
                        OutlinedButton(onClick = { vm.notPayback(m.credit.id, done) }, modifier = Modifier.testTag("note_payback_no")) { Text(tr("No")) }
                    }
                }
            }
        }
        owed.take(3).forEach { b ->
            if (owed.size > 1) Text(b.merchant, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            b.shares.forEachIndexed { i, s ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { vm.sharePaid(b.txId, i, !s.paid, done = done) }
                        .padding(vertical = 6.dp).testTag("note_owed_${b.txId}_$i"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(shape = CircleShape, color = if (s.paid) SHARE_GREEN else Color.Transparent, border = androidx.compose.foundation.BorderStroke(2.dp, SHARE_GREEN), modifier = Modifier.size(18.dp)) {}
                    Text(s.name ?: tr("Friend {0}", i + 1), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(start = 10.dp))
                    Text(Money.formatInr(s.paise), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                    Text(if (s.paid) tr("Paid back") else tr("Tap when paid"), style = MaterialTheme.typography.labelMedium, color = if (s.paid) SHARE_GREEN else SHARE_AMBER,
                        modifier = Modifier.padding(start = 10.dp))
                }
            }
        }
        Text(tr("See the bill ›"), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold), color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { vm.openSheet(com.owl.tracker.ui.Sheet.TxnDetail(owed.first().txId)) }.padding(vertical = 6.dp).testTag("note_owed_bill"))
    }
}

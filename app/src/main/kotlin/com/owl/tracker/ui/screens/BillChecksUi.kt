package com.owl.tracker.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.owl.tracker.core.Money
import com.owl.tracker.i18n.tr
import com.owl.tracker.nudge.BillChecks
import com.owl.tracker.ui.AppViewModel

private val BILL_AMBER = Color(0xFFB26A00)

/** 2.12, Home: "₹1,489 paid on 5 Dec. Was it your Icici Prudential Life bill?" for one the app picked up itself. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BillAskNote(vm: AppViewModel, a: BillChecks.Ask, done: () -> Unit, modifier: Modifier = Modifier) {
    val on = java.time.Instant.ofEpochMilli(a.txn.occurredAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    NoteCard("note_bill_ask", tr("Was it your {0} bill?", a.bill.name), tr("{0} paid on {1}", Money.formatInr(a.txn.amountPaise), BillChecks.dayWords(on)),
        tr("Paid to {0}. Yes, and I'll know it next time.", a.txn.merchantName), BILL_AMBER, modifier) {
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = { vm.confirmBill(a.bill.id, a.txn.id, done) }, modifier = Modifier.testTag("note_bill_yes")) { Text(tr("Yes, it's the bill"), maxLines = 1) }
            OutlinedButton(onClick = { vm.notThisBill(a.txn.id, done) }, modifier = Modifier.testTag("note_bill_no")) { Text(tr("No"), maxLines = 1) }
        }
    }
}

/** 2.12, Home: "Icici Prudential Life ₹1,489 was due on 5 Dec. I didn't see it paid." */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MissedBillNote(vm: AppViewModel, m: BillChecks.Missed, done: () -> Unit, modifier: Modifier = Modifier) {
    NoteCard("note_bill_missed", tr("Was due on {0}", BillChecks.dayWords(m.due)), "${m.bill.name} · ${Money.formatInr(m.bill.paise)}",
        tr("I didn't see it paid."), BILL_AMBER, modifier) {
        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = { vm.billPaidElsewhere(m.key, done) }, modifier = Modifier.testTag("note_bill_elsewhere")) { Text(tr("Paid another way"), maxLines = 1) }
            OutlinedButton(onClick = { vm.billNotYet(m.key, done) }, modifier = Modifier.testTag("note_bill_not_yet")) { Text(tr("Not yet"), maxLines = 1) }
        }
    }
}

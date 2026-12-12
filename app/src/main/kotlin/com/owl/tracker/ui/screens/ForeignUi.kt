package com.owl.tracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.owl.tracker.core.Foreign
import com.owl.tracker.core.Fx
import com.owl.tracker.core.Money
import com.owl.tracker.data.Txn
import com.owl.tracker.i18n.tr
import com.owl.tracker.ui.AppViewModel
import com.owl.tracker.ui.Sheet
import com.owl.tracker.ui.components.Divider
import com.owl.tracker.ui.components.Gap
import com.owl.tracker.ui.components.InfoNote
import com.owl.tracker.ui.components.OwlMark
import com.owl.tracker.ui.components.Panel
import com.owl.tracker.ui.theme.LocalStatusColors

/** "$20.00 · ≈ ₹1,850": a payment in another currency, as lists show it. The ≈ goes once the ₹ amount is confirmed. */
fun foreignLine(t: Txn): String? {
    val fx = t.fx ?: return null
    return fx.label + " · " + (if (fx.confirmed) "" else "≈ ") + Money.formatInr(t.amountPaise)
}

/** The rate a payment's ₹ amount works out to (its fee left out). */
private fun rateOf(t: Txn, fx: Foreign): Long = Fx.rateOf(t.amountPaise - fx.feePaise, fx.cents)

private fun paiseFromText(text: String): Long? {
    val t = text.trim().replace(",", "").removePrefix("₹").trim()
    if (!Regex("""\d{1,9}(\.\d{0,2})?""").matches(t)) return null
    val parts = t.split('.')
    val p = parts[0].toLong() * 100 + (parts.getOrNull(1)?.padEnd(2, '0')?.take(2)?.toLongOrNull() ?: 0)
    return p.takeIf { it > 0 }
}

/**
 * 2.18, on a payment in another currency: what it was in that currency, and (until confirmed) the owl's question:
 * type the ₹ amount the bank charged, type the rate it used, or say the estimate looks right. A typed rate that differs
 * from the one in use can become the default for that currency in one tap.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ForeignCard(vm: AppViewModel, t: Txn) {
    val fx = t.fx ?: return
    val settings by vm.settings.collectAsStateWithLifecycle()
    val inUse = settings?.rates?.get(fx.code) ?: Fx.DEFAULT_RATES[fx.code] ?: return
    val sc = LocalStatusColors.current
    // "" = the choices; "inr" / "rate" = typing one; "save" = asking to keep a typed rate
    var mode by rememberSaveable(t.id) { mutableStateOf(if (fx.confirmed) "done" else "") }
    var text by rememberSaveable(t.id) { mutableStateOf("") }
    var typedRate by rememberSaveable(t.id) { mutableStateOf(0L) }
    val rate = rateOf(t, fx)

    if (mode == "done") {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClickLabel = tr("Change")) { mode = ""; text = "" }.padding(14.dp).testTag("fx_done"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(tr("Paid in {0}", fx.code), style = MaterialTheme.typography.titleSmall)
                Text(
                    tr("{0} at ₹{1}", fx.label, Fx.rateText(rate)) +
                        if (fx.feePaise > 0) tr(" · {0} bank fee added", Money.formatInr(fx.feePaise, showPaise = fx.feePaise % 100 != 0L)) else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(tr("Change"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
        return
    }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(sc.warnBg).padding(14.dp).testTag("fx_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OwlMark(size = 34.dp)
            Column(Modifier.weight(1f)) {
                Text(tr("Paid in {0}", fx.code), style = MaterialTheme.typography.titleSmall, color = sc.warnFg)
                Text(
                    // Asking to keep a typed rate: the payment is already worked out, so say what it came to
                    if (mode == "save") tr("{0} at ₹{1}", fx.label, Fx.rateText(rate)) + " = " + Money.formatInr(t.amountPaise - fx.feePaise)
                    else tr("{0} at ₹{1} is about {2}. What did your bank charge?", fx.label, Fx.rateText(rate), Money.formatInr(t.amountPaise - fx.feePaise)),
                    style = MaterialTheme.typography.bodySmall, color = sc.warnFg, modifier = Modifier.testTag("fx_question"),
                )
            }
        }
        when (mode) {
            "inr", "rate" -> {
                val inr = mode == "inr"
                val paise = if (inr) paiseFromText(text) else Fx.parseRate(text)?.let { Fx.toPaise(fx.cents, it) }
                OutlinedTextField(
                    value = text, onValueChange = { v -> text = v.filter { it.isDigit() || it == '.' || it == ',' }.take(12) },
                    label = { Text(if (inr) tr("₹ amount on your bank statement") else tr("₹ for 1 {0}", fx.code)) },
                    prefix = { Text("₹") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    supportingText = {
                        Text(when {
                            paise == null -> if (inr) tr("For example {0}", Money.formatInr(t.amountPaise - fx.feePaise)) else tr("For example {0}", Fx.rateText(inUse))
                            inr -> tr("That's ₹{0} for 1 {1}", Fx.rateText(Fx.rateOf(paise, fx.cents)), fx.code)
                            else -> tr("{0} comes to {1}", fx.label, Money.formatInr(paise, showPaise = paise % 100 != 0L))
                        })
                    },
                    modifier = Modifier.fillMaxWidth().testTag(if (inr) "fx_inr_field" else "fx_rate_field"),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = paise != null,
                        onClick = {
                            val p = paise ?: return@Button
                            if (inr) {
                                vm.setForeignInr(t.id, p)
                                mode = "done"
                            } else {
                                val r = Fx.parseRate(text) ?: return@Button
                                vm.setForeignRate(t.id, r)
                                typedRate = r
                                mode = if (r != inUse) "save" else "done"
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = sc.warnFg, contentColor = sc.warnBg),
                        modifier = Modifier.testTag("fx_save"),
                    ) { Text(tr("Save")) }
                    TextButton(onClick = { mode = ""; text = "" }) { Text(tr("Back"), color = sc.warnFg) }
                }
            }
            "save" -> {
                Text(tr("Use ₹{0} for future {1} payments?", Fx.rateText(typedRate), fx.code), style = MaterialTheme.typography.bodyMedium, color = sc.warnFg)
                // Wraps when the words are long (Tamil): never a squeezed button
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.setDefaultRate(fx.code, typedRate); mode = "done" },
                        colors = ButtonDefaults.buttonColors(containerColor = sc.warnFg, contentColor = sc.warnBg),
                        modifier = Modifier.testTag("fx_keep_rate"),
                    ) { Text(tr("Yes, use it")) }
                    OutlinedButton(onClick = { mode = "done" }, modifier = Modifier.testTag("fx_just_this")) { Text(tr("Just this once"), color = sc.warnFg) }
                }
            }
            else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { mode = "inr"; text = "" },
                    colors = ButtonDefaults.buttonColors(containerColor = sc.warnFg, contentColor = sc.warnBg),
                    modifier = Modifier.testTag("fx_enter_inr"),
                ) { Text(tr("Enter ₹ amount")) }
                OutlinedButton(onClick = { mode = "rate"; text = "" }, modifier = Modifier.testTag("fx_enter_rate")) { Text(tr("Enter rate"), color = sc.warnFg) }
                OutlinedButton(onClick = { vm.confirmForeign(t.id); mode = "done" }, modifier = Modifier.testTag("fx_looks_right")) { Text(tr("Looks right"), color = sc.warnFg) }
            }
        }
    }
}

/**
 * 2.18, Settings → Currency rates: the rate each currency is converted at. Built in (no internet), or the user's own,
 * which no update changes. A new rate is used for payments from then on, and for estimates not yet confirmed.
 */
@Composable
fun FxRatesSheet(vm: AppViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val mine = settings?.fxRates ?: emptyMap()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(tr("Currency rates"), style = MaterialTheme.typography.titleLarge)
        Text(
            tr("Payments in another currency are added at these rates until you check them. Built-in rates come with each update; yours stay until you change them."),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Panel(padding = 12.dp) {
        Fx.CODES.forEachIndexed { i, code ->
            if (i > 0) Divider()
            val built = Fx.DEFAULT_RATES.getValue(code)
            val own = mine[code]
            var editing by rememberSaveable(code) { mutableStateOf(false) }
            var text by rememberSaveable(code) { mutableStateOf("") }
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("fx_rate_$code")) {
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = tr("Change")) { editing = !editing; text = Fx.rateText(own ?: built) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(code, style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(56.dp))
                    Column(Modifier.weight(1f)) {
                        Text(tr("₹{0} for 1 {1}", Fx.rateText(own ?: built), code), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (own != null) tr("Yours · built-in ₹{0}", Fx.rateText(built)) else tr("Built-in"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(tr("Change"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                }
                if (editing) {
                    val r = Fx.parseRate(text)
                    OutlinedTextField(
                        value = text, onValueChange = { v -> text = v.filter { it.isDigit() || it == '.' }.take(10) },
                        label = { Text(tr("₹ for 1 {0}", code)) }, prefix = { Text("₹") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth().testTag("fx_rate_field_$code"),
                    )
                    Gap(6.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = r != null, onClick = { vm.setDefaultRate(code, r); editing = false }, modifier = Modifier.testTag("fx_rate_save_$code")) { Text(tr("Save")) }
                        if (own != null) OutlinedButton(onClick = { vm.setDefaultRate(code, null); editing = false }) { Text(tr("Use built-in")) }
                    }
                }
            }
        }
    }
    InfoNote(tr("Already checked payments keep the ₹ amount you gave them."))
}

/** Settings row: the dollar's rate, and the way to all of them. */
@Composable
fun FxRatesRow(vm: AppViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val usd = settings?.rates?.get("USD") ?: Fx.DEFAULT_RATES.getValue("USD")
    com.owl.tracker.ui.components.NavRow(
        com.owl.tracker.ui.theme.Ic.bank, tr("Currency rates"),
        tr("1 USD = ₹{0} · for payments in other currencies", Fx.rateText(usd)),
        modifier = Modifier.testTag("settings_fx"),
    ) { vm.openSheet(Sheet.FxRates) }
}

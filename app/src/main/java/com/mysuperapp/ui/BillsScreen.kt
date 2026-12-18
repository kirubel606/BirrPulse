package com.mysuperapp.ui

import android.Manifest
import android.app.DatePickerDialog
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mysuperapp.data.Bill
import com.mysuperapp.data.BillReminders
import com.mysuperapp.data.BillRepeat
import com.mysuperapp.ledger.EntryStatus
import com.mysuperapp.parser.Kind
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val billDate = DateTimeFormatter.ofPattern("d MMM yyyy")
private val reminderChoices = listOf(null, 0, 1, 3)

@Composable
internal fun BillsScreen(s: UiState, vm: AppViewModel) {
    val ctx = LocalContext.current
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    var presetName by rememberSaveable { mutableStateOf<String?>(null) }
    var delete by rememberSaveable { mutableStateOf<Long?>(null) }
    var notifications by rememberSaveable { mutableStateOf(BillReminders.enabled(ctx)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notifications = BillReminders.enabled(ctx)
        vm.scheduleBills()
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        notifications = BillReminders.enabled(ctx)
        vm.scheduleBills()
    }
    val today = LocalDate.now()
    val suggestions = remember(s.ledgers, s.tracked, s.bills, today) {
        val zone = ZoneId.systemDefault()
        s.entriesFor(s.tracked).filter { it.status == EntryStatus.VERIFIED && it.sms?.kind == Kind.TB_BILL }
            .groupBy { it.sms?.counterparty?.let(::cleanName) }
            .mapNotNull { (name, entries) ->
                if (name.isNullOrBlank() || s.bills.any { it.name.equals(name, ignoreCase = true) }) return@mapNotNull null
                val recent = entries.sortedByDescending { it.time }.take(3)
                val dates = recent.map { Instant.ofEpochMilli(it.time).atZone(zone).toLocalDate() }
                val last = dates.first()
                if (dates.size < 3 || last < today.minusDays(45) ||
                    dates.map(YearMonth::from) != (0L..2L).map { YearMonth.from(last).minusMonths(it) } ||
                    dates.maxOf { it.dayOfMonth } - dates.minOf { it.dayOfMonth } > 7) return@mapNotNull null
                val next = last.plusMonths(1).let { if (it < today) it.plusMonths(1) else it }
                Bill(name = name, amount = recent.first().sms?.amount, due = next,
                    repeat = BillRepeat.MONTHLY, reminderDays = 1, billingDay = last.dayOfMonth)
            }.sortedBy { it.due }.take(4)
    }

    LazyColumn(contentPadding = ContentPad, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { PrimaryButton("Add a bill", { presetName = null; editing = 0 }, Modifier.fillMaxWidth()) }
        if (s.bills.any { !it.paid && it.reminderDays != null } && !notifications) item {
            BpCard {
                Text("Notifications are off. Your due dates are still visible here.", color = Brand.slate700)
                TextButton(onClick = { settings.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }) { Text("Notification settings") }
            }
        }
        if (s.bills.isEmpty()) item {
            BpCard { Text("Add a bill to track its due date and get a reminder.", color = Brand.slate600) }
        }
        items(s.bills, key = { it.id }) { bill ->
            BpCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(bill.name, Modifier.weight(1f), fontWeight = FontWeight.Bold, color = Brand.slate900)
                    bill.amount?.let { Text(Fmt.etb(it, s.hideBalances), color = Brand.slate800) }
                }
                val status = when {
                    bill.paid -> "Paid"
                    bill.due < today -> "Overdue"
                    bill.due == today -> "Due today"
                    else -> "Due"
                }
                Text("$status · ${bill.due.format(billDate)} · ${bill.repeat.label}", fontSize = 13.sp, color = Brand.slate600)
                bill.reminderDays?.takeIf { !bill.paid }?.let {
                    Text(if (it == 0) "Reminder on due date" else "Reminder $it day(s) before", fontSize = 12.sp, color = Brand.slate500)
                }
                Row {
                    if (!bill.paid) TextButton(onClick = { vm.payBill(bill) }) { Text("Mark paid") }
                    TextButton(onClick = { presetName = null; editing = bill.id }) { Text("Edit") }
                    TextButton(onClick = { delete = bill.id }) { Text("Delete") }
                }
            }
        }
        if (suggestions.isNotEmpty()) item { SectionTitle("Suggested monthly bills", "Based on verified telebirr payments") }
        items(suggestions, key = { it.name }) { suggestion ->
            BpCard {
                Text(suggestion.name, fontWeight = FontWeight.Bold, color = Brand.slate900)
                Text("Estimated next date · ${suggestion.due.format(billDate)}", color = Brand.slate600)
                TextButton(onClick = { presetName = suggestion.name; editing = 0 }) { Text("Review and add") }
            }
        }
    }
    editing?.let { id ->
        val bill = if (id == 0L) suggestions.firstOrNull { it.name == presetName } else s.bills.firstOrNull { it.id == id }
        key(id, presetName) {
            BillEditor(bill, { editing = null }) { saved ->
                vm.saveBill(saved)
                editing = null
                if (saved.reminderDays != null && !notifications && Build.VERSION.SDK_INT >= 33) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }
    s.bills.firstOrNull { it.id == delete }?.let { bill ->
        AlertDialog(
            onDismissRequest = { delete = null },
            title = { Text("Delete this bill?") },
            text = { Text(bill.name) },
            confirmButton = { TextButton(onClick = { vm.deleteBill(bill); delete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { delete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun BillEditor(bill: Bill?, onDismiss: () -> Unit, onSave: (Bill) -> Unit) {
    val ctx = LocalContext.current
    var title by rememberSaveable { mutableStateOf(bill?.name.orEmpty()) }
    var amount by rememberSaveable { mutableStateOf(bill?.amount?.toPlainString().orEmpty()) }
    var dueDay by rememberSaveable { mutableStateOf((bill?.due ?: LocalDate.now()).toEpochDay()) }
    val date = LocalDate.ofEpochDay(dueDay)
    var repeat by rememberSaveable { mutableStateOf(bill?.repeat ?: BillRepeat.ONCE) }
    var reminder by rememberSaveable { mutableStateOf(if (bill == null) 1 else bill.reminderDays) }
    val money = amount.trim().takeIf { it.matches(Regex("[0-9]{1,12}(?:[.,][0-9]{1,2})?")) }
        ?.replace(',', '.')?.toBigDecimalOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (bill == null || bill.id == 0L) "Add a bill" else "Edit bill") },
        text = {
            Column(Modifier.imePadding().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it.take(80) }, label = { Text("Bill name") }, singleLine = true)
                OutlinedTextField(amount, { amount = it.take(16) }, label = { Text("Amount in ETB (optional)") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedButton(onClick = {
                    DatePickerDialog(ctx, { _, y, m, d -> dueDay = LocalDate.of(y, m + 1, d).toEpochDay() },
                        date.year, date.monthValue - 1, date.dayOfMonth).show()
                }) { Text("Due ${date.format(billDate)}") }
                Text("Repeat")
                Segmented(BillRepeat.entries.map { it.label }, repeat.ordinal, { repeat = BillRepeat.entries[it] }, Modifier.fillMaxWidth())
                Text("Remind me")
                Segmented(listOf("Off", "Due day", "1 day", "3 days"), reminderChoices.indexOf(reminder),
                    { reminder = reminderChoices[it] }, Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank() && (amount.isBlank() || money != null), onClick = {
                val changed = bill?.due != date || bill.reminderDays != reminder
                onSave(Bill(bill?.id ?: 0, title.trim(), money, date, repeat, reminder,
                    billingDay = if (bill?.due == date && bill.repeat == repeat) bill.billingDay else date.dayOfMonth,
                    paid = bill?.paid == true && bill.due == date && repeat == BillRepeat.ONCE,
                    notified = !changed && bill?.notified == true))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@file:OptIn(ExperimentalMaterial3Api::class)

package com.mysuperapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mysuperapp.data.Goal
import com.mysuperapp.ledger.Totals
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val deadlineFmt = DateTimeFormatter.ofPattern("d MMM yyyy")

@Composable
fun GoalsTab(s: UiState, vm: AppViewModel, onAsk: (String) -> Unit) {
    var editing by remember { mutableStateOf<Goal?>(null) }
    var adding by remember { mutableStateOf(false) }
    val hide = s.hideBalances
    val open = s.goals.filter { !it.done }
    val done = s.goals.filter { it.done }
    val balance = remember(s.ledgers, s.tracked) {
        s.tracked.mapNotNull { s.ledgers[it]?.latestBalance }.fold(BigDecimal.ZERO, BigDecimal::add)
    }
    val pace = remember(s.ledgers, s.tracked) { monthlyPace(s) }
    val openTotal = open.fold(BigDecimal.ZERO) { a, g -> a + g.amount }

    LazyColumn(contentPadding = ContentPad, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.fillMaxWidth().clip(CardShape).background(Brand.hero).padding(20.dp)) {
                Overline("Financial goals", Brand.emerald300)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("ETB ", color = Brand.emerald200, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 3.dp))
                    Text(Fmt.plain(openTotal, hide), color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                }
                Text("${open.size} open · ${done.size} achieved", color = Brand.emerald200, fontSize = 12.sp)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GoalStat("Balance now", Fmt.compact(balance, hide), Modifier.weight(1f))
                    GoalStat("Avg saved / month", (if (pace.signum() < 0) "−" else "") + Fmt.compact(pace.abs(), hide), Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    HeroAction("+ Add goal", Modifier.weight(1f)) { adding = true }
                    if (open.isNotEmpty()) HeroAction("✦ Ask adviser for a plan", Modifier.weight(1.4f)) {
                        onAsk("Look at my open goals and my cash flow, and make me a realistic month-by-month saving plan to reach them.")
                    }
                }
            }
        }
        if (s.goals.isEmpty()) {
            item {
                BpCard {
                    Text("No goals yet", fontWeight = FontWeight.Bold, color = Brand.slate900)
                    Text("Add things you're saving for — a phone, school fees, rent, a trip. Tick them off when you buy " +
                        "or pay for them. The adviser can see your goals and help you plan.", color = Brand.slate500, fontSize = 13.sp)
                }
            }
        }
        if (open.isNotEmpty()) item { SectionTitle("In progress", "Tap the circle when it's bought or paid") }
        items(open, key = { "g${it.id}" }) { g ->
            GoalCard(g, balance, pace, hide, onToggle = { vm.toggleGoalDone(g) }, onEdit = { editing = g })
        }
        if (done.isNotEmpty()) item { SectionTitle("Achieved 🎉", "${done.size} goal(s) crossed off") }
        items(done, key = { "d${it.id}" }) { g ->
            GoalCard(g, balance, pace, hide, onToggle = { vm.toggleGoalDone(g) }, onEdit = { editing = g })
        }
    }

    if (adding || editing != null) {
        GoalDialog(
            initial = editing,
            onDismiss = { adding = false; editing = null },
            onSave = { vm.saveGoal(it); adding = false; editing = null },
            onDelete = editing?.let { g -> { vm.deleteGoal(g.id); editing = null } },
        )
    }
}

/** Average monthly net (in − out) over the last 3 full months, across tracked accounts. */
private fun monthlyPace(s: UiState): BigDecimal {
    val zone = ZoneId.systemDefault()
    val now = YearMonth.now()
    val start = now.minusMonths(3).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val end = now.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val entries = s.tracked.mapNotNull { s.ledgers[it] }.flatMap { it.entries }
    val internal = com.mysuperapp.ledger.Ledger.internalIds(entries, s.tracked, s.separateTransfers, s.trackedTransferPairs)
    val t = Totals.of(entries.filter { it.time in start until end }, internal)
    return t.net.divide(BigDecimal(3), 2, RoundingMode.HALF_UP)
}

@Composable
private fun GoalStat(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.10f)).padding(12.dp)) {
        Text(label, color = Brand.emerald100, fontSize = 11.sp)
        Text(value, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
    }
}

@Composable
private fun HeroAction(text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).background(Color.White).clickable(onClick = onClick).padding(vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Brand.emerald800, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1) }
}

@Composable
private fun GoalCard(g: Goal, balance: BigDecimal, pace: BigDecimal, hide: Boolean, onToggle: () -> Unit, onEdit: () -> Unit) {
    BpCard(Modifier.clickable(onClick = onEdit), padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(30.dp).clip(CircleShape)
                    .background(if (g.done) Brand.emerald600 else Color.White)
                    .border(2.dp, if (g.done) Brand.emerald600 else Brand.slate300, CircleShape)
                    .clickable(onClick = onToggle),
                contentAlignment = Alignment.Center,
            ) { if (g.done) Icon(Icons.Filled.Check, "Done", tint = Color.White, modifier = Modifier.size(18.dp)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    g.title, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                    color = if (g.done) Brand.slate400 else Brand.slate900,
                    textDecoration = if (g.done) TextDecoration.LineThrough else null,
                )
                val sub = when {
                    g.done -> "Paid ${Fmt.date(g.doneAt!!)}"
                    g.deadline != null -> "By ${g.deadline.format(deadlineFmt)}"
                    else -> "No deadline"
                }
                Text(sub + (if (g.note.isNotBlank()) " · ${g.note}" else ""), color = Brand.slate500, fontSize = 12.sp, maxLines = 1)
            }
            Text(Fmt.etb(g.amount, hide), fontWeight = FontWeight.ExtraBold, fontSize = 14.sp,
                color = if (g.done) Brand.slate400 else Brand.slate900,
                textDecoration = if (g.done) TextDecoration.LineThrough else null)
        }
        if (!g.done) {
            Spacer(Modifier.height(10.dp))
            // How close the current balance gets you.
            val f = if (g.amount.signum() == 0) 1f else balance.divide(g.amount, MathContext.DECIMAL32).toFloat().coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Brand.slate100)) {
                Box(Modifier.fillMaxWidth(f.coerceAtLeast(0.02f)).fillMaxHeight().clip(CircleShape)
                    .background(if (f >= 1f) Brand.emerald500 else Brand.emerald300))
            }
            Spacer(Modifier.height(6.dp))
            Text(goalHint(g, balance, pace, hide), color = if (balance >= g.amount) Brand.emerald700 else Brand.slate500, fontSize = 12.sp)
        }
    }
}

private fun goalHint(g: Goal, balance: BigDecimal, pace: BigDecimal, hide: Boolean): String {
    if (balance >= g.amount) return "Your balance already covers this — you could buy it now."
    val months = g.deadline?.let { ChronoUnit.MONTHS.between(YearMonth.now(), YearMonth.from(it)) }
    val parts = mutableListOf<String>()
    if (months != null) {
        parts += if (months <= 0) "Deadline reached"
        else "Save ${Fmt.compact(g.amount.divide(BigDecimal(months), 0, RoundingMode.UP), hide)}/month for $months month(s)"
    }
    if (pace.signum() > 0) {
        val m = g.amount.divide(pace, 0, RoundingMode.UP)
        parts += "at your current pace ≈ $m month(s)"
    } else parts += "you spent more than you received recently"
    return parts.joinToString(" · ")
}

@Composable
private fun GoalDialog(initial: Goal?, onDismiss: () -> Unit, onSave: (Goal) -> Unit, onDelete: (() -> Unit)?) {
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var amount by remember { mutableStateOf(initial?.amount?.stripTrailingZeros()?.toPlainString().orEmpty()) }
    var note by remember { mutableStateOf(initial?.note.orEmpty()) }
    var deadline by remember { mutableStateOf(initial?.deadline) }
    var picking by remember { mutableStateOf(false) }
    val value = amount.replace(",", "").toBigDecimalOrNull()
    val ok = title.isNotBlank() && value != null && value.signum() > 0

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text(if (initial == null) "New goal" else "Edit goal", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("What for? (e.g. New phone)") }, singleLine = true)
                OutlinedTextField(amount, { amount = it }, label = { Text("Amount (ETB)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(deadline?.let { "By ${it.format(deadlineFmt)}" } ?: "No deadline", color = Brand.slate600,
                        modifier = Modifier.weight(1f))
                    TextButton(onClick = { picking = true }) { Text(if (deadline == null) "Set date" else "Change", color = Brand.emerald700) }
                    if (deadline != null) TextButton(onClick = { deadline = null }) { Text("Clear", color = Brand.slate500) }
                }
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Icon(Icons.Filled.Delete, null, tint = Brand.rose600, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete goal", color = Brand.rose600)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = {
                onSave(
                    (initial ?: Goal(title = "", amount = BigDecimal.ZERO)).copy(
                        title = title.trim(), amount = value!!.setScale(2, RoundingMode.HALF_UP), note = note.trim(), deadline = deadline,
                    )
                )
            }) { Text("Save", color = Brand.emerald700, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Brand.slate500) } },
    )

    if (picking) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = (deadline ?: LocalDate.now().plusMonths(3)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { deadline = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    picking = false
                }) { Text("OK", color = Brand.emerald700) }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

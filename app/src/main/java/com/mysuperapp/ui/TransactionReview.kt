package com.mysuperapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mysuperapp.ledger.Entry
import com.mysuperapp.ledger.EntryStatus
import com.mysuperapp.ledger.Ledger
import com.mysuperapp.parser.Accounts
import com.mysuperapp.parser.ParsedSms

private fun smsKey(sms: ParsedSms) = "sms-review:${sms.sms.id}"
private fun entryKey(entry: Entry) = entry.sms?.let(::smsKey) ?: "entry-review:${entry.id}"
private val reviewCategories = listOf("Bills & utilities", "Food & groceries", "Transport", "Cash / ATM",
    "Airtime & data", "Education", "Shopping", "Other")

@Composable
internal fun SmsCoverage(s: UiState) {
    val entries = remember(s.ledgers) { s.ledgers.values.flatMap { it.entries } }
    val verified = entries.count { it.status == EntryStatus.VERIFIED }
    val inferred = entries.count { it.status == EntryStatus.DERIVED }
    val unresolved = entries.count { it.status == EntryStatus.GAP || it.status == EntryStatus.UNCHECKED } +
        s.review.count { it.accountKey == null }
    Text(
        "$verified verified · $inferred balance-derived · $unresolved unresolved",
        color = Brand.slate600,
        fontSize = 13.sp,
    )
}

@Composable
internal fun TransactionReview(s: UiState, vm: AppViewModel) {
    var reviewed by rememberSaveable { mutableStateOf(false) }
    var showGuide by rememberSaveable { mutableStateOf(true) }
    var selectedSms by remember { mutableStateOf<ParsedSms?>(null) }
    var selectedEntry by remember { mutableStateOf<Entry?>(null) }
    var categorizing by remember { mutableStateOf<Entry?>(null) }
    var separating by remember { mutableStateOf<Ledger.TransferPair?>(null) }
    val entries = remember(s.ledgers, s.tracked, s.reviewDecisions) { s.entriesFor(s.tracked) }
    val entriesById = remember(entries) { entries.associateBy(Entry::id) }
    val issues = remember(entries) {
        entries.filter { it.status in setOf(EntryStatus.GAP, EntryStatus.UNCHECKED, EntryStatus.DERIVED, EntryStatus.PARTLY_EXPLAINED) }
            .sortedByDescending { it.time }.distinctBy(::entryKey)
    }
    val knownSms = remember(issues) { issues.mapNotNull { it.sms?.sms?.id }.toSet() }
    val transfers = remember(entries) { s.trackedTransferPairs.asReversed() }
    val internal = remember(entries, s.tracked, s.separateTransfers) {
        Ledger.internalIds(entries, s.tracked, s.separateTransfers, s.trackedTransferPairs)
    }
    val decisions = s.reviewDecisions
    fun visible(id: String) = (id in decisions) == reviewed
    val shownEntries = issues.filter { visible(entryKey(it)) }
    val shownSms = s.review.filter {
        it.sms.id !in knownSms && (it.accountKey == null || it.accountKey in s.tracked) && visible(smsKey(it))
    }
    val shownPairs = transfers.filter { visible(it.id) }

    LazyColumn(contentPadding = ContentPad, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            BpCard {
                SectionTitle("How to review", "Compare the SMS with what BirrPulse recorded.") {
                    TextButton(onClick = { showGuide = !showGuide }) { Text(if (showGuide) "Hide" else "Show guide") }
                }
                if (showGuide) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReviewHelp("Money out / Money in", "These labels show which account was debited or credited. Tap either entry to read its full SMS.")
                        ReviewHelp("Confirm transfer", "Choose this when both messages show the same move between accounts you own. BirrPulse keeps it out of your money-in and money-out totals.")
                        ReviewHelp("Count separately", "Choose this when the messages describe two different transactions. The debit counts as money out and the credit counts as money in.")
                        ReviewHelp("Mark reviewed", "Use this after checking an individual entry. It moves to Reviewed and its amount stays the same. Leave it in Needs review if you’re unsure.")
                    }
                }
            }
        }
        item {
            Segmented(listOf("Needs review", "Reviewed"), if (reviewed) 1 else 0, { reviewed = it == 1 }, Modifier.fillMaxWidth())
        }
        item { SmsCoverage(s) }
        if (shownEntries.isEmpty() && shownSms.isEmpty() && shownPairs.isEmpty()) item {
            BpCard { Text(if (reviewed) "No reviewed items yet." else "You’re caught up.", color = Brand.slate600) }
        }
        if (shownPairs.isNotEmpty()) item {
            SectionTitle("Possible transfers", "BirrPulse matched equal principal amounts moving in opposite directions within 30 minutes.")
        }
        items(shownPairs, key = { it.id }) { pair ->
            val separate = decisions[pair.id] == "separate"
            val (source, destination) = if (pair.wallet.change.signum() < 0) pair.wallet to pair.bank else pair.bank to pair.wallet
            BpCard {
                Text("${Accounts.label(source.accountKey)} → ${Accounts.label(destination.accountKey)}",
                    color = Brand.slate900, fontWeight = FontWeight.Bold)
                Text("${Fmt.etb(pair.wallet.sms?.amount, s.hideBalances)} · ${Fmt.shortDateTime(pair.wallet.time)}",
                    color = Brand.slate600, fontSize = 13.sp)
                Text(when {
                    separate -> "Counted separately in your totals."
                    decisions[pair.id] == "confirmed" -> "Confirmed as a transfer between your own accounts."
                    else -> "Currently grouped as a transfer. Check both messages below."
                }, color = Brand.slate600, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TransferEvidence("Money out", source, s.hideBalances) { selectedEntry = source }
                    TransferEvidence("Money in", destination, s.hideBalances) { selectedEntry = destination }
                }
                if (reviewed) {
                    TextButton(onClick = { vm.setReviewDecision(pair.id, null) }) { Text("Undo decision") }
                } else {
                    Row {
                        TextButton(onClick = { vm.setReviewDecision(pair.id, "confirmed") }) { Text("Confirm transfer") }
                        TextButton(onClick = { separating = pair }) { Text("Count separately") }
                    }
                }
            }
        }
        if (shownEntries.isNotEmpty()) item { SectionTitle("Ledger entries", "Balance gaps and entries that need a closer look") }
        items(shownEntries, key = ::entryKey) { entry ->
            val id = entryKey(entry)
            val nextSms = if (entry.status == EntryStatus.GAP) entriesById[entry.id.replaceFirst("gap:", "sms:")]?.sms else null
            ReviewCard(entryTitle(entry), "${Accounts.label(entry.accountKey)} · ${Fmt.shortDateTime(entry.time)} · " +
                "${Fmt.etb(entry.change.abs(), s.hideBalances)} ${if (entry.change.signum() < 0) "out" else "in"}",
                if (entry.status == EntryStatus.GAP) "BirrPulse inferred this movement from a balance change." else statusExplain(entry.status),
                reviewed, sms = entry.sms ?: nextSms, hide = s.hideBalances,
                previewLabel = if (nextSms != null) "Next SMS used to check the balance" else "SMS preview",
                onDetails = { if (nextSms != null) selectedSms = nextSms else selectedEntry = entry },
                detailsLabel = if (nextSms != null || entry.sms != null) "Read SMS" else "Details",
                onCategory = if (entry.change.signum() < 0) ({ categorizing = entry }) else null,
                onReview = { vm.setReviewDecision(id, if (reviewed) null else "reviewed") })
        }
        if (shownSms.isNotEmpty()) item { SectionTitle("SMS to check", "Messages with unfamiliar wording or an untrusted sender") }
        items(shownSms, key = ::smsKey) { sms ->
            ReviewCard(sms.kind.label, "${sms.bank.label} · ${Fmt.shortDateTime(sms.occurredAt)}",
                if (sms.accountKey == null) "No ledger account is assigned." else Accounts.label(sms.accountKey),
                reviewed, sms = sms, hide = s.hideBalances, onDetails = { selectedSms = sms }, detailsLabel = "Read SMS",
                onReview = { vm.setReviewDecision(smsKey(sms), if (reviewed) null else "reviewed") })
        }
    }
    separating?.let { pair ->
        val outgoing = if (pair.wallet.change.signum() < 0) pair.wallet else pair.bank
        val incoming = if (outgoing == pair.wallet) pair.bank else pair.wallet
        AlertDialog(
            onDismissRequest = { separating = null },
            title = { Text("Count these as separate transactions?") },
            text = {
                Text("${Fmt.etb(outgoing.change.abs(), s.hideBalances)} will count as money out and " +
                    "${Fmt.etb(incoming.change.abs(), s.hideBalances)} as money in when both accounts are in view. " +
                    "Use this when the messages show two different transactions.")
            },
            confirmButton = { TextButton(onClick = { vm.setReviewDecision(pair.id, "separate"); separating = null }) { Text("Count separately") } },
            dismissButton = { TextButton(onClick = { separating = null }) { Text("Cancel") } },
        )
    }
    selectedEntry?.let { entry -> EntrySheet(entry, entry.id in internal, s.hideBalances) { selectedEntry = null } }
    categorizing?.let { entry ->
        fun select(category: String?) {
            vm.setReviewDecision("category:${entry.id}", category)
            categorizing = null
        }
        AlertDialog(
            onDismissRequest = { categorizing = null },
            title = { Text("Spending category") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Currently ${categoryOf(entry)}", color = Brand.slate600)
                    TextButton(onClick = { select(null) }) { Text("Use automatic category") }
                    reviewCategories.forEach { category -> TextButton(onClick = { select(category) }) { Text(category) } }
                }
            },
            confirmButton = { TextButton(onClick = { categorizing = null }) { Text("Cancel") } },
        )
    }
    selectedSms?.let { sms ->
        AlertDialog(
            onDismissRequest = { selectedSms = null },
            title = { Text("Original SMS") },
            text = {
                SelectionContainer {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(sms.sms.body, color = Brand.slate800)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selectedSms = null }) { Text("Done") } },
        )
    }
}

@Composable
private fun ReviewCard(title: String, meta: String, explanation: String, reviewed: Boolean,
                       sms: ParsedSms?, hide: Boolean, onDetails: () -> Unit, onReview: () -> Unit,
                       detailsLabel: String = "Details", previewLabel: String = "SMS preview",
                       onCategory: (() -> Unit)? = null) {
    BpCard {
        Text(title, fontWeight = FontWeight.Bold, color = Brand.slate900)
        Text(meta, fontSize = 12.sp, color = Brand.slate500)
        Text(explanation, fontSize = 13.sp, color = Brand.slate600)
        Spacer(Modifier.height(6.dp))
        SmsPreview(sms, hide, previewLabel)
        Row {
            TextButton(onClick = onDetails) { Text(detailsLabel) }
            onCategory?.let { TextButton(onClick = it) { Text("Category") } }
            TextButton(onClick = onReview) { Text(if (reviewed) "Undo review" else "Mark reviewed") }
        }
    }
}

@Composable
private fun ReviewHelp(title: String, explanation: String) {
    Column {
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Brand.slate900)
        Text(explanation, fontSize = 13.sp, color = Brand.slate600)
    }
}

@Composable
private fun TransferEvidence(direction: String, entry: Entry, hide: Boolean, onDetails: () -> Unit) {
    Column {
        Text("$direction · ${Accounts.label(entry.accountKey)} · ${Fmt.etb(entry.change.abs(), hide)}",
            fontWeight = FontWeight.SemiBold, color = Brand.slate900, fontSize = 13.sp)
        Text(Fmt.dateTime(entry.time), color = Brand.slate500, fontSize = 12.sp)
        SmsPreview(entry.sms, hide, "SMS preview")
        TextButton(onClick = onDetails) { Text("Read ${direction.lowercase()} SMS") }
    }
}

@Composable
private fun SmsPreview(sms: ParsedSms?, hide: Boolean, label: String) {
    if (sms == null) {
        Text("No SMS was found for this movement.", color = Brand.slate600, fontSize = 12.sp)
        return
    }
    Text("$label · ${sms.sms.sender}", fontWeight = FontWeight.SemiBold, color = Brand.slate700, fontSize = 12.sp)
    Text(
        if (hide) "SMS preview hidden while Hide balances is on." else sms.sms.body,
        color = Brand.slate600, fontSize = 13.sp, maxLines = 4, overflow = TextOverflow.Ellipsis,
    )
}

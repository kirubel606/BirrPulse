@file:OptIn(ExperimentalMaterial3Api::class)

package com.mysuperapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mysuperapp.ledger.Entry
import com.mysuperapp.ledger.EntryStatus
import com.mysuperapp.ledger.Totals
import com.mysuperapp.parser.Accounts
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private const val PAGE = 60

@Composable
internal fun OverviewTab(s: UiState, vm: AppViewModel, onTool: (FinanceTool) -> Unit, requestSms: () -> Unit) {
    val exchangeRates by vm.cbeRates.collectAsStateWithLifecycle()
    val entries = remember(s.ledgers, s.scoped, s.period, s.reviewDecisions) { s.entriesIn() }
    val totals = remember(entries, s.internalIds) { Totals.of(entries, s.internalIds) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var shown by rememberSaveable(s.period, s.scope, filter, query) { mutableIntStateOf(PAGE) }
    var open by remember { mutableStateOf<Entry?>(null) }
    val filtered = remember(entries, filter, query) {
        val q = query.trim().lowercase()
        entries.filter { e ->
            when (filter) {
                1 -> e.change.signum() > 0
                2 -> e.change.signum() < 0
                else -> true
            } && (q.isEmpty() || matches(e, q))
        }
    }
    val hide = s.hideBalances

    LazyColumn(contentPadding = ContentPad, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { PeriodChips(s, vm::setPeriod) }
        item { HeroCard(s, totals) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (tool in FinanceTool.entries) {
                    PrimaryButton(tool.shortcut, { onTool(tool) }, Modifier.weight(1f))
                }
            }
        }
        if (!s.permissionGranted) item {
            BpCard {
                Text("Connect CBE and telebirr SMS to import transactions and match USSD receipts.", color = Brand.slate600)
                TextButton(onClick = requestSms) { Text("Connect SMS") }
            }
        }
        item(key = "cbe-rates") { CbeExchangeRatesCard(exchangeRates, vm::refreshCbeRates) }
        if (totals.gapCount > 0) item { GapNotice(totals, hide) }
        item {
            SectionTitle("Account wallets", "${s.scoped.size} of ${s.tracked.size} in view · tap a card to isolate")
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(end = 4.dp)) {
                items(s.trackedOrdered, key = { it }) { key -> WalletCard(s, key, vm) }
            }
        }
        // Ledger card: header, rows, footer (one visual card made of lazy items).
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(Color.White).padding(16.dp),
            ) {
                SectionTitle("Parsed SMS ledger", "${filtered.size} transactions · ${s.period.label}") {}
                Spacer(Modifier.height(12.dp))
                Segmented(listOf("All", "In", "Out"), filter, { filter = it })
                Spacer(Modifier.height(10.dp))
                SearchField(query) { query = it }
            }
        }
        if (filtered.isEmpty()) {
            item {
                Text(
                    if (query.isBlank()) "No transactions in ${s.period.label.lowercase()}." else "Nothing matches “$query”.",
                    color = Brand.slate500, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().background(Color.White).padding(16.dp),
                )
            }
        }
        val page = filtered.take(shown)
        var lastMonth: String? = null
        page.forEach { e ->
            val month = Fmt.month(e.time)
            if (month != lastMonth) {
                lastMonth = month
                item(key = "h:$month") {
                    Overline(month, Brand.slate400,
                        Modifier.fillMaxWidth().background(Brand.slate50).padding(horizontal = 16.dp, vertical = 6.dp))
                }
            }
            item(key = e.id) {
                LedgerRow(e, showAccount = s.scoped.size > 1, internal = e.id in s.internalIds, hide = hide) { open = e }
            }
        }
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp))
                    .background(Color.White).padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (filtered.size > shown) {
                    TextButton(onClick = { shown += PAGE * 2 }) {
                        Text("Show more (${filtered.size - shown} left)", color = Brand.emerald700, fontWeight = FontWeight.Bold)
                    }
                } else if (filtered.isNotEmpty()) {
                    Text("End of ledger", color = Brand.slate400, fontSize = 11.sp, modifier = Modifier.padding(8.dp))
                }
            }
        }
    }
    open?.let { EntrySheet(it, internal = it.id in s.internalIds, hide = hide) { open = null } }
}

private fun matches(e: Entry, q: String): Boolean =
    entryTitle(e).lowercase().contains(q) ||
        Accounts.label(e.accountKey).lowercase().contains(q) ||
        (e.sms?.kind?.label?.lowercase()?.contains(q) == true) ||
        (e.sms?.reference?.lowercase()?.contains(q) == true) ||
        Fmt.plain(e.change.abs()).contains(q) ||
        e.change.abs().toPlainString().contains(q)

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Brand.slate50)
            .border(1.dp, Brand.slate200, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, null, tint = Brand.slate400, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text("Search name, amount, reference…", color = Brand.slate400, fontSize = 14.sp)
            BasicTextField(value, onChange, singleLine = true, textStyle = TextStyle(fontSize = 14.sp, color = Brand.slate900),
                modifier = Modifier.fillMaxWidth())
        }
        if (value.isNotEmpty()) {
            Icon(Icons.Filled.Close, "Clear", tint = Brand.slate400,
                modifier = Modifier.size(18.dp).clip(CircleShape).clickable { onChange("") })
        }
    }
}

// ---------------------------------------------------------------- hero

@Composable
private fun HeroCard(s: UiState, t: Totals) {
    val hide = s.hideBalances
    val scopeLabel = when {
        s.scope == null -> "All accounts"
        s.scoped.size == 1 -> Accounts.label(s.scoped.first())
        else -> "${s.scoped.size} accounts"
    }
    Column(
        Modifier.fillMaxWidth().clip(CardShape).background(Brand.hero).padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(scopeLabel, Color.White.copy(alpha = 0.12f), Brand.emerald100, border = Color.White.copy(alpha = 0.15f))
            Spacer(Modifier.weight(1f))
            Text("Last SMS: ${Fmt.ago(s.lastSmsAt)}", color = Brand.emerald200, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(16.dp))
        Overline("Available parsed balance", Brand.emerald300)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("ETB ", color = Brand.emerald200, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 4.dp))
            Text(Fmt.plain(s.scopedBalance, hide), color = Color.White, fontSize = 32.sp,
                fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp)
        }
        Text("From the latest “balance is …” in each SMS", color = Brand.emerald300.copy(alpha = 0.8f), fontSize = 11.sp)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HeroTile("Money in", Fmt.plain(t.moneyIn, hide), BpIcons.ArrowDown, Brand.emerald300, Modifier.weight(1f))
            HeroTile("Money out", Fmt.plain(t.moneyOut, hide), BpIcons.ArrowUp, Brand.rose300, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Net ${Fmt.signed(t.net, hide)}", color = if (t.net.signum() >= 0) Brand.emerald200 else Brand.rose300,
                fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text("Fees ${Fmt.plain(t.fees, hide)} · ${t.count} txns", color = Brand.emerald200, fontSize = 12.sp)
        }
        if (t.movedBetweenOwn.signum() > 0) {
            Spacer(Modifier.height(4.dp))
            Text("↔ ${Fmt.plain(t.movedBetweenOwn, hide)} moved between your own accounts (not counted)",
                color = Brand.emerald300, fontSize = 11.sp)
        }
    }
}

@Composable
private fun HeroTile(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.10f))
        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(14.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text(label, color = Brand.emerald100, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(6.dp))
        Text(value, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
    }
}

@Composable
private fun GapNotice(t: Totals, hide: Boolean) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Brand.amber50)
            .border(1.dp, Brand.amber100, RoundedCornerShape(18.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(Icons.Filled.Warning, Brand.amber100, Brand.amber700, 34.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            "ETB ${Fmt.plain(t.unexplained, hide)} changed in ${t.gapCount} place(s) with no SMS (missing or deleted). " +
                "It's included so totals match your real balance — shown in amber below.",
            style = MaterialTheme.typography.bodySmall, color = Brand.amber700,
        )
    }
}

// ---------------------------------------------------------------- wallets

@Composable
private fun WalletCard(s: UiState, key: String, vm: AppViewModel) {
    val ledger = s.ledgers[key]
    val inView = key in s.scoped
    Column(
        Modifier.width(168.dp).clip(RoundedCornerShape(22.dp)).background(Brand.accountGradient(key))
            .clickable { vm.isolate(key) }.padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(Brand.shortName(key), Color.White.copy(alpha = 0.15f), Color.White)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(22.dp).clip(RoundedCornerShape(7.dp))
                    .background(if (inView) Color.White else Color.White.copy(alpha = 0.12f))
                    .border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(7.dp))
                    .clickable { vm.toggleScope(key) },
                contentAlignment = Alignment.Center,
            ) { if (inView) Icon(Icons.Filled.Check, "In view", tint = Brand.accountColors(key).first(), modifier = Modifier.size(16.dp)) }
        }
        Spacer(Modifier.height(18.dp))
        Text(Brand.mask(key), color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        Text(Fmt.etb(ledger?.latestBalance, s.hideBalances), color = Color.White, fontSize = 17.sp,
            fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        Text("Synced ${Fmt.ago(ledger?.latestBalanceAt)}", color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp)
    }
}

// ---------------------------------------------------------------- ledger rows

@Composable
fun LedgerRow(e: Entry, showAccount: Boolean, internal: Boolean, hide: Boolean, onClick: () -> Unit) {
    val inflow = e.change.signum() > 0
    val gap = e.status == EntryStatus.GAP
    val (icon, bg, fg) = when {
        internal -> Triple(BpIcons.Swap, Brand.slate100, Brand.slate600)
        gap -> Triple(Icons.Filled.Warning, Brand.amber100, Brand.amber700)
        inflow -> Triple(BpIcons.ArrowDown, Brand.emerald100, Brand.emerald700)
        else -> Triple(BpIcons.ArrowUp, Brand.rose100, Brand.rose600)
    }
    Column(Modifier.fillMaxWidth().background(if (gap) Brand.amber50 else Color.White).clickable(onClick = onClick)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon, bg, fg)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(entryTitle(e), color = Brand.slate900, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showAccount) {
                        Text(Brand.shortName(e.accountKey), color = Brand.accountAccent(e.accountKey), fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                .background(Brand.accountAccent(e.accountKey).copy(alpha = 0.10f))
                                .padding(horizontal = 6.dp, vertical = 1.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        Fmt.shortDateTime(e.time) + (if (internal) " · own transfer" else "") +
                            (if (e.status == EntryStatus.DERIVED) " · from balance" else ""),
                        color = Brand.slate400, fontSize = 11.sp, maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    Fmt.signed(e.change, hide),
                    color = when {
                        internal -> Brand.slate600
                        inflow -> Brand.emerald600
                        else -> Brand.rose600
                    },
                    fontWeight = FontWeight.ExtraBold, fontSize = 14.sp,
                )
                e.balanceAfter?.let {
                    Text("Bal: ${Fmt.plain(it, hide)}", color = Brand.slate400, fontSize = 10.sp)
                }
            }
        }
        HorizontalDivider(color = Brand.slate100, modifier = Modifier.padding(start = 68.dp))
    }
}

// ---------------------------------------------------------------- detail sheet

@Composable
fun EntrySheet(e: Entry, internal: Boolean, hide: Boolean, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Color.White,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            Overline(e.sms?.kind?.label ?: e.status.label, Brand.emerald700)
            Text(entryTitle(e), style = MaterialTheme.typography.titleLarge, color = Brand.slate900)
            Spacer(Modifier.height(8.dp))
            Text(
                "${Fmt.signed(e.change, hide)} ETB",
                color = if (e.change.signum() >= 0) Brand.emerald600 else Brand.rose600,
                fontSize = 30.sp, fontWeight = FontWeight.ExtraBold,
            )
            if (internal) Text("Moved between your own accounts — not counted as in/out.", color = Brand.slate500, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Brand.slate50)
                    .border(1.dp, Brand.slate200, RoundedCornerShape(18.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DetailRow("Account", Accounts.label(e.accountKey))
                DetailRow("When", Fmt.dateTime(e.time))
                e.sms?.amount?.let { DetailRow("Amount", Fmt.etb(it, hide) + if (e.sms?.amountIsGuess == true) " (read from text)" else "") }
                if (e.fees.signum() != 0) DetailRow("Fees", Fmt.etb(e.fees, hide))
                e.balanceAfter?.let { DetailRow("Balance after", Fmt.etb(it, hide)) }
                e.sms?.reference?.let { DetailRow("Reference", it) }
            }
            Spacer(Modifier.height(12.dp))
            val (bg, fg) = when (e.status) {
                EntryStatus.VERIFIED, EntryStatus.INTEREST -> Brand.emerald50 to Brand.emerald800
                EntryStatus.GAP, EntryStatus.PARTLY_EXPLAINED -> Brand.amber50 to Brand.amber700
                else -> Brand.slate100 to Brand.slate700
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(bg).padding(12.dp)) {
                Text(e.status.label, color = fg, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(statusExplain(e.status), color = fg, fontSize = 12.sp)
            }
            e.sms?.let { p ->
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Overline("Original SMS · from ${p.sms.sender}", modifier = Modifier.weight(1f))
                    TextButton(onClick = { clipboard.setText(AnnotatedString(p.sms.body)) }) {
                        Text("Copy", color = Brand.emerald700, fontWeight = FontWeight.Bold)
                    }
                }
                SelectionContainer {
                    Text(
                        p.sms.body, color = Brand.slate700, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Brand.slate50)
                            .border(1.dp, Brand.slate200, RoundedCornerShape(14.dp)).padding(12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = Brand.slate500, fontSize = 13.sp, modifier = Modifier.width(110.dp))
        Text(value, color = Brand.slate900, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
    }
}

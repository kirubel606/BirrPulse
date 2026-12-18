package com.mysuperapp.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mysuperapp.ledger.Entry
import com.mysuperapp.ledger.EntryStatus
import com.mysuperapp.ledger.Period
import com.mysuperapp.parser.Kind
import java.math.BigDecimal

val CardShape = RoundedCornerShape(24.dp)

/** White rounded-3xl card with a slate-200 border, as in the design. */
@Composable
fun BpCard(
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CardShape,
        color = Color.White,
        border = BorderStroke(1.dp, Brand.slate200),
        shadowElevation = 0.dp,
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}

/** Small uppercase overline: "PARSED SMS LEDGER". */
@Composable
fun Overline(text: String, color: Color = Brand.slate400, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = color, modifier = modifier)
}

@Composable
fun SectionTitle(title: String, subtitle: String? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Brand.slate900)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Brand.slate500) }
        }
        trailing()
    }
}

/** Rounded pill (badge / chip). */
@Composable
fun Pill(
    text: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier,
    border: Color? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .clip(CircleShape)
            .background(bg)
            .then(if (border != null) Modifier.border(1.dp, border, CircleShape) else Modifier)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        leading?.invoke()
        Text(text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** Segmented control: slate-100 track, white selected thumb. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, dark: Boolean = false) {
    val track = if (dark) Color.White.copy(alpha = 0.08f) else Brand.slate100
    Row(modifier.clip(RoundedCornerShape(14.dp)).background(track).padding(3.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val bg = when {
                !on -> Color.Transparent
                dark -> Brand.emerald500
                else -> Color.White
            }
            val fg = when {
                dark && on -> Brand.emerald950
                dark -> Brand.emerald200
                on -> Brand.emerald800
                else -> Brand.slate500
            }
            Box(
                Modifier.weight(1f, fill = false)
                    .clip(RoundedCornerShape(11.dp))
                    .background(bg)
                    .clickable { onSelect(i) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
        }
    }
}

/** Rounded square icon tile used in ledger rows and insights. */
@Composable
fun IconTile(icon: ImageVector, bg: Color, fg: Color, size: Dp = 40.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(size * 0.5f))
    }
}

/** Years + "All time" chips. The current year is the default; all-time only when chosen. */
@Composable
fun PeriodChips(s: UiState, onSelect: (Period) -> Unit, dark: Boolean = false, modifier: Modifier = Modifier) {
    val options = s.years.map { Period.Year(it) } + Period.AllTime
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { p ->
            val on = s.period == p
            val label = when (p) {
                is Period.Year -> if (p.year == Period.currentYear()) "This year · ${p.year}" else p.year.toString()
                Period.AllTime -> "All time"
            }
            val (bg, fg, border) = when {
                dark && on -> Triple(Brand.emerald500, Brand.emerald950, null)
                dark -> Triple(Color.White.copy(alpha = 0.06f), Brand.emerald200, Color.White.copy(alpha = 0.12f))
                on -> Triple(Brand.emerald700, Color.White, null)
                else -> Triple(Color.White, Brand.slate600, Brand.slate200)
            }
            Pill(label, bg, fg, border = border, modifier = Modifier.clickable { onSelect(p) })
        }
    }
}

// ---------------------------------------------------------------- entry helpers

fun entryTitle(e: Entry): String = when (e.status) {
    EntryStatus.GAP -> gapTitle(e.change)
    EntryStatus.INTEREST -> "Saving interest"
    else -> e.sms?.counterparty?.let { cleanName(it) } ?: e.sms?.kind?.label ?: "Transaction"
}

/** Round amount + a few birr of fees, with no SMS: almost always an ATM or card withdrawal. */
fun isLikelyAtm(change: BigDecimal): Boolean {
    if (change.signum() >= 0) return false
    val abs = change.abs()
    return abs >= BigDecimal(100) && abs.remainder(BigDecimal(100)) <= BigDecimal(15)
}

private fun gapTitle(change: BigDecimal): String = when {
    change.signum() > 0 -> "Money in (no SMS from bank)"
    isLikelyAtm(change) -> "Likely ATM / card withdrawal"
    else -> "Money out (no SMS from bank)"
}

/** "ABEBE  KEBEDE (2519****12)" → "Abebe Kebede". */
fun cleanName(raw: String): String {
    val noParen = raw.replace(Regex("""\s*\([^)]*\)\s*$"""), "").trim().trim('.', ',')
    val base = noParen.ifBlank { raw.trim() }.replace(Regex("""\s+"""), " ")
    if (base.any { it.isLowerCase() }) return base
    return base.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
}

/** Spending category of an outflow, from its SMS type. */
fun categoryOf(e: Entry): String {
    e.categoryOverride?.let { return it }
    if (e.status == EntryStatus.GAP) return if (isLikelyAtm(e.change)) "Cash / ATM (no SMS)" else "Unexplained (no SMS)"
    return when (e.sms?.kind) {
        Kind.TB_AIRTIME, Kind.TB_PACKAGE -> "Airtime & data"
        Kind.TB_MERCHANT -> "Merchant payments"
        Kind.TB_BILL -> "Bills & utilities"
        Kind.TB_EDUCATION -> "Education"
        Kind.TB_TRANSFER, Kind.CBE_TRANSFER, Kind.CBE_TRANSFER_TO -> "Sent to people"
        Kind.TB_TO_BANK -> "telebirr → bank"
        Kind.TB_ATM -> "Cash / ATM"
        Kind.TB_CREDIT_REPAID -> "Credit repayment"
        Kind.TB_SAVING_DEPOSIT -> "Moved to saving"
        Kind.CBE_DEBIT, Kind.CBE_DEBIT_TXN -> "Card & debits"
        else -> "Other"
    }
}

fun statusExplain(s: EntryStatus): String = when (s) {
    EntryStatus.VERIFIED -> "Amount matches the balance change in the SMS."
    EntryStatus.OPENING -> "First message seen for this account; used as the starting balance."
    EntryStatus.DERIVED -> "Amount worked out from the balance before and after."
    EntryStatus.PARTLY_EXPLAINED -> "The SMS explains part of the balance change; the rest had no SMS."
    EntryStatus.UNCHECKED -> "No balance in the SMS, so it could not be cross-checked."
    EntryStatus.GAP -> "The balance changed with no SMS explaining it (missing or deleted message)."
    EntryStatus.INTEREST -> "Small positive change on the saving account: interest paid."
}

val ContentPad = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp)

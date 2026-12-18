package com.mysuperapp.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mysuperapp.ledger.Entry
import com.mysuperapp.ledger.Period
import com.mysuperapp.ledger.Totals
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

private data class MonthPoint(val month: YearMonth, val moneyIn: BigDecimal, val moneyOut: BigDecimal) {
    val net: BigDecimal get() = moneyIn - moneyOut
}

private data class Party(val name: String, val total: BigDecimal, val count: Int)

@Composable
fun AnalyticsTab(s: UiState, vm: AppViewModel) {
    val hide = s.hideBalances
    val entries = remember(s.ledgers, s.scoped, s.period, s.reviewDecisions) { s.entriesIn() }
    val internal = s.internalIds
    val external = remember(entries, internal) { entries.filter { it.id !in internal } }
    val totals = remember(entries, internal) { Totals.of(entries, internal) }
    val ins = remember(external) { external.filter { it.change.signum() > 0 } }
    val outs = remember(external) { external.filter { it.change.signum() < 0 } }
    val months = remember(external, s.period) { monthPoints(external, s.period) }

    LazyColumn(contentPadding = ContentPad, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { TimeSliceCard(s, vm, entries.size) }
        item { KpiGrid(totals, ins, outs, hide) }
        item { TrajectoryCard(months, hide) }
        item { LeaderboardCard(ins, outs, hide) }
        item { CategoryCard(outs, hide) }
        item { AccountShareCard(s, external, hide) }
        item { InsightsCard(totals, ins, outs, hide) }
    }
}

// ---------------------------------------------------------------- time slice

@Composable
private fun TimeSliceCard(s: UiState, vm: AppViewModel, count: Int) {
    Column(Modifier.fillMaxWidth().clip(CardShape).background(Brand.forest).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Overline("Time slice", Brand.emerald400)
                Text(s.period.label, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            }
            Pill("$count SMS", Color.White.copy(alpha = 0.08f), Brand.emerald200, border = Color.White.copy(alpha = 0.12f))
        }
        Spacer(Modifier.height(12.dp))
        PeriodChips(s, vm::setPeriod, dark = true)
    }
}

// ---------------------------------------------------------------- KPIs

@Composable
private fun KpiGrid(t: Totals, ins: List<Entry>, outs: List<Entry>, hide: Boolean) {
    val rate = if (t.moneyIn.signum() > 0) t.net.multiply(BigDecimal(100)).divide(t.moneyIn, 0, RoundingMode.HALF_UP) else null
    val largestIn = ins.maxByOrNull { it.change }
    val largestOut = outs.minByOrNull { it.change }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BpCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Overline("Net cash flow", modifier = Modifier.weight(1f))
                rate?.let {
                    val good = it.signum() >= 0
                    Pill("Savings rate ${it.toPlainString()}%", if (good) Brand.emerald50 else Brand.rose50,
                        if (good) Brand.emerald700 else Brand.rose600)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text("ETB ${Fmt.signed(t.net, hide)}", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold,
                color = if (t.net.signum() >= 0) Brand.emerald700 else Brand.rose600)
            Text("Fees paid: ETB ${Fmt.plain(t.fees, hide)}", color = Brand.slate500, fontSize = 12.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KpiTile("Birr received", t.moneyIn, ins.size, Brand.emerald600, hide, Modifier.weight(1f))
            KpiTile("Birr sent", t.moneyOut, outs.size, Brand.rose600, hide, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LargestTile("Largest credit", largestIn, Brand.emerald600, hide, Modifier.weight(1f))
            LargestTile("Largest debit", largestOut, Brand.rose600, hide, Modifier.weight(1f))
        }
    }
}

@Composable
private fun KpiTile(label: String, total: BigDecimal, count: Int, color: Color, hide: Boolean, modifier: Modifier) {
    BpCard(modifier, padding = 14.dp) {
        Overline(label)
        Spacer(Modifier.height(4.dp))
        Text(Fmt.compact(total, hide), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = color)
        val avg = if (count > 0) total.divide(BigDecimal(count), 2, RoundingMode.HALF_UP) else BigDecimal.ZERO
        Text("$count txns · avg ${Fmt.compact(avg, hide)}", color = Brand.slate500, fontSize = 11.sp)
    }
}

@Composable
private fun LargestTile(label: String, e: Entry?, color: Color, hide: Boolean, modifier: Modifier) {
    BpCard(modifier, padding = 14.dp) {
        Overline(label)
        Spacer(Modifier.height(4.dp))
        Text(e?.let { Fmt.compact(it.change.abs(), hide) } ?: "—", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = color)
        Text(e?.let { entryTitle(it) + " · " + Fmt.date(it.time) } ?: "No data", color = Brand.slate500, fontSize = 11.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------- chart

private fun monthPoints(entries: List<Entry>, period: Period): List<MonthPoint> {
    val zone = ZoneId.systemDefault()
    val byMonth = entries.groupBy { YearMonth.from(Instant.ofEpochMilli(it.time).atZone(zone)) }
    val range: List<YearMonth> = when (period) {
        is Period.Year -> {
            val now = YearMonth.now()
            val last = if (period.year == now.year) now.monthValue else 12
            (1..last).map { YearMonth.of(period.year, it) }
        }
        Period.AllTime -> {
            if (byMonth.isEmpty()) emptyList() else {
                val first = byMonth.keys.min()
                val last = byMonth.keys.max()
                generateSequence(first) { if (it < last) it.plusMonths(1) else null }.toList()
            }
        }
    }
    return range.map { m ->
        val list = byMonth[m].orEmpty()
        MonthPoint(
            m,
            list.filter { it.change.signum() > 0 }.fold(BigDecimal.ZERO) { a, e -> a + e.change },
            list.filter { it.change.signum() < 0 }.fold(BigDecimal.ZERO) { a, e -> a - e.change },
        )
    }
}

@Composable
private fun TrajectoryCard(points: List<MonthPoint>, hide: Boolean) {
    var selected by rememberSaveable(points.size) { mutableIntStateOf(points.lastIndex) }
    BpCard {
        SectionTitle("Cash flow trajectory", "Monthly in vs out · tap a month")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Legend("In", Brand.emerald500)
            Legend("Out", Brand.rose500)
            Legend("Net", Brand.slate700)
        }
        Spacer(Modifier.height(10.dp))
        if (points.isEmpty()) {
            Text("No data in this period.", color = Brand.slate500, fontSize = 13.sp)
            return@BpCard
        }
        val max = points.maxOf { maxOf(it.moneyIn, it.moneyOut) }.toFloat().coerceAtLeast(1f)
        val minNet = points.minOf { it.net }.toFloat().coerceAtMost(0f)
        val maxNet = points.maxOf { it.net }.toFloat().coerceAtLeast(1f)
        Canvas(
            Modifier.fillMaxWidth().height(170.dp).pointerInput(points) {
                detectTapGestures { pos ->
                    val slot = size.width / points.size.toFloat()
                    selected = (pos.x / slot).toInt().coerceIn(0, points.lastIndex)
                }
            },
        ) {
            val slot = size.width / points.size
            val barW = (slot * 0.32f).coerceAtMost(14.dp.toPx())
            val h = size.height
            points.forEachIndexed { i, p ->
                val cx = slot * i + slot / 2
                if (i == selected) {
                    drawRoundRect(Brand.emerald50, Offset(slot * i + 2f, 0f), Size(slot - 4f, h), CornerRadius(12f))
                }
                val hin = p.moneyIn.toFloat() / max * (h - 8f)
                val hout = p.moneyOut.toFloat() / max * (h - 8f)
                drawRoundRect(Brand.emerald500, Offset(cx - barW - 1f, h - hin), Size(barW, hin), CornerRadius(6f))
                drawRoundRect(Brand.rose500, Offset(cx + 1f, h - hout), Size(barW, hout), CornerRadius(6f))
            }
            // Net line, scaled to its own range.
            val path = Path()
            points.forEachIndexed { i, p ->
                val x = slot * i + slot / 2
                val y = h - (p.net.toFloat() - minNet) / (maxNet - minNet) * (h - 16f) - 8f
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, Brand.slate700, style = Stroke(width = 2.dp.toPx()))
            points.forEachIndexed { i, p ->
                val x = slot * i + slot / 2
                val y = h - (p.net.toFloat() - minNet) / (maxNet - minNet) * (h - 16f) - 8f
                drawCircle(Color.White, 4.dp.toPx(), Offset(x, y))
                drawCircle(Brand.slate700, 4.dp.toPx(), Offset(x, y), style = Stroke(2.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            val step = if (points.size > 12) (points.size + 11) / 12 else 1
            points.forEachIndexed { i, p ->
                Text(if (i % step == 0) Fmt.monthShort(p.month) else "", color = if (i == selected) Brand.emerald700 else Brand.slate400,
                    fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        points.getOrNull(selected)?.let { p ->
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Brand.slate50)
                    .border(1.dp, Brand.slate200, RoundedCornerShape(14.dp)).padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                InspectStat(Fmt.month(p.month), "", Brand.slate900)
                InspectStat("In", Fmt.compact(p.moneyIn, hide), Brand.emerald600)
                InspectStat("Out", Fmt.compact(p.moneyOut, hide), Brand.rose600)
                InspectStat("Net", (if (p.net.signum() >= 0) "+" else "") + Fmt.compact(p.net, hide),
                    if (p.net.signum() >= 0) Brand.emerald700 else Brand.rose600)
            }
        }
    }
}

@Composable
private fun Legend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 11.sp, color = Brand.slate500, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun InspectStat(label: String, value: String, color: Color) {
    Column {
        Text(label, fontSize = 10.sp, color = Brand.slate500, fontWeight = FontWeight.Bold)
        if (value.isNotEmpty()) Text(value, fontSize = 14.sp, color = color, fontWeight = FontWeight.ExtraBold)
    }
}

// ---------------------------------------------------------------- leaderboard

private fun parties(list: List<Entry>, byCount: Boolean): List<Party> =
    list.filter { it.sms?.counterparty != null }
        .groupBy { cleanName(it.sms!!.counterparty!!).lowercase() }
        .map { (_, es) -> Party(entryTitle(es.first()), es.fold(BigDecimal.ZERO) { a, e -> a + e.change.abs() }, es.size) }
        .sortedWith(if (byCount) compareByDescending<Party> { it.count }.thenByDescending { it.total } else compareByDescending { it.total })
        .take(5)

@Composable
private fun LeaderboardCard(ins: List<Entry>, outs: List<Entry>, hide: Boolean) {
    var side by rememberSaveable { mutableIntStateOf(0) }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val list = remember(ins, outs, side, mode) { parties(if (side == 0) ins else outs, mode == 1) }
    BpCard {
        SectionTitle("Counterparty leaderboard", if (side == 0) "Most birr received from" else "Most birr sent to")
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Segmented(listOf("Received", "Sent"), side, { side = it })
            Spacer(Modifier.weight(1f))
            Segmented(listOf("ETB", "Freq"), mode, { mode = it })
        }
        Spacer(Modifier.height(10.dp))
        if (list.isEmpty()) Text("No named counterparties in this period.", color = Brand.slate500, fontSize = 13.sp)
        val top = list.maxOfOrNull { if (mode == 1) BigDecimal(it.count) else it.total } ?: BigDecimal.ONE
        val color = if (side == 0) Brand.emerald500 else Brand.rose500
        list.forEachIndexed { i, p ->
            val v = if (mode == 1) BigDecimal(p.count) else p.total
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(Brand.slate100), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Brand.slate600)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row {
                        Text(p.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Brand.slate900,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(if (mode == 1) "${p.count}×" else Fmt.compact(p.total, hide), fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold, color = Brand.slate800)
                    }
                    Spacer(Modifier.height(4.dp))
                    ShareBar(fraction(v, top), color)
                }
            }
        }
    }
}

private fun fraction(v: BigDecimal, max: BigDecimal): Float =
    if (max.signum() == 0) 0f else v.divide(max, MathContext.DECIMAL32).toFloat().coerceIn(0f, 1f)

@Composable
private fun ShareBar(f: Float, color: Color) {
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Brand.slate100)) {
        Box(Modifier.fillMaxWidth(f.coerceAtLeast(0.01f)).fillMaxHeight().clip(CircleShape).background(color))
    }
}

// ---------------------------------------------------------------- categories / share

private val categoryColors = listOf(
    Brand.rose500, Color(0xFF8B5CF6), Brand.sky600, Brand.amber600, Brand.emerald600,
    Color(0xFFEC4899), Color(0xFF14B8A6), Brand.slate500, Color(0xFF6366F1), Color(0xFFF97316),
)

@Composable
private fun CategoryCard(outs: List<Entry>, hide: Boolean) {
    val cats = remember(outs) {
        outs.groupBy { categoryOf(it) }
            .map { (k, es) -> Triple(k, es.fold(BigDecimal.ZERO) { a, e -> a - e.change }, es.size) }
            .sortedByDescending { it.second }
    }
    val total = cats.fold(BigDecimal.ZERO) { a, c -> a + c.second }
    BpCard {
        SectionTitle("Outflow categories", "Where your birr went")
        Spacer(Modifier.height(10.dp))
        if (cats.isEmpty()) Text("No outflows in this period.", color = Brand.slate500, fontSize = 13.sp)
        // Stacked strip
        if (total.signum() > 0) {
            Row(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape)) {
                cats.forEachIndexed { i, c ->
                    val f = fraction(c.second, total)
                    if (f > 0.005f) Box(Modifier.weight(f).fillMaxHeight().background(categoryColors[i % categoryColors.size]))
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        cats.forEachIndexed { i, (name, amount, n) ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(categoryColors[i % categoryColors.size]))
                Spacer(Modifier.width(8.dp))
                Text(name, fontSize = 13.sp, color = Brand.slate800, modifier = Modifier.weight(1f))
                Text("${(fraction(amount, total) * 100).toInt()}%", fontSize = 11.sp, color = Brand.slate400,
                    modifier = Modifier.padding(end = 8.dp))
                Text(Fmt.compact(amount, hide), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Brand.slate900)
                Text(" · $n", fontSize = 11.sp, color = Brand.slate400)
            }
        }
    }
}

@Composable
private fun AccountShareCard(s: UiState, external: List<Entry>, hide: Boolean) {
    if (s.scoped.size < 2) return
    val rows = remember(external) {
        external.groupBy { it.accountKey }.map { (k, es) -> k to es.fold(BigDecimal.ZERO) { a, e -> a + e.change.abs() } }
            .sortedByDescending { it.second }
    }
    val total = rows.fold(BigDecimal.ZERO) { a, r -> a + r.second }
    BpCard {
        SectionTitle("Channel volume share", "Money moved per account")
        Spacer(Modifier.height(8.dp))
        rows.forEach { (k, v) ->
            Column(Modifier.padding(vertical = 5.dp)) {
                Row {
                    Text(com.mysuperapp.parser.Accounts.label(k), fontSize = 13.sp, color = Brand.slate800,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("${(fraction(v, total) * 100).toInt()}% · ${Fmt.compact(v, hide)}", fontSize = 12.sp, color = Brand.slate500)
                }
                Spacer(Modifier.height(4.dp))
                ShareBar(fraction(v, total), Brand.accountAccent(k))
            }
        }
    }
}

// ---------------------------------------------------------------- insights

@Composable
private fun InsightsCard(t: Totals, ins: List<Entry>, outs: List<Entry>, hide: Boolean) {
    val source = remember(ins) { parties(ins, false).firstOrNull() }
    val dest = remember(outs) { parties(outs, false).firstOrNull() }
    val feeCount = remember(outs) { outs.count { it.fees.signum() > 0 } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Automated SMS insights", "Worked out on this phone")
        Insight(
            BpIcons.ArrowDown, Brand.emerald50, Brand.emerald700, "Primary birr source",
            source?.let { "${it.name} sent you ETB ${Fmt.plain(it.total, hide)} in ${it.count} transfer(s)." }
                ?: "No named sender in this period.",
        )
        Insight(
            Icons.Filled.Person, Brand.rose50, Brand.rose600, "Top outflow destination",
            dest?.let { "ETB ${Fmt.plain(it.total, hide)} to ${it.name} across ${it.count} payment(s)." }
                ?: "No named recipient in this period.",
        )
        val share = if (t.moneyOut.signum() > 0) t.fees.multiply(BigDecimal(100)).divide(t.moneyOut, 1, RoundingMode.HALF_UP) else BigDecimal.ZERO
        Insight(
            Icons.Filled.Warning, Brand.amber50, Brand.amber700, "Fee audit",
            "You paid ETB ${Fmt.plain(t.fees, hide)} in service charges, VAT and fees on $feeCount transaction(s) — " +
                "${share.toPlainString()}% of what you sent.",
        )
        if (t.gapCount > 0) {
            Insight(
                Icons.Filled.Warning, Brand.slate100, Brand.slate600, "Missing SMS",
                "${t.gapCount} balance change(s) had no SMS (ETB ${Fmt.plain(t.unexplained, hide)}). Usually ATM/card " +
                    "withdrawals or deleted messages.",
            )
        }
    }
}

@Composable
private fun Insight(icon: androidx.compose.ui.graphics.vector.ImageVector, bg: Color, fg: Color, title: String, body: String) {
    BpCard(padding = 14.dp) {
        Row(verticalAlignment = Alignment.Top) {
            IconTile(icon, bg, fg, 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Brand.slate900)
                Text(body, fontSize = 12.sp, color = Brand.slate600, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

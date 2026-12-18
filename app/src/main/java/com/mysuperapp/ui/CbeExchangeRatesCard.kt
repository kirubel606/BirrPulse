package com.mysuperapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mysuperapp.data.CbeRateSheet
import java.math.BigDecimal
import java.time.format.DateTimeFormatter

internal data class CbeRatesState(
    val sheet: CbeRateSheet? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
)

@Composable
internal fun CbeExchangeRatesCard(state: CbeRatesState, onRefresh: () -> Unit) {
    val links = LocalUriHandler.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val (sheet, loading, failed) = state

    LaunchedEffect(expanded) {
        if (expanded && sheet == null && !loading && !failed) onRefresh()
    }

    BpCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionTitle("CBE exchange rates", "Birr per unit of foreign currency") {
                TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Hide" else "Show rates") }
            }
            if (expanded) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val date = sheet?.date?.format(DateTimeFormatter.ofPattern("d MMM yyyy"))
                    Text(date?.let { "Published $it" }.orEmpty(), modifier = Modifier.weight(1f), color = Brand.slate600,
                        fontSize = 13.sp)
                    TextButton(enabled = !loading, onClick = onRefresh) { Text("Refresh") }
                }
                if (loading) Text("Checking CBE for rates…", color = Brand.slate600, fontSize = 13.sp)
                if (failed) {
                    Text(
                        if (sheet == null) "Couldn’t load CBE rates. You can try again or check CBE’s website."
                        else "Couldn’t refresh. These are the last saved rates from CBE.",
                        color = Brand.slate600, fontSize = 13.sp,
                    )
                    TextButton(onClick = { runCatching { links.openUri("https://combanketh.et/exchange-rates") } }) {
                        Text("Open CBE exchange rates")
                    }
                }
                sheet?.let { rates ->
                    Segmented(listOf("Cash", "Bank transfer"), mode, { mode = it }, Modifier.fillMaxWidth())
                    RateLine("Currency", "CBE buys", "CBE sells", heading = true)
                    for (row in rates.rates) {
                        HorizontalDivider(color = Brand.slate100)
                        val buy = if (mode == 0) row.cashBuy else row.transferBuy
                        val sell = if (mode == 0) row.cashSell else row.transferSell
                        RateLine(row.currency, buy.displayRate(), sell.displayRate())
                    }
                    Text("A dash means CBE did not publish that rate.", color = Brand.slate600, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun RateLine(currency: String, buy: String, sell: String, heading: Boolean = false) {
    val weight = if (heading) FontWeight.SemiBold else FontWeight.Normal
    Row(Modifier.fillMaxWidth()) {
        Text(currency, modifier = Modifier.weight(1f), fontWeight = weight, fontSize = 13.sp, color = Brand.slate800)
        Text(buy, modifier = Modifier.weight(1f), fontWeight = weight, fontSize = 13.sp,
            textAlign = TextAlign.End, color = Brand.slate800)
        Text(sell, modifier = Modifier.weight(1f), fontWeight = weight, fontSize = 13.sp,
            textAlign = TextAlign.End, color = Brand.slate800)
    }
}

private fun BigDecimal?.displayRate(): String = this?.stripTrailingZeros()?.toPlainString() ?: "—"

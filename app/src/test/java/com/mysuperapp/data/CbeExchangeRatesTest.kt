package com.mysuperapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class CbeExchangeRatesTest {
    private val today = LocalDate.of(2026, 12, 18)

    private fun sheet(date: LocalDate) = """{
      "Date": "$date",
      "ExchangeRate": [
        {"currency":{"CurrencyCode":"USD"}, "cashBuying":150.1245, "cashSelling":153.75,
          "transactionalBuying":"151.005", "transactionalSelling":null, "weightedAverageBuying":160},
        {"currency":{"CurrencyCode":"JPY"}, "cashBuying":0, "cashSelling":null}
      ]
    }"""

    @Test fun readsBankBuyingAndSellingFieldsFromTheDatedEndpoint() {
        val queries = mutableListOf<String>()
        val publication = loadCbeRates(today) { query ->
            queries += query
            "[${sheet(today)}]"
        }
        assertEquals(listOf("_limit=1&Date=2026-12-18"), queries)
        assertEquals(today, publication.date)
        val rate = publication.rates.single()
        assertEquals("USD", rate.currency)
        assertEquals(BigDecimal("150.1245"), rate.cashBuy)
        assertEquals(BigDecimal("153.75"), rate.cashSell)
        assertEquals(BigDecimal("151.005"), rate.transferBuy)
        assertNull(rate.transferSell)
    }

    @Test fun emptyDayFallsBackToTheLatestSortedPublication() {
        val previous = today.minusDays(1)
        val publication = loadCbeRates(today) { query ->
            when (query) {
                "_limit=1&Date=2026-12-18" -> "[]"
                "_sort=Date%3Adesc&_limit=1" -> sheet(previous)
                else -> error("Unexpected request: $query")
            }
        }
        assertEquals(previous, publication.date)
    }
}

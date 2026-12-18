package com.mysuperapp.data

import com.mysuperapp.parser.RawSms
import com.mysuperapp.parser.SmsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExporterTest {
    @Test fun sameWordingWithDifferentDetailsIsOneFormat() {
        val a = "Dear Abebe You bought airtime of ETB 50.00 for 2519****1111 on 01/12/2026. Ref DLX12AB. Your balance is ETB 390.10. telebirr"
        val b = "Dear Abebe You bought airtime of ETB 5.00 for 2519****2222 on 03/12/2026. Ref ZZZ9Q. Your balance is ETB 1,385.10. telebirr"
        assertEquals(Exporter.template(a), Exporter.template(b))
    }

    @Test fun exportGroupsAndCounts() {
        val msgs = (1..3).map {
            SmsParser.parse(RawSms(it.toLong(), "127",
                "Dear Abebe You bought airtime of ETB ${it}0.00 for 2519****111$it. Your balance is ETB ${it}00.00. telebirr", it * 1000L))!!
        }
        val text = Exporter.buildText(msgs, emptyList())
        assertTrue(text, text.contains("1 formats, 3 messages"))
        assertTrue(text, text.contains("Format 1: telebirr, 3 message(s)"))
    }
}

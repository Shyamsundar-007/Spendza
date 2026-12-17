package com.spendza.app

import com.spendza.app.data.Currencies
import com.spendza.app.data.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyTest {
    @Test fun parsesValidAmounts() {
        assertEquals(123456L, Money.parse("1234.56"))
        assertEquals(123400L, Money.parse("1,234"))
        assertEquals(50L, Money.parse("0.5"))
        assertEquals(1200L, Money.parse("12."))
        assertEquals(99_999_999_999L, Money.parse("999999999.99"))
    }

    @Test fun rejectsInvalidAmounts() {
        listOf("", " ", "0", "0.00", "-5", "abc", "12.345", "1e5", "1000000000", ".5").forEach {
            assertNull("'$it' should be rejected", Money.parse(it))
        }
    }

    @Test fun formatsIndianAndWesternGrouping() {
        assertEquals("\u20B912,34,567.89", Money.format(123456789, Currencies.byCode("INR")))
        assertEquals("$1,234,567.89", Money.format(123456789, Currencies.byCode("USD")))
        assertEquals("\u20B9999", Money.format(99900, Currencies.byCode("INR"), decimals = false))
        assertEquals("-\u20B91,000.00", Money.format(-100000, Currencies.byCode("INR")))
    }

    @Test fun compactFormats() {
        assertEquals("\u20B912.5k", Money.compact(1_250_000, Currencies.byCode("INR")))
        assertEquals("\u20B93.2L", Money.compact(32_000_000, Currencies.byCode("INR")))
        assertEquals("$1.5M", Money.compact(150_000_000, Currencies.byCode("USD")))
    }

    @Test fun plainRoundTrip() {
        assertEquals("1234.56", Money.toPlain(123456))
        assertEquals("0.05", Money.toPlain(5))
    }

    @Test fun rupeeIsTheOnlyCurrency() {
        assertEquals(listOf("INR"), Currencies.all.map { it.code })
        assertEquals("INR", Currencies.byCode("USD").code)
        assertEquals("\u20B910,00,000.00", Money.format(100000000L, Currencies.INR))
        assertEquals("\u20B91,00,000", Money.format(10000000L, Currencies.INR, decimals = false))
        assertEquals("\u20B95,000.00", Money.format(500000L, Currencies.INR))
        assertEquals("\u20B93.2L", Money.compact(32000000L, Currencies.INR))
        assertEquals("\u20B91.1Cr", Money.compact(1100000000L, Currencies.INR))
    }
}

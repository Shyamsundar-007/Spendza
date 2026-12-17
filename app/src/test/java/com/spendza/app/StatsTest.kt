package com.spendza.app

import com.spendza.app.data.*
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class StatsTest {
    private fun tx(type: TxType, amount: Long, cat: Long, day: LocalDate) =
        TransactionEntity(type = type, amountMinor = amount, categoryId = cat, epochDay = day.toEpochDay())

    private val d = LocalDate.of(2026, 12, 10)
    private val txs = listOf(
        tx(TxType.INCOME, 100_000, 1, d),
        tx(TxType.EXPENSE, 30_000, 2, d),
        tx(TxType.EXPENSE, 20_000, 3, d.plusDays(1)),
        tx(TxType.EXPENSE, 10_000, 2, d.minusMonths(1)),
    )

    @Test fun totalsRespectRange() {
        val (a, b) = Stats.monthBounds(YearMonth.of(2026, 12))
        val t = Stats.totals(txs, a, b)
        assertEquals(100_000, t.income)
        assertEquals(50_000, t.expense)
        assertEquals(50_000, t.net)
    }

    @Test fun allTimeIncludesEverything() {
        assertEquals(60_000, Stats.allTime(txs).expense)
    }

    @Test fun categoryTotalsSortedDescending() {
        val (a, b) = Stats.monthBounds(YearMonth.of(2026, 12))
        assertEquals(listOf(2L to 30_000L, 3L to 20_000L), Stats.categoryTotals(txs, a, b, TxType.EXPENSE))
    }

    @Test fun monthlySeriesIsOldestFirst() {
        val s = Stats.monthly(txs, YearMonth.of(2026, 12), 3)
        assertEquals(listOf(YearMonth.of(2026, 10), YearMonth.of(2026, 11), YearMonth.of(2026, 12)), s.map { it.first })
        assertEquals(10_000, s[1].second.expense)
        assertEquals(50_000, s[2].second.expense)
    }

    @Test fun dailyBucketsByDay() {
        val from = d.toEpochDay()
        assertArrayEquals(longArrayOf(30_000, 20_000, 0), Stats.daily(txs, from, from + 2, TxType.EXPENSE))
    }

    @Test fun rangePresets() {
        val today = LocalDate.of(2026, 12, 17) // Thursday
        val (ws, we) = RangePreset.WEEK.resolve(today, null)
        assertEquals(LocalDate.of(2026, 12, 14).toEpochDay(), ws)
        assertEquals(LocalDate.of(2026, 12, 20).toEpochDay(), we)
        val (ys, ye) = RangePreset.YEAR.resolve(today, null)
        assertEquals(LocalDate.of(2026, 1, 1).toEpochDay(), ys)
        assertEquals(LocalDate.of(2026, 12, 31).toEpochDay(), ye)
        val (qs, _) = RangePreset.QUARTER.resolve(today, null)
        assertEquals(LocalDate.of(2026, 10, 1).toEpochDay(), qs)
    }

    @Test fun monthlyRecurrenceClampsToMonthEnd() {
        val start = LocalDate.of(2026, 1, 31)
        assertEquals(LocalDate.of(2026, 2, 28), Recurrence.occurrence(start, Freq.MONTHLY, 1))
        assertEquals(LocalDate.of(2026, 3, 31), Recurrence.occurrence(start, Freq.MONTHLY, 2))
    }

    @Test fun dueOnlyReturnsNewOccurrences() {
        val start = LocalDate.of(2026, 12, 1).toEpochDay()
        val today = LocalDate.of(2026, 12, 4).toEpochDay()
        assertEquals(4, Recurrence.due(start, Freq.DAILY, null, today).size)
        assertEquals(listOf(today), Recurrence.due(start, Freq.DAILY, today - 1, today))
        assertEquals(0, Recurrence.due(start, Freq.DAILY, today, today).size)
    }
}

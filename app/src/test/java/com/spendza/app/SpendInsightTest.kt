package com.spendza.app

import com.spendza.app.data.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class SpendInsightTest {
    private fun exp(amount: Long, day: LocalDate) =
        TransactionEntity(type = TxType.EXPENSE, amountMinor = amount, categoryId = 1, epochDay = day.toEpochDay())

    private fun inc(amount: Long, day: LocalDate) =
        TransactionEntity(type = TxType.INCOME, amountMinor = amount, categoryId = 2, epochDay = day.toEpochDay())

    private val today = LocalDate.of(2026, 12, 21)
    private val dec = YearMonth.of(2026, 12)

    @Test fun lessThanLastMonthIsComputedFromTransactions() {
        val txs = listOf(exp(100_000, LocalDate.of(2026, 11, 5)), exp(88_000, LocalDate.of(2026, 12, 10)))
        assertEquals(SpendInsight.Less(12), SpendInsights.compare(txs, dec, today))
    }

    @Test fun moreThanLastMonth() {
        val txs = listOf(exp(100_000, LocalDate.of(2026, 11, 5)), exp(125_000, LocalDate.of(2026, 12, 10)))
        assertEquals(SpendInsight.More(25), SpendInsights.compare(txs, dec, today))
    }

    @Test fun differenceBelowHalfAPercentReadsAsSame() {
        val txs = listOf(exp(100_000, LocalDate.of(2026, 11, 5)), exp(100_200, LocalDate.of(2026, 12, 10)))
        assertEquals(SpendInsight.Same, SpendInsights.compare(txs, dec, today))
    }

    @Test fun monthInProgressIsComparedWithTheSameDaysOfLastMonth() {
        // Spending on 25 Nov is after "day 21", so it must not make an unfinished December look cheaper.
        val txs = listOf(
            exp(100_000, LocalDate.of(2026, 11, 5)), exp(50_000, LocalDate.of(2026, 11, 25)),
            exp(88_000, LocalDate.of(2026, 12, 10)),
        )
        assertEquals(SpendInsight.Less(12), SpendInsights.compare(txs, dec, today))
    }

    @Test fun pastMonthsCompareWholeMonths() {
        val txs = listOf(
            exp(100_000, LocalDate.of(2026, 10, 5)), exp(100_000, LocalDate.of(2026, 10, 30)),
            exp(150_000, LocalDate.of(2026, 11, 5)),
        )
        assertEquals(SpendInsight.Less(25), SpendInsights.compare(txs, YearMonth.of(2026, 11), today))
    }

    @Test fun zeroPreviousSpendingGivesNoPercentage() {
        val txs = listOf(exp(5_000, LocalDate.of(2026, 12, 10)), inc(100_000, LocalDate.of(2026, 11, 5)))
        assertEquals(SpendInsight.NoBaseline, SpendInsights.compare(txs, dec, today))
    }

    @Test fun zeroSpendingThisMonthIsNeverPraised() {
        val txs = listOf(exp(100_000, LocalDate.of(2026, 11, 5)), inc(500_000, LocalDate.of(2026, 12, 1)))
        assertEquals(SpendInsight.NoSpending, SpendInsights.compare(txs, dec, today))
        assertEquals(SpendInsight.NoSpending, SpendInsights.compare(emptyList(), dec, today))
    }

    @Test fun firstDaysOfTheMonthAreTooEarly() {
        val txs = listOf(exp(10_000, LocalDate.of(2026, 11, 1)), exp(5_000, LocalDate.of(2026, 12, 1)))
        assertEquals(SpendInsight.TooEarly, SpendInsights.compare(txs, dec, LocalDate.of(2026, 12, 2)))
        assertEquals(SpendInsight.Less(50), SpendInsights.compare(txs, dec, LocalDate.of(2026, 12, 3)))
    }

    @Test fun januaryComparesWithDecemberOfTheYearBefore() {
        val txs = listOf(exp(100_000, LocalDate.of(2026, 12, 15)), exp(50_000, LocalDate.of(2027, 1, 15)))
        assertEquals(SpendInsight.Less(50), SpendInsights.compare(txs, YearMonth.of(2027, 1), LocalDate.of(2027, 2, 20)))
    }

    @Test fun shorterPreviousMonthIsUsedInFull() {
        val txs = listOf(exp(100_000, LocalDate.of(2027, 2, 28)), exp(50_000, LocalDate.of(2027, 3, 31)))
        assertEquals(SpendInsight.Less(50), SpendInsights.compare(txs, YearMonth.of(2027, 3), LocalDate.of(2027, 3, 31)))
    }

    @Test fun incomeNeverCountsAsSpending() {
        val txs = listOf(inc(900_000, LocalDate.of(2026, 11, 5)), exp(10_000, LocalDate.of(2026, 11, 6)), exp(5_000, LocalDate.of(2026, 12, 6)), inc(900_000, LocalDate.of(2026, 12, 7)))
        assertEquals(SpendInsight.Less(50), SpendInsights.compare(txs, dec, today))
    }

    @Test fun wordingForTheCurrentMonth() {
        val p = SpendInsights.period(dec, dec)
        assertEquals("You spent 12% less this month!", SpendInsights.title(SpendInsight.Less(12), p))
        assertEquals("Great job! Keep it up.", SpendInsights.subtitle(SpendInsight.Less(12), p))
        assertEquals("You spent 25% more this month", SpendInsights.title(SpendInsight.More(25), p))
        assertEquals("Higher than last month. Tap to review.", SpendInsights.subtitle(SpendInsight.More(25), p))
        assertEquals("No spending last month to compare with.", SpendInsights.subtitle(SpendInsight.NoBaseline, p))
    }

    @Test fun wordingForAPastMonthNamesTheMonths() {
        val p = SpendInsights.period(YearMonth.of(2026, 11), dec)
        assertEquals("You spent 25% less in November!", SpendInsights.title(SpendInsight.Less(25), p))
        assertEquals("Higher than October. Tap to review.", SpendInsights.subtitle(SpendInsight.More(10), p))
        assertEquals("No spending in October to compare with.", SpendInsights.subtitle(SpendInsight.NoBaseline, p))
        val older = SpendInsights.period(YearMonth.of(2026, 1), YearMonth.of(2027, 3))
        assertEquals("in January 2026", older.current)
        assertEquals("December 2025", older.previous)
    }

    @Test fun neutralStatesNeverClaimAChange() {
        val p = SpendInsights.period(dec, dec)
        for (i in listOf(SpendInsight.NoSpending, SpendInsight.TooEarly, SpendInsight.NoBaseline, SpendInsight.Same)) {
            val text = SpendInsights.title(i, p) + " " + SpendInsights.subtitle(i, p)
            assertFalse(text, text.contains("%") || text.contains("Great job") || text.contains("NaN") || text.contains("Infinity"))
        }
    }
}

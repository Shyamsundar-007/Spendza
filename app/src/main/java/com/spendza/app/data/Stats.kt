package com.spendza.app.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

data class Totals(val income: Long = 0, val expense: Long = 0) {
    val net get() = income - expense
}

enum class RangePreset(val label: String) {
    WEEK("Week"), MONTH("Month"), QUARTER("3 Months"), YEAR("Year"), ALL("All time");

    /** Inclusive epoch-day bounds for this preset relative to [today]. */
    fun resolve(today: LocalDate, earliest: Long?): Pair<Long, Long> = when (this) {
        WEEK -> {
            val mon = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            mon.toEpochDay() to mon.plusDays(6).toEpochDay()
        }
        MONTH -> Stats.monthBounds(YearMonth.from(today))
        QUARTER -> today.minusMonths(2).withDayOfMonth(1).toEpochDay() to YearMonth.from(today).atEndOfMonth().toEpochDay()
        YEAR -> LocalDate.of(today.year, 1, 1).toEpochDay() to LocalDate.of(today.year, 12, 31).toEpochDay()
        ALL -> (earliest ?: today.toEpochDay()) to maxOf(today.toEpochDay(), earliest ?: today.toEpochDay())
    }
}

object Stats {
    fun monthBounds(ym: YearMonth): Pair<Long, Long> = ym.atDay(1).toEpochDay() to ym.atEndOfMonth().toEpochDay()

    fun totals(txs: List<TransactionEntity>, from: Long, to: Long): Totals {
        var i = 0L
        var e = 0L
        for (t in txs) {
            if (t.epochDay < from || t.epochDay > to) continue
            if (t.type == TxType.INCOME) i += t.amountMinor else e += t.amountMinor
        }
        return Totals(i, e)
    }

    fun allTime(txs: List<TransactionEntity>): Totals = totals(txs, Long.MIN_VALUE, Long.MAX_VALUE)

    /** (categoryId, total) sorted by total descending. */
    fun categoryTotals(txs: List<TransactionEntity>, from: Long, to: Long, kind: TxType): List<Pair<Long, Long>> =
        txs.asSequence()
            .filter { it.type == kind && it.epochDay in from..to }
            .groupBy { it.categoryId }
            .map { (id, list) -> id to list.sumOf { it.amountMinor } }
            .sortedByDescending { it.second }

    fun monthly(txs: List<TransactionEntity>, end: YearMonth, n: Int): List<Pair<YearMonth, Totals>> =
        (n - 1 downTo 0).map { back ->
            val ym = end.minusMonths(back.toLong())
            val (a, b) = monthBounds(ym)
            ym to totals(txs, a, b)
        }

    /** Per-day totals for [kind]; index 0 is [from]. */
    fun daily(txs: List<TransactionEntity>, from: Long, to: Long, kind: TxType): LongArray {
        val size = (to - from + 1).coerceIn(1, 4000).toInt()
        val out = LongArray(size)
        for (t in txs) {
            if (t.type != kind || t.epochDay < from || t.epochDay > to) continue
            val idx = (t.epochDay - from).toInt()
            if (idx in out.indices) out[idx] += t.amountMinor
        }
        return out
    }

    fun spentByCategory(txs: List<TransactionEntity>, ym: YearMonth): Map<Long, Long> {
        val (a, b) = monthBounds(ym)
        return categoryTotals(txs, a, b, TxType.EXPENSE).toMap()
    }
}

object Recurrence {
    fun occurrence(start: LocalDate, freq: Freq, k: Int): LocalDate = when (freq) {
        Freq.DAILY -> start.plusDays(k.toLong())
        Freq.WEEKLY -> start.plusWeeks(k.toLong())
        // plusMonths from the original start keeps the day-of-month and clamps at month end.
        Freq.MONTHLY -> start.plusMonths(k.toLong())
    }

    /** Occurrence days (epoch days) after [lastGenerated] up to and including [today]. */
    fun due(startEpochDay: Long, freq: Freq, lastGenerated: Long?, today: Long): List<Long> {
        val start = LocalDate.ofEpochDay(startEpochDay)
        val out = ArrayList<Long>()
        var k = 0
        while (k < 20_000) {
            val d = occurrence(start, freq, k).toEpochDay()
            if (d > today) break
            if (lastGenerated == null || d > lastGenerated) out.add(d)
            k++
        }
        return out
    }
}

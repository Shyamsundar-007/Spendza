package com.spendza.app.data

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** Outcome of comparing the spending of one month with the month before it (drives the compact Home insight card). */
sealed interface SpendInsight {
    data class Less(val percent: Int) : SpendInsight
    data class More(val percent: Int) : SpendInsight
    data object Same : SpendInsight

    /** No expenses recorded in the month being shown, so there is nothing to compare. */
    data object NoSpending : SpendInsight

    /** Too few days of the current month have passed for a fair comparison. */
    data object TooEarly : SpendInsight

    /** Nothing was spent in the comparison window of the previous month, so a percentage is undefined. */
    data object NoBaseline : SpendInsight
}

/** Wording for the month being shown ("this month" / "last month", or month names when browsing a past month). */
data class InsightPeriod(val current: String, val previous: String, val previousIn: String)

object SpendInsights {
    /** Days of the current month that must have passed before a percentage is shown. */
    const val MIN_DAYS = 3

    /**
     * Compares expenses of [month] with the month before it, from real transactions only.
     * For the month in progress the previous month is cut at the same day-of-month, so a half-finished month is never
     * measured against a whole one (which would always read as "less"). Past months compare whole months.
     */
    fun compare(txs: List<TransactionEntity>, month: YearMonth, today: LocalDate): SpendInsight {
        val inProgress = month == YearMonth.from(today)
        val (from, monthEnd) = Stats.monthBounds(month)
        val to = if (inProgress) today.toEpochDay() else monthEnd
        val spent = Stats.totals(txs, from, to).expense
        if (spent <= 0L) return SpendInsight.NoSpending
        if (inProgress && today.dayOfMonth < MIN_DAYS) return SpendInsight.TooEarly

        val prev = month.minusMonths(1)
        val prevFrom = prev.atDay(1).toEpochDay()
        val prevTo =
            if (inProgress) prev.atDay(minOf(today.dayOfMonth, prev.lengthOfMonth())).toEpochDay()
            else prev.atEndOfMonth().toEpochDay()
        val before = Stats.totals(txs, prevFrom, prevTo).expense
        if (before <= 0L) return SpendInsight.NoBaseline

        val pct = ((spent - before) * 100.0 / before).roundToInt()
        return when {
            pct == 0 -> SpendInsight.Same
            pct < 0 -> SpendInsight.Less(-pct)
            else -> SpendInsight.More(pct)
        }
    }

    fun period(month: YearMonth, now: YearMonth): InsightPeriod {
        if (month == now) return InsightPeriod("this month", "last month", "last month")
        val prev = name(month.minusMonths(1), now)
        return InsightPeriod("in " + name(month, now), prev, "in $prev")
    }

    private fun name(m: YearMonth, now: YearMonth): String =
        m.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + if (m.year != now.year) " " + m.year else ""

    fun title(i: SpendInsight, p: InsightPeriod): String = when (i) {
        is SpendInsight.Less -> "You spent ${i.percent}% less ${p.current}!"
        is SpendInsight.More -> "You spent ${i.percent}% more ${p.current}"
        SpendInsight.Same -> "Spending is about the same as ${p.previous}"
        SpendInsight.NoSpending -> "No spending recorded ${p.current}"
        SpendInsight.TooEarly -> "Too early to compare"
        SpendInsight.NoBaseline -> "Nothing to compare yet"
    }

    fun subtitle(i: SpendInsight, p: InsightPeriod): String = when (i) {
        is SpendInsight.Less -> "Great job! Keep it up."
        is SpendInsight.More -> "Higher than ${p.previous}. Tap to review."
        SpendInsight.Same -> "Steady spending. Tap for details."
        SpendInsight.NoSpending -> "Add expenses to see how you compare."
        SpendInsight.TooEarly -> "Check back after a few days of spending."
        SpendInsight.NoBaseline -> "No spending ${p.previousIn} to compare with."
    }
}

package com.spendza.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.spendza.app.data.CategoryEntity
import com.spendza.app.data.CurrencyInfo
import com.spendza.app.data.Money
import com.spendza.app.data.RangePreset
import com.spendza.app.data.Stats
import com.spendza.app.data.Totals
import com.spendza.app.data.TransactionEntity
import com.spendza.app.data.TxType
import com.spendza.app.ui.AnimatedAmount
import com.spendza.app.ui.BarPairChart
import com.spendza.app.ui.CategoryBadge
import com.spendza.app.ui.DonutChart
import com.spendza.app.ui.EmptyState
import com.spendza.app.ui.FilterPill
import com.spendza.app.ui.Gap
import com.spendza.app.ui.HGap
import com.spendza.app.ui.LineChart
import com.spendza.app.ui.SectionHeader
import com.spendza.app.ui.SegmentedControl
import com.spendza.app.ui.SkeletonBox
import com.spendza.app.ui.Sp
import com.spendza.app.ui.SpCard
import com.spendza.app.ui.SpProgressBar
import com.spendza.app.ui.StackedBar
import com.spendza.app.ui.enter
import com.spendza.app.ui.monthShort
import com.spendza.app.ui.numStyle
import java.time.LocalDate
import java.time.YearMonth
import java.time.DayOfWeek
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

private val SHORT = DateTimeFormatter.ofPattern("d MMM")
private fun shortDate(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(SHORT)

private data class PeriodRow(val label: String, val totals: Totals)
private data class Trend(val values: List<Long>, val start: String, val end: String)

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier, color: Color = Sp.c.ink) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Sp.c.inkMuted)
        Gap(2)
        Text(value, style = numStyle(19), color = color, maxLines = 1)
    }
}

@Composable
fun AnalyticsScreen(txs: List<TransactionEntity>?, cats: List<CategoryEntity>?, cur: CurrencyInfo) {
    val c = Sp.c
    var presetIdx by rememberSaveable { mutableStateOf(1) }
    var summaryIdx by rememberSaveable { mutableStateOf(0) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Text("Insights", style = MaterialTheme.typography.headlineMedium, color = c.ink, modifier = Modifier.padding(top = 12.dp))
        Gap(14)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RangePreset.entries.forEachIndexed { i, p -> FilterPill(p.label, i == presetIdx, { presetIdx = i }) }
        }
        Gap(16)

        if (txs == null || cats == null) {
            SkeletonBox(Modifier.fillMaxWidth().height(150.dp))
            Gap(14)
            SkeletonBox(Modifier.fillMaxWidth().height(280.dp))
            return@Column
        }
        if (txs.isEmpty()) {
            EmptyState(Icons.Outlined.Insights, "Nothing to analyse yet", "Add a few transactions and your charts will appear here.")
            return@Column
        }

        val catMap = remember(cats) { cats.associateBy { it.id } }
        val preset = RangePreset.entries[presetIdx]
        val today = remember { LocalDate.now() }
        val todayEpoch = today.toEpochDay()
        val earliest = remember(txs) { txs.minOfOrNull { it.epochDay } }
        val (from, to) = remember(preset, earliest) { preset.resolve(today, earliest) }
        val totals = remember(txs, from, to) { Stats.totals(txs, from, to) }
        val expenseByCat = remember(txs, from, to) { Stats.categoryTotals(txs, from, to, TxType.EXPENSE) }
        val incomeByCat = remember(txs, from, to) { Stats.categoryTotals(txs, from, to, TxType.INCOME) }
        val largest = remember(txs, from, to) {
            txs.filter { it.type == TxType.EXPENSE && it.epochDay in from..to }.maxByOrNull { it.amountMinor }
        }
        val elapsed = (minOf(to, todayEpoch) - from + 1).coerceAtLeast(1)
        val avg = totals.expense / elapsed
        val savings = if (totals.income > 0) ((totals.net * 100.0) / totals.income).roundToInt() else null

        Text(
            if (preset == RangePreset.ALL) "All time" else shortDate(from) + " \u2013 " + shortDate(to),
            style = MaterialTheme.typography.labelMedium, color = c.inkMuted,
        )
        Gap(8)

        // Financial overview
        SpCard(Modifier.enter(0)) {
            Column(Modifier.padding(18.dp)) {
                Text("Net result", style = MaterialTheme.typography.labelLarge, color = c.inkMuted)
                Gap(4)
                AnimatedAmount(totals.net, cur, numStyle(32), if (totals.net >= 0) c.income else c.expense)
                Gap(4)
                Text(
                    when {
                        savings == null -> "No income recorded in this period"
                        savings >= 0 -> "You kept $savings% of your income"
                        else -> "You spent ${-savings}% more than you earned"
                    },
                    style = MaterialTheme.typography.bodyMedium, color = c.inkMuted,
                )
                Gap(16)
                HorizontalDivider(color = c.border)
                Gap(14)
                Row {
                    Stat("Income", Money.format(totals.income, cur, false), Modifier.weight(1f), c.income)
                    Stat("Spent", Money.format(totals.expense, cur, false), Modifier.weight(1f))
                    Stat("Per day", Money.format(avg, cur, false), Modifier.weight(1f))
                }
                if (largest != null) {
                    Gap(14)
                    Text(
                        "Largest expense: " + Money.format(largest.amountMinor, cur, false) + " on " +
                            (catMap[largest.categoryId]?.name ?: "Other") + ", " + shortDate(largest.epochDay),
                        style = MaterialTheme.typography.bodySmall, color = c.inkMuted,
                    )
                }
            }
        }
        Gap(14)

        // Category breakdown
        SpCard(Modifier.enter(1)) {
            Column(Modifier.padding(18.dp)) {
                SectionHeader("Spending by category")
                Gap(12)
                if (expenseByCat.isEmpty()) {
                    Text("No expenses in this period.", style = MaterialTheme.typography.bodyMedium, color = c.inkMuted)
                } else {
                    val total = expenseByCat.sumOf { it.second }
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        DonutChart(
                            expenseByCat.map { (id, v) -> v.toFloat() to Color(catMap[id]?.color ?: 0xFF8A8F87L) },
                            Modifier.width(210.dp),
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Spent", style = MaterialTheme.typography.labelMedium, color = c.inkMuted)
                                AnimatedAmount(total, cur, numStyle(22), c.ink, decimals = false)
                            }
                        }
                    }
                    Gap(12)
                    expenseByCat.forEachIndexed { i, (id, v) ->
                        val cat = catMap[id]
                        val frac = v.toFloat() / total
                        Column(Modifier.padding(vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = c.inkMuted, modifier = Modifier.width(18.dp))
                                CategoryBadge(cat, 34.dp)
                                HGap(12)
                                Column(Modifier.weight(1f)) {
                                    Text(cat?.name ?: "Other", style = MaterialTheme.typography.titleSmall, color = c.ink)
                                    Text("${(frac * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
                                }
                                Text(Money.format(v, cur), style = numStyle(16), color = c.ink)
                            }
                            Gap(6)
                            SpProgressBar(frac, Color(cat?.color ?: 0xFF8A8F87L), Modifier.padding(start = 30.dp), 5.dp)
                        }
                    }
                }
            }
        }
        Gap(14)

        // Income sources
        if (incomeByCat.isNotEmpty()) {
            SpCard(Modifier.enter(2)) {
                Column(Modifier.padding(18.dp)) {
                    SectionHeader("Income by type")
                    Gap(12)
                    StackedBar(incomeByCat.map { (id, v) -> v.toFloat() to Color(catMap[id]?.color ?: 0xFF8A8F87L) })
                    Gap(8)
                    incomeByCat.forEach { (id, v) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            CategoryBadge(catMap[id], 34.dp)
                            HGap(12)
                            Text(catMap[id]?.name ?: "Other", style = MaterialTheme.typography.titleSmall, color = c.ink, modifier = Modifier.weight(1f))
                            Text(Money.format(v, cur), style = numStyle(16), color = c.income)
                        }
                    }
                }
            }
            Gap(14)
        }

        // Income vs expense by month
        val monthly = remember(txs) { Stats.monthly(txs, YearMonth.now(), 6) }
        SpCard(Modifier.enter(3)) {
            Column(Modifier.padding(18.dp)) {
                SectionHeader("Income vs expenses")
                Gap(4)
                Text("Last 6 months", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
                Gap(14)
                BarPairChart(monthly.map { monthShort(it.first) }, monthly.map { it.second.income }, monthly.map { it.second.expense })
            }
        }
        Gap(14)

        // Spending trend
        val end = minOf(to, todayEpoch).coerceAtLeast(from)
        val trend = remember(txs, from, end) {
            if (end - from + 1 <= 62) {
                Trend(Stats.daily(txs, from, end, TxType.EXPENSE).toList(), shortDate(from), shortDate(end))
            } else {
                val endYm = YearMonth.from(LocalDate.ofEpochDay(end))
                val startYm = YearMonth.from(LocalDate.ofEpochDay(from))
                val n = (ChronoUnit.MONTHS.between(startYm, endYm).toInt() + 1).coerceIn(2, 24)
                val s = Stats.monthly(txs, endYm, n)
                Trend(s.map { it.second.expense }, monthShort(s.first().first) + " " + s.first().first.year, monthShort(s.last().first) + " " + s.last().first.year)
            }
        }
        SpCard(Modifier.enter(4)) {
            Column(Modifier.padding(18.dp)) {
                SectionHeader("Spending trend")
                Gap(14)
                if (trend.values.size < 2) {
                    Text("Not enough days yet to draw a trend.", style = MaterialTheme.typography.bodyMedium, color = c.inkMuted)
                } else {
                    LineChart(trend.values, c.brand, Modifier.height(130.dp))
                    Gap(6)
                    Row {
                        Text(trend.start, style = MaterialTheme.typography.labelSmall, color = c.inkMuted, modifier = Modifier.weight(1f))
                        Text(trend.end, style = MaterialTheme.typography.labelSmall, color = c.inkMuted)
                    }
                }
            }
        }
        Gap(14)

        // Daily / weekly / monthly summaries
        val rows = remember(txs, summaryIdx) {
            when (summaryIdx) {
                0 -> (0..6).map { back ->
                    val d = today.minusDays(back.toLong())
                    PeriodRow(if (back == 0) "Today" else if (back == 1) "Yesterday" else d.format(DateTimeFormatter.ofPattern("EEE, d MMM")), Stats.totals(txs, d.toEpochDay(), d.toEpochDay()))
                }
                1 -> (0..5).map { back ->
                    val start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(back.toLong())
                    PeriodRow(
                        (if (back == 0) "This week" else start.format(SHORT) + " \u2013 " + start.plusDays(6).format(SHORT)),
                        Stats.totals(txs, start.toEpochDay(), start.plusDays(6).toEpochDay()),
                    )
                }
                else -> Stats.monthly(txs, YearMonth.now(), 6).reversed().map { (ym, t) ->
                    PeriodRow(ym.format(DateTimeFormatter.ofPattern("MMMM yyyy")), t)
                }
            }
        }
        SpCard(Modifier.enter(5)) {
            Column(Modifier.padding(18.dp)) {
                SectionHeader("Summaries")
                Gap(12)
                SegmentedControl(listOf("Daily", "Weekly", "Monthly"), summaryIdx, { summaryIdx = it })
                Gap(6)
                rows.forEachIndexed { i, r ->
                    if (i > 0) HorizontalDivider(color = c.border)
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(r.label, style = MaterialTheme.typography.bodyMedium, color = c.ink, modifier = Modifier.weight(1f))
                        Column(horizontalAlignment = Alignment.End) {
                            Text("\u2212" + Money.format(r.totals.expense, cur, false), style = MaterialTheme.typography.titleSmall, color = c.ink)
                            if (r.totals.income > 0) Text("+" + Money.format(r.totals.income, cur, false), style = MaterialTheme.typography.bodySmall, color = c.income)
                        }
                    }
                }
            }
        }
        Gap(110)
    }
}

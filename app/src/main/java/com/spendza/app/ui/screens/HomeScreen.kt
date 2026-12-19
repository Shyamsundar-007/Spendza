package com.spendza.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Autorenew
import com.spendza.app.data.BudgetLevel
import com.spendza.app.data.IntelInput
import com.spendza.app.data.Intelligence

import androidx.compose.material.icons.outlined.Settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spendza.app.R
import com.spendza.app.data.BudgetEntity
import com.spendza.app.data.CategoryEntity
import com.spendza.app.data.CurrencyInfo
import com.spendza.app.data.OVERALL_BUDGET_ID
import com.spendza.app.data.Money
import com.spendza.app.data.Stats
import com.spendza.app.data.TransactionEntity
import com.spendza.app.data.TxType
import com.spendza.app.ui.AnimatedAmount
import com.spendza.app.ui.BarPairChart
import com.spendza.app.ui.CategoryBadge
import com.spendza.app.ui.EmptyState
import com.spendza.app.ui.Gap
import com.spendza.app.ui.HGap
import com.spendza.app.ui.SectionHeader
import com.spendza.app.ui.SkeletonBox
import com.spendza.app.ui.Sp
import com.spendza.app.ui.SpButton
import com.spendza.app.ui.SpCard
import com.spendza.app.ui.SpProgressBar
import com.spendza.app.ui.StackedBar
import com.spendza.app.ui.TxRow
import com.spendza.app.ui.enter
import com.spendza.app.ui.monthLabel
import com.spendza.app.ui.monthShort
import com.spendza.app.ui.numStyle
import com.spendza.app.ui.pressable
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun budgetColor(frac: Float): Color {
    val c = Sp.c
    return when {
        frac >= 1f -> c.expense
        frac >= 0.8f -> c.warning
        else -> c.brand
    }
}

@Composable
fun MonthSelector(month: YearMonth, onMonth: (YearMonth) -> Unit) {
    val c = Sp.c
    val now = YearMonth.now()
    Row(
        Modifier.clip(RoundedCornerShape(12.dp)).background(c.surface).border(1.dp, c.border, RoundedCornerShape(12.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.ChevronLeft, "Previous month", tint = c.ink,
            modifier = Modifier.size(38.dp).pressable(haptic = true) { onMonth(month.minusMonths(1)) }.padding(7.dp),
        )
        AnimatedContent(
            targetState = month,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(260)) { it * dir / 2 } + fadeIn(tween(260))) togetherWith
                    (slideOutHorizontally(tween(200)) { -it * dir / 2 } + fadeOut(tween(160)))
            },
            label = "month",
        ) { m ->
            Text(
                m.format(DateTimeFormatter.ofPattern("MMM yyyy")), style = MaterialTheme.typography.labelLarge,
                color = c.ink, textAlign = TextAlign.Center, modifier = Modifier.width(84.dp),
            )
        }
        Icon(
            Icons.Outlined.ChevronRight, "Next month",
            tint = if (month < now) c.ink else c.inkMuted.copy(alpha = 0.4f),
            modifier = Modifier.size(38.dp).pressable(enabled = month < now, haptic = true) { onMonth(month.plusMonths(1)) }.padding(7.dp),
        )
    }
}

@Composable
private fun HeroStat(label: String, amount: Long, cur: CurrencyInfo, icon: ImageVector, modifier: Modifier) {
    val c = Sp.c
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(c.onBrand.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = c.onBrand, modifier = Modifier.size(14.dp))
            }
            HGap(8)
            Text(label, style = MaterialTheme.typography.labelMedium, color = c.onBrand.copy(alpha = 0.75f))
        }
        Gap(6)
        AnimatedAmount(amount, cur, numStyle(20), c.onBrand, decimals = false)
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        HGap(6)
        Text(label, style = MaterialTheme.typography.labelMedium, color = Sp.c.inkMuted)
    }
}

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    val c = Sp.c
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = c.inkMuted)
        Gap(2)
        Text(value, style = numStyle(18), color = c.ink, maxLines = 1)
    }
}

@Composable
private fun ShortcutCard(label: String, sub: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val c = Sp.c
    SpCard(modifier.pressable(haptic = true, onClick = onClick)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(c.brandSoft), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = c.brand, modifier = Modifier.size(20.dp))
            }
            HGap(10)
            Column {
                Text(label, style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 1)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = c.inkMuted, maxLines = 1)
            }
        }
    }
}

@Composable
fun HomeScreen(
    txs: List<TransactionEntity>?, cats: List<CategoryEntity>?, budgets: List<BudgetEntity>?, cur: CurrencyInfo,
    month: YearMonth, onMonth: (YearMonth) -> Unit, onOpenTx: (TransactionEntity) -> Unit,
    onSeeAll: () -> Unit, onSeeAnalytics: () -> Unit, onAdd: () -> Unit, onSettings: () -> Unit,
    onIntelligence: () -> Unit, onSubscriptions: () -> Unit, onEmis: () -> Unit,
) {
    val c = Sp.c
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.spendza_logo), "Spendza logo", Modifier.size(44.dp))
            Text(
                "Spendza", style = MaterialTheme.typography.headlineSmall, color = c.ink,
                modifier = Modifier.padding(start = 10.dp).weight(1f),
            )
            Icon(
                Icons.Outlined.Settings, "Settings", tint = c.ink,
                modifier = Modifier.size(44.dp).pressable(haptic = true, onClick = onSettings).padding(10.dp),
            )
        }
        Gap(10)
        MonthSelector(month, onMonth)
        Gap(14)

        if (txs == null || cats == null || budgets == null) {
            SkeletonBox(Modifier.fillMaxWidth().height(176.dp), 22.dp)
            Gap(14)
            SkeletonBox(Modifier.fillMaxWidth().height(150.dp))
            Gap(14)
            SkeletonBox(Modifier.fillMaxWidth().height(210.dp))
            return@Column
        }

        val catMap = remember(cats) { cats.associateBy { it.id } }
        val (from, to) = Stats.monthBounds(month)
        val monthTotals = remember(txs, month) { Stats.totals(txs, from, to) }
        val allTime = remember(txs) { Stats.allTime(txs) }
        val prevExpense = remember(txs, month) {
            val (a, b) = Stats.monthBounds(month.minusMonths(1))
            Stats.totals(txs, a, b).expense
        }
        val catTotals = remember(txs, month) { Stats.categoryTotals(txs, from, to, TxType.EXPENSE) }
        val series = remember(txs, month) { Stats.monthly(txs, month, 6) }
        val overall = budgets.firstOrNull { it.categoryId == OVERALL_BUDGET_ID }

        // Balance hero
        Column(Modifier.fillMaxWidth().enter(0).clip(RoundedCornerShape(22.dp)).background(c.brand).padding(22.dp)) {
            Text("Available balance", style = MaterialTheme.typography.labelLarge, color = c.onBrand.copy(alpha = 0.72f))
            Gap(6)
            AnimatedAmount(allTime.net, cur, numStyle(42), c.onBrand)
            Gap(22)
            Row {
                HeroStat("Income \u00B7 " + monthLabel(month).substringBefore(' ').take(3), monthTotals.income, cur, Icons.Outlined.ArrowDownward, Modifier.weight(1f))
                HeroStat("Spent \u00B7 " + monthLabel(month).substringBefore(' ').take(3), monthTotals.expense, cur, Icons.Outlined.ArrowUpward, Modifier.weight(1f))
            }
        }
        Gap(14)

        // Month overview
        SpCard(Modifier.enter(1)) {
            Column(Modifier.padding(18.dp)) {
                Text("Spent in " + monthLabel(month), style = MaterialTheme.typography.labelLarge, color = c.inkMuted)
                Gap(4)
                AnimatedAmount(monthTotals.expense, cur, numStyle(30), c.ink)
                Gap(4)
                val spent = monthTotals.expense
                val delta: String
                val deltaColor: Color
                if (prevExpense <= 0L) {
                    delta = "No spending last month to compare"; deltaColor = c.inkMuted
                } else {
                    val pct = ((spent - prevExpense) * 100.0 / prevExpense).roundToInt()
                    delta = when {
                        pct == 0 -> "Same as last month"
                        pct < 0 -> "${-pct}% less than last month"
                        else -> "$pct% more than last month"
                    }
                    deltaColor = if (pct <= 0) c.income else c.expense
                }
                Text(delta, style = MaterialTheme.typography.bodyMedium, color = deltaColor)
                if (overall != null) {
                    Gap(16)
                    val frac = spent.toFloat() / overall.amountMinor
                    SpProgressBar(frac, budgetColor(frac))
                    Gap(6)
                    Text(
                        Money.format(spent, cur, false) + " of " + Money.format(overall.amountMinor, cur, false) + " budget",
                        style = MaterialTheme.typography.bodySmall, color = c.inkMuted,
                    )
                }
                Gap(16)
                HorizontalDivider(color = c.border)
                Gap(14)
                val days = if (month == YearMonth.now()) LocalDate.now().dayOfMonth else month.lengthOfMonth()
                Row {
                    MiniStat("Daily average", Money.format(spent / days, cur, false), Modifier.weight(1f))
                    MiniStat("Net this month", Money.format(monthTotals.net, cur, false), Modifier.weight(1f))
                }
            }
        }
        Gap(14)

        // Left to spend, daily limit and one insight (current month only)
        if (month == YearMonth.now()) {
            val intel = remember(txs, cats, budgets) { IntelInput(txs, cats, budgets, emptyList(), emptyList(), LocalDate.now()) }
            val daily = remember(intel) { Intelligence.dailyLimit(intel) }
            val insight = remember(intel) {
                val a = Intelligence.categoryAlerts(intel).firstOrNull { it.level != BudgetLevel.OK || it.onPaceToExceed }
                val p = Intelligence.prediction(intel)
                a?.message ?: if (p.enoughData && p.willOverspend == true) p.explanation else null
            }
            SpCard(Modifier.enter(2)) {
                Column(Modifier.padding(18.dp)) {
                    if (daily.hasBudget) {
                        Row {
                            Column(Modifier.weight(1f)) {
                                Text("Remaining budget", style = MaterialTheme.typography.labelMedium, color = c.inkMuted)
                                Gap(2)
                                Text(
                                    Money.format(daily.remainingMinor, cur, false), style = numStyle(22), maxLines = 1,
                                    color = if (daily.remainingMinor < 0) c.expense else c.ink,
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text("Safe to spend today", style = MaterialTheme.typography.labelMedium, color = c.inkMuted)
                                Gap(2)
                                Text(
                                    if (daily.overBudget) "Over budget" else Money.format(daily.perDayMinor, cur, false),
                                    style = numStyle(22), maxLines = 1, color = if (daily.overBudget) c.expense else c.ink,
                                )
                            }
                        }
                    } else {
                        Text("Set a monthly budget in the Budgets tab to see what is left and a safe daily limit.", style = MaterialTheme.typography.bodyMedium, color = c.inkMuted)
                    }
                    if (insight != null) {
                        Gap(12)
                        HorizontalDivider(color = c.border)
                        Gap(10)
                        Text(insight, style = MaterialTheme.typography.bodySmall, color = c.ink)
                    }
                    Gap(10)
                    Text(
                        "More insights", style = MaterialTheme.typography.labelLarge, color = c.brand,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).pressable(onClick = onIntelligence).padding(vertical = 4.dp),
                    )
                }
            }
            Gap(14)
        }

        // Shortcuts
        Row(Modifier.enter(2), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ShortcutCard("Subscriptions", "Bills and renewals", Icons.Outlined.Autorenew, Modifier.weight(1f), onSubscriptions)
            ShortcutCard("EMIs", "Loans and debt", Icons.Outlined.AccountBalance, Modifier.weight(1f), onEmis)
        }
        Gap(14)

        // Income vs expense
        SpCard(Modifier.enter(2)) {
            Column(Modifier.padding(18.dp)) {
                SectionHeader("Income vs expenses", "Insights", onSeeAnalytics)
                Gap(6)
                Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                    LegendDot(c.income, "Income")
                    LegendDot(c.expense, "Expenses")
                }
                Gap(14)
                BarPairChart(
                    series.map { monthShort(it.first) }, series.map { it.second.income }, series.map { it.second.expense },
                )
            }
        }
        Gap(14)

        // Category overview
        SpCard(Modifier.enter(3)) {
            Column(Modifier.padding(18.dp)) {
                SectionHeader("Where it went")
                Gap(10)
                if (catTotals.isEmpty()) {
                    Text("No expenses recorded in " + monthLabel(month) + ".", style = MaterialTheme.typography.bodyMedium, color = c.inkMuted)
                } else {
                    val total = catTotals.sumOf { it.second }
                    val top = catTotals.take(6)
                    val rest = total - top.sumOf { it.second }
                    val slices = top.map { (id, v) -> v.toFloat() to Color(catMap[id]?.color ?: 0xFF8A8F87L) } +
                        (if (rest > 0) listOf(rest.toFloat() to c.inkMuted.copy(alpha = 0.4f)) else emptyList())
                    StackedBar(slices)
                    Gap(8)
                    catTotals.take(4).forEach { (id, v) ->
                        val cat = catMap[id]
                        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            CategoryBadge(cat, 36.dp)
                            HGap(12)
                            Column(Modifier.weight(1f)) {
                                Text(cat?.name ?: "Other", style = MaterialTheme.typography.titleSmall, color = c.ink)
                                Text("${(v * 100.0 / total).roundToInt()}% of spending", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
                            }
                            Text(Money.format(v, cur), style = numStyle(16), color = c.ink)
                        }
                    }
                }
            }
        }
        Gap(14)

        // Recent
        Column(Modifier.enter(4)) {
            SectionHeader("Recent transactions", if (txs.isNotEmpty()) "See all" else null, onSeeAll)
            Gap(8)
            if (txs.isEmpty()) {
                SpCard {
                    EmptyState(
                        Icons.Outlined.AccountBalanceWallet, "A clean slate",
                        "Add your first expense or income and this dashboard comes alive.",
                        action = { SpButton("Add transaction", onAdd, icon = Icons.Outlined.Add) },
                    )
                }
            } else {
                SpCard {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        txs.take(5).forEachIndexed { i, t ->
                            if (i > 0) HorizontalDivider(color = c.border)
                            TxRow(t, catMap[t.categoryId], cur, { onOpenTx(t) })
                        }
                    }
                }
            }
        }
        Gap(110)
    }
}

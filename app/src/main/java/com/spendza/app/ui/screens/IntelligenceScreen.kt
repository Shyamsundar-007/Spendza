package com.spendza.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.spendza.app.data.Assistant
import com.spendza.app.data.BudgetEntity
import com.spendza.app.data.BudgetLevel
import com.spendza.app.data.CategoryAlert
import com.spendza.app.data.CategoryEntity
import com.spendza.app.data.CategoryInsight
import com.spendza.app.data.Currencies
import com.spendza.app.data.DailyLimit
import com.spendza.app.data.HealthScore
import com.spendza.app.data.IntelBundle
import com.spendza.app.data.IntelBundleBuilder
import com.spendza.app.data.IntelInput
import com.spendza.app.data.LoanEntity
import com.spendza.app.data.Money
import com.spendza.app.data.Prediction
import com.spendza.app.data.Prefs
import com.spendza.app.data.RecurringCandidate
import com.spendza.app.data.Report
import com.spendza.app.data.SavingTip
import com.spendza.app.data.SubscriptionEntity
import com.spendza.app.data.TransactionEntity
import com.spendza.app.data.UnusualResult
import com.spendza.app.ui.Gap
import com.spendza.app.ui.HGap
import com.spendza.app.ui.SegmentedControl
import com.spendza.app.ui.SkeletonBox
import com.spendza.app.ui.Sp
import com.spendza.app.ui.SpButton
import com.spendza.app.ui.SpCard
import com.spendza.app.ui.SpProgressBar
import com.spendza.app.ui.numStyle
import com.spendza.app.ui.pressable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private val DAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")
private fun rupee(minor: Long) = Money.format(minor, Currencies.INR, decimals = minor % 100L != 0L)

@Composable
fun IntelligenceScreen(
    txs: List<TransactionEntity>?, cats: List<CategoryEntity>?, budgets: List<BudgetEntity>?,
    subs: List<SubscriptionEntity>?, loans: List<LoanEntity>?, linked: Set<Long>, prefs: Prefs,
    onWarnPct: (Int) -> Unit, onConfirm: (RecurringCandidate) -> Unit, onDismiss: (String) -> Unit,
    onAssistant: () -> Unit, onSubscriptions: () -> Unit, onEmis: () -> Unit,
) {
    val c = Sp.c
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Intelligence", style = MaterialTheme.typography.headlineMedium, color = c.ink)
                Text(
                    "Private insights from your own data. Nothing leaves this phone.",
                    style = MaterialTheme.typography.bodySmall, color = c.inkMuted,
                )
            }
            HGap(8)
            Box(
                Modifier.size(44.dp).pressable(haptic = true, onClick = onAssistant).clip(CircleShape).background(c.brandSoft),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.ChatBubbleOutline, "Ask Spendza", tint = c.brand, modifier = Modifier.size(22.dp)) }
        }
        if (txs == null || cats == null || budgets == null || subs == null || loans == null) {
            IntelSkeleton()
            return@Column
        }
        val input = remember(txs, cats, budgets, subs, loans, linked, prefs.warnPct) {
            IntelInput(txs, cats, budgets, subs, loans, LocalDate.now(), prefs.warnPct, linked)
        }
        val dismissed = prefs.dismissedRecurring
        val bundle by produceState<IntelBundle?>(null, input, dismissed) {
            value = withContext(Dispatchers.Default) { IntelBundleBuilder.build(input, dismissed) }
        }
        val b = bundle
        if (b == null) {
            IntelSkeleton()
            return@Column
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "health") { HealthCard(b.health) }
            item(key = "daily") { DailyCard(b.daily) }
            item(key = "forecast") { ForecastCard(b.prediction) }
            item(key = "alerts") { AlertsCard(b.alerts, prefs.warnPct, onWarnPct) }
            item(key = "unusual") { UnusualCard(b.unusual) }
            item(key = "recurring") { RecurringCard(b.recurring.take(5), onConfirm, onDismiss, onSubscriptions) }
            item(key = "tips") { TipsCard(b.tips) }
            item(key = "insights") { InsightsCard(b.insights) }
            item(key = "summary") { SummaryCard(b.weekly, b.monthly) }
            item(key = "debt") { DebtCard(b, onEmis) }
            item(key = "assistant") { AssistantCard(onAssistant) }
        }
    }
}

@Composable
private fun IntelSkeleton() {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        SkeletonBox(Modifier.fillMaxWidth().height(170.dp))
        Gap(12)
        SkeletonBox(Modifier.fillMaxWidth().height(110.dp))
        Gap(12)
        SkeletonBox(Modifier.fillMaxWidth().height(150.dp))
    }
}

// ---------- small building blocks ----------

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, color = Sp.c.ink)

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = Sp.c.inkMuted, modifier = modifier)

@Composable
private fun Pill(text: String, color: Color) {
    Box(Modifier.clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

@Composable
private fun SmallAction(label: String, filled: Boolean, onClick: () -> Unit) {
    val c = Sp.c
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.clip(shape).pressable(haptic = true, onClick = onClick)
            .background(if (filled) c.brand else Color.Transparent)
            .then(if (filled) Modifier else Modifier.border(1.dp, c.border, shape))
            .padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.labelLarge, color = if (filled) c.onBrand else c.ink) }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    val c = Sp.c
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = c.inkMuted)
        Gap(2)
        Text(value, style = numStyle(16), color = c.ink, maxLines = 1)
    }
}

@Composable
private fun scoreColor(score: Int): Color {
    val c = Sp.c
    return when {
        score >= 80 -> c.income
        score >= 60 -> c.brand
        score >= 40 -> c.warning
        else -> c.expense
    }
}

// ---------- 1. health score ----------

@Composable
private fun HealthCard(h: HealthScore) {
    val c = Sp.c
    SpCard {
        Column(Modifier.padding(16.dp)) {
            Text("Financial health", style = MaterialTheme.typography.labelMedium, color = c.inkMuted)
            Gap(4)
            val score = h.score
            if (h.enoughData && score != null) {
                val col = scoreColor(score)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$score", style = numStyle(44), color = c.ink)
                    Text(" / 100", style = MaterialTheme.typography.bodyMedium, color = c.inkMuted, modifier = Modifier.padding(top = 14.dp))
                    Box(Modifier.weight(1f))
                    Pill(h.band, col)
                }
                Gap(8)
                SpProgressBar(score / 100f, col, height = 10.dp)
            } else {
                Text(h.band, style = MaterialTheme.typography.titleMedium, color = c.ink)
            }
            Gap(8)
            Muted(h.summary)
            h.components.forEach { comp ->
                Gap(14)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(comp.name, style = MaterialTheme.typography.titleSmall, color = c.ink, modifier = Modifier.weight(1f))
                    Text(
                        comp.score?.toString() ?: "Not scored", style = MaterialTheme.typography.labelLarge, color = c.inkMuted,
                    )
                }
                val s = comp.score
                if (s != null) {
                    Gap(4)
                    SpProgressBar(s / 100f, scoreColor(s), height = 6.dp)
                }
                Gap(4)
                Muted(comp.explanation)
            }
        }
    }
}

// ---------- 2. daily limit ----------

@Composable
private fun DailyCard(d: DailyLimit) {
    val c = Sp.c
    SpCard {
        Column(Modifier.padding(16.dp)) {
            Text("Safe to spend today", style = MaterialTheme.typography.labelMedium, color = c.inkMuted)
            if (d.hasBudget) {
                Gap(4)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        if (d.overBudget) "Over budget" else rupee(d.perDayMinor),
                        style = numStyle(32), color = if (d.overBudget) c.expense else c.ink,
                    )
                    if (!d.overBudget) {
                        Text(" a day", style = MaterialTheme.typography.bodyMedium, color = c.inkMuted, modifier = Modifier.padding(bottom = 5.dp))
                    }
                }
                Gap(10)
                val frac = if (d.budgetMinor > 0) d.spentMinor.toFloat() / d.budgetMinor else 0f
                SpProgressBar(frac, budgetColor(frac))
            }
            Gap(8)
            Muted(d.explanation)
        }
    }
}

// ---------- 3. month prediction ----------

@Composable
private fun ForecastCard(p: Prediction) {
    val c = Sp.c
    SpCard {
        Column(Modifier.padding(16.dp)) {
            Text("Month-end forecast", style = MaterialTheme.typography.labelMedium, color = c.inkMuted)
            if (p.enoughData) {
                Gap(4)
                Text(rupee(p.projectedMinor), style = numStyle(32), color = c.ink)
                val over = p.willOverspend
                if (over != null) {
                    Gap(6)
                    Pill(if (over) "Likely over budget" else "On track", if (over) c.expense else c.income)
                }
                Gap(12)
                Row {
                    Stat("Spent so far", rupee(p.spentMinor), Modifier.weight(1f))
                    Stat("Per day", rupee(p.avgPerDayMinor), Modifier.weight(1f))
                }
            }
            Gap(8)
            Muted(p.explanation)
        }
    }
}

// ---------- 4. budget warnings ----------

@Composable
private fun AlertsCard(alerts: List<CategoryAlert>, warnPct: Int, onWarnPct: (Int) -> Unit) {
    val c = Sp.c
    val options = listOf(70, 80, 90)
    val sel = options.indices.minByOrNull { abs(options[it] - warnPct) } ?: 1
    val flagged = alerts.filter { it.level != BudgetLevel.OK || it.onPaceToExceed }
    SpCard {
        Column(Modifier.padding(16.dp)) {
            Title("Budget warnings")
            Gap(4)
            Muted("Warn me when a category budget reaches")
            Gap(8)
            SegmentedControl(options.map { "$it%" }, sel, { onWarnPct(options[it]) })
            Gap(12)
            when {
                alerts.isEmpty() -> Muted("Set category budgets in the Budgets tab to get warnings here.")
                flagged.isEmpty() -> Muted("All ${alerts.size} category budgets are below $warnPct% and on pace to stay within their limits.")
                else -> flagged.forEachIndexed { idx, a ->
                    if (idx > 0) Gap(14)
                    val col = if (a.level == BudgetLevel.EXCEEDED) c.expense else c.warning
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(a.name, style = MaterialTheme.typography.titleSmall, color = c.ink, modifier = Modifier.weight(1f))
                        Text("${a.pct}%", style = MaterialTheme.typography.labelLarge, color = col)
                    }
                    Gap(4)
                    SpProgressBar(a.pct / 100f, col, height = 6.dp)
                    Gap(4)
                    Muted(a.message)
                }
            }
        }
    }
}

// ---------- 5. unusual spending ----------

@Composable
private fun UnusualCard(u: UnusualResult) {
    val c = Sp.c
    SpCard {
        Column(Modifier.padding(16.dp)) {
            Title("Unusual spending")
            Gap(8)
            if (!u.enoughHistory) {
                Muted(u.note ?: "This needs about 30 days of spending history.")
            } else if (u.flags.isEmpty()) {
                Text("Nothing looks out of the ordinary this month.", style = MaterialTheme.typography.bodyMedium, color = c.ink)
                u.note?.let { Gap(4); Muted(it) }
            } else {
                u.flags.forEachIndexed { idx, f ->
                    if (idx > 0) Gap(12)
                    Text(f.title, style = MaterialTheme.typography.titleSmall, color = c.ink)
                    Muted(f.detail)
                }
                u.note?.let { Gap(8); Muted(it) }
            }
        }
    }
}

// ---------- 6. detected subscriptions ----------

@Composable
private fun RecurringCard(
    list: List<RecurringCandidate>, onConfirm: (RecurringCandidate) -> Unit, onDismiss: (String) -> Unit, onSubscriptions: () -> Unit,
) {
    val c = Sp.c
    SpCard {
        Column(Modifier.padding(16.dp)) {
            Title("Possible subscriptions")
            Gap(4)
            if (list.isEmpty()) {
                Muted("No repeating payments found yet. Spendza looks for payments with the same note and about the same amount that repeat every month or year.")
            } else {
                Muted("These payments repeat in your transactions. Adding one creates a subscription with a reminder. Your past payments stay as they are.")
                list.forEach { cand ->
                    Gap(14)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(cand.label, style = MaterialTheme.typography.titleSmall, color = c.ink, modifier = Modifier.weight(1f), maxLines = 1)
                        Text(
                            rupee(cand.amountMinor) + " \u00B7 " + cand.freq.label,
                            style = MaterialTheme.typography.labelLarge, color = c.ink,
                        )
                    }
                    Muted(cand.evidence)
                    Gap(8)
                    Row {
                        SmallAction("Add subscription", true) { onConfirm(cand) }
                        HGap(8)
                        SmallAction("Not a subscription", false) { onDismiss(cand.key) }
                    }
                }
            }
            Gap(12)
            SmallAction("Manage subscriptions", false, onSubscriptions)
        }
    }
}

// ---------- 7. savings tips ----------

@Composable
private fun TipsCard(tips: List<SavingTip>) {
    val c = Sp.c
    SpCard {
        Column(Modifier.padding(16.dp)) {
            Title("Ways to save")
            Gap(8)
            if (tips.isEmpty()) {
                Muted("No clear savings opportunities yet. Suggestions appear once there is enough spending history to back them up.")
            } else {
                tips.forEachIndexed { idx, t ->
                    if (idx > 0) Gap(14)
                    Text(t.title, style = MaterialTheme.typography.titleSmall, color = c.ink)
                    Text(t.detail, style = MaterialTheme.typography.bodyMedium, color = c.ink)
                    Muted(t.evidence)
                    if (t.monthlySavingMinor > 0) {
                        Gap(6)
                        Pill("Could save about ${rupee(t.monthlySavingMinor)} a month", c.income)
                    }
                }
            }
        }
    }
}

// ---------- 8. category insights ----------

private fun changeText(ci: CategoryInsight): String {
    val ch = ci.changePct
    return when {
        ch == null -> "No spending here in the same days last month"
        ch == 0 -> "Same as the same days last month"
        ch > 0 -> "+$ch% vs the same days last month"
        else -> "$ch% vs the same days last month"
    }
}

@Composable
private fun InsightsCard(insights: List<CategoryInsight>) {
    val c = Sp.c
    val shown = insights.filter { it.thisMonthMinor > 0 || it.lastMonthMinor > 0 }.sortedByDescending { it.thisMonthMinor }.take(6)
    val mx = (shown.maxOfOrNull { it.thisMonthMinor } ?: 1L).coerceAtLeast(1L)
    SpCard {
        Column(Modifier.padding(16.dp)) {
            Title("Where your money goes")
            Gap(4)
            if (shown.isEmpty()) {
                Muted("Record some expenses to see category trends.")
            } else {
                shown.forEach { ci ->
                    Gap(12)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(ci.name, style = MaterialTheme.typography.titleSmall, color = c.ink, modifier = Modifier.weight(1f))
                        Text(rupee(ci.thisMonthMinor), style = MaterialTheme.typography.labelLarge, color = c.ink)
                    }
                    Gap(4)
                    SpProgressBar(ci.thisMonthMinor.toFloat() / mx, c.brand, height = 6.dp)
                    Gap(4)
                    val ch = ci.changePct
                    Text(
                        changeText(ci) + " \u00B7 " + ci.sharePct + "% of spending",
                        style = MaterialTheme.typography.bodySmall,
                        color = when { ch == null || ch == 0 -> c.inkMuted; ch > 0 -> c.expense; else -> c.income },
                    )
                }
            }
        }
    }
}

// ---------- 9. weekly / monthly summary ----------

@Composable
private fun SummaryCard(weekly: Report, monthly: Report) {
    val c = Sp.c
    var tab by rememberSaveable { mutableStateOf(1) }
    val r = if (tab == 0) weekly else monthly
    SpCard {
        Column(Modifier.padding(16.dp)) {
            Title("Summary")
            Gap(10)
            SegmentedControl(listOf("This week", "This month"), tab, { tab = it })
            Gap(12)
            Text(r.title, style = MaterialTheme.typography.titleSmall, color = c.ink)
            if (r.txCount == 0) {
                Gap(4)
                Muted("No transactions in this period yet.")
            } else {
                Gap(8)
                Row {
                    Stat("Income", rupee(r.incomeMinor), Modifier.weight(1f))
                    Stat("Spent", rupee(r.expenseMinor), Modifier.weight(1f))
                    Stat("Net", rupee(r.netMinor), Modifier.weight(1f))
                }
                if (r.previousExpenseMinor > 0) {
                    Gap(6)
                    Muted("Previous period: ${rupee(r.previousExpenseMinor)} spent.")
                }
                val top = r.categories.take(4)
                val mx = (top.maxOfOrNull { it.second } ?: 1L).coerceAtLeast(1L)
                top.forEach { pair ->
                    Gap(10)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(pair.first, style = MaterialTheme.typography.bodyMedium, color = c.ink, modifier = Modifier.weight(1f))
                        Text(rupee(pair.second), style = MaterialTheme.typography.labelLarge, color = c.ink)
                    }
                    Gap(4)
                    SpProgressBar(pair.second.toFloat() / mx, c.brand, height = 6.dp)
                }
                if (r.observations.isNotEmpty()) {
                    Gap(12)
                    r.observations.forEach { Muted("\u2022 $it"); Gap(2) }
                }
            }
        }
    }
}

// ---------- 10. debt-free estimate ----------

@Composable
private fun DebtCard(b: IntelBundle, onEmis: () -> Unit) {
    val c = Sp.c
    val plan = b.debtPlan
    SpCard {
        Column(Modifier.padding(16.dp)) {
            Title("Debt-free estimate")
            Gap(8)
            if (plan == null) {
                Muted("Add your loans and EMIs to see when you could be debt-free.")
                Gap(10)
                SmallAction("Add an EMI", true, onEmis)
            } else {
                val loansText = "Outstanding: ${rupee(b.outstandingMinor)} across ${b.activeLoans} active loan" + (if (b.activeLoans == 1) "" else "s") + "."
                Text(loansText, style = MaterialTheme.typography.bodyMedium, color = c.ink)
                Gap(6)
                val free = plan.debtFreeEpochDay
                if (plan.allFinished && free != null) {
                    val months = plan.monthsToDebtFree ?: 0
                    Text(LocalDate.ofEpochDay(free).format(DAY_FMT), style = numStyle(26), color = c.brand)
                    Muted(
                        (if (months <= 0) "That is this month. " else "That is ${Assistant.durationText(months)} from now. ") +
                            "Interest still to pay: ${rupee(plan.totalInterestMinor)}." +
                            (if (plan.approximate) " Approximate: loans without a known rate are treated as interest free." else ""),
                    )
                } else {
                    Text(
                        "At the current EMIs at least one loan is not being cleared, because the EMI does not cover its interest. No debt-free date can be given.",
                        style = MaterialTheme.typography.bodySmall, color = c.expense,
                    )
                }
                Gap(8)
                Muted("Subscriptions are never counted as debt.")
                Gap(10)
                SmallAction("Open EMIs", false, onEmis)
            }
        }
    }
}

// ---------- 11. assistant entry ----------

@Composable
private fun AssistantCard(onAssistant: () -> Unit) {
    SpCard {
        Column(Modifier.padding(16.dp)) {
            Title("Ask Spendza")
            Gap(4)
            Muted("Ask about your debt, EMIs, interest and what is left each month. Answers come from the data on this phone and show their assumptions. This is not AI.")
            Gap(12)
            SpButton("Open assistant", onAssistant, Modifier.fillMaxWidth(), icon = Icons.Outlined.ChatBubbleOutline)
        }
    }
}

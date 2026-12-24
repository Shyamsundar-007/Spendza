package com.spendza.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DonutLarge
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spendza.app.data.BudgetEntity
import com.spendza.app.data.CategoryEntity
import com.spendza.app.data.CurrencyInfo
import com.spendza.app.data.Money
import com.spendza.app.data.OVERALL_BUDGET_ID
import com.spendza.app.data.Stats
import com.spendza.app.data.TransactionEntity
import com.spendza.app.data.TxType
import com.spendza.app.ui.AmountDialog
import com.spendza.app.ui.AnimatedAmount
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
import com.spendza.app.ui.enter
import com.spendza.app.ui.numStyle
import com.spendza.app.ui.pressable
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

private fun status(spent: Long, limit: Long, cur: CurrencyInfo): String =
    if (spent > limit) "Over by " + Money.format(spent - limit, cur, false) else Money.format(limit - spent, cur, false) + " left"

@Composable
fun BudgetsScreen(
    txs: List<TransactionEntity>?, cats: List<CategoryEntity>?, budgets: List<BudgetEntity>?, cur: CurrencyInfo,
    month: YearMonth, onMonth: (YearMonth) -> Unit, onSet: (Long, Long) -> Unit, onClear: (Long) -> Unit, warnPct: Int = 80,
) {
    val c = Sp.c
    var target by rememberSaveable { mutableStateOf<Pair<Long, String>?>(null) }
    var picker by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Budgets", style = MaterialTheme.typography.headlineMedium, color = c.ink, modifier = Modifier.weight(1f))
            MonthSelector(month, onMonth)
        }
        Gap(16)
        if (txs == null || cats == null || budgets == null) {
            SkeletonBox(Modifier.fillMaxWidth().height(190.dp))
            Gap(14)
            SkeletonBox(Modifier.fillMaxWidth().height(220.dp))
            return@Column
        }

        val catMap = remember(cats) { cats.associateBy { it.id } }
        val (from, to) = Stats.monthBounds(month)
        val monthExpense = remember(txs, month) { Stats.totals(txs, from, to).expense }
        val spentBy = remember(txs, month) { Stats.spentByCategory(txs, month) }
        val overall = budgets.firstOrNull { it.categoryId == OVERALL_BUDGET_ID }
        val catBudgets = budgets.filter { it.categoryId != OVERALL_BUDGET_ID && catMap.containsKey(it.categoryId) }
            .sortedByDescending { (spentBy[it.categoryId] ?: 0L).toFloat() / it.amountMinor }

        // Warnings
        val warnings = buildList {
            if (overall != null) {
                val f = monthExpense.toFloat() / overall.amountMinor
                if (f >= 1f) add("Your monthly budget is exceeded") else if (f >= warnPct / 100f) add("You've used ${(f * 100).roundToInt()}% of your monthly budget")
            }
            catBudgets.forEach { b ->
                val f = (spentBy[b.categoryId] ?: 0L).toFloat() / b.amountMinor
                val name = catMap[b.categoryId]?.name ?: "Category"
                if (f >= 1f) add("$name is over budget") else if (f >= warnPct / 100f) add("$name is at ${(f * 100).roundToInt()}% of its limit")
            }
        }
        AnimatedVisibility(warnings.isNotEmpty()) {
            Column {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.warning.copy(alpha = 0.14f)).padding(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(Icons.Outlined.WarningAmber, null, tint = c.warning, modifier = Modifier.size(22.dp))
                    HGap(10)
                    Column {
                        warnings.take(3).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.ink) }
                        if (warnings.size > 3) Text("+${warnings.size - 3} more", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
                    }
                }
                Gap(14)
            }
        }

        // Overall
        SpCard(Modifier.enter(0)) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Monthly budget", style = MaterialTheme.typography.titleMedium, color = c.ink, modifier = Modifier.weight(1f))
                    if (overall != null) {
                        Text(
                            "Edit", style = MaterialTheme.typography.labelLarge, color = c.brand,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).pressable { target = OVERALL_BUDGET_ID to "Monthly budget" }.padding(6.dp),
                        )
                    }
                }
                Gap(10)
                if (overall == null) {
                    Text("Set an overall limit to see how much you can still spend this month.", style = MaterialTheme.typography.bodyMedium, color = c.inkMuted)
                    Gap(14)
                    SpButton("Set monthly budget", { target = OVERALL_BUDGET_ID to "Monthly budget" }, Modifier.fillMaxWidth())
                } else {
                    val frac = monthExpense.toFloat() / overall.amountMinor
                    val left = overall.amountMinor - monthExpense
                    Text(if (left >= 0) "Left to spend" else "Over budget by", style = MaterialTheme.typography.labelMedium, color = c.inkMuted)
                    AnimatedAmount(kotlin.math.abs(left), cur, numStyle(34), if (left >= 0) c.ink else c.expense)
                    Gap(12)
                    SpProgressBar(frac, budgetColor(frac), height = 10.dp)
                    Gap(8)
                    Text(
                        Money.format(monthExpense, cur, false) + " spent of " + Money.format(overall.amountMinor, cur, false) + " (" + (frac * 100).roundToInt() + "%)",
                        style = MaterialTheme.typography.bodySmall, color = c.inkMuted,
                    )
                    if (month == YearMonth.now() && left > 0) {
                        val daysLeft = month.lengthOfMonth() - LocalDate.now().dayOfMonth + 1
                        Gap(4)
                        Text(
                            "About " + Money.format(left / daysLeft, cur, false) + " a day for the next $daysLeft days",
                            style = MaterialTheme.typography.bodySmall, color = c.brand,
                        )
                    }
                }
            }
        }
        Gap(14)

        // Category budgets
        SpCard(Modifier.enter(1)) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                SectionHeader("Category budgets", "Add") { picker = true }
                if (catBudgets.isEmpty()) {
                    EmptyState(
                        Icons.Outlined.DonutLarge, "No category limits", "Give food, shopping or any category its own monthly limit.",
                        action = { SpButton("Add category budget", { picker = true }, filled = false, icon = Icons.Outlined.Add) },
                    )
                } else {
                    catBudgets.forEachIndexed { i, b ->
                        if (i > 0) HorizontalDivider(color = c.border)
                        val cat = catMap[b.categoryId]
                        val spent = spentBy[b.categoryId] ?: 0L
                        val f = spent.toFloat() / b.amountMinor
                        Column(
                            Modifier.fillMaxWidth().pressable { target = b.categoryId to (cat?.name ?: "Category") }.padding(vertical = 14.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CategoryBadge(cat, 40.dp)
                                HGap(12)
                                Column(Modifier.weight(1f)) {
                                    Text(cat?.name ?: "Category", style = MaterialTheme.typography.titleSmall, color = c.ink)
                                    Text(
                                        Money.format(spent, cur, false) + " of " + Money.format(b.amountMinor, cur, false),
                                        style = MaterialTheme.typography.bodySmall, color = c.inkMuted,
                                    )
                                }
                                Text(
                                    status(spent, b.amountMinor, cur), style = MaterialTheme.typography.labelLarge,
                                    color = if (f >= 1f) c.expense else if (f >= 0.8f) c.warning else c.inkMuted,
                                )
                            }
                            Gap(10)
                            SpProgressBar(f, budgetColor(f))
                        }
                    }
                }
            }
        }
        Gap(110)
    }

    if (picker && cats != null && budgets != null) {
        val available = cats.filter { it.kind == TxType.EXPENSE && budgets.none { b -> b.categoryId == it.id } }
        AlertDialog(
            onDismissRequest = { picker = false }, containerColor = c.surface,
            title = { Text("Choose a category", style = MaterialTheme.typography.headlineSmall, color = c.ink) },
            text = {
                if (available.isEmpty()) Text("Every category already has a budget.", color = c.inkMuted)
                else LazyColumn(Modifier.height(320.dp)) {
                    items(available, key = { it.id }) { cat ->
                        Row(
                            Modifier.fillMaxWidth().pressable { picker = false; target = cat.id to cat.name }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CategoryBadge(cat, 38.dp)
                            HGap(12)
                            Text(cat.name, style = MaterialTheme.typography.titleSmall, color = c.ink)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { picker = false }) { Text("Cancel", color = c.inkMuted) } },
        )
    }

    target?.let { (id, name) ->
        val existing = budgets?.firstOrNull { it.categoryId == id }
        AmountDialog(
            title = if (id == OVERALL_BUDGET_ID) name else "$name budget", cur = cur, initialMinor = existing?.amountMinor,
            onSave = { onSet(id, it); target = null },
            onRemove = if (existing != null) { { onClear(id); target = null } } else null,
            onDismiss = { target = null },
        )
    }
}

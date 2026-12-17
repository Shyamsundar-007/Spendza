package com.spendza.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.spendza.app.data.CategoryEntity
import com.spendza.app.data.CurrencyInfo
import com.spendza.app.data.Money
import com.spendza.app.data.Stats
import com.spendza.app.data.TransactionEntity
import com.spendza.app.data.TxType
import com.spendza.app.ui.CategoryBadge
import com.spendza.app.ui.EmptyState
import com.spendza.app.ui.FilterPill
import com.spendza.app.ui.Gap
import com.spendza.app.ui.HGap
import com.spendza.app.ui.SegmentedControl
import com.spendza.app.ui.SkeletonBox
import com.spendza.app.ui.Sp
import com.spendza.app.ui.SpButton
import com.spendza.app.ui.SpField
import com.spendza.app.ui.TxRow
import com.spendza.app.ui.dayLabel
import com.spendza.app.ui.pressable
import java.time.LocalDate
import java.time.YearMonth

private val RANGES = listOf("All time", "This month", "Last 30 days", "This year", "Custom")
private const val DAY_MS = 86_400_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeTx(
    t: TransactionEntity, cat: CategoryEntity?, cur: CurrencyInfo,
    onOpen: () -> Unit, onDelete: () -> Unit, modifier: Modifier,
) {
    val c = Sp.c
    val deleteNow by rememberUpdatedState(onDelete)
    val state = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
        if (v == SwipeToDismissBoxValue.EndToStart) { deleteNow(); true } else false
    })
    SwipeToDismissBox(
        state = state, modifier = modifier, enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(Modifier.fillMaxSize().background(c.expense.copy(alpha = 0.14f)).padding(end = 22.dp), contentAlignment = Alignment.CenterEnd) {
                Icon(Icons.Outlined.Delete, "Delete", tint = c.expense)
            }
        },
    ) {
        Box(Modifier.background(c.bg)) { TxRow(t, cat, cur, onOpen) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TransactionsScreen(
    txs: List<TransactionEntity>?, cats: List<CategoryEntity>?, cur: CurrencyInfo,
    onOpen: (TransactionEntity) -> Unit, onDelete: (TransactionEntity) -> Unit, onAdd: () -> Unit,
) {
    val c = Sp.c
    var query by rememberSaveable { mutableStateOf("") }
    var typeIdx by rememberSaveable { mutableStateOf(0) }
    var categoryId by rememberSaveable { mutableStateOf<Long?>(null) }
    var rangeIdx by rememberSaveable { mutableStateOf(0) }
    var customFrom by rememberSaveable { mutableStateOf<Long?>(null) }
    var customTo by rememberSaveable { mutableStateOf<Long?>(null) }
    var showRange by remember { mutableStateOf(false) }
    var rangeMenu by remember { mutableStateOf(false) }
    var catMenu by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text("Transactions", style = MaterialTheme.typography.headlineMedium, color = c.ink, modifier = Modifier.padding(top = 12.dp))
            Gap(14)
            SpField(
                query, { query = it.take(60) }, "Search notes, categories or amounts",
                leading = { Icon(Icons.Outlined.Search, null, tint = c.inkMuted) },
                trailing = if (query.isNotEmpty()) {
                    { Icon(Icons.Outlined.Close, "Clear search", tint = c.inkMuted, modifier = Modifier.pressable { query = "" }) }
                } else null,
            )
            Gap(12)
            SegmentedControl(listOf("All", "Expenses", "Income"), typeIdx, { typeIdx = it; categoryId = null })
            Gap(12)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    FilterPill(
                        if (rangeIdx == 4 && customFrom != null) "Custom range" else RANGES[rangeIdx],
                        selected = rangeIdx != 0, onClick = { rangeMenu = true },
                    )
                    DropdownMenu(expanded = rangeMenu, onDismissRequest = { rangeMenu = false }) {
                        RANGES.forEachIndexed { i, label ->
                            DropdownMenuItem(text = { Text(label) }, onClick = {
                                rangeMenu = false
                                if (i == 4) showRange = true else rangeIdx = i
                            })
                        }
                    }
                }
                val options = (cats ?: emptyList()).filter { typeIdx == 0 || (typeIdx == 1) == (it.kind == TxType.EXPENSE) }
                Box {
                    FilterPill(
                        options.firstOrNull { it.id == categoryId }?.name ?: "All categories",
                        selected = categoryId != null, onClick = { catMenu = true },
                    )
                    DropdownMenu(expanded = catMenu, onDismissRequest = { catMenu = false }) {
                        DropdownMenuItem(text = { Text("All categories") }, onClick = { categoryId = null; catMenu = false })
                        options.forEach { cat ->
                            DropdownMenuItem(text = { Text(cat.name) }, onClick = { categoryId = cat.id; catMenu = false })
                        }
                    }
                }
            }
            Gap(8)
        }

        if (txs == null || cats == null) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                repeat(5) { SkeletonBox(Modifier.fillMaxWidth().height(60.dp), 14.dp); Gap(10) }
            }
            return@Column
        }

        val catMap = remember(cats) { cats.associateBy { it.id } }
        val today = LocalDate.now()
        val (from, to) = when (rangeIdx) {
            1 -> Stats.monthBounds(YearMonth.from(today))
            2 -> (today.toEpochDay() - 29) to today.toEpochDay()
            3 -> LocalDate.of(today.year, 1, 1).toEpochDay() to LocalDate.of(today.year, 12, 31).toEpochDay()
            4 -> (customFrom ?: Long.MIN_VALUE) to (customTo ?: Long.MAX_VALUE)
            else -> Long.MIN_VALUE to Long.MAX_VALUE
        }
        val q = query.trim().lowercase()
        val filtered = remember(txs, catMap, q, typeIdx, categoryId, from, to) {
            txs.filter { t ->
                (typeIdx == 0 || (typeIdx == 1) == (t.type == TxType.EXPENSE)) &&
                    (categoryId == null || t.categoryId == categoryId) &&
                    t.epochDay in from..to &&
                    (q.isEmpty() || t.note.lowercase().contains(q) ||
                        catMap[t.categoryId]?.name?.lowercase()?.contains(q) == true ||
                        Money.toPlain(t.amountMinor).contains(q))
            }
        }
        val totals = remember(filtered) { Stats.allTime(filtered) }
        val grouped = remember(filtered) { filtered.groupBy { it.epochDay }.toList() }

        Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${filtered.size} ${if (filtered.size == 1) "transaction" else "transactions"}",
                style = MaterialTheme.typography.labelMedium, color = c.inkMuted, modifier = Modifier.weight(1f),
            )
            Text("+" + Money.format(totals.income, cur, false), style = MaterialTheme.typography.labelMedium, color = c.income)
            HGap(10)
            Text("\u2212" + Money.format(totals.expense, cur, false), style = MaterialTheme.typography.labelMedium, color = c.ink)
        }

        when {
            txs.isEmpty() -> EmptyState(
                Icons.Outlined.ReceiptLong, "No transactions yet", "Everything you add shows up here, newest first.",
                action = { SpButton("Add transaction", onAdd) },
            )
            filtered.isEmpty() -> EmptyState(
                Icons.Outlined.SearchOff, "Nothing matches", "Try another search or clear the filters.",
                action = {
                    SpButton("Clear filters", {
                        query = ""; typeIdx = 0; categoryId = null; rangeIdx = 0
                    }, filled = false)
                },
            )
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 110.dp)) {
                grouped.forEach { (day, list) ->
                    stickyHeader(key = "h$day") {
                        val net = list.sumOf { if (it.type == TxType.INCOME) it.amountMinor else -it.amountMinor }
                        Row(Modifier.fillMaxWidth().background(c.bg).padding(top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(dayLabel(day), style = MaterialTheme.typography.labelLarge, color = c.inkMuted, modifier = Modifier.weight(1f))
                            Text(Money.format(net, cur, false), style = MaterialTheme.typography.labelMedium, color = c.inkMuted)
                        }
                    }
                    items(list, key = { it.id }) { t ->
                        SwipeTx(t, catMap[t.categoryId], cur, { onOpen(t) }, { onDelete(t) }, Modifier.animateItem())
                    }
                }
            }
        }
    }

    if (showRange) {
        val st = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { showRange = false },
            confirmButton = {
                TextButton(onClick = {
                    val s = st.selectedStartDateMillis
                    val e = st.selectedEndDateMillis
                    if (s != null && e != null) {
                        customFrom = Math.floorDiv(s, DAY_MS); customTo = Math.floorDiv(e, DAY_MS); rangeIdx = 4
                    }
                    showRange = false
                }) { Text("Apply", color = c.brand) }
            },
            dismissButton = { TextButton(onClick = { showRange = false }) { Text("Cancel", color = c.inkMuted) } },
        ) { DateRangePicker(st, modifier = Modifier.height(500.dp)) }
    }
}

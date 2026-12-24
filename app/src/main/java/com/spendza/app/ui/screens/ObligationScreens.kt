@file:OptIn(ExperimentalMaterial3Api::class)

package com.spendza.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.spendza.app.data.BillFreq
import com.spendza.app.data.BillSchedule
import com.spendza.app.data.CategoryEntity
import com.spendza.app.data.Currencies
import com.spendza.app.data.DebtPlanner
import com.spendza.app.data.InterestType
import com.spendza.app.data.LoanEntity
import com.spendza.app.data.LoanMath
import com.spendza.app.data.LoanPaymentEntity
import com.spendza.app.data.LoanStatus
import com.spendza.app.data.Money
import com.spendza.app.data.ObligationMath
import com.spendza.app.data.SubStatus
import com.spendza.app.data.SubscriptionEntity
import com.spendza.app.data.SubscriptionPaymentEntity
import com.spendza.app.data.TxType
import com.spendza.app.data.toInput
import com.spendza.app.ui.CategoryBadge
import com.spendza.app.ui.ConfirmDialog
import com.spendza.app.ui.EmptyState
import com.spendza.app.ui.FilterPill
import com.spendza.app.ui.Gap
import com.spendza.app.ui.HGap
import com.spendza.app.ui.SegmentedControl
import com.spendza.app.ui.Sp
import com.spendza.app.ui.SpButton
import com.spendza.app.ui.SpCard
import com.spendza.app.ui.SpField
import com.spendza.app.ui.SpProgressBar
import com.spendza.app.ui.SpSwitch
import com.spendza.app.ui.fullDate
import com.spendza.app.ui.numStyle
import com.spendza.app.ui.pressable
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

private fun rupee(minor: Long) = Money.format(minor, Currencies.INR, decimals = minor % 100L != 0L)
private val AMOUNT = Regex("^\\d{0,9}(\\.\\d{0,2})?$")
private val PERCENT = Regex("^\\d{0,3}(\\.\\d{0,2})?$")

private fun duration(months: Int): String {
    val y = months / 12
    val m = months % 12
    return when {
        months <= 0 -> "this month"
        y == 0 -> "$m month" + if (m == 1) "" else "s"
        m == 0 -> "$y year" + if (y == 1) "" else "s"
        else -> "$y yr $m mo"
    }
}

private fun dueText(status: SubStatus?, due: Long, today: Long): String = when {
    status != null && status != SubStatus.ACTIVE -> status.label
    due < today -> "Overdue by ${today - due} day" + if (today - due == 1L) "" else "s"
    due == today -> "Due today"
    due == today + 1 -> "Due tomorrow"
    else -> "Due " + fullDate(due)
}

@Composable
private fun AskNotificationPermission() {
    if (Build.VERSION.SDK_INT < 33) return
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val prefs = ctx.getSharedPreferences("spendza_reminders", Context.MODE_PRIVATE)
        if (!granted && !prefs.getBoolean("asked", false)) {
            prefs.edit().putBoolean("asked", true).apply()
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
private fun ObHeader(title: String, onBack: () -> Unit, onAdd: () -> Unit) {
    val c = Sp.c
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = c.ink, modifier = Modifier.size(40.dp).clip(CircleShape).pressable(onClick = onBack).padding(9.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = c.ink, modifier = Modifier.weight(1f).padding(start = 8.dp))
        Icon(
            Icons.Outlined.Add, "Add", tint = c.onBrand,
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(c.brand).pressable(haptic = true, onClick = onAdd).padding(9.dp),
        )
    }
}

@Composable
private fun ObStat(label: String, value: String, modifier: Modifier = Modifier) {
    val c = Sp.c
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = c.inkMuted)
        Text(value, style = numStyle(18), color = c.ink)
    }
}

@Composable
private fun ObChip(text: String, tint: Color) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, color = tint,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(tint.copy(alpha = 0.12f)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun ObAction(text: String, icon: ImageVector, onClick: () -> Unit, tint: Color = Sp.c.brand) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).pressable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        HGap(6)
        Text(text, style = MaterialTheme.typography.labelLarge, color = tint)
    }
}

@Composable
private fun ObMenu(items: List<Pair<String, () -> Unit>>) {
    val c = Sp.c
    var open by remember { mutableStateOf(false) }
    Box {
        Icon(Icons.Outlined.MoreVert, "More", tint = c.inkMuted, modifier = Modifier.size(36.dp).clip(CircleShape).pressable { open = true }.padding(7.dp))
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = c.surface) {
            items.forEach { (label, act) ->
                DropdownMenuItem(text = { Text(label, color = c.ink) }, onClick = { open = false; act() })
            }
        }
    }
}

@Composable
private fun ObLine(left: String, right: String, sub: String? = null) {
    val c = Sp.c
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(left, style = MaterialTheme.typography.bodyMedium, color = c.ink)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
        }
        Text(right, style = MaterialTheme.typography.titleSmall, color = c.ink)
    }
}

@Composable
private fun ObDateField(label: String, epochDay: Long?, onChange: (Long?) -> Unit, clearable: Boolean = false) {
    val c = Sp.c
    var show by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.surface).border(1.dp, c.border, RoundedCornerShape(12.dp))
            .pressable { show = true }.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.CalendarMonth, null, tint = c.brand, modifier = Modifier.size(20.dp))
        HGap(10)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = c.inkMuted)
            Text(epochDay?.let { fullDate(it) } ?: "Not set", style = MaterialTheme.typography.bodyMedium, color = c.ink)
        }
        if (clearable && epochDay != null) {
            Icon(Icons.Outlined.Close, "Clear", tint = c.inkMuted, modifier = Modifier.size(30.dp).clip(CircleShape).pressable { onChange(null) }.padding(5.dp))
        }
    }
    if (show) {
        val st = rememberDatePickerState(initialSelectedDateMillis = (epochDay ?: LocalDate.now().toEpochDay()) * 86_400_000L)
        DatePickerDialog(
            onDismissRequest = { show = false },
            confirmButton = {
                TextButton(onClick = {
                    st.selectedDateMillis?.let { onChange(Math.floorDiv(it, 86_400_000L)) }
                    show = false
                }) { Text("OK", color = c.brand) }
            },
            dismissButton = { TextButton(onClick = { show = false }) { Text("Cancel", color = c.inkMuted) } },
        ) { DatePicker(st) }
    }
}

@Composable
private fun ObCategoryPicker(cats: List<CategoryEntity>, selected: Long?, onSelect: (Long) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        cats.filter { it.kind == TxType.EXPENSE }.forEach { cat -> FilterPill(cat.name, cat.id == selected, { onSelect(cat.id) }) }
    }
}

@Composable
private fun ObSheetFrame(title: String, onDismiss: () -> Unit, content: @Composable (close: () -> Unit) -> Unit) {
    val c = Sp.c
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun close() { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.bg,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.headlineSmall, color = c.ink, modifier = Modifier.weight(1f))
                Icon(Icons.Outlined.Close, "Close", tint = c.inkMuted, modifier = Modifier.size(36.dp).clip(CircleShape).pressable(onClick = { close() }).padding(7.dp))
            }
            Gap(14)
            content { close() }
        }
    }
}

// ======================= SUBSCRIPTIONS =======================

@Composable
fun SubscriptionsScreen(
    subs: List<SubscriptionEntity>?, payments: List<SubscriptionPaymentEntity>?, cats: List<CategoryEntity>?,
    onBack: () -> Unit, onSave: (SubscriptionEntity) -> Unit, onPay: (Long) -> Unit,
    onStatus: (Long, SubStatus) -> Unit, onDelete: (Long) -> Unit, onReminder: (SubscriptionEntity, Boolean) -> Unit,
) {
    AskNotificationPermission()
    val c = Sp.c
    val today = remember { LocalDate.now().toEpochDay() }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var expanded by remember { mutableStateOf<Long?>(null) }
    val list = (subs ?: emptyList()).sortedWith(compareBy({ it.status.ordinal }, { it.nextDueEpochDay }, { it.id }))
    val editing = list.firstOrNull { it.id == editingId }
    val deleting = list.firstOrNull { it.id == deletingId }
    val active = list.filter { it.status == SubStatus.ACTIVE }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ObHeader("Subscriptions", onBack) { adding = true }
        if (subs == null) return@Column
        if (list.isEmpty()) {
            EmptyState(
                Icons.Outlined.Autorenew, "No subscriptions yet",
                "Add Netflix, Spotify or any recurring service to see what it costs each month and get a reminder the day before.",
                action = { SpButton("Add subscription", { adding = true }, icon = Icons.Outlined.Add) },
            )
        } else {
            LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    SpCard {
                        Column(Modifier.padding(16.dp)) {
                            Text("Monthly subscription cost", style = MaterialTheme.typography.labelMedium, color = c.inkMuted)
                            Text(rupee(ObligationMath.subscriptionMonthly(list)), style = numStyle(32), color = c.ink)
                            Gap(12)
                            Row {
                                ObStat("Yearly total", rupee(ObligationMath.subscriptionYearly(list)), Modifier.weight(1f))
                                ObStat("Active", active.size.toString(), Modifier.weight(1f))
                            }
                            val next = active.minByOrNull { it.nextDueEpochDay }
                            if (next != null) {
                                Gap(12)
                                Text(
                                    "Next: ${next.name} ${rupee(next.amountMinor)}, ${dueText(null, next.nextDueEpochDay, today).lowercase()}",
                                    style = MaterialTheme.typography.bodySmall, color = c.inkMuted,
                                )
                            }
                            val late = active.count { it.nextDueEpochDay < today }
                            if (late > 0) {
                                Gap(8)
                                Text("$late payment" + (if (late == 1) " is" else "s are") + " overdue", style = MaterialTheme.typography.labelLarge, color = c.expense)
                            }
                            Gap(8)
                            Text(
                                "Subscriptions are recurring expenses, not debt. Yearly plans show their monthly equivalent here but are still billed yearly.",
                                style = MaterialTheme.typography.bodySmall, color = c.inkMuted,
                            )
                        }
                    }
                }
                items(list, key = { it.id }) { s ->
                    SubscriptionCard(
                        s, (payments ?: emptyList()).filter { it.subscriptionId == s.id }, cats?.firstOrNull { it.id == s.categoryId }, today,
                        expanded == s.id, { expanded = if (expanded == s.id) null else s.id },
                        onPay = { onPay(s.id) }, onEdit = { editingId = s.id },
                        onStatus = { onStatus(s.id, it) }, onDelete = { deletingId = s.id }, onReminder = { onReminder(s, it) },
                    )
                }
            }
        }
    }

    if (adding) SubscriptionSheet(null, cats ?: emptyList(), { adding = false }) { onSave(it) }
    editing?.let { e -> SubscriptionSheet(e, cats ?: emptyList(), { editingId = null }) { onSave(it) } }
    deleting?.let { d ->
        ConfirmDialog(
            "Delete ${d.name}?", "Its payment history is removed. Payments you already recorded stay in your expenses.", "Delete",
            { onDelete(d.id); deletingId = null }, { deletingId = null }, danger = true,
        )
    }
}

@Composable
private fun SubscriptionCard(
    s: SubscriptionEntity, pays: List<SubscriptionPaymentEntity>, cat: CategoryEntity?, today: Long, expanded: Boolean,
    onToggle: () -> Unit, onPay: () -> Unit, onEdit: () -> Unit, onStatus: (SubStatus) -> Unit, onDelete: () -> Unit,
    onReminder: (Boolean) -> Unit,
) {
    val c = Sp.c
    val active = s.status == SubStatus.ACTIVE
    val overdue = active && s.nextDueEpochDay < today
    SpCard {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryBadge(cat, 40.dp)
                HGap(12)
                Column(Modifier.weight(1f)) {
                    Text(s.name, style = MaterialTheme.typography.titleSmall, color = c.ink)
                    Text(
                        dueText(s.status, s.nextDueEpochDay, today), style = MaterialTheme.typography.bodySmall,
                        color = if (overdue) c.expense else c.inkMuted,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(rupee(s.amountMinor), style = numStyle(18), color = c.ink)
                    Text(s.freq.label, style = MaterialTheme.typography.labelSmall, color = c.inkMuted)
                }
            }
            Gap(10)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ObChip(s.status.label, when (s.status) { SubStatus.ACTIVE -> c.brand; SubStatus.PAUSED -> c.warning; SubStatus.CANCELLED -> c.inkMuted })
                if (s.freq == BillFreq.YEARLY) ObChip("${rupee(BillSchedule.monthlyEquivalent(s.amountMinor, s.freq))} / month", c.inkMuted)
                if (s.paymentMethod.isNotBlank()) ObChip(s.paymentMethod, c.inkMuted)
            }
            Gap(4)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (active) ObAction("Mark paid", Icons.Outlined.Check, onPay)
                ObAction("History", if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.History, onToggle, c.inkMuted)
                Box(Modifier.weight(1f))
                ObMenu(
                    buildList {
                        add("Edit" to onEdit)
                        when (s.status) {
                            SubStatus.ACTIVE -> { add("Pause" to { onStatus(SubStatus.PAUSED) }); add("Cancel subscription" to { onStatus(SubStatus.CANCELLED) }) }
                            SubStatus.PAUSED -> { add("Resume" to { onStatus(SubStatus.ACTIVE) }); add("Cancel subscription" to { onStatus(SubStatus.CANCELLED) }) }
                            SubStatus.CANCELLED -> add("Reactivate" to { onStatus(SubStatus.ACTIVE) })
                        }
                        add("Delete" to onDelete)
                    },
                )
            }
            if (expanded) {
                Gap(6)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Remind me one day before", style = MaterialTheme.typography.bodyMedium, color = c.ink, modifier = Modifier.weight(1f))
                    SpSwitch(s.reminderOn) { onReminder(it) }
                }
                Gap(6)
                if (pays.isEmpty()) {
                    Text("No payments recorded yet", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
                } else {
                    pays.take(12).forEach { p -> ObLine(fullDate(p.paidEpochDay), rupee(p.amountMinor), "For the ${fullDate(p.dueEpochDay)} bill") }
                    if (pays.size > 12) Text("Showing the latest 12 of ${pays.size}", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
                    Gap(4)
                    Text("Total paid: ${rupee(pays.sumOf { it.amountMinor })}", style = MaterialTheme.typography.labelLarge, color = c.inkMuted)
                }
            }
        }
    }
}

@Composable
private fun SubscriptionSheet(initial: SubscriptionEntity?, cats: List<CategoryEntity>, onDismiss: () -> Unit, onSave: (SubscriptionEntity) -> Unit) {
    val today = remember { LocalDate.now().toEpochDay() }
    var name by rememberSaveable { mutableStateOf(initial?.name ?: "") }
    var amount by rememberSaveable { mutableStateOf(initial?.let { Money.toPlain(it.amountMinor).removeSuffix(".00") } ?: "") }
    var freq by rememberSaveable { mutableStateOf(initial?.freq ?: BillFreq.MONTHLY) }
    var next by rememberSaveable { mutableStateOf(initial?.nextDueEpochDay ?: today) }
    var method by rememberSaveable { mutableStateOf(initial?.paymentMethod ?: "") }
    var catId by rememberSaveable {
        mutableStateOf(initial?.categoryId ?: cats.firstOrNull { it.name == "Entertainment" }?.id ?: cats.firstOrNull { it.kind == TxType.EXPENSE }?.id)
    }
    var reminder by rememberSaveable { mutableStateOf(initial?.reminderOn ?: true) }
    var nameError by remember { mutableStateOf<String?>(null) }
    var amountError by remember { mutableStateOf<String?>(null) }

    ObSheetFrame(if (initial == null) "New subscription" else "Edit subscription", onDismiss) { close ->
        SpField(name, { name = it.take(60); nameError = null }, "Name (e.g. Netflix)", error = nameError)
        Gap(10)
        SpField(amount, { if (AMOUNT.matches(it)) { amount = it; amountError = null } }, "Amount in \u20B9", keyboardType = KeyboardType.Decimal, error = amountError)
        Gap(12)
        SegmentedControl(listOf("Monthly", "Yearly"), if (freq == BillFreq.MONTHLY) 0 else 1, { freq = if (it == 0) BillFreq.MONTHLY else BillFreq.YEARLY })
        Gap(12)
        ObDateField("Next payment date", next, { it?.let { d -> next = d } })
        Gap(10)
        SpField(method, { method = it.take(40) }, "Payment method (optional)")
        Gap(12)
        Text("Category", style = MaterialTheme.typography.labelMedium, color = Sp.c.inkMuted)
        Gap(6)
        ObCategoryPicker(cats, catId) { catId = it }
        Gap(12)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Remind me one day before", style = MaterialTheme.typography.bodyMedium, color = Sp.c.ink, modifier = Modifier.weight(1f))
            SpSwitch(reminder) { reminder = it }
        }
        Gap(16)
        SpButton("Save", {
            val minor = Money.parse(amount)
            val cid = catId
            nameError = if (name.isBlank()) "Enter a name" else null
            amountError = if (minor == null) "Enter an amount above zero" else null
            if (nameError == null && minor != null && cid != null) {
                onSave(
                    SubscriptionEntity(
                        id = initial?.id ?: 0, name = name.trim(), amountMinor = minor, freq = freq, anchorEpochDay = next,
                        nextDueEpochDay = next, paymentMethod = method.trim(), categoryId = cid,
                        status = initial?.status ?: SubStatus.ACTIVE, reminderOn = reminder, createdAt = initial?.createdAt ?: System.currentTimeMillis(),
                    ),
                )
                close()
            }
        }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Check)
    }
}

// ======================= EMIs =======================

@Composable
fun EmiScreen(
    loans: List<LoanEntity>?, payments: List<LoanPaymentEntity>?, cats: List<CategoryEntity>?,
    onBack: () -> Unit, onSave: (LoanEntity) -> Unit, onPay: (Long) -> Unit, onClose: (Long) -> Unit,
    onDelete: (Long) -> Unit, onReminder: (LoanEntity, Boolean) -> Unit,
) {
    AskNotificationPermission()
    val c = Sp.c
    val today = remember { LocalDate.now().toEpochDay() }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var closingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var expanded by remember { mutableStateOf<Long?>(null) }
    val list = (loans ?: emptyList()).sortedWith(compareBy({ it.status.ordinal }, { it.nextDueEpochDay }, { it.id }))
    val editing = list.firstOrNull { it.id == editingId }
    val deleting = list.firstOrNull { it.id == deletingId }
    val closing = list.firstOrNull { it.id == closingId }
    val active = list.filter { it.status == LoanStatus.ACTIVE }
    val plan = remember(active, today) { DebtPlanner.plan(active.map { it.toInput() }, today) }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ObHeader("EMIs & loans", onBack) { adding = true }
        if (loans == null) return@Column
        if (list.isEmpty()) {
            EmptyState(
                Icons.Outlined.AccountBalance, "No loans yet",
                "Add a loan or EMI to track your outstanding balance, see interest, and get a debt-free estimate and a reminder the day before each EMI.",
                action = { SpButton("Add EMI", { adding = true }, icon = Icons.Outlined.Add) },
            )
        } else {
            LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    SpCard {
                        Column(Modifier.padding(16.dp)) {
                            Text("Total outstanding debt", style = MaterialTheme.typography.labelMedium, color = c.inkMuted)
                            Text(rupee(ObligationMath.totalOutstanding(list)), style = numStyle(32), color = c.ink)
                            Gap(12)
                            Row {
                                ObStat("Monthly EMIs", rupee(ObligationMath.loanMonthly(list)), Modifier.weight(1f))
                                ObStat("Yearly EMIs", rupee(ObligationMath.loanYearly(list)), Modifier.weight(1f))
                            }
                            if (active.isNotEmpty()) {
                                Gap(12)
                                val next = active.minByOrNull { it.nextDueEpochDay }!!
                                Text(
                                    "Next: ${next.name} ${rupee(next.emiMinor)}, ${dueText(null, next.nextDueEpochDay, today).lowercase()}",
                                    style = MaterialTheme.typography.bodySmall, color = c.inkMuted,
                                )
                                Gap(8)
                                if (plan.allFinished && plan.debtFreeEpochDay != null) {
                                    Text(
                                        "Estimated debt-free: ${fullDate(plan.debtFreeEpochDay)} (${duration(plan.monthsToDebtFree ?: 0)})",
                                        style = MaterialTheme.typography.titleSmall, color = c.brand,
                                    )
                                    Text(
                                        (if (plan.approximate) "Approximate: loans without an interest rate are assumed to be interest free. " else "") +
                                            "Interest still to pay: ${rupee(plan.totalInterestMinor)}.",
                                        style = MaterialTheme.typography.bodySmall, color = c.inkMuted,
                                    )
                                } else if (!plan.allFinished) {
                                    Text(
                                        "At the current EMIs at least one loan is not being cleared, because the EMI does not cover its interest. No debt-free date can be given.",
                                        style = MaterialTheme.typography.bodySmall, color = c.expense,
                                    )
                                }
                            }
                            Gap(8)
                            Text("EMIs are loan repayments. Subscriptions are tracked separately and never counted as debt.", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
                        }
                    }
                }
                items(list, key = { it.id }) { l ->
                    LoanCard(
                        l, (payments ?: emptyList()).filter { it.loanId == l.id }, cats?.firstOrNull { it.id == l.categoryId }, today,
                        plan.outcomes.firstOrNull { it.id == l.id }, expanded == l.id, { expanded = if (expanded == l.id) null else l.id },
                        onPay = { onPay(l.id) }, onEdit = { editingId = l.id }, onClose = { closingId = l.id }, onDelete = { deletingId = l.id }, onReminder = { onReminder(l, it) },
                    )
                }
            }
        }
    }

    if (adding) LoanSheet(null, cats ?: emptyList(), { adding = false }) { onSave(it) }
    editing?.let { e -> LoanSheet(e, cats ?: emptyList(), { editingId = null }) { onSave(it) } }
    closing?.let { l ->
        ConfirmDialog("Close ${l.name}?", "Closed loans stop reminders and are no longer part of your outstanding debt. History is kept.", "Close loan", { onClose(l.id); closingId = null }, { closingId = null })
    }
    deleting?.let { d ->
        ConfirmDialog("Delete ${d.name}?", "Its repayment history is removed. EMIs you already recorded stay in your expenses.", "Delete", { onDelete(d.id); deletingId = null }, { deletingId = null }, danger = true)
    }
}

@Composable
private fun LoanCard(
    l: LoanEntity, pays: List<LoanPaymentEntity>, cat: CategoryEntity?, today: Long, outcome: com.spendza.app.data.LoanOutcome?,
    expanded: Boolean, onToggle: () -> Unit, onPay: () -> Unit, onEdit: () -> Unit, onClose: () -> Unit, onDelete: () -> Unit,
    onReminder: (Boolean) -> Unit,
) {
    val c = Sp.c
    val active = l.status == LoanStatus.ACTIVE
    val overdue = active && l.nextDueEpochDay < today
    val repaid = ObligationMath.repaidPercent(l)
    SpCard {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryBadge(cat, 40.dp)
                HGap(12)
                Column(Modifier.weight(1f)) {
                    Text(l.name, style = MaterialTheme.typography.titleSmall, color = c.ink)
                    Text(
                        if (!active) "Closed" else dueText(null, l.nextDueEpochDay, today), style = MaterialTheme.typography.bodySmall,
                        color = if (overdue) c.expense else c.inkMuted,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(rupee(l.emiMinor), style = numStyle(18), color = c.ink)
                    Text("EMI, ${l.freq.label.lowercase()}", style = MaterialTheme.typography.labelSmall, color = c.inkMuted)
                }
            }
            Gap(12)
            SpProgressBar(repaid / 100f, c.brand)
            Gap(6)
            Row {
                Text("$repaid% repaid", style = MaterialTheme.typography.labelMedium, color = c.inkMuted, modifier = Modifier.weight(1f))
                Text("Outstanding ${rupee(l.outstandingMinor)}", style = MaterialTheme.typography.labelMedium, color = c.ink)
            }
            if (active && outcome != null) {
                Gap(6)
                if (outcome.finished && outcome.completionEpochDay != null) {
                    Text(
                        "Last EMI around ${fullDate(outcome.completionEpochDay)}" + if (outcome.approximate) " (approximate, no interest rate set)" else "",
                        style = MaterialTheme.typography.bodySmall, color = c.inkMuted,
                    )
                } else {
                    Text("The EMI does not cover this loan's interest, so it will not be cleared at this rate.", style = MaterialTheme.typography.bodySmall, color = c.expense)
                }
            }
            Gap(8)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ObChip(if (active) "Active" else "Closed", if (active) c.brand else c.inkMuted)
                l.annualRateBps?.let { ObChip("%.2f%% %s".format(it / 100.0, if (l.interestType == InterestType.FLAT) "flat" else "p.a."), c.inkMuted) }
            }
            Gap(4)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (active) ObAction("Mark EMI paid", Icons.Outlined.Check, onPay)
                ObAction("History", if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.History, onToggle, c.inkMuted)
                Box(Modifier.weight(1f))
                ObMenu(buildList { add("Edit" to onEdit); if (active) add("Close loan" to onClose); add("Delete" to onDelete) })
            }
            if (expanded) {
                Gap(6)
                if (active) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Remind me one day before", style = MaterialTheme.typography.bodyMedium, color = c.ink, modifier = Modifier.weight(1f))
                        SpSwitch(l.reminderOn) { onReminder(it) }
                    }
                    Gap(6)
                }
                ObLine("Original loan", rupee(l.originalMinor))
                ObLine("Started", fullDate(l.startEpochDay))
                l.endEpochDay?.let { ObLine("Expected completion", fullDate(it)) }
                l.tenurePeriods?.let { ObLine("Tenure", "$it ${if (l.freq == BillFreq.MONTHLY) "months" else "years"}") }
                if (pays.isNotEmpty()) {
                    ObLine("Interest paid so far", rupee(pays.sumOf { it.interestMinor }), "From ${pays.size} recorded payment" + if (pays.size == 1) "" else "s")
                    Gap(6)
                    pays.take(12).forEach { p ->
                        ObLine(fullDate(p.paidEpochDay), rupee(p.amountMinor), "Principal ${rupee(p.principalMinor)}, interest ${rupee(p.interestMinor)}, balance ${rupee(p.balanceAfterMinor)}")
                    }
                    if (pays.size > 12) Text("Showing the latest 12 of ${pays.size}", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
                } else {
                    Text("No EMIs recorded yet, so interest paid is not shown.", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
                }
            }
        }
    }
}

@Composable
private fun LoanSheet(initial: LoanEntity?, cats: List<CategoryEntity>, onDismiss: () -> Unit, onSave: (LoanEntity) -> Unit) {
    val today = remember { LocalDate.now().toEpochDay() }
    fun plain(m: Long?) = m?.let { Money.toPlain(it).removeSuffix(".00") } ?: ""
    var name by rememberSaveable { mutableStateOf(initial?.name ?: "") }
    var original by rememberSaveable { mutableStateOf(plain(initial?.originalMinor)) }
    var outstanding by rememberSaveable { mutableStateOf(plain(initial?.outstandingMinor)) }
    var emi by rememberSaveable { mutableStateOf(plain(initial?.emiMinor)) }
    var freq by rememberSaveable { mutableStateOf(initial?.freq ?: BillFreq.MONTHLY) }
    var rate by rememberSaveable { mutableStateOf(initial?.annualRateBps?.let { "%.2f".format(it / 100.0).trimEnd('0').trimEnd('.') } ?: "") }
    var flat by rememberSaveable { mutableStateOf(initial?.interestType == InterestType.FLAT) }
    var tenure by rememberSaveable { mutableStateOf(initial?.tenurePeriods?.toString() ?: "") }
    var next by rememberSaveable { mutableStateOf(initial?.nextDueEpochDay ?: today) }
    var start by rememberSaveable { mutableStateOf(initial?.startEpochDay ?: today) }
    var end by rememberSaveable { mutableStateOf(initial?.endEpochDay) }
    var catId by rememberSaveable {
        mutableStateOf(initial?.categoryId ?: cats.firstOrNull { it.name == "Bills" }?.id ?: cats.firstOrNull { it.kind == TxType.EXPENSE }?.id)
    }
    var reminder by rememberSaveable { mutableStateOf(initial?.reminderOn ?: true) }
    var error by remember { mutableStateOf<String?>(null) }

    val suggested = run {
        val o = Money.parse(original)
        val r = rate.toDoubleOrNull()
        val t = tenure.toIntOrNull()
        if (o != null && r != null && t != null && t in 1..1200 && r in 0.0..100.0 && !flat) LoanMath.emi(o, r, t, freq) else null
    }

    ObSheetFrame(if (initial == null) "New EMI or loan" else "Edit EMI or loan", onDismiss) { close ->
        SpField(name, { name = it.take(60) }, "Loan name (e.g. Home loan)")
        Gap(10)
        SpField(original, { if (AMOUNT.matches(it)) original = it }, "Original loan amount in \u20B9", keyboardType = KeyboardType.Decimal)
        Gap(10)
        SpField(outstanding, { if (AMOUNT.matches(it)) outstanding = it }, "Outstanding balance in \u20B9", keyboardType = KeyboardType.Decimal)
        Gap(10)
        SpField(emi, { if (AMOUNT.matches(it)) emi = it }, "EMI amount in \u20B9", keyboardType = KeyboardType.Decimal)
        Gap(12)
        SegmentedControl(listOf("Monthly EMI", "Yearly EMI"), if (freq == BillFreq.MONTHLY) 0 else 1, { freq = if (it == 0) BillFreq.MONTHLY else BillFreq.YEARLY })
        Gap(10)
        SpField(rate, { if (PERCENT.matches(it)) rate = it }, "Interest rate % per year (recommended)", keyboardType = KeyboardType.Decimal)
        if (rate.isNotBlank()) {
            Gap(8)
            SegmentedControl(listOf("Reducing balance", "Flat rate"), if (flat) 1 else 0, { flat = it == 1 })
        } else {
            Gap(4)
            Text("Without a rate, estimates assume the loan has no interest and are labelled approximate.", style = MaterialTheme.typography.bodySmall, color = Sp.c.inkMuted)
        }
        Gap(10)
        SpField(tenure, { if (it.length <= 4 && it.all(Char::isDigit)) tenure = it }, "Tenure in ${if (freq == BillFreq.MONTHLY) "months" else "years"} (optional)", keyboardType = KeyboardType.Number)
        if (suggested != null) {
            Gap(6)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Calculated EMI: ${rupee(suggested)}", style = MaterialTheme.typography.bodySmall, color = Sp.c.inkMuted, modifier = Modifier.weight(1f))
                ObAction("Use", Icons.Outlined.Check, { emi = plain(suggested) })
            }
        }
        Gap(12)
        ObDateField("Next EMI date", next, { it?.let { d -> next = d } })
        Gap(10)
        ObDateField("Loan start date", start, { it?.let { d -> start = d } })
        Gap(10)
        ObDateField("Expected completion (optional)", end, { end = it }, clearable = true)
        Gap(12)
        Text("Category", style = MaterialTheme.typography.labelMedium, color = Sp.c.inkMuted)
        Gap(6)
        ObCategoryPicker(cats, catId) { catId = it }
        Gap(12)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Remind me one day before", style = MaterialTheme.typography.bodyMedium, color = Sp.c.ink, modifier = Modifier.weight(1f))
            SpSwitch(reminder) { reminder = it }
        }
        if (error != null) {
            Gap(10)
            Text(error!!, style = MaterialTheme.typography.bodySmall, color = Sp.c.expense)
        }
        Gap(16)
        SpButton("Save", {
            val o = Money.parse(original)
            val out = if (outstanding.isBlank()) null else Money.parse(outstanding)
            val e = Money.parse(emi)
            val r = if (rate.isBlank()) null else rate.toDoubleOrNull()
            val t = if (tenure.isBlank()) null else tenure.toIntOrNull()
            val cid = catId
            error = when {
                name.isBlank() -> "Enter a loan name"
                o == null -> "Enter the original loan amount"
                out == null -> "Enter the outstanding balance (it must be above zero)"
                out > o -> "The outstanding balance cannot be more than the original amount"
                e == null -> "Enter the EMI amount"
                rate.isNotBlank() && (r == null || r > 100.0) -> "Interest rate must be between 0% and 100%"
                tenure.isNotBlank() && (t == null || t < 1) -> "Enter a valid tenure"
                end != null && end!! < start -> "Completion date cannot be before the start date"
                cid == null -> "Choose a category"
                else -> null
            }
            if (error == null && o != null && out != null && e != null && cid != null) {
                val bps = r?.let { (it * 100).roundToInt() }
                onSave(
                    LoanEntity(
                        id = initial?.id ?: 0, name = name.trim(), originalMinor = o, outstandingMinor = out, emiMinor = e, freq = freq,
                        annualRateBps = bps, interestType = if (bps == null) InterestType.NONE else if (flat) InterestType.FLAT else InterestType.REDUCING,
                        anchorEpochDay = next, nextDueEpochDay = next, startEpochDay = start, endEpochDay = end, tenurePeriods = t,
                        status = initial?.status ?: LoanStatus.ACTIVE, reminderOn = reminder, categoryId = cid,
                        createdAt = initial?.createdAt ?: System.currentTimeMillis(),
                    ),
                )
                close()
            }
        }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Check)
    }
}

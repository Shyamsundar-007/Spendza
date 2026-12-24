package com.spendza.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.spendza.app.data.CategoryEntity
import com.spendza.app.data.CategoryPicker
import com.spendza.app.data.CurrencyInfo
import com.spendza.app.data.DefaultCategories
import com.spendza.app.data.Freq
import com.spendza.app.data.Money
import com.spendza.app.data.TransactionEntity
import com.spendza.app.data.TxType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

private val AMOUNT_INPUT = Regex("""\d{0,10}(\.\d{0,2})?""")

@Composable
private fun CategoryChoice(cat: CategoryEntity, selected: Boolean, onClick: () -> Unit) {
    val c = Sp.c
    val scale by animateFloatAsState(if (selected) 1.06f else 1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium), label = "choice")
    val col = Color(cat.color)
    Column(
        Modifier.width(76.dp).graphicsLayer { scaleX = scale; scaleY = scale }.pressable(haptic = true, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(52.dp).clip(RoundedCornerShape(16.dp))
                .background(col.copy(alpha = if (selected) 0.24f else 0.12f))
                .border(if (selected) 2.dp else 1.dp, if (selected) col else Color.Transparent, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) { Icon(CategoryIcons.get(cat.iconKey), null, tint = col, modifier = Modifier.size(26.dp)) }
        Text(
            cat.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (selected) c.ink else c.inkMuted, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** The in-progress form, handed back when the sheet reopens after the user returns from creating a category. */
data class TxDraft(
    val type: TxType, val amountText: String, val categoryId: Long?, val epochDay: Long,
    val note: String, val repeat: Boolean, val freq: Freq,
)

/** Action tile, always last in the grid. Not a category: it is never selected, saved or counted. */
@Composable
private fun AddCategoryTile(onClick: () -> Unit) {
    val c = Sp.c
    Column(
        Modifier.width(76.dp).semantics(mergeDescendants = true) { contentDescription = "Add category" }
            .pressable(haptic = true, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(52.dp).clip(RoundedCornerShape(16.dp))
                .background(c.brand.copy(alpha = 0.10f))
                .border(1.5.dp, c.brand, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Add, null, tint = c.brand, modifier = Modifier.size(26.dp)) }
        Text(
            "Add", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = c.brand, modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** Add / edit sheet for both expenses and income. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TransactionSheet(
    initial: TransactionEntity?, defaultType: TxType, categories: List<CategoryEntity>, cur: CurrencyInfo,
    onDismiss: () -> Unit, onSave: (TransactionEntity, Freq?) -> Unit,
    draft: TxDraft? = null, onAddCategory: (TxDraft) -> Unit = {},
) {
    val c = Sp.c
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var type by rememberSaveable { mutableStateOf(draft?.type ?: initial?.type ?: defaultType) }
    var amountText by rememberSaveable { mutableStateOf(draft?.amountText ?: initial?.let { Money.toPlain(it.amountMinor).removeSuffix(".00") } ?: "") }
    var categoryId by rememberSaveable { mutableStateOf(if (draft != null) draft.categoryId else initial?.categoryId) }
    var epochDay by rememberSaveable { mutableStateOf(draft?.epochDay ?: initial?.epochDay ?: LocalDate.now().toEpochDay()) }
    var note by rememberSaveable { mutableStateOf(draft?.note ?: initial?.note ?: "") }
    var repeat by rememberSaveable { mutableStateOf(draft?.repeat ?: false) }
    var freq by rememberSaveable { mutableStateOf(draft?.freq ?: Freq.MONTHLY) }
    var amountError by remember { mutableStateOf<String?>(null) }
    var categoryError by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    val focus = remember { FocusRequester() }
    val options = remember(categories, type) { CategoryPicker.options(categories, type, keepId = initial?.categoryId ?: draft?.categoryId) }

    LaunchedEffect(type) { if (categoryId != null && options.none { it.id == categoryId }) categoryId = null }
    LaunchedEffect(Unit) { if (initial == null) { delay(300); runCatching { focus.requestFocus() } } }

    fun close() { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }

    fun submit() {
        val minor = Money.parse(amountText)
        val cid = categoryId
        amountError = if (minor == null) "Enter an amount above zero (max 2 decimals)" else null
        categoryError = cid == null
        if (minor == null || cid == null) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch {
                repeat(3) { shake.animateTo(12f, tween(45)); shake.animateTo(-12f, tween(45)) }
                shake.animateTo(0f, tween(45))
            }
            return
        }
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        onSave(
            TransactionEntity(
                id = initial?.id ?: 0, type = type, amountMinor = minor, categoryId = cid, epochDay = epochDay,
                note = note.trim().take(200), createdAt = initial?.createdAt ?: System.currentTimeMillis(),
                recurringId = initial?.recurringId, isSample = false,
            ),
            if (repeat && initial == null) freq else null,
        )
        close()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.bg,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (initial != null) "Edit transaction" else if (type == TxType.EXPENSE) "New expense" else "New income",
                    style = MaterialTheme.typography.headlineSmall, color = c.ink, modifier = Modifier.weight(1f),
                )
                Icon(Icons.Outlined.Close, "Close", tint = c.inkMuted, modifier = Modifier.size(36.dp).clip(CircleShape).pressable(onClick = { close() }).padding(7.dp))
            }
            Gap(14)
            SegmentedControl(listOf("Expense", "Income"), if (type == TxType.EXPENSE) 0 else 1, { type = if (it == 0) TxType.EXPENSE else TxType.INCOME })
            Gap(20)
            Column(Modifier.fillMaxWidth().offset { IntOffset(shake.value.roundToInt(), 0) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(cur.symbol.trim(), style = numStyle(34), color = c.inkMuted)
                    Box(Modifier.padding(start = 8.dp).weight(1f)) {
                        BasicTextField(
                            value = amountText,
                            onValueChange = { v -> if (AMOUNT_INPUT.matches(v)) { amountText = v; amountError = null } },
                            textStyle = numStyle(44).copy(color = if (type == TxType.INCOME) c.income else c.ink),
                            cursorBrush = SolidColor(c.brand), singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus),
                            decorationBox = { inner ->
                                if (amountText.isEmpty()) Text("0", style = numStyle(44), color = c.inkMuted.copy(alpha = 0.35f))
                                inner()
                            },
                        )
                    }
                }
                if (amountError != null) Text(amountError!!, style = MaterialTheme.typography.bodySmall, color = c.expense)
            }
            Gap(20)
            Text("Category", style = MaterialTheme.typography.labelLarge, color = if (categoryError) c.expense else c.inkMuted)
            Gap(10)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(10.dp), maxItemsInEachRow = 4) {
                options.forEach { cat ->
                    CategoryChoice(cat, selected = cat.id == categoryId, onClick = { categoryId = cat.id; categoryError = false })
                }
                AddCategoryTile(onClick = {
                    onAddCategory(TxDraft(type, amountText, categoryId, epochDay, note, repeat, freq))
                    close()
                })
            }
            if (categoryError) Text("Pick a category", style = MaterialTheme.typography.bodySmall, color = c.expense)
            Gap(18)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(12.dp)).pressable(onClick = { showPicker = true }).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.CalendarMonth, null, tint = c.brand, modifier = Modifier.size(22.dp))
                Text(dayLabel(epochDay), style = MaterialTheme.typography.bodyLarge, color = c.ink, modifier = Modifier.padding(start = 12.dp).weight(1f))
                Text("Change", style = MaterialTheme.typography.labelLarge, color = c.brand)
            }
            Gap(12)
            SpField(note, { if (it.length <= 200) note = it }, "Note (optional)", singleLine = false)
            if (initial == null) {
                Gap(12)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Repeat, null, tint = c.inkMuted, modifier = Modifier.size(22.dp))
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text("Repeat", style = MaterialTheme.typography.titleSmall, color = c.ink)
                        Text("Creates this automatically on schedule", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
                    }
                    SpSwitch(repeat) { repeat = it }
                }
                if (repeat) {
                    Gap(10)
                    SegmentedControl(Freq.entries.map { it.label }, Freq.entries.indexOf(freq), { freq = Freq.entries[it] })
                }
            }
            Gap(22)
            SpButton(
                if (initial != null) "Save changes" else if (type == TxType.EXPENSE) "Add expense" else "Add income",
                onClick = { submit() }, modifier = Modifier.fillMaxWidth(), icon = Icons.Outlined.Check,
            )
        }
    }

    if (showPicker) {
        val st = rememberDatePickerState(initialSelectedDateMillis = epochDay * 86_400_000L)
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    st.selectedDateMillis?.let { epochDay = Math.floorDiv(it, 86_400_000L) }
                    showPicker = false
                }) { Text("OK", color = c.brand) }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("Cancel", color = c.inkMuted) } },
        ) { DatePicker(st) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionDetailSheet(
    t: TransactionEntity, cat: CategoryEntity?, cur: CurrencyInfo,
    onEdit: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit,
) {
    val c = Sp.c
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var confirm by remember { mutableStateOf(false) }
    val income = t.type == TxType.INCOME
    fun closeThen(after: () -> Unit) { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss(); after() } }

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.bg,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            CategoryBadge(cat, 64.dp)
            Gap(10)
            Text(cat?.name ?: "Uncategorised", style = MaterialTheme.typography.titleMedium, color = c.inkMuted)
            Gap(4)
            AnimatedAmount(
                t.amountMinor, cur, numStyle(40), if (income) c.income else c.ink,
            )
            Text(if (income) "Income" else "Expense", style = MaterialTheme.typography.labelMedium, color = c.inkMuted)
            Gap(20)
            SpCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    DetailLine("Date", fullDate(t.epochDay))
                    DetailLine("Note", t.note.ifBlank { "No note" })
                    if (t.recurringId != null) DetailLine("Source", "Recurring rule")
                    if (t.isSample) DetailLine("Source", "Sample data")
                }
            }
            Gap(20)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SpButton("Delete", onClick = { confirm = true }, modifier = Modifier.weight(1f), filled = false, danger = true, icon = Icons.Outlined.Delete)
                SpButton("Edit", onClick = { closeThen(onEdit) }, modifier = Modifier.weight(1f), icon = Icons.Outlined.Edit)
            }
        }
    }
    if (confirm) {
        ConfirmDialog(
            "Delete transaction?", "You can undo this right after.", "Delete",
            onConfirm = { confirm = false; closeThen(onDelete) }, onDismiss = { confirm = false }, danger = true,
        )
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    val c = Sp.c
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = c.inkMuted, modifier = Modifier.width(72.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = c.ink, modifier = Modifier.weight(1f))
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CategoryEditorSheet(
    initial: CategoryEntity?, kind: TxType, takenNames: Set<String>,
    onSave: (CategoryEntity) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit,
) {
    val c = Sp.c
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by rememberSaveable { mutableStateOf(initial?.name ?: "") }
    var icon by rememberSaveable { mutableStateOf(initial?.iconKey ?: "wallet") }
    var color by rememberSaveable { mutableStateOf(initial?.color ?: DefaultCategories.palette.first()) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    fun close() { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheetState, containerColor = c.bg,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryBadge(CategoryEntity(name = name, iconKey = icon, color = color, kind = kind), 52.dp)
                Text(
                    if (initial == null) "New category" else "Edit category",
                    style = MaterialTheme.typography.headlineSmall, color = c.ink, modifier = Modifier.padding(start = 14.dp),
                )
            }
            Gap(18)
            SpField(name, { if (it.length <= 24) { name = it; error = null } }, "Name", error = error)
            Gap(18)
            Text("Icon", style = MaterialTheme.typography.labelLarge, color = c.inkMuted)
            Gap(8)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CategoryIcons.all.forEach { (key, vec) ->
                    val sel = key == icon
                    Box(
                        Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (sel) Color(color).copy(alpha = 0.2f) else c.surface)
                            .border(if (sel) 2.dp else 1.dp, if (sel) Color(color) else c.border, RoundedCornerShape(14.dp))
                            .pressable(haptic = true, onClick = { icon = key }),
                        contentAlignment = Alignment.Center,
                    ) { Icon(vec, key, tint = if (sel) Color(color) else c.inkMuted, modifier = Modifier.size(22.dp)) }
                }
            }
            Gap(18)
            Text("Colour", style = MaterialTheme.typography.labelLarge, color = c.inkMuted)
            Gap(8)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DefaultCategories.palette.forEach { col ->
                    val sel = col == color
                    val s by animateFloatAsState(if (sel) 1.12f else 1f, spring(dampingRatio = 0.5f), label = "swatch")
                    Box(
                        Modifier.size(38.dp).graphicsLayer { scaleX = s; scaleY = s }.clip(CircleShape).background(Color(col))
                            .pressable(haptic = true, onClick = { color = col }),
                        contentAlignment = Alignment.Center,
                    ) { if (sel) Icon(Icons.Outlined.Check, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
                }
            }
            Gap(22)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (onDelete != null) {
                    SpButton("Delete", onClick = { confirmDelete = true }, modifier = Modifier.weight(1f), filled = false, danger = true)
                }
                SpButton(
                    "Save", modifier = Modifier.weight(1f),
                    onClick = {
                        val n = name.trim()
                        when {
                            n.isEmpty() -> error = "Give it a name"
                            CategoryPicker.isReservedName(n) && n != initial?.name -> error = "That name is reserved for the Add button"
                            n.lowercase() in takenNames && n.lowercase() != initial?.name?.lowercase() -> error = "That name already exists"
                            else -> {
                                onSave(
                                    CategoryEntity(
                                        id = initial?.id ?: 0, name = n, iconKey = icon, color = color, kind = kind,
                                        isDefault = initial?.isDefault ?: false, sortOrder = initial?.sortOrder ?: 0,
                                    ),
                                )
                                close()
                            }
                        }
                    },
                )
            }
        }
    }
    if (confirmDelete && onDelete != null) {
        ConfirmDialog(
            "Delete category?", "Its transactions will move to a default category. This can't be undone.", "Delete",
            onConfirm = { confirmDelete = false; onDelete(); close() }, onDismiss = { confirmDelete = false }, danger = true,
        )
    }
}

/** Amount prompt used for budgets. */
@Composable
fun AmountDialog(
    title: String, cur: CurrencyInfo, initialMinor: Long?, onSave: (Long) -> Unit, onRemove: (() -> Unit)?, onDismiss: () -> Unit,
) {
    val c = Sp.c
    var text by rememberSaveable { mutableStateOf(initialMinor?.let { Money.toPlain(it).removeSuffix(".00") } ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = c.surface,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall, color = c.ink) },
        text = {
            SpField(
                text, { if (AMOUNT_INPUT.matches(it)) { text = it; error = null } }, "Monthly limit",
                keyboardType = KeyboardType.Decimal, error = error, leading = { Text(cur.symbol.trim(), color = c.inkMuted) },
            )
        },
        confirmButton = {
            TextButton(onClick = {
                val m = Money.parse(text)
                if (m == null) error = "Enter an amount above zero" else onSave(m)
            }) { Text("Save", color = c.brand) }
        },
        dismissButton = {
            Row {
                if (onRemove != null) TextButton(onClick = onRemove) { Text("Remove", color = c.expense) }
                TextButton(onClick = onDismiss) { Text("Cancel", color = c.inkMuted) }
            }
        },
    )
}

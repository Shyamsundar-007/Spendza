package com.spendza.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.CurrencyExchange
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import com.spendza.app.AppViewModel
import com.spendza.app.data.CategoryEntity
import com.spendza.app.data.Currencies
import com.spendza.app.data.CurrencyInfo
import com.spendza.app.data.Freq
import com.spendza.app.data.Money
import com.spendza.app.data.Prefs
import com.spendza.app.data.RecurringEntity
import com.spendza.app.data.Stats
import com.spendza.app.data.ThemeMode
import com.spendza.app.data.TransactionEntity
import com.spendza.app.data.TxType
import com.spendza.app.ui.CategoryBadge
import com.spendza.app.ui.CategoryEditorSheet
import com.spendza.app.ui.EmptyState
import com.spendza.app.ui.Gap
import com.spendza.app.ui.HGap
import com.spendza.app.ui.SegmentedControl
import com.spendza.app.ui.Sp
import com.spendza.app.ui.SpButton
import com.spendza.app.ui.SpCard
import com.spendza.app.ui.SpSwitch
import com.spendza.app.ui.dayLabel
import com.spendza.app.ui.enter
import com.spendza.app.ui.numStyle
import com.spendza.app.ui.pressable
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun BackHeader(title: String, onBack: () -> Unit) {
    val c = Sp.c
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Outlined.ArrowBack, "Back", tint = c.ink,
            modifier = Modifier.size(44.dp).clip(CircleShape).pressable(haptic = true) { onBack() }.padding(10.dp),
        )
        Text(title, style = MaterialTheme.typography.headlineSmall, color = c.ink, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun SettingRow(
    icon: ImageVector, title: String, subtitle: String? = null, onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = Sp.c
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.pressable { onClick() } else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c.brand, modifier = Modifier.size(22.dp))
        HGap(14)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.ink)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
        }
        trailing?.invoke()
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Text(title.uppercase(), style = MaterialTheme.typography.labelMedium, color = Sp.c.inkMuted, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp, top = 6.dp))
    SpCard { Column { content() } }
    Gap(14)
}

@Composable
private fun PasswordDialog(
    title: String, body: String, confirm: Boolean, okLabel: String, onOk: (String) -> Unit, onDismiss: () -> Unit,
) {
    val c = Sp.c
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val colors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.brand, unfocusedBorderColor = c.border, focusedTextColor = c.ink, unfocusedTextColor = c.ink,
        cursorColor = c.brand, focusedLabelColor = c.brand, unfocusedLabelColor = c.inkMuted,
    )
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = c.surface,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall, color = c.ink) },
        text = {
            Column {
                Text(body, style = MaterialTheme.typography.bodyMedium, color = c.inkMuted)
                Gap(12)
                OutlinedTextField(
                    pw, { pw = it; error = null }, label = { Text(if (confirm) "Password (optional)" else "Password") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), colors = colors,
                    shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(),
                )
                if (confirm && pw.isNotEmpty()) {
                    Gap(8)
                    OutlinedTextField(
                        pw2, { pw2 = it; error = null }, label = { Text("Confirm password") },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), colors = colors,
                        shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (error != null) Text(error!!, style = MaterialTheme.typography.bodySmall, color = c.expense, modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    !confirm && pw.isEmpty() -> error = "Enter the password"
                    confirm && pw.isNotEmpty() && pw.length < 6 -> error = "Use at least 6 characters"
                    confirm && pw.isNotEmpty() && pw != pw2 -> error = "Passwords don't match"
                    else -> onOk(pw)
                }
            }) { Text(okLabel, color = c.brand) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = c.inkMuted) } },
    )
}

@Composable
fun SettingsScreen(
    vm: AppViewModel, prefs: Prefs, hasSamples: Boolean,
    onCategories: () -> Unit, onRecurring: () -> Unit, onSetLock: (Boolean) -> Unit,
) {
    val c = Sp.c
    val ctx = LocalContext.current
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
    val cur = Currencies.byCode(prefs.currency)
    var currencyDialog by remember { mutableStateOf(false) }
    var backupDialog by remember { mutableStateOf(false) }
    var pendingPassword by remember { mutableStateOf("") }
    val restorePwFor by vm.restorePasswordFor.collectAsState()
    val restoreConfirm by vm.restoreConfirm.collectAsState()

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) vm.exportCsv(uri)
    }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.backup(uri, pendingPassword)
        pendingPassword = ""
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.restoreFrom(uri, null)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, color = c.ink, modifier = Modifier.padding(top = 12.dp, bottom = 14.dp))

        Column(Modifier.enter(0)) {
            Group("Appearance") {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.DarkMode, null, tint = c.brand, modifier = Modifier.size(22.dp))
                        HGap(14)
                        Text("Theme", style = MaterialTheme.typography.titleSmall, color = c.ink)
                    }
                    Gap(12)
                    SegmentedControl(ThemeMode.entries.map { it.label }, ThemeMode.entries.indexOf(prefs.theme), { vm.setTheme(ThemeMode.entries[it]) })
                }
                HorizontalDivider(color = c.border)
                SettingRow(Icons.Outlined.CurrencyExchange, "Currency", cur.code + " \u00B7 " + cur.name, { currencyDialog = true })
            }
        }

        Column(Modifier.enter(1)) {
            Group("Security") {
                SettingRow(
                    Icons.Outlined.Fingerprint, "App lock", "Require biometrics or your screen lock to open Spendza",
                    trailing = { SpSwitch(prefs.appLock) { onSetLock(it) } },
                )
            }
            Group("Manage") {
                SettingRow(Icons.Outlined.Category, "Categories", "Create, rename, recolour and delete", onCategories)
                HorizontalDivider(color = c.border)
                SettingRow(Icons.Outlined.Repeat, "Recurring transactions", "Pause or remove repeating rules", onRecurring)
            }
        }

        Column(Modifier.enter(2)) {
            Group("Your data") {
                SettingRow(Icons.Outlined.Download, "Export to CSV", "All transactions, opens in any spreadsheet", { csvLauncher.launch("spendza-export-${LocalDate.now()}.csv") })
                HorizontalDivider(color = c.border)
                SettingRow(Icons.Outlined.Backup, "Back up", "Save everything to a file, optionally password protected", { backupDialog = true })
                HorizontalDivider(color = c.border)
                SettingRow(Icons.Outlined.Restore, "Restore from backup", "Replaces the data currently in the app", { restoreLauncher.launch(arrayOf("*/*")) })
                HorizontalDivider(color = c.border)
                if (hasSamples) SettingRow(Icons.Outlined.CleaningServices, "Remove sample data", "Deletes only the labelled demo transactions", { vm.removeSample() })
                else SettingRow(Icons.Outlined.Science, "Load sample data", "Adds clearly labelled demo transactions", { vm.loadSample() })
            }
            Group("About") {
                SettingRow(Icons.Outlined.Lock, "Spendza $version", "Stored only on this device. No account, no analytics, and the app has no internet permission.")
            }
        }
        Gap(110)
    }

    if (currencyDialog) {
        AlertDialog(
            onDismissRequest = { currencyDialog = false }, containerColor = c.surface,
            title = { Text("Currency", style = MaterialTheme.typography.headlineSmall, color = c.ink) },
            text = {
                LazyColumn(Modifier.height(340.dp)) {
                    items(Currencies.all, key = { it.code }) { cc ->
                        Row(
                            Modifier.fillMaxWidth().pressable { vm.setCurrency(cc.code); currencyDialog = false }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(cc.symbol.trim(), style = numStyle(20), color = c.brand, modifier = Modifier.size(width = 44.dp, height = 28.dp))
                            Text(cc.name + " (" + cc.code + ")", style = MaterialTheme.typography.bodyLarge, color = c.ink, modifier = Modifier.weight(1f))
                            if (cc.code == prefs.currency) Icon(Icons.Outlined.Check, null, tint = c.brand)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { currencyDialog = false }) { Text("Close", color = c.inkMuted) } },
        )
    }

    if (backupDialog) {
        PasswordDialog(
            "Back up your data", "Add a password to encrypt the file with AES-256, or leave it empty for a plain backup. If you forget the password, the backup cannot be opened.",
            confirm = true, okLabel = "Choose location",
            onOk = { pw ->
                pendingPassword = pw
                backupDialog = false
                backupLauncher.launch("spendza-backup-${LocalDate.now()}.spzb")
            },
            onDismiss = { backupDialog = false },
        )
    }

    restorePwFor?.let { uri ->
        PasswordDialog(
            "Encrypted backup", "Enter the password you used when creating this backup.",
            confirm = false, okLabel = "Unlock",
            onOk = { pw -> vm.restorePasswordFor.value = null; vm.restoreFrom(uri, pw) },
            onDismiss = { vm.cancelRestore() },
        )
    }

    restoreConfirm?.let { data ->
        AlertDialog(
            onDismissRequest = { vm.cancelRestore() }, containerColor = c.surface,
            title = { Text("Replace current data?", style = MaterialTheme.typography.headlineSmall, color = c.ink) },
            text = {
                Text(
                    "This backup has ${data.transactions.size} transactions, ${data.categories.size} categories and ${data.budgets.size} budgets. Everything currently in Spendza will be replaced.",
                    style = MaterialTheme.typography.bodyMedium, color = c.inkMuted,
                )
            },
            confirmButton = { TextButton(onClick = { vm.confirmRestore() }) { Text("Replace", color = c.expense) } },
            dismissButton = { TextButton(onClick = { vm.cancelRestore() }) { Text("Cancel", color = c.inkMuted) } },
        )
    }
}

@Composable
fun CategoriesScreen(
    cats: List<CategoryEntity>?, txs: List<TransactionEntity>?, cur: CurrencyInfo,
    onBack: () -> Unit, onSave: (CategoryEntity) -> Unit, onDelete: (Long) -> Unit,
) {
    val c = Sp.c
    var kindIdx by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf<CategoryEntity?>(null) }
    var creating by remember { mutableStateOf(false) }
    val kind = if (kindIdx == 0) TxType.EXPENSE else TxType.INCOME

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        BackHeader("Categories", onBack)
        Gap(8)
        SegmentedControl(listOf("Expense", "Income"), kindIdx, { kindIdx = it })
        Gap(10)
        val list = (cats ?: emptyList()).filter { it.kind == kind }
        val ym = remember { YearMonth.now() }
        val (from, to) = Stats.monthBounds(ym)
        val totals = remember(txs, kindIdx) { txs?.let { Stats.categoryTotals(it, from, to, kind).toMap() } ?: emptyMap() }
        val allTime = remember(txs, kindIdx) { txs?.let { Stats.categoryTotals(it, Long.MIN_VALUE, Long.MAX_VALUE, kind).toMap() } ?: emptyMap() }
        if (list.isEmpty()) {
            EmptyState(Icons.Outlined.Category, "No categories", "Create one to get started.")
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(list, key = { it.id }) { cat ->
                    Row(
                        Modifier.fillMaxWidth().animateItemCompat().pressable { editing = cat }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CategoryBadge(cat, 46.dp)
                        HGap(14)
                        Column(Modifier.weight(1f)) {
                            Text(cat.name, style = MaterialTheme.typography.titleSmall, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (cat.isDefault) "Default" else "Custom",
                                style = MaterialTheme.typography.bodySmall, color = c.inkMuted,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(Money.format(totals[cat.id] ?: 0L, cur, false), style = numStyle(16), color = c.ink)
                            Text("this month", style = MaterialTheme.typography.labelSmall, color = c.inkMuted)
                            if ((allTime[cat.id] ?: 0L) > 0) Text(Money.format(allTime[cat.id] ?: 0L, cur, false) + " all time", style = MaterialTheme.typography.labelSmall, color = c.inkMuted)
                        }
                    }
                    HorizontalDivider(color = c.border)
                }
            }
        }
        Gap(10)
        SpButton("New category", { creating = true }, Modifier.fillMaxWidth(), icon = Icons.Outlined.Add)
        Gap(16)
    }

    val taken = (cats ?: emptyList()).filter { it.kind == kind }.map { it.name.lowercase() }.toSet()
    if (creating) {
        CategoryEditorSheet(null, kind, taken, onSave = onSave, onDelete = null, onDismiss = { creating = false })
    }
    editing?.let { cat ->
        CategoryEditorSheet(
            cat, cat.kind, taken, onSave = onSave,
            onDelete = if (cat.isDefault) null else { { onDelete(cat.id) } },
            onDismiss = { editing = null },
        )
    }
}

private fun Modifier.animateItemCompat(): Modifier = this

@Composable
fun RecurringScreen(
    recurring: List<RecurringEntity>?, cats: List<CategoryEntity>?, cur: CurrencyInfo,
    onBack: () -> Unit, onToggle: (RecurringEntity, Boolean) -> Unit, onDelete: (RecurringEntity) -> Unit,
) {
    val c = Sp.c
    var confirm by remember { mutableStateOf<RecurringEntity?>(null) }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        BackHeader("Recurring", onBack)
        Gap(8)
        val list = recurring ?: emptyList()
        if (list.isEmpty()) {
            EmptyState(
                Icons.Outlined.Repeat, "Nothing repeating",
                "When you add a transaction, switch on Repeat to create a daily, weekly or monthly rule.",
            )
        } else {
            val catMap = (cats ?: emptyList()).associateBy { it.id }
            LazyColumn {
                items(list, key = { it.id }) { r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        CategoryBadge(catMap[r.categoryId], 44.dp)
                        HGap(12)
                        Column(Modifier.weight(1f)) {
                            Text(
                                (if (r.type == TxType.INCOME) "+" else "\u2212") + Money.format(r.amountMinor, cur),
                                style = numStyle(18), color = if (r.type == TxType.INCOME) c.income else c.ink,
                            )
                            Text(
                                (catMap[r.categoryId]?.name ?: "Other") + " \u00B7 " + r.freq.label + " from " + dayLabel(r.startEpochDay),
                                style = MaterialTheme.typography.bodySmall, color = c.inkMuted, maxLines = 2,
                            )
                        }
                        SpSwitch(r.active) { onToggle(r, it) }
                        Icon(
                            Icons.Outlined.Delete, "Delete rule", tint = c.expense,
                            modifier = Modifier.size(40.dp).clip(CircleShape).pressable { confirm = r }.padding(9.dp),
                        )
                    }
                    HorizontalDivider(color = c.border)
                }
            }
        }
    }
    confirm?.let { r ->
        com.spendza.app.ui.ConfirmDialog(
            "Remove recurring rule?", "Transactions it already created are kept. No new ones will be added.", "Remove",
            onConfirm = { onDelete(r); confirm = null }, onDismiss = { confirm = null }, danger = true,
        )
    }
}

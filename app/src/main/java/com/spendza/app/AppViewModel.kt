package com.spendza.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spendza.app.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth

data class UiEvent(
    val message: String,
    val isError: Boolean = false,
    val actionLabel: String? = null,
    val action: (() -> Unit)? = null,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val db = AppDatabase.build(app)
    val repo = Repository(db)
    private val prefsRepo = PrefsRepository(app)

    private fun <T> Flow<T>.eager(): StateFlow<T?> = stateIn<T?>(viewModelScope, SharingStarted.Eagerly, null)

    /** null means "still loading" so screens can show a loading transition instead of an empty state. */
    val categories: StateFlow<List<CategoryEntity>?> = repo.categories.eager()
    val transactions: StateFlow<List<TransactionEntity>?> = repo.transactions.eager()
    val budgets: StateFlow<List<BudgetEntity>?> = repo.budgets.eager()
    val recurring: StateFlow<List<RecurringEntity>?> = repo.recurring.eager()
    val prefs: StateFlow<Prefs?> = prefsRepo.flow.eager()

    val month = MutableStateFlow(YearMonth.now())

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    /** Restore flow state: password prompt, then a confirmation before anything is replaced. */
    val restorePasswordFor = MutableStateFlow<Uri?>(null)
    val restoreConfirm = MutableStateFlow<BackupData?>(null)

    init {
        viewModelScope.launch {
            repo.ensureDefaults()
            repo.processRecurring(LocalDate.now())
        }
    }

    private fun ok(msg: String) { _events.tryEmit(UiEvent(msg)) }
    private fun fail(msg: String) { _events.tryEmit(UiEvent(msg, isError = true)) }

    private fun guarded(fallback: String, block: suspend () -> Unit) = viewModelScope.launch {
        try { block() } catch (e: Exception) { fail(e.message?.takeIf { it.isNotBlank() } ?: fallback) }
    }

    // ---- transactions ----
    fun saveTransaction(t: TransactionEntity, recurrence: Freq?) = guarded("Could not save") {
        val isNew = t.id == 0L
        if (isNew && recurrence != null) {
            repo.addRecurring(
                RecurringEntity(
                    type = t.type, amountMinor = t.amountMinor, categoryId = t.categoryId,
                    note = t.note, freq = recurrence, startEpochDay = t.epochDay,
                ),
            )
            repo.processRecurring(LocalDate.now())
            ok("Recurring " + (if (t.type == TxType.INCOME) "income" else "expense") + " scheduled")
        } else {
            repo.saveTransaction(t)
            ok(if (isNew) "Added" else "Changes saved")
        }
    }

    fun deleteTransaction(t: TransactionEntity) = guarded("Could not delete") {
        repo.deleteTransaction(t)
        _events.tryEmit(UiEvent("Transaction deleted", actionLabel = "Undo", action = {
            guarded("Could not restore") { repo.restoreTransaction(t) }
        }))
    }

    // ---- categories ----
    fun saveCategory(c: CategoryEntity) = guarded("Could not save category") {
        repo.saveCategory(c)
        ok("Category saved")
    }

    fun deleteCategory(id: Long) = guarded("Could not delete category") {
        if (repo.deleteCategory(id)) ok("Category deleted. Its transactions moved to a default category.")
        else fail("Default categories can't be deleted")
    }

    // ---- budgets ----
    fun setBudget(categoryId: Long, minor: Long) = guarded("Could not save budget") {
        repo.setBudget(categoryId, minor)
        ok("Budget saved")
    }

    fun clearBudget(categoryId: Long) = guarded("Could not remove budget") {
        repo.clearBudget(categoryId)
        ok("Budget removed")
    }

    // ---- recurring ----
    fun setRecurringActive(r: RecurringEntity, active: Boolean) = guarded("Could not update") {
        repo.updateRecurring(r.copy(active = active))
        if (active) repo.processRecurring(LocalDate.now())
    }

    fun deleteRecurring(r: RecurringEntity) = guarded("Could not delete") {
        repo.deleteRecurring(r)
        ok("Recurring rule removed. Past transactions are kept.")
    }

    // ---- preferences ----
    fun setCurrency(code: String) { viewModelScope.launch { prefsRepo.setCurrency(code) } }
    fun setTheme(mode: ThemeMode) { viewModelScope.launch { prefsRepo.setTheme(mode) } }
    fun setAppLock(on: Boolean) { viewModelScope.launch { prefsRepo.setAppLock(on) } }

    fun finishOnboarding(withSample: Boolean) = guarded("Could not finish setup") {
        if (withSample) repo.loadSample(LocalDate.now())
        prefsRepo.setOnboarded()
    }

    fun loadSample() = guarded("Could not load sample data") {
        repo.loadSample(LocalDate.now())
        ok("Sample data added. You can remove it any time in Settings.")
    }

    fun removeSample() = guarded("Could not remove sample data") {
        repo.removeSample()
        ok("Sample data removed")
    }

    // ---- files ----
    private suspend fun write(uri: Uri, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
            ?: error("Could not open the file")
        out.use { it.write(bytes) }
    }

    private suspend fun read(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        val input = getApplication<Application>().contentResolver.openInputStream(uri)
            ?: error("Could not open the file")
        input.use { it.readBytes() }
    }

    fun exportCsv(uri: Uri) = guarded("Export failed") {
        write(uri, repo.csv().toByteArray(Charsets.UTF_8))
        ok("CSV exported")
    }

    fun backup(uri: Uri, password: String) = guarded("Backup failed") {
        val json = repo.backupJson().toByteArray(Charsets.UTF_8)
        val bytes = if (password.isEmpty()) json else BackupCrypto.encrypt(json, password.toCharArray())
        write(uri, bytes)
        ok(if (password.isEmpty()) "Backup saved (not password protected)" else "Encrypted backup saved")
    }

    fun restoreFrom(uri: Uri, password: String?) = guarded("Restore failed") {
        val bytes = read(uri)
        val plain = if (BackupCrypto.isEncrypted(bytes)) {
            if (password == null) { restorePasswordFor.value = uri; return@guarded }
            try { BackupCrypto.decrypt(bytes, password.toCharArray()) }
            catch (e: java.security.GeneralSecurityException) { fail("Wrong password or damaged file"); return@guarded }
        } else bytes
        restoreConfirm.value = BackupCodec.decode(String(plain, Charsets.UTF_8))
    }

    fun confirmRestore() = guarded("Restore failed") {
        val data = restoreConfirm.value ?: return@guarded
        restoreConfirm.value = null
        repo.restore(data)
        ok("Backup restored")
    }

    fun cancelRestore() { restoreConfirm.value = null; restorePasswordFor.value = null }
}

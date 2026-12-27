package com.spendza.app

import androidx.compose.runtime.mutableStateOf
import com.spendza.app.ui.SheetTarget
import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spendza.app.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth

private const val MAX_BACKUP_BYTES = 25L * 1024 * 1024

data class UiEvent(
    val message: String,
    val isError: Boolean = false,
    val actionLabel: String? = null,
    val action: (() -> Unit)? = null,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    // Held here so an unsaved entry survives the lock screen, which removes the whole app UI.
    val sheet = mutableStateOf<SheetTarget?>(null)
    val returnTo = mutableStateOf<SheetTarget?>(null)

    private val db = AppDatabase.get(app)
    val repo = Repository(db)
    private val ob = ObligationRepository(db)
    private val prefsRepo = PrefsRepository(app)

    private fun <T> Flow<T>.eager(): StateFlow<T?> = stateIn<T?>(viewModelScope, SharingStarted.Eagerly, null)

    /** null means "still loading" so screens can show a loading transition instead of an empty state. */
    val categories: StateFlow<List<CategoryEntity>?> = repo.categories.eager()
    val transactions: StateFlow<List<TransactionEntity>?> = repo.transactions.eager()
    val budgets: StateFlow<List<BudgetEntity>?> = repo.budgets.eager()
    val recurring: StateFlow<List<RecurringEntity>?> = repo.recurring.eager()
    val prefs: StateFlow<Prefs?> = prefsRepo.flow.eager()
    val subscriptions: StateFlow<List<SubscriptionEntity>?> = ob.subscriptions.eager()
    val subscriptionPayments: StateFlow<List<SubscriptionPaymentEntity>?> = ob.subscriptionPayments.eager()
    val loans: StateFlow<List<LoanEntity>?> = ob.loanList.eager()
    val loanPayments: StateFlow<List<LoanPaymentEntity>?> = ob.loanPayments.eager()

    val month = MutableStateFlow(YearMonth.now())

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    /** Restore flow state: password prompt, then a confirmation before anything is replaced. */
    val restorePasswordFor = MutableStateFlow<Uri?>(null)
    val restoreConfirm = MutableStateFlow<BackupData?>(null)
    val csvImport = MutableStateFlow<CsvData?>(null)

    init {
        viewModelScope.launch {
            repo.ensureDefaults()
            repo.processRecurring(LocalDate.now())
            runCatching { ReminderEngine.refresh(getApplication(), db) }
        }
    }

    private fun ok(msg: String) { _events.tryEmit(UiEvent(msg)) }
    private fun fail(msg: String) { _events.tryEmit(UiEvent(msg, isError = true)) }

    private fun guarded(fallback: String, block: suspend () -> Unit) = viewModelScope.launch {
        try { block() } catch (e: Exception) { fail(e.message?.takeIf { it.isNotBlank() } ?: fallback) }
        catch (e: OutOfMemoryError) { fail("$fallback: not enough memory. Your data was not changed.") }
    }

    private var knownMonth = YearMonth.now()

    /** Called whenever the app returns to the foreground: a long-lived process must still notice a new day or month. */
    fun onForeground() {
        viewModelScope.launch {
            val now = YearMonth.now()
            month.value = MonthRoll.next(month.value, knownMonth, now)
            knownMonth = now
            runCatching { repo.processRecurring(LocalDate.now()) }
            runCatching { ReminderEngine.refresh(getApplication(), db) }
        }
    }

    // ---- transactions ----
    private val dupGuard = DuplicateGuard()

    fun saveTransaction(t: TransactionEntity, recurrence: Freq?) = guarded("Could not save") {
        val isNew = t.id == 0L
        val sig = "${t.type}|${t.amountMinor}|${t.categoryId}|${t.epochDay}|${t.note}|$recurrence"
        if (isNew && dupGuard.isDuplicate(sig)) return@guarded
        try {
            saveTransactionNow(t, recurrence, isNew)
        } catch (e: Exception) {
            // A failed save must not block the user's retry.
            if (isNew) dupGuard.forget(sig)
            throw e
        }
    }

    private suspend fun saveTransactionNow(t: TransactionEntity, recurrence: Freq?, isNew: Boolean) {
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

    // ---- subscriptions ----
    private fun today() = LocalDate.now().toEpochDay()
    private suspend fun remind() { runCatching { ReminderEngine.refresh(getApplication(), db) } }

    private fun payMessage(r: PayResult, what: String) = when (r) {
        PayResult.PAID -> ok("Marked as paid and added to your expenses")
        PayResult.DUPLICATE -> ok("That payment was already recorded")
        PayResult.TOO_EARLY -> fail("This $what isn't due yet. You can mark it paid within 7 days of the due date.")
        PayResult.NOT_ACTIVE -> fail("Only active items can be marked as paid")
        PayResult.NOT_FOUND -> fail("Could not find that item")
    }

    fun saveSubscription(s: SubscriptionEntity) = guarded("Could not save subscription") {
        if (s.id == 0L) ob.addSubscription(s) else ob.updateSubscription(s)
        ok(if (s.id == 0L) "Subscription added" else "Subscription updated")
        remind()
    }

    fun markSubscriptionPaid(id: Long) = guarded("Could not record payment") {
        payMessage(ob.markSubscriptionPaid(id, today()), "payment")
        remind()
    }

    fun setSubscriptionStatus(id: Long, status: SubStatus) = guarded("Could not update subscription") {
        ob.setSubscriptionStatus(id, status, today())
        ok(when (status) { SubStatus.ACTIVE -> "Subscription active"; SubStatus.PAUSED -> "Subscription paused"; SubStatus.CANCELLED -> "Subscription cancelled" })
        remind()
    }

    fun setSubscriptionReminder(s: SubscriptionEntity, on: Boolean) = guarded("Could not update reminder") {
        ob.updateSubscription(s.copy(reminderOn = on))
        remind()
    }

    fun deleteSubscription(id: Long) = guarded("Could not delete subscription") {
        ob.deleteSubscription(id)
        ok("Subscription deleted. Payments you already recorded stay in your expenses.")
    }

    // ---- EMIs / loans ----
    fun saveLoan(l: LoanEntity) = guarded("Could not save loan") {
        if (l.id == 0L) ob.addLoan(l) else ob.updateLoan(l)
        ok(if (l.id == 0L) "EMI added" else "EMI updated")
        remind()
    }

    fun payLoan(id: Long) = guarded("Could not record EMI") {
        payMessage(ob.payLoan(id, today()), "EMI")
        remind()
    }

    fun closeLoan(id: Long) = guarded("Could not close loan") {
        ob.closeLoan(id)
        ok("Loan closed")
        remind()
    }

    fun setLoanReminder(l: LoanEntity, on: Boolean) = guarded("Could not update reminder") {
        ob.updateLoan(l.copy(reminderOn = on))
        remind()
    }

    fun deleteLoan(id: Long) = guarded("Could not delete loan") {
        ob.deleteLoan(id)
        ok("Loan deleted. EMIs you already recorded stay in your expenses.")
    }

    // ---- intelligence ----
    fun setWarnPct(pct: Int) { viewModelScope.launch { prefsRepo.setWarnPct(pct) } }

    fun dismissRecurring(key: String) { viewModelScope.launch { prefsRepo.dismissRecurring(key) } }

    /** Turns a detected repeating payment into a subscription. Past payments are never changed or re-billed. */
    fun confirmRecurring(c: RecurringCandidate) = guarded("Could not add subscription") {
        ob.addSubscription(
            SubscriptionEntity(
                name = c.label.take(60), amountMinor = c.amountMinor, freq = c.freq,
                anchorEpochDay = c.nextExpectedEpochDay, nextDueEpochDay = c.nextExpectedEpochDay, categoryId = c.categoryId,
            ),
        )
        prefsRepo.dismissRecurring(c.key)
        ok("Added to Subscriptions. Your past payments were not changed.")
        remind()
    }

    // ---- assistant chat (rule based, offline) ----
    private val _chat = MutableStateFlow<List<ChatMsg>>(emptyList())
    val chat: StateFlow<List<ChatMsg>> = _chat.asStateFlow()
    private var chatSeq = 0L
    /** What the last answer was about, so follow-up questions work. Lives only as long as the chat does. */
    private var conversation = ConvState()
    /** Bumped by [clearChat] so an answer still being worked out is dropped instead of reappearing. */
    private var chatGeneration = 0
    private val chatLock = Mutex()

    fun ask(question: String, ctx: AssistantContext) {
        val q = question.trim().take(300)
        if (q.isEmpty()) return
        val generation = chatGeneration
        viewModelScope.launch {
            // One question at a time, so a follow-up always sees the answer before it.
            chatLock.withLock {
                if (generation != chatGeneration) return@withLock
                val state = conversation
                val result = withContext(Dispatchers.Default) { runCatching { Assistant.respond(q, ctx, state) }.getOrNull() }
                if (generation != chatGeneration) return@withLock
                if (result != null) conversation = result.second
                val reply = result?.first
                    ?: AssistantReply("I could not work that out", listOf("Try asking in a different way, or pick one of the suggestions."))
                _chat.update { it + ChatMsg(++chatSeq, true, q) + ChatMsg(++chatSeq, false, reply = reply) }
            }
        }
    }

    fun clearChat() {
        chatGeneration++
        conversation = ConvState()
        _chat.value = emptyList()
    }

    // ---- preferences ----
    fun setTheme(mode: ThemeMode) { viewModelScope.launch { prefsRepo.setTheme(mode) } }
    fun setAppLock(on: Boolean) { viewModelScope.launch { prefsRepo.setAppLock(on) } }

    fun finishOnboarding() = guarded("Could not finish setup") {
        prefsRepo.setOnboarded()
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
        input.use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_BACKUP_BYTES) error("That file is too large to be a Spendza backup")
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }

    fun exportCsv(uri: Uri) = guarded("Export failed") {
        write(uri, repo.csv().toByteArray(Charsets.UTF_8))
        ok("CSV exported")
    }

    /** Held here, never saved to disk, so it survives activity recreation and the lock screen while the file picker is open. */
    var pendingBackupPassword: String? = null

    /** A null password means it was lost (process restarted): fail rather than silently write an unencrypted file. */
    fun backup(uri: Uri, password: String?) = guarded("Backup failed") {
        if (password == null) error("Backup was interrupted. Please start it again.")
        val bytes = withContext(Dispatchers.Default) {
            val text = repo.backupJson()
            // Never report success for a backup that restore would reject.
            try { BackupCodec.decode(text) } catch (e: IllegalArgumentException) { error("Backup not saved: ${e.message}") }
            val json = text.toByteArray(Charsets.UTF_8)
            if (password.isEmpty()) json else BackupCrypto.encrypt(json, password.toCharArray())
        }
        // Never produce a file that restore would refuse to open.
        if (bytes.size > MAX_BACKUP_BYTES) error("Your history is too large for a backup file. Use Export to CSV and report this.")
        withContext(Dispatchers.IO) {
            val files = getApplication<Application>().contentResolver
            BackupFile.writeVerified(
                bytes,
                open = { files.openOutputStream(uri, "wt") ?: error("Could not open the file") },
                readBack = { (files.openInputStream(uri) ?: error("Could not open the file")).use { it.readBytes() } },
            )
        }
        ok(if (password.isEmpty()) "Backup saved (not password protected)" else "Encrypted backup saved")
    }

    fun restoreFrom(uri: Uri, password: String?) = guarded("Restore failed") {
        val bytes = read(uri)
        val plain = if (BackupCrypto.isEncrypted(bytes)) {
            if (password == null) { restorePasswordFor.value = uri; return@guarded }
            try { withContext(Dispatchers.Default) { BackupCrypto.decrypt(bytes, password.toCharArray()) } }
            catch (e: java.security.GeneralSecurityException) { fail("Wrong password or damaged file"); return@guarded }
        } else bytes
        val text = String(plain, Charsets.UTF_8)
        if (CsvImport.looksLikeCsv(text)) {
            csvImport.value = try { withContext(Dispatchers.Default) { CsvImport.parse(text) } }
            catch (e: IllegalArgumentException) { fail(e.message ?: "Invalid CSV"); return@guarded }
            return@guarded
        }
        restoreConfirm.value = try {
            withContext(Dispatchers.Default) { BackupCodec.decode(text) }
        } catch (e: IllegalArgumentException) {
            fail(e.message?.takeIf { it.isNotBlank() } ?: "That is not a valid Spendza backup"); return@guarded
        } catch (e: org.json.JSONException) {
            fail("That file is not a valid Spendza backup"); return@guarded
        }
    }

    fun confirmRestore() = guarded("Restore failed") {
        val data = restoreConfirm.value ?: return@guarded
        restoreConfirm.value = null
        repo.restore(data)
        remind()
        ok("Backup restored")
    }

    fun confirmCsvImport() = guarded("Import failed") {
        val data = csvImport.value ?: return@guarded
        csvImport.value = null
        val n = repo.importCsv(data)
        remind()
        ok("Added ${n.transactions} transactions, ${n.subscriptions} subscriptions, ${n.loans} EMIs. Skipped ${n.skipped} already there")
    }

    fun cancelRestore() { restoreConfirm.value = null; restorePasswordFor.value = null; csvImport.value = null }
}

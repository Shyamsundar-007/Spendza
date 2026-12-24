package com.spendza.app.data

import androidx.room.withTransaction
import java.time.LocalDate

class Repository(private val db: AppDatabase) {
    private val cats = db.categoryDao()
    private val txs = db.transactionDao()
    private val buds = db.budgetDao()
    private val recs = db.recurringDao()
    private val subDao = db.subscriptionDao()
    private val loanDao = db.loanDao()

    val categories = cats.observeAll()
    val transactions = txs.observeAll()
    val budgets = buds.observeAll()
    val recurring = recs.observeAll()

    suspend fun ensureDefaults() = db.withTransaction {
        if (cats.count() == 0) cats.insertAll(DefaultCategories.build())
    }

    // ---- transactions ----
    suspend fun saveTransaction(t: TransactionEntity): Long {
        require(t.amountMinor in 1..Money.MAX_MINOR) { "Enter a valid amount" }
        return if (t.id == 0L) txs.insert(t) else { txs.update(t); t.id }
    }

    suspend fun deleteTransaction(t: TransactionEntity) = txs.delete(t)

    /** Re-inserts a deleted transaction with its original id (used by Undo). */
    suspend fun restoreTransaction(t: TransactionEntity) = txs.insertAll(listOf(t))

    // ---- categories ----
    suspend fun saveCategory(c: CategoryEntity) {
        require(c.name.isNotBlank()) { "Category name is required" }
        val renamed = c.id == 0L || cats.get(c.id)?.name != c.name
        require(!(renamed && CategoryPicker.isReservedName(c.name))) { "\"Add\" is reserved for the Add button" }
        if (c.id == 0L) cats.insert(c.copy(sortOrder = (cats.maxOrder() ?: 0) + 1)) else cats.update(c)
    }

    /** Custom categories only. Their transactions move to a default category of the same kind. */
    suspend fun deleteCategory(id: Long): Boolean = db.withTransaction {
        val c = cats.get(id) ?: return@withTransaction false
        if (c.isDefault) return@withTransaction false
        val defaults = cats.getAll().filter { it.isDefault && it.kind == c.kind }
        val fallback = defaults.firstOrNull { it.name == DefaultCategories.OTHER } ?: defaults.first()
        txs.reassign(id, fallback.id)
        recs.reassign(id, fallback.id)
        subDao.reassign(id, fallback.id)
        loanDao.reassign(id, fallback.id)
        buds.delete(id)
        cats.delete(id)
        true
    }

    // ---- budgets ----
    suspend fun setBudget(categoryId: Long, amountMinor: Long) {
        require(amountMinor in 1..Money.MAX_MINOR) { "Enter a valid budget" }
        buds.upsert(BudgetEntity(categoryId, amountMinor))
    }

    suspend fun clearBudget(categoryId: Long) = buds.delete(categoryId)

    // ---- recurring ----
    suspend fun addRecurring(r: RecurringEntity): Long {
        require(r.amountMinor in 1..Money.MAX_MINOR) { "Enter a valid amount" }
        return recs.insert(r)
    }

    suspend fun updateRecurring(r: RecurringEntity) = recs.update(r)
    suspend fun deleteRecurring(r: RecurringEntity) = recs.delete(r)

    /** Creates every due occurrence once; safe to call repeatedly. */
    suspend fun processRecurring(today: LocalDate) {
        for (r in recs.getAll()) {
            if (!r.active) continue
            val days = Recurrence.due(r.startEpochDay, r.freq, r.lastGeneratedEpochDay, today.toEpochDay())
            if (days.isEmpty()) continue
            db.withTransaction {
                days.forEach { d ->
                    txs.insertIgnore(
                        TransactionEntity(
                            type = r.type, amountMinor = r.amountMinor, categoryId = r.categoryId,
                            epochDay = d, note = r.note, recurringId = r.id,
                        ),
                    )
                }
                recs.update(r.copy(lastGeneratedEpochDay = days.last()))
            }
        }
    }

    // Demo data is no longer generated. Rows flagged isSample by earlier versions can still be removed.
    suspend fun removeSample() = txs.deleteSamples()

    // ---- export / backup / restore ----
    suspend fun csv(): String {
        val byId = cats.getAll().associateBy { it.id }
        val sb = StringBuilder("Date,Type,Category,Amount,Note\n")
        txs.getAll().sortedWith(compareBy({ it.epochDay }, { it.id })).forEach { t ->
            sb.append(LocalDate.ofEpochDay(t.epochDay)).append(',')
                .append(if (t.type == TxType.INCOME) "Income" else "Expense").append(',')
                .append(CsvUtil.cell(byId[t.categoryId]?.name ?: "")).append(',')
                .append(Money.toPlain(t.amountMinor)).append(',')
                .append(CsvUtil.cell(t.note)).append('\n')
        }
        val subList = subDao.getAll().sortedWith(compareBy({ it.nextDueEpochDay }, { it.id }))
        if (subList.isNotEmpty()) {
            sb.append("\nSubscriptions\nName,Amount,Frequency,Status,Next due,Category,Payment method\n")
            subList.forEach { s ->
                sb.append(CsvUtil.cell(s.name)).append(',').append(Money.toPlain(s.amountMinor)).append(',').append(s.freq.label).append(',')
                    .append(s.status.label).append(',').append(LocalDate.ofEpochDay(s.nextDueEpochDay)).append(',')
                    .append(CsvUtil.cell(byId[s.categoryId]?.name ?: "")).append(',').append(CsvUtil.cell(s.paymentMethod)).append('\n')
            }
        }
        val loanList = loanDao.getAll().sortedWith(compareBy({ it.nextDueEpochDay }, { it.id }))
        if (loanList.isNotEmpty()) {
            sb.append("\nLoans and EMIs\nName,Outstanding,Original,EMI,Frequency,Annual rate %,Interest type,Status,Next due,Category\n")
            loanList.forEach { l ->
                sb.append(CsvUtil.cell(l.name)).append(',').append(Money.toPlain(l.outstandingMinor)).append(',')
                    .append(Money.toPlain(l.originalMinor)).append(',').append(Money.toPlain(l.emiMinor)).append(',').append(l.freq.label).append(',')
                    .append(l.annualPct?.toString() ?: "").append(',').append(l.interestType.label).append(',').append(l.status.label).append(',')
                    .append(LocalDate.ofEpochDay(l.nextDueEpochDay)).append(',').append(CsvUtil.cell(byId[l.categoryId]?.name ?: "")).append('\n')
            }
        }
        return sb.toString()
    }

    suspend fun importCsv(data: CsvData): CsvResult = CsvImport.merge(db, data)

    suspend fun backupJson(): String = db.withTransaction {
        BackupCodec.encode(
            BackupData(
                cats.getAll(), txs.getAll(), buds.getAll(), recs.getAll(),
                subDao.getAll(), subDao.getAllPayments(), loanDao.getAll(), loanDao.getAllPayments(),
            ),
        )
    }

    suspend fun restore(data: BackupData) = db.withTransaction {
        txs.deleteAll(); recs.deleteAll(); buds.deleteAll(); subDao.deleteAll(); loanDao.deleteAll(); cats.deleteAll()
        cats.insertAll(data.categories)
        recs.insertAll(data.recurring)
        subDao.insertAll(data.subscriptions)
        subDao.insertPayments(data.subscriptionPayments)
        loanDao.insertAll(data.loans)
        loanDao.insertPayments(data.loanPayments)
        txs.insertAll(data.transactions)
        buds.insertAll(data.budgets)
    }
}

object CsvUtil {
    /** Quotes a CSV cell and neutralises spreadsheet formula injection. */
    fun cell(s: String): String {
        var v = s.replace("\r", " ").replace("\n", " ")
        if (v.isNotEmpty() && v[0] in "=+-@\t") v = "'" + v
        return if (v.contains(',') || v.contains('"')) "\"" + v.replace("\"", "\"\"") + "\"" else v
    }
}

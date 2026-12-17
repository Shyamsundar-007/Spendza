package com.spendza.app.data

import androidx.room.withTransaction
import java.time.LocalDate

class Repository(private val db: AppDatabase) {
    private val cats = db.categoryDao()
    private val txs = db.transactionDao()
    private val buds = db.budgetDao()
    private val recs = db.recurringDao()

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
        if (c.id == 0L) cats.insert(c.copy(sortOrder = (cats.maxOrder() ?: 0) + 1)) else cats.update(c)
    }

    /** Custom categories only. Their transactions move to a default category of the same kind. */
    suspend fun deleteCategory(id: Long): Boolean = db.withTransaction {
        val c = cats.get(id) ?: return@withTransaction false
        if (c.isDefault) return@withTransaction false
        val defaults = cats.getAll().filter { it.isDefault && it.kind == c.kind }
        val fallback = defaults.firstOrNull { it.name == "Other" } ?: defaults.first()
        txs.reassign(id, fallback.id)
        recs.reassign(id, fallback.id)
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

    // ---- sample data (clearly flagged, removable) ----
    suspend fun loadSample(today: LocalDate) = db.withTransaction {
        val byName = cats.getAll().associateBy { it.name }
        val rnd = java.util.Random(7)
        val list = mutableListOf<TransactionEntity>()
        fun add(day: LocalDate, type: TxType, cat: String, amount: Long, note: String) {
            val c = byName[cat] ?: return
            if (day.isAfter(today)) return
            list += TransactionEntity(
                type = type, amountMinor = amount * 100, categoryId = c.id,
                epochDay = day.toEpochDay(), note = note, isSample = true,
            )
        }
        for (m in 0..2) {
            val first = today.minusMonths(m.toLong()).withDayOfMonth(1)
            add(first, TxType.INCOME, "Regular Income", 58000, "Salary (sample)")
            add(first.plusDays(4), TxType.INCOME, "Pocket Money", 3000, "Pocket money (sample)")
        }
        add(today.minusDays(20), TxType.INCOME, "Gift", 2500, "Birthday gift (sample)")
        // name, min, max
        val spend = listOf(
            Triple("Food", 90, 450), Triple("Food", 90, 450), Triple("Groceries", 250, 1400),
            Triple("Transport", 40, 300), Triple("Transport", 40, 300), Triple("Shopping", 300, 2200),
            Triple("Entertainment", 150, 700), Triple("Health", 150, 900), Triple("Personal Care", 120, 600),
            Triple("Other", 50, 400),
        )
        for (d in 0 until 90) {
            val day = today.minusDays(d.toLong())
            if (rnd.nextInt(10) < 7) {
                val (name, lo, hi) = spend[rnd.nextInt(spend.size)]
                add(day, TxType.EXPENSE, name, (lo + rnd.nextInt(hi - lo)).toLong(), "Sample")
            }
            if (d % 30 == 12) add(day, TxType.EXPENSE, "Bills", 1200L + rnd.nextInt(800), "Utilities (sample)")
        }
        txs.insertAll(list)
    }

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
        return sb.toString()
    }

    suspend fun backupJson(): String = BackupCodec.encode(
        BackupData(cats.getAll(), txs.getAll(), buds.getAll(), recs.getAll()),
    )

    suspend fun restore(data: BackupData) = db.withTransaction {
        txs.deleteAll(); recs.deleteAll(); buds.deleteAll(); cats.deleteAll()
        cats.insertAll(data.categories)
        recs.insertAll(data.recurring)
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

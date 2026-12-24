package com.spendza.app.data

import androidx.room.withTransaction
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/** What a Spendza CSV export holds. It has no budgets, repeating rules, payment history or settings. */
data class CsvData(val transactions: List<Tx>, val subscriptions: List<Sub>, val loans: List<Loan>) {
    data class Tx(val day: Long, val type: TxType, val category: String, val minor: Long, val note: String)
    data class Sub(val name: String, val minor: Long, val freq: BillFreq, val status: SubStatus, val next: Long, val category: String, val method: String)
    data class Loan(
        val name: String, val outstanding: Long, val original: Long, val emi: Long, val freq: BillFreq,
        val rateBps: Int?, val interest: InterestType, val status: LoanStatus, val next: Long, val category: String,
    )
}

data class CsvResult(val transactions: Int, val subscriptions: Int, val loans: Int, val skipped: Int)

/** Reads the CSV that [Repository.csv] writes. Importing only ever adds: nothing existing is changed or deleted. */
object CsvImport {
    fun looksLikeCsv(text: String) = text.removePrefix("\uFEFF").trimStart().startsWith("Date,Type,Category")

    private val dates = listOf("uuuu-MM-dd", "d-M-uuuu", "d/M/uuuu")
        .map { DateTimeFormatter.ofPattern(it).withResolverStyle(ResolverStyle.STRICT) }

    /** Parses the whole file before anything is written. Errors name the line, never its contents. */
    fun parse(text: String): CsvData {
        val rows = rows(text.removePrefix("\uFEFF"))
        val txs = mutableListOf<CsvData.Tx>()
        val subs = mutableListOf<CsvData.Sub>()
        val loans = mutableListOf<CsvData.Loan>()
        var section = 0
        var header = true
        rows.forEachIndexed { i, raw ->
            // Spreadsheets pad short rows with empty cells.
            val r = raw.dropLastWhile { it.isBlank() }
            if (r.isEmpty()) return@forEachIndexed
            fun bad(why: String): Nothing = throw IllegalArgumentException("Invalid CSV: $why on row ${i + 1}. Nothing was imported")
            if (r.size == 1 && r[0] == "Subscriptions") { section = 1; header = true; return@forEachIndexed }
            if (r.size == 1 && r[0] == "Loans and EMIs") { section = 2; header = true; return@forEachIndexed }
            val columns = intArrayOf(5, 7, 10)[section]
            if (header) {
                val first = listOf("Date", "Name", "Name")[section]
                if (raw.size < columns || raw[0].trim() != first) bad("unexpected column headings")
                header = false
                return@forEachIndexed
            }
            if (raw.size < columns || r.size > columns) bad("wrong number of columns")
            fun cell(n: Int) = plain(raw[n])
            fun money(n: Int, min: Long = 1): Long {
                val minor = try { BigDecimal(raw[n].trim().replace(",", "")).movePointRight(2).longValueExact() }
                catch (e: RuntimeException) { bad("invalid amount") }
                if (minor !in min..Money.MAX_MINOR) bad("invalid amount")
                return minor
            }
            fun day(n: Int): Long {
                val t = raw[n].trim()
                val d = dates.firstNotNullOfOrNull { f -> runCatching { LocalDate.parse(t, f) }.getOrNull() } ?: bad("invalid date")
                if (d.year !in 1900..2199) bad("invalid date")
                return d.toEpochDay()
            }
            fun <T> pick(n: Int, all: Array<T>, label: (T) -> String) =
                all.firstOrNull { label(it).equals(raw[n].trim(), ignoreCase = true) } ?: bad("unknown value")
            fun required(n: Int) = cell(n).trim().ifEmpty { bad("missing required field") }
            fun name(n: Int) = required(n).also { if (it.length > 60) bad("name too long") }
            when (section) {
                0 -> txs += CsvData.Tx(
                    day(0), pick(1, TxType.values()) { if (it == TxType.INCOME) "Income" else "Expense" },
                    required(2), money(3), cell(4),
                )
                1 -> subs += CsvData.Sub(
                    name(0), money(1), pick(2, BillFreq.values()) { it.label }, pick(3, SubStatus.values()) { it.label },
                    day(4), required(5), cell(6),
                )
                else -> {
                    val outstanding = money(1, min = 0)
                    val original = money(2)
                    if (outstanding > original) bad("balance above the original amount")
                    val rate = raw[5].trim().takeIf { it.isNotEmpty() }?.let {
                        val bps = runCatching { BigDecimal(it).movePointRight(2).toInt() }.getOrNull() ?: bad("invalid interest rate")
                        if (bps !in 0..10_000) bad("invalid interest rate")
                        bps
                    }
                    loans += CsvData.Loan(
                        name(0), outstanding, original, money(3), pick(4, BillFreq.values()) { it.label }, rate,
                        pick(6, InterestType.values()) { it.label }, pick(7, LoanStatus.values()) { it.label }, day(8), required(9),
                    )
                }
            }
        }
        require(!(section == 0 && header)) { "Invalid CSV: no column headings" }
        return CsvData(txs, subs, loans)
    }

    /** Undoes the formula guard added on export. */
    private fun plain(v: String) = if (v.length > 1 && v[0] == '\'' && v[1] in "=+-@\t") v.substring(1) else v

    private fun rows(s: String): List<List<String>> {
        val out = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        fun endCell() { row.add(cell.toString()); cell.setLength(0) }
        fun endRow() { endCell(); out.add(row); row = mutableListOf() }
        while (i < s.length) {
            val ch = s[i]
            when {
                quoted && ch == '"' && i + 1 < s.length && s[i + 1] == '"' -> { cell.append('"'); i++ }
                quoted && ch == '"' -> quoted = false
                quoted -> cell.append(ch)
                ch == '"' && cell.isEmpty() -> quoted = true
                ch == ',' -> endCell()
                ch == '\n' -> endRow()
                ch != '\r' -> cell.append(ch)
            }
            i++
        }
        require(!quoted) { "Invalid CSV: the file is cut off inside a quoted value. Nothing was imported" }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return out
    }

    /**
     * Adds what is not already there, all or nothing. Identical rows are counted, so two real entries that
     * look alike are both kept, while importing the same file again adds nothing.
     */
    suspend fun merge(db: AppDatabase, data: CsvData): CsvResult = db.withTransaction {
        val catDao = db.categoryDao()
        val cats = catDao.getAll().toMutableList()
        fun key(s: String) = s.trim().lowercase()

        suspend fun category(rawName: String, kind: TxType): Long {
            var name = rawName.trim()
            if (kind == TxType.INCOME && name == DefaultCategories.LEGACY_INCOME) name = DefaultCategories.INCOME
            if (CategoryPicker.isReservedName(name)) name = "$name (imported)"
            cats.firstOrNull { it.kind == kind && key(it.name) == key(name) }?.let { return it.id }
            val like = cats.firstOrNull { it.kind == kind && it.name == DefaultCategories.OTHER } ?: cats.first { it.kind == kind }
            val new = CategoryEntity(name = name, iconKey = like.iconKey, color = like.color, kind = kind, sortOrder = (catDao.maxOrder() ?: 0) + 1)
            val id = catDao.insert(new)
            cats += new.copy(id = id)
            return id
        }

        var skipped = 0
        /** Keeps the file entries that outnumber the matching ones already stored. */
        fun <T, K> missing(incoming: List<T>, existing: List<K>, keyOf: (T) -> K): List<T> {
            val have = existing.groupingBy { it }.eachCount().toMutableMap()
            return incoming.filter { item ->
                val k = keyOf(item)
                val n = have[k] ?: 0
                if (n > 0) { have[k] = n - 1; skipped++ }
                n == 0
            }
        }

        val names = cats.associate { it.id to key(it.name) }
        fun catKey(n: String) = key(if (n.trim() == DefaultCategories.LEGACY_INCOME) DefaultCategories.INCOME else n)
        // Notes are compared as export writes them: on one line.
        fun flat(s: String) = s.replace("\r", " ").replace("\n", " ")

        val newTx = missing(
            data.transactions,
            db.transactionDao().getAll().map { listOf(it.epochDay, it.type, names[it.categoryId], it.amountMinor, flat(it.note)) },
        ) { listOf(it.day, it.type, catKey(it.category), it.minor, it.note) }
        db.transactionDao().insertAll(
            newTx.map { TransactionEntity(type = it.type, amountMinor = it.minor, categoryId = category(it.category, it.type), epochDay = it.day, note = it.note) },
        )

        val newSubs = missing(data.subscriptions, db.subscriptionDao().getAll().map { Triple(key(it.name), it.amountMinor, it.freq) }) {
            Triple(key(it.name), it.minor, it.freq)
        }
        newSubs.forEach {
            db.subscriptionDao().insert(
                SubscriptionEntity(
                    name = it.name, amountMinor = it.minor, freq = it.freq, anchorEpochDay = it.next, nextDueEpochDay = it.next,
                    paymentMethod = it.method.take(40), categoryId = category(it.category, TxType.EXPENSE), status = it.status,
                ),
            )
        }

        val newLoans = missing(data.loans, db.loanDao().getAll().map { listOf(key(it.name), it.originalMinor, it.emiMinor, it.freq) }) {
            listOf(key(it.name), it.original, it.emi, it.freq)
        }
        newLoans.forEach {
            db.loanDao().insert(
                LoanEntity(
                    name = it.name, originalMinor = it.original, outstandingMinor = it.outstanding, emiMinor = it.emi, freq = it.freq,
                    annualRateBps = it.rateBps, interestType = it.interest, anchorEpochDay = it.next, nextDueEpochDay = it.next,
                    startEpochDay = it.next, status = it.status, categoryId = category(it.category, TxType.EXPENSE),
                ),
            )
        }
        CsvResult(newTx.size, newSubs.size, newLoans.size, skipped)
    }
}

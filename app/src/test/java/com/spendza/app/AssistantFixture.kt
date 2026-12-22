package com.spendza.app

import com.spendza.app.data.*
import java.time.LocalDate

/** Shared data set for the assistant tests. Today is 20 June 2025. */
object AssistantFixture {
    val today: LocalDate = LocalDate.of(2025, 6, 20)
    fun d(y: Int, m: Int, day: Int): LocalDate = LocalDate.of(y, m, day)

    private val names = listOf("Food", "Groceries", "Shopping", "Transport", "Entertainment", "Bills", "Health", "Education", "Travel", "Personal Care", "Other")
    val cats: List<CategoryEntity> =
        names.mapIndexed { n, s -> CategoryEntity(n + 1L, s, "x", 0, TxType.EXPENSE, true, n) } +
            listOf("Income", "Gift", "Pocket Money").mapIndexed { n, s -> CategoryEntity(20L + n, s, "x", 0, TxType.INCOME, true, n) } +
            listOf("Fitness", "Rent", "Pet Care").mapIndexed { n, s -> CategoryEntity(30L + n, s, "x", 0, TxType.EXPENSE, false, 20 + n) }

    fun cat(name: String) = cats.first { it.name == name }.id

    private var nextId = 1L
    fun tx(date: LocalDate, rupees: Long, category: String, note: String = "", type: TxType = TxType.EXPENSE) =
        TransactionEntity(id = nextId++, type = type, amountMinor = rupees * 100, categoryId = cat(category), epochDay = date.toEpochDay(), note = note, createdAt = 0)

    fun income(date: LocalDate, rupees: Long) = tx(date, rupees, "Income", type = TxType.INCOME)

    fun loan(id: Long, name: String, outstanding: Long, emi: Long, bps: Int?, freq: BillFreq = BillFreq.MONTHLY, next: LocalDate = d(2025, 7, 5)) = LoanEntity(
        id = id, name = name, originalMinor = outstanding * 100, outstandingMinor = outstanding * 100, emiMinor = emi * 100, freq = freq, annualRateBps = bps,
        interestType = if (bps == null) InterestType.NONE else InterestType.REDUCING, anchorEpochDay = next.toEpochDay(), nextDueEpochDay = next.toEpochDay(),
        startEpochDay = next.toEpochDay(), categoryId = 6, createdAt = 0,
    )

    fun sub(id: Long, name: String, rupees: Long, freq: BillFreq = BillFreq.MONTHLY, next: LocalDate = d(2025, 7, 2)) = SubscriptionEntity(
        id = id, name = name, amountMinor = rupees * 100, freq = freq, anchorEpochDay = next.toEpochDay(), nextDueEpochDay = next.toEpochDay(), categoryId = 5, createdAt = 0,
    )

    val loans = listOf(loan(1, "Home loan", 1_000_000, 20_000, 900), loan(2, "Car loan", 300_000, 9_000, 1100))
    val subs = listOf(sub(1, "Netflix", 649), sub(2, "Spotify", 119))

    val txs: List<TransactionEntity> = (0..3).flatMap { back ->
        val m = d(2025, 6, 1).minusMonths(back.toLong())
        listOf(
            income(m, 80_000), tx(m.withDayOfMonth(3), 3_000, "Food"), tx(m.withDayOfMonth(9), 2_000 + back * 100L, "Food"),
            tx(m.withDayOfMonth(4), 6_000, "Groceries"), tx(m.withDayOfMonth(7), 4_000, "Shopping"), tx(m.withDayOfMonth(8), 1_500, "Transport"),
            tx(m.withDayOfMonth(10), 12_000, "Rent"), tx(m.withDayOfMonth(11), 1_000, "Fitness"), tx(m.withDayOfMonth(12), 800, "Pet Care"),
        )
    } + tx(d(2025, 6, 19), 450, "Food", "Lunch")

    val budgets = listOf(BudgetEntity(OVERALL_BUDGET_ID, 4_000_000), BudgetEntity(cat("Shopping"), 300_000))

    val input = IntelInput(txs, cats, budgets, subs, loans, today)
    val ctx = AssistantContext(input)
    val empty = AssistantContext(IntelInput(emptyList(), cats, emptyList(), emptyList(), emptyList(), today))

    fun text(r: AssistantReply) = (listOf(r.title) + r.lines + r.assumptions).joinToString("\n")
}

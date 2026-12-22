package com.spendza.app

import com.spendza.app.data.*
import com.spendza.app.data.AssistantIntent.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the answers and figures, not only the routing. Fixture: today is 20 June 2025. */
class AssistantEngineTest {
    private val f = AssistantFixture
    private fun rs(rupees: Long) = inr(rupees * 100)
    private fun ask(q: String, ctx: AssistantContext = f.ctx) = f.text(Assistant.reply(q, ctx))
    private fun has(text: String, vararg parts: String) = parts.forEach { assertTrue("missing [$it] in:\n$text", text.contains(it)) }
    private fun lacks(text: String, part: String) = assertFalse("unexpected [$part] in:\n$text", text.contains(part))

    private fun chat(ctx: AssistantContext = f.ctx, vararg qs: String): List<String> {
        var state = ConvState()
        return qs.map { q -> val (r, s) = Assistant.respond(q, ctx, state); state = s; f.text(r) }
    }

    private fun ctx(
        txs: List<TransactionEntity> = f.txs, budgets: List<BudgetEntity> = f.budgets, subs: List<SubscriptionEntity> = f.subs,
        loans: List<LoanEntity> = f.loans, loanPays: List<LoanPaymentEntity> = emptyList(),
    ) = AssistantContext(IntelInput(txs, f.cats, budgets, subs, loans, f.today), loanPays)

    private val questions = listOf(
        "How much did I earn this month?", "Compare my income with last month", "income and expenses this month", "How much did I spend this month?",
        "Where does my money go?", "Am I spending more than usual?", "What is my average monthly spending?", "What was my highest spending month?",
        "How much did I spend on food?", "What is my biggest expense category?", "Compare food spending with last month", "Which category increased the most?",
        "Which category can I reduce?", "How much can I save?", "How much money is left after expenses and EMIs?", "How much did I save last month?",
        "Am I saving enough?", "How much should I keep aside?", "How much can I save in 6 months?", "What is my balance?", "Am I within my budget?",
        "How much budget is remaining?", "Which category exceeded its budget?", "How much can I spend daily?", "What if I reduce spending by 5000?",
        "What was my last transaction?", "What was my biggest expense?", "Show my recent expenses", "Show my expenses today", "How many transactions this month?",
        "How much do my subscriptions cost?", "List my subscriptions", "Which subscription costs the most?", "What is due next month?", "Yearly subscription cost",
        "How many loans do I have?", "How much debt do I have?", "How much EMI do I pay monthly?", "When will my last EMI finish?", "How many EMIs are remaining?",
        "How long until I am debt-free?", "Which loan should I pay first?", "How much interest will I pay?", "What if I pay 2000 extra every month?",
        "What if I pay 50000 at once?", "What if my car loan EMI is 12000?", "How can I clear debt faster?", "Can I afford a 5000 EMI?",
        "EMI for 5 lakh at 10% for 3 years", "My income is 50000 and I have loans of 3 lakh, how long to be debt free?", "How much of my income is committed?",
        "How much of my income goes towards EMIs?", "How healthy are my finances?", "Am I spending too much?", "How can I improve my finances?",
        "What is my biggest money problem?", "Give me a summary", "How much will I spend this month?", "How much will I have left?",
        "Will I exceed my budget?", "Compare this month with last month", "What if my income increases by 10000?", "help", "hello",
    )

    private fun allSensible(ctx: AssistantContext) = questions.forEach { q ->
        val r = Assistant.reply(q, ctx)
        val t = f.text(r)
        assertTrue("empty reply for $q", r.title.isNotBlank() && r.lines.isNotEmpty() && r.lines.none { it.isBlank() })
        listOf("null", "NaN", "Infinity").forEach { assertFalse("$q gave $it:\n$t", t.contains(it)) }
    }

    @Test fun everyQuestionIsAnsweredOnTheFixture() {
        allSensible(f.ctx)
        questions.forEach { assertFalse(it, Assistant.reply(it, f.ctx).title == Assistant.UNKNOWN_TITLE) }
    }
    @Test fun everyQuestionIsAnsweredOnAnEmptyDatabase() = allSensible(f.empty)
    @Test fun everyQuestionWithoutIncome() = allSensible(ctx(txs = f.txs.filter { it.type == TxType.EXPENSE }))
    @Test fun everyQuestionWithoutExpenses() = allSensible(ctx(txs = f.txs.filter { it.type == TxType.INCOME }))
    @Test fun everyQuestionWithoutLoansOrSubscriptions() = allSensible(ctx(loans = emptyList(), subs = emptyList(), budgets = emptyList()))
    @Test fun everyQuestionWithUncoveredEmi() = allSensible(ctx(loans = listOf(f.loan(9, "Bad loan", 1_000_000, 100, 2400))))
    @Test fun everyQuestionWithYearlyLoan() = allSensible(ctx(loans = listOf(f.loan(9, "Yearly loan", 100_000, 30_000, 1000, BillFreq.YEARLY))))

    @Test fun randomWordSoupNeverCrashes() {
        val words = questions.flatMap { it.split(" ") }.distinct() + listOf("5", "lakh", "%", "and", "also", "it", "that", "2", "years", "₹", "1,00,000")
        val rnd = java.util.Random(7)
        var state = ConvState()
        repeat(4000) { n ->
            val q = (0..rnd.nextInt(10)).joinToString(" ") { words[rnd.nextInt(words.size)] }
            try {
                val (r, s) = Assistant.respond(q, if (n % 3 == 0) f.empty else f.ctx, state)
                state = s
                assertTrue(q, r.lines.isNotEmpty())
            } catch (e: Exception) { throw AssertionError("crashed on [$q]: $e", e) }
        }
    }

    // ---------- figures ----------

    @Test fun incomeAndSpendingFigures() {
        has(ask("How much did I earn this month?"), rs(80_000))
        has(ask("How much did I spend this month?"), rs(30_750), "9 transactions", "Rent")
        has(ask("How much did I spend last month?"), rs(30_400))
        has(ask("How much did I spend on food?"), rs(5_450), "3 transactions")
    }

    @Test fun comparisonUsesTheSameDays() {
        has(ask("Compare this month with last month"), rs(30_750), rs(30_400), rs(350))
        has(ask("Compare food spending with last month"), rs(5_450), rs(5_100), "+7%")
    }

    @Test fun budgetFigures() {
        has(ask("How much budget is remaining?"), rs(9_250), "11 days")
        has(ask("Which category exceeded its budget?"), "Shopping", rs(1_000))
    }

    @Test fun moneyLeftCountsEachThingOnce() {
        has(ask("How much money is left after expenses and EMIs?"), rs(19_732), rs(30_500), rs(768), rs(29_000))
    }

    @Test fun recordedObligationPaymentsAreNotCountedTwice() {
        // EMI payments recorded in earlier months, linked by id rather than by note.
        val pays = (1..3).map { f.tx(f.today.minusMonths(it.toLong()).withDayOfMonth(5), 29_000, "Bills", "paid") }
        val links = pays.mapIndexed { n, t -> LoanPaymentEntity(n + 1L, 1, t.epochDay, t.epochDay, t.amountMinor, t.amountMinor, 0, 0, t.id) }
        val c = ctx(txs = f.txs + pays, loanPays = links)
        has(ask("How much money is left after expenses and EMIs?", c), rs(19_732), rs(30_500))
    }

    @Test fun subscriptionAndLoanFigures() {
        has(ask("How much do my subscriptions cost?"), rs(768), rs(9_216))
        has(ask("How much debt do I have?"), rs(1_300_000))
        has(ask("How much EMI do I pay monthly?"), rs(29_000))
        has(ask("What was my last transaction?"), "19 Jun 2025", rs(450), "Lunch")
        has(ask("What was my biggest expense?"), rs(12_000), "Rent")
    }

    @Test fun forecastAddsDuesWithoutPacingThem() {
        has(ask("How much will I spend this month?"), rs(46_125), rs(30_750))
    }

    @Test fun customCategoriesAnswerAndAreNotAssumedOptional() {
        has(ask("How much did I spend on pet care?"), "Pet Care", rs(800))
        has(ask("Which category can I reduce?"), "I cannot tell whether these are optional")
    }

    @Test fun unknownCategoryIsNotGuessed() {
        val t = ask("How much did I spend on skydiving?")
        has(t, "I could not find that category")
    }

    @Test fun emptyAndPartialDataSaySo() {
        has(ask("How much did I spend this month?", f.empty), "No spending is recorded")
        has(ask("How much debt do I have?", f.empty), "no active EMIs")
        has(ask("How much do my subscriptions cost?", f.empty), "no active subscriptions")
        has(ask("How healthy are my finances?", f.empty), "Not enough data")
        has(ask("How much can I save?", f.empty), "I need your income")
    }

    @Test fun averagesSkipUnrecordedMonthsAndCountZeroSpendMonths() {
        val may = f.tx(f.d(2025, 5, 2), 3_000, "Food")
        val marchIncomeOnly = f.income(f.d(2025, 3, 1), 50_000)
        // April has nothing at all; March has income only, so it is a real zero.
        has(ask("What is my average monthly spending?", ctx(txs = listOf(may, marchIncomeOnly))), rs(1_500), "over 2 months", "left out")
    }

    @Test fun sampleDataIsNotUsedForEstimates() {
        val c = ctx(txs = f.txs.map { it.copy(isSample = true) })
        lacks(ask("How much money is left after expenses and EMIs?", c), rs(30_500))
    }

    @Test fun futureDatedEntriesDoNotDistortTheDailyRate() {
        val c = ctx(txs = f.txs + f.tx(f.d(2025, 6, 28), 10_000, "Travel"))
        has(ask("How much did I spend this month?", c), rs(40_750), "About " + inr(30_750_00L / 20), "dated after today")
        lacks(ask("What was my last transaction?", c), "28 Jun")
    }

    @Test fun futureMonthIsNotTheHighestSpendingMonth() {
        val c = ctx(txs = f.txs + f.tx(f.d(2025, 8, 1), 900_000, "Travel"))
        lacks(ask("What was my highest spending month?", c), "August")
    }

    @Test fun dueNextMonthClampsToMonthEnd() {
        val today = f.d(2025, 1, 20)
        val c = AssistantContext(IntelInput(emptyList(), f.cats, emptyList(), listOf(f.sub(1, "Cloud", 100, next = f.d(2025, 1, 31))), emptyList(), today))
        has(ask("What is due next month?", c), "28 Feb 2025", rs(100))
    }

    @Test fun incomeChangeByAndTo() {
        has(ask("What if my income increases by 10000?"), "income of " + rs(90_000))
        has(ask("What if my income increases to 100000?"), "income of " + rs(100_000))
        has(ask("What if my income drops by 10000?"), "income of " + rs(70_000))
    }

    @Test fun loanQuoteUsesThePrincipal() {
        val emi = LoanMath.emi(500_000_00L, 10.0, 36)
        has(ask("EMI for 5 lakh at 10% for 3 years"), inr(emi), rs(500_000))
    }

    // ---------- conversation ----------

    @Test fun followUpFoodThenCompareThenLastMonth() {
        val (a, b, c) = chat(f.ctx, "How much did I spend on food?", "compare it with last month", "what about last month?")
        has(a, rs(5_450))
        has(b, "Food", rs(5_450), rs(5_100))
        has(c, "Food", rs(5_100), rs(5_200))
    }

    @Test fun followUpOtherCategory() {
        val t = chat(f.ctx, "How much did I spend on food?", "what about groceries?")
        has(t[1], "Groceries", rs(6_000))
    }

    @Test fun followUpAmountOnly() {
        val t = chat(f.ctx, "What if I pay 2000 extra every month?", "what about 5000?")
        has(t[1], rs(5_000))
    }

    @Test fun followUpWithoutHistoryAsks() {
        has(ask("compare it"), "Compare what?")
        has(ask("what about last month?"), "What would you like to know?")
    }

    @Test fun twoQuestionsInOneMessage() {
        val t = ask("How much did I earn this month and how much debt do I have?")
        has(t, "Answers to your 2 questions", rs(80_000), rs(1_300_000))
    }

    @Test fun generalKnowledgeIsDeclined() {
        has(ask("What is the capital of France?"), Assistant.UNKNOWN_TITLE)
    }
}

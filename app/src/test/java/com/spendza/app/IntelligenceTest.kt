package com.spendza.app

import com.spendza.app.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class IntelligenceTest {
    private val today = LocalDate.of(2025, 6, 20)
    private var nextId = 1L
    private val cats = listOf(
        CategoryEntity(1, "Food", "x", 0, TxType.EXPENSE),
        CategoryEntity(2, "Shopping", "x", 0, TxType.EXPENSE),
        CategoryEntity(3, "Bills", "x", 0, TxType.EXPENSE),
        CategoryEntity(10, "Salary", "x", 0, TxType.INCOME),
    )

    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)
    private fun tx(date: LocalDate, rupees: Long, cat: Long = 1, note: String = "", type: TxType = TxType.EXPENSE) =
        TransactionEntity(id = nextId++, type = type, amountMinor = rupees * 100, categoryId = cat, epochDay = date.toEpochDay(), note = note)

    private fun input(
        txs: List<TransactionEntity>, budgets: List<BudgetEntity> = emptyList(), subs: List<SubscriptionEntity> = emptyList(),
        loans: List<LoanEntity> = emptyList(), on: LocalDate = today, warn: Int = 80,
    ) = IntelInput(txs, cats, budgets, subs, loans, on, warn)

    private fun budget(cat: Long, rupees: Long) = BudgetEntity(cat, rupees * 100)

    // ---- 1 daily limit ----
    @Test fun dailyLimitDividesRemainingBudgetByRemainingDays() {
        val r = Intelligence.dailyLimit(input(listOf(tx(d(2025, 6, 5), 12_000)), listOf(budget(OVERALL_BUDGET_ID, 30_000))))
        assertTrue(r.hasBudget)
        assertEquals(11, r.daysLeft)
        assertEquals(1_800_000L, r.remainingMinor)
        assertEquals(163_636L, r.perDayMinor)
        assertFalse(r.overBudget)
    }

    @Test fun dailyLimitHandlesNegativeBudgetAndLastDay() {
        val over = Intelligence.dailyLimit(input(listOf(tx(d(2025, 6, 5), 35_000)), listOf(budget(OVERALL_BUDGET_ID, 30_000))))
        assertTrue(over.overBudget)
        assertEquals(0L, over.perDayMinor)
        assertEquals(-500_000L, over.remainingMinor)
        val last = Intelligence.dailyLimit(input(listOf(tx(d(2025, 6, 5), 1_000)), listOf(budget(OVERALL_BUDGET_ID, 3_000)), on = d(2025, 6, 30)))
        assertEquals(1, last.daysLeft)
        assertEquals(200_000L, last.perDayMinor)
    }

    @Test fun dailyLimitWithoutBudgetIsExplained() {
        val r = Intelligence.dailyLimit(input(emptyList()))
        assertFalse(r.hasBudget)
        assertTrue(r.explanation.contains("budget"))
    }

    @Test fun dailyLimitUpdatesWhenTransactionsChange() {
        val base = listOf(tx(d(2025, 6, 5), 10_000))
        val b = listOf(budget(OVERALL_BUDGET_ID, 30_000))
        val before = Intelligence.dailyLimit(input(base, b)).perDayMinor
        val after = Intelligence.dailyLimit(input(base + tx(d(2025, 6, 19), 5_000), b)).perDayMinor
        assertTrue(after < before)
        assertEquals(Intelligence.dailyLimit(input(base, b)).perDayMinor, Intelligence.dailyLimit(input(base.toList(), b)).perDayMinor)
    }

    // ---- 2 prediction ----
    @Test fun predictionProjectsMonthEndAndComparesWithBudget() {
        val txs = (1..5).map { tx(d(2025, 6, it * 3), 2_000) }
        val p = Intelligence.prediction(input(txs, listOf(budget(OVERALL_BUDGET_ID, 12_000))))
        assertTrue(p.enoughData)
        assertEquals(50_000L, p.avgPerDayMinor)
        assertEquals(1_500_000L, p.projectedMinor)
        assertEquals(300_000L, p.diffMinor)
        assertEquals(true, p.willOverspend)
        assertTrue(p.explanation.contains("likely to overspend"))
        val ok = Intelligence.prediction(input(txs, listOf(budget(OVERALL_BUDGET_ID, 20_000))))
        assertEquals(false, ok.willOverspend)
    }

    @Test fun screenForecastMatchesChatAndDoesNotPaceEmis() {
        val f = AssistantFixture
        val emi = f.tx(f.d(2025, 6, 6), 9_000, "Bills", "Car loan EMI")
        val i = f.input.copy(txs = f.txs + emi)
        val p = Intelligence.prediction(i)
        val chat = f.text(Assistant.reply("How much will I spend this month?", AssistantContext(i)))
        assertTrue(chat, chat.contains("about ${inr(p.projectedMinor)}"))
        val without = Intelligence.prediction(f.input)
        assertEquals(without.projectedMinor + 900_000L, p.projectedMinor)
    }

    @Test fun predictionRefusesToGuessWithTooLittleData() {
        val p = Intelligence.prediction(input(listOf(tx(d(2025, 6, 1), 100)), on = d(2025, 6, 2)))
        assertFalse(p.enoughData)
        assertNull(p.willOverspend)
    }

    // ---- 3 overspending ----
    @Test fun categoryBudgetsWarnApproachingAndExceeded() {
        val b = listOf(budget(1, 5_000))
        val near = Intelligence.categoryAlerts(input(listOf(tx(d(2025, 6, 10), 4_200)), b)).single()
        assertEquals(BudgetLevel.NEAR, near.level)
        assertEquals(84, near.pct)
        val exceeded = Intelligence.categoryAlerts(input(listOf(tx(d(2025, 6, 10), 5_500)), b)).single()
        assertEquals(BudgetLevel.EXCEEDED, exceeded.level)
        assertTrue(exceeded.message.contains("over"))
    }

    @Test fun warningThresholdIsConfigurable() {
        val b = listOf(budget(1, 5_000))
        val txs = listOf(tx(d(2025, 6, 10), 4_200))
        assertEquals(BudgetLevel.NEAR, Intelligence.categoryAlerts(input(txs, b, warn = 80)).single().level)
        val relaxed = Intelligence.categoryAlerts(input(txs, b, warn = 90)).single()
        assertEquals(BudgetLevel.OK, relaxed.level)
        assertTrue(relaxed.onPaceToExceed)
    }

    // ---- 4 recurring ----
    private fun netflix() = listOf(d(2025, 3, 5), d(2025, 4, 5), d(2025, 5, 5), d(2025, 6, 5)).map { tx(it, 199, 2, "Netflix") }

    @Test fun monthlyPaymentIsDetectedWithEvidence() {
        val c = Intelligence.recurringCandidates(input(netflix())).single()
        assertEquals("Netflix", c.label)
        assertEquals(BillFreq.MONTHLY, c.freq)
        assertEquals(19_900L, c.amountMinor)
        assertEquals(4, c.occurrences)
        assertEquals(d(2025, 7, 5).toEpochDay(), c.nextExpectedEpochDay)
    }

    @Test fun ordinaryRepeatedPurchasesAreNotSubscriptions() {
        val coffee = (1..10).map { tx(d(2025, 6, it), 150, 1, "Coffee") }
        val irregular = listOf(tx(d(2025, 3, 3), 100, 2, "Misc"), tx(d(2025, 4, 9), 500, 2, "Misc"), tx(d(2025, 5, 20), 250, 2, "Misc"))
        assertTrue(Intelligence.recurringCandidates(input(coffee + irregular)).isEmpty())
    }

    @Test fun dismissedAndExistingSubscriptionsAreNotSuggestedAgain() {
        val c = Intelligence.recurringCandidates(input(netflix())).single()
        assertTrue(Intelligence.recurringCandidates(input(netflix()), setOf(c.key)).isEmpty())
        val sub = SubscriptionEntity(id = 1, name = "Netflix", amountMinor = 19_900, freq = BillFreq.MONTHLY, anchorEpochDay = 1, nextDueEpochDay = 1, categoryId = 2)
        assertTrue(Intelligence.recurringCandidates(input(netflix(), subs = listOf(sub))).isEmpty())
    }

    @Test fun paymentsLinkedToSubscriptionsOrRulesAreIgnored() {
        val linked = netflix().map { it.copy(note = "Netflix subscription") }
        val ruled = netflix().map { it.copy(recurringId = 7) }
        assertTrue(Intelligence.recurringCandidates(input(linked + ruled)).isEmpty())
    }

    // ---- 5 unusual ----
    private fun foodHistory() = generateSequence(d(2025, 2, 20)) { it.plusDays(3) }.takeWhile { it <= d(2025, 6, 1) }.map { tx(it, 200) }.toList()

    @Test fun unusualAlertsStayQuietWithoutHistory() {
        val r = Intelligence.unusualSpending(input(listOf(tx(d(2025, 6, 18), 9_000), tx(d(2025, 6, 10), 200))))
        assertFalse(r.enoughHistory)
        assertTrue(r.flags.isEmpty())
    }

    @Test fun largePurchaseIsFlaggedWithAnExplanation() {
        val r = Intelligence.unusualSpending(input(foodHistory() + tx(d(2025, 6, 18), 9_000) + tx(d(2025, 6, 15), 210)))
        assertTrue(r.enoughHistory)
        val f = r.flags.single { it.kind == UnusualKind.LARGE_PURCHASE }
        assertEquals(900_000L, f.amountMinor)
        assertTrue(f.detail.contains("typical"))
    }

    @Test fun categorySpikeNeedsPriorMonthsToCompare() {
        val prior = listOf(d(2025, 3, 5), d(2025, 4, 5), d(2025, 5, 5)).map { tx(it, 500, 2) }
        val r = Intelligence.unusualSpending(input(foodHistory() + prior + tx(d(2025, 6, 12), 3_000, 2)))
        val spike = r.flags.single { it.kind == UnusualKind.CATEGORY_SPIKE }
        assertEquals(2L, spike.categoryId)
        assertTrue(spike.detail.contains("Shopping"))
        val one = Intelligence.unusualSpending(input(foodHistory() + tx(d(2025, 5, 5), 500, 2) + tx(d(2025, 6, 12), 3_000, 2)))
        assertTrue(one.flags.none { it.kind == UnusualKind.CATEGORY_SPIKE })
    }

    // ---- 6 savings ----
    @Test fun savingsTipsAreBackedByNumbers() {
        val txs = listOf(d(2025, 2, 10), d(2025, 3, 10), d(2025, 4, 10)).map { tx(it, 6_000) } + tx(d(2025, 5, 10), 10_000)
        val tip = Intelligence.savingsOpportunities(input(txs)).single()
        assertEquals(400_000L, tip.monthlySavingMinor)
        assertTrue(tip.evidence.contains("last month") || tip.evidence.contains("Last month"))
    }

    @Test fun smallFrequentPurchasesAreCounted() {
        val txs = (1..10).map { tx(d(2025, 6, it), 200, 1) }
        val tip = Intelligence.savingsOpportunities(input(txs)).single()
        assertEquals(66_666L, tip.monthlySavingMinor)
    }

    @Test fun noTipsWithoutData() {
        assertTrue(Intelligence.savingsOpportunities(input(emptyList())).isEmpty())
    }

    // ---- 7 health score ----
    private fun healthyData(): List<TransactionEntity> {
        val monday = d(2025, 6, 16)
        val weekly = (1..8).map { w -> tx(monday.minusDays(7L * w).plusDays(2), 2_500) }
        return weekly + tx(d(2025, 6, 17), 5_000) + tx(d(2025, 6, 18), 100) + tx(d(2025, 6, 1), 50_000, 10, "Pay", TxType.INCOME)
    }

    @Test fun healthScoreNeedsEnoughData() {
        val s = Intelligence.healthScore(input(listOf(tx(d(2025, 6, 18), 100))))
        assertFalse(s.enoughData)
        assertNull(s.score)
    }

    @Test fun healthScoreIsExplainedAndNotACreditScore() {
        val s = Intelligence.healthScore(input(healthyData(), listOf(budget(OVERALL_BUDGET_ID, 30_000))))
        assertTrue(s.enoughData)
        assertEquals(100, s.score)
        assertEquals("Strong", s.band)
        assertEquals(5, s.components.size)
        assertTrue(s.components.first { it.name == "Category budgets" }.score == null)
        assertTrue(s.summary.contains("not a credit score"))
    }

    @Test fun overspendingAndHeavyCommitmentsLowerTheScore() {
        val loan = LoanEntity(id = 1, name = "L", originalMinor = 1, outstandingMinor = 1, emiMinor = 3_000_000, freq = BillFreq.MONTHLY, anchorEpochDay = 1, nextDueEpochDay = 1, startEpochDay = 1, categoryId = 3)
        val s = Intelligence.healthScore(input(healthyData(), listOf(budget(OVERALL_BUDGET_ID, 5_000)), loans = listOf(loan)))
        assertTrue(s.score!! < 70)
        assertEquals(0, s.components.first { it.name == "Budget management" }.score)
    }

    // ---- 8 category intelligence ----
    @Test fun categoryChangeComparesSameDaysOfLastMonth() {
        val txs = listOf(tx(d(2025, 5, 5), 2_000), tx(d(2025, 5, 25), 1_000), tx(d(2025, 6, 5), 3_000))
        val c = Intelligence.categoryInsights(input(txs)).single()
        assertEquals(300_000L, c.thisMonthMinor)
        assertEquals(300_000L, c.lastMonthMinor)
        assertEquals(200_000L, c.lastSamePeriodMinor)
        assertEquals(50, c.changePct)
        assertEquals(100, c.sharePct)
        assertEquals(4, c.trend.size)
    }

    @Test fun newCategoryHasNoPercentChange() {
        val c = Intelligence.categoryInsights(input(listOf(tx(d(2025, 6, 5), 500)))).single()
        assertNull(c.changePct)
    }

    // ---- 9 reports ----
    @Test fun weeklyReportSummarisesTheWeek() {
        val txs = listOf(
            tx(d(2025, 6, 16), 100, 1), tx(d(2025, 6, 18), 300, 2), tx(d(2025, 6, 19), 1_000, 10, "Pay", TxType.INCOME), tx(d(2025, 6, 10), 200, 1),
        )
        val r = Intelligence.weeklyReport(input(txs))
        assertEquals(40_000L, r.expenseMinor)
        assertEquals(100_000L, r.incomeMinor)
        assertEquals(60_000L, r.netMinor)
        assertEquals("Shopping", r.categories.first().first)
        assertEquals(7, r.dailyExpense.size)
        assertEquals(10_000L, r.dailyExpense[0])
        assertEquals(20_000L, r.previousExpenseMinor)
        assertTrue(r.observations.any { it.contains("up 100%") })
        assertTrue(r.observations.any { it.contains("Shopping") })
    }

    @Test fun monthlyReportIncludesBudgetPerformance() {
        val txs = listOf(tx(d(2025, 6, 10), 6_000, 1), tx(d(2025, 6, 11), 500, 2))
        val r = Intelligence.monthlyReport(input(txs, listOf(budget(1, 5_000), budget(2, 1_000))))
        assertEquals(650_000L, r.expenseMinor)
        assertEquals(2, r.budgetLines.size)
        assertTrue(r.observations.any { it.contains("1 of 2 category budgets are over") })
    }

    @Test fun emptyReportsExplainThemselves() {
        val r = Intelligence.weeklyReport(input(emptyList()))
        assertEquals(0L, r.expenseMinor)
        assertEquals(listOf("No transactions are recorded in this period yet."), r.observations)
    }

    @Test fun incomeEstimateUsesRecentMonths() {
        val txs = listOf(tx(d(2025, 5, 1), 40_000, 10, "Pay", TxType.INCOME), tx(d(2025, 4, 1), 20_000, 10, "Pay", TxType.INCOME))
        assertEquals(3_000_000L, Intelligence.monthlyIncome(input(txs)))
        assertNull(Intelligence.monthlyIncome(input(emptyList())))
    }
}

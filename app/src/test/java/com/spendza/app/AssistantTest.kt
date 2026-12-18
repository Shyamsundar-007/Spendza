package com.spendza.app

import com.spendza.app.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AssistantTest {
    private val today = LocalDate.of(2025, 6, 20)
    private var id = 1L
    private val cats = listOf(
        CategoryEntity(1, "Food", "x", 0, TxType.EXPENSE),
        CategoryEntity(2, "Shopping", "x", 0, TxType.EXPENSE),
        CategoryEntity(3, "Bills", "x", 0, TxType.EXPENSE),
        CategoryEntity(10, "Salary", "x", 0, TxType.INCOME),
    )

    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)
    private fun tx(date: LocalDate, rupees: Long, cat: Long, note: String = "", type: TxType = TxType.EXPENSE) =
        TransactionEntity(id = id++, type = type, amountMinor = rupees * 100, categoryId = cat, epochDay = date.toEpochDay(), note = note)

    private fun loan(name: String, outstanding: Long, emi: Long, pct: Int?, freq: BillFreq = BillFreq.MONTHLY, next: LocalDate = d(2025, 7, 1)) = LoanEntity(
        id = id++, name = name, originalMinor = outstanding * 100, outstandingMinor = outstanding * 100, emiMinor = emi * 100, freq = freq, annualRateBps = pct,
        interestType = if (pct == null) InterestType.NONE else InterestType.REDUCING, anchorEpochDay = next.toEpochDay(), nextDueEpochDay = next.toEpochDay(),
        startEpochDay = next.toEpochDay(), categoryId = 3,
    )

    private fun sub(name: String, rupees: Long) = SubscriptionEntity(id = id++, name = name, amountMinor = rupees * 100, freq = BillFreq.MONTHLY, anchorEpochDay = 1, nextDueEpochDay = 1, categoryId = 2)

    /** Rs 60,000 income, Rs 20,000 of normal spending a month for three months. */
    private fun base(loans: List<LoanEntity> = emptyList(), subs: List<SubscriptionEntity> = emptyList(), extraTx: List<TransactionEntity> = emptyList()): AssistantContext {
        val txs = (1..3).flatMap { m ->
            val mo = d(2025, 6, 1).minusMonths(m.toLong())
            listOf(
                tx(mo.withDayOfMonth(1), 60_000, 10, "Pay", TxType.INCOME),
                tx(mo.withDayOfMonth(5), 8_000, 1), tx(mo.withDayOfMonth(6), 6_000, 3), tx(mo.withDayOfMonth(7), 6_000, 2),
            )
        } + extraTx
        return AssistantContext(IntelInput(txs, cats, emptyList(), subs, loans, today))
    }

    private fun text(r: AssistantReply) = (listOf(r.title) + r.lines + r.assumptions).joinToString("\n")

    @Test fun amountsAreParsedInIndianStyles() {
        assertEquals(listOf(200_000L), Assistant.parseAmounts("what if I pay \u20B92,000 extra"))
        assertEquals(listOf(500_000L), Assistant.parseAmounts("pay rs 5000 more"))
        assertEquals(listOf(200_000L), Assistant.parseAmounts("pay 2k more"))
        assertEquals(listOf(50_000_000L), Assistant.parseAmounts("I owe 5 lakh"))
        assertEquals(listOf(15_000_000_00L), Assistant.parseAmounts("loan of 1.5 crore"))
        assertTrue(Assistant.parseAmounts("how many years in 3 years or 10 months").isEmpty())
        assertEquals(10.5, Assistant.parseRate("at 10.5% interest")!!, 0.001)
    }

    @Test fun debtFreeUsesAmortisationNotTotalDividedByEmi() {
        val ctx = base(loans = listOf(loan("Home loan", 1_000_000, 20_000, 1200)))
        val r = Assistant.reply("How many years will it take me to become debt-free?", ctx)
        assertEquals("Your debt-free estimate", r.title)
        // naive 1,000,000 / 20,000 = 50 months; with 12% interest it is about 70
        val plan = DebtPlanner.plan(ctx.input.loans.map { it.toInput() }, ctx.input.todayDay)
        assertTrue(plan.outcomes[0].periods in 69..71)
        assertTrue(text(r).contains("debt-free by"))
        assertTrue(r.assumptions.any { it.contains("current EMI") })
    }

    @Test fun missingInterestRateIsLabelledApproximate() {
        val r = Assistant.reply("how long until debt free", base(loans = listOf(loan("Friend", 120_000, 10_000, null))))
        assertTrue(r.assumptions.any { it.contains("approximation") })
    }

    @Test fun neverGivesADateWhenTheEmiDoesNotCoverInterest() {
        val r = Assistant.reply("when will I be debt-free", base(loans = listOf(loan("Big", 5_000_000, 20_000, 1200))))
        assertTrue(text(r).contains("will not be cleared"))
        assertFalse(text(r).contains("debt-free by"))
    }

    @Test fun extraPaymentShowsTimeAndInterestSaved() {
        val ctx = base(loans = listOf(loan("Home loan", 1_000_000, 20_000, 1200)))
        val r = Assistant.reply("What happens if I pay \u20B92,000 extra every month?", ctx)
        assertTrue(r.title.contains("2,000"))
        assertTrue(text(r).contains("sooner"))
        assertTrue(text(r).contains("interest"))
        assertTrue(text(r).contains("emergency buffer"))
    }

    @Test fun affordabilityWarnsWhenExtraIsTooMuch() {
        val ctx = base(loans = listOf(loan("Home loan", 1_000_000, 20_000, 1200)))
        val r = Assistant.reply("What if I pay 30000 extra every month", ctx)
        assertTrue(text(r).contains("Careful"))
    }

    @Test fun incomeShareAndCommitmentsKeepSubscriptionsSeparateFromDebt() {
        val ctx = base(loans = listOf(loan("Bike", 100_000, 6_000, 1000)), subs = listOf(sub("Netflix", 1_000)))
        val share = Assistant.reply("How much of my income goes towards EMIs?", ctx)
        assertTrue(share.title.contains("10%"))
        val committed = Assistant.reply("How much of my income is already committed every month?", ctx)
        val t = text(committed)
        assertTrue(t.contains("EMIs (loan repayments): \u20B96,000"))
        assertTrue(t.contains("Subscriptions (recurring expenses, not debt): \u20B91,000"))
        assertTrue(t.contains("11%"))
        val debt = Assistant.reply("How much debt do I have?", ctx)
        assertTrue(text(debt).contains("\u20B91,00,000"))
        assertTrue(debt.assumptions.any { it.contains("not debt") })
    }

    @Test fun moneyLeftDoesNotDoubleCountPaidEmisAndSubscriptions() {
        val payments = listOf(
            tx(d(2025, 5, 10), 6_000, 3, "Bike EMI"), tx(d(2025, 5, 12), 1_000, 2, "Netflix subscription"),
            tx(d(2025, 4, 10), 6_000, 3, "Bike EMI"), tx(d(2025, 4, 12), 1_000, 2, "Netflix subscription"),
        )
        val ctx = base(loans = listOf(loan("Bike", 100_000, 6_000, 1000)), subs = listOf(sub("Netflix", 1_000)), extraTx = payments)
        val s = Assistant.snapshot(ctx.input)
        assertEquals(2_000_000L, s.spendMinor)
        assertEquals(100_000L, s.subsMinor)
        assertEquals(600_000L, s.emiMinor)
        assertEquals(6_000_000L - 2_000_000L - 100_000L - 600_000L, s.leftMinor)
        assertEquals(s.leftMinor!! - 600_000L, s.capacityMinor)
    }

    @Test fun lastEmiListsEachLoanAndTheFinalDate() {
        val ctx = base(loans = listOf(loan("Short", 60_000, 10_000, null), loan("Long", 240_000, 10_000, null)))
        val r = Assistant.reply("When will my last EMI be completed?", ctx)
        assertTrue(text(r).contains("Short"))
        assertTrue(text(r).contains("final EMI overall"))
    }

    @Test fun interestQuestionTotalsRemainingInterest() {
        val ctx = base(loans = listOf(loan("Car", 500_000, 15_000, 1000)))
        val r = Assistant.reply("How much interest will I pay in total?", ctx)
        val plan = DebtPlanner.plan(ctx.input.loans.map { it.toInput() }, ctx.input.todayDay)
        assertTrue(text(r).contains(inr(plan.totalInterestMinor)))
    }

    @Test fun hypotheticalIncomeAndLoanQuestionShowsAssumptions() {
        val empty = AssistantContext(IntelInput(emptyList(), cats, emptyList(), emptyList(), emptyList(), today))
        val r = Assistant.reply("My monthly income is \u20B930,000. I have \u20B95 lakh in outstanding loans. How long will it take to become debt-free?", empty)
        val t = text(r)
        assertTrue(t.contains("\u20B930,000"))
        assertTrue(t.contains("\u20B95,00,000"))
        assertTrue(t.contains("10% of income"))
        assertTrue(t.contains("approximation"))
        assertTrue(t.contains("Estimated debt-free date"))
        val withRate = Assistant.reply("My monthly income is \u20B980,000. I have \u20B95 lakh in loans at 10%. How long to become debt-free?", empty)
        assertTrue(text(withRate).contains("reducing balance"))
    }

    @Test fun hypotheticalWithNoSpareMoneyGivesNoDate() {
        val heavy = base(subs = listOf(sub("Big", 45_000)))
        val r = Assistant.reply("My monthly income is \u20B930,000. I have \u20B95 lakh in outstanding loans. How long to become debt-free?", heavy)
        assertTrue(text(r).contains("cannot give a debt-free date"))
    }

    @Test fun lumpSumAndChangedEmiScenarios() {
        val ctx = base(loans = listOf(loan("Home loan", 1_000_000, 20_000, 1200)))
        val lump = Assistant.reply("What if I make a one-time payment of 2 lakh", ctx)
        assertTrue(text(lump).contains("one-time payment"))
        val emi = Assistant.reply("What if my EMI was 25000", ctx)
        assertTrue(text(emi).contains("instead of"))
    }

    @Test fun fasterQuestionComparesSeveralExtraAmounts() {
        val r = Assistant.reply("How much faster can I clear my debt by increasing my payments?", base(loans = listOf(loan("Home loan", 1_000_000, 20_000, 1200))))
        assertTrue(r.lines.count { it.startsWith("+") } >= 3)
    }

    @Test fun noLoansAndNoIncomeAreHandled() {
        val empty = AssistantContext(IntelInput(emptyList(), cats, emptyList(), emptyList(), emptyList(), today))
        assertEquals("No active loans", Assistant.reply("how long until I am debt free", empty).title)
        assertEquals("I need your income", Assistant.reply("how much of my income goes towards emis", empty).title)
    }

    @Test fun unknownQuestionsAdmitTheirLimits() {
        val r = Assistant.reply("write me a poem", base())
        assertTrue(r.lines[0].contains("not an AI"))
        assertTrue(r.followUps.isNotEmpty())
    }

    @Test fun everySuggestedQuestionGetsARealAnswer() {
        val ctx = base(loans = listOf(loan("Home loan", 1_000_000, 20_000, 1200)), subs = listOf(sub("Netflix", 500)))
        for (q in Assistant.suggestions) {
            val r = Assistant.reply(q, ctx)
            assertNotEquals("unanswered: $q", "I can help with debt and EMIs", r.title)
            assertTrue(r.lines.isNotEmpty())
        }
    }
}

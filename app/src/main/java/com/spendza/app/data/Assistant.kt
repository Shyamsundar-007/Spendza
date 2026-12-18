package com.spendza.app.data

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * The Spendza Financial Assistant. It is NOT an AI model. It matches your question to a fixed set of
 * topics with keyword rules, then answers with financial formulas applied to the data stored on this
 * device. Nothing is sent anywhere and nothing is guessed: every reply lists its assumptions.
 */
data class AssistantReply(
    val title: String,
    val lines: List<String>,
    val assumptions: List<String> = emptyList(),
    val followUps: List<String> = emptyList(),
)

data class AssistantContext(val input: IntelInput, val loanPayments: List<LoanPaymentEntity> = emptyList())

data class FinanceSnapshot(
    val incomeMinor: Long?, val essentialsMinor: Long, val otherSpendMinor: Long, val subsMinor: Long, val emiMinor: Long,
    val outstandingMinor: Long, val hasSpendHistory: Boolean, val topFlexibleName: String?, val topFlexibleMinor: Long,
) {
    val spendMinor get() = essentialsMinor + otherSpendMinor
    val leftMinor: Long? get() = incomeMinor?.let { it - spendMinor - subsMinor - emiMinor }
    /** 10% of income is kept aside as emergency savings and never counted as repayment money. */
    val bufferMinor: Long? get() = incomeMinor?.let { it / 10 }
    val capacityMinor: Long? get() = leftMinor?.let { l -> max(0L, l - (bufferMinor ?: 0L)) }
}

object Assistant {
    val suggestions = listOf(
        "How long until I am debt-free?",
        "How much of my income goes towards EMIs?",
        "How much money is left after expenses and EMIs?",
        "What if I pay \u20B92,000 extra every month?",
        "When will my last EMI finish?",
        "How much interest will I pay?",
        "How much debt do I have?",
        "How much of my income is already committed?",
    )

    private val ESSENTIAL = listOf("food", "grocer", "bill", "rent", "utilit", "health", "medic", "transport", "fuel", "education", "insurance")
    private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")
    private fun dateText(day: Long) = LocalDate.ofEpochDay(day).format(DATE_FMT)

    fun durationText(months: Int): String {
        val y = months / 12
        val m = months % 12
        return when {
            months <= 0 -> "this month"
            y == 0 -> "$m month" + if (m == 1) "" else "s"
            m == 0 -> "$y year" + if (y == 1) "" else "s"
            else -> "$y year" + (if (y == 1) "" else "s") + " $m month" + if (m == 1) "" else "s"
        }
    }

    private fun isObligationTx(t: TransactionEntity) = t.note.endsWith(" subscription") || t.note.endsWith(" EMI")

    /** Averages over the last (up to) three full months. Subscription and EMI payments are left out here because they are counted separately. */
    fun snapshot(i: IntelInput, incomeOverride: Long? = null): FinanceSnapshot {
        val essentialIds = i.cats.filter { c -> ESSENTIAL.any { c.name.lowercase().contains(it) } }.map { it.id }.toSet()
        fun monthSpend(ym: java.time.YearMonth): Map<Long, Long> {
            val (a, b) = Stats.monthBounds(ym)
            return i.txs.filter { it.type == TxType.EXPENSE && it.epochDay in a..b && !isObligationTx(it) && !it.isSample }
                .groupBy { it.categoryId }.mapValues { e -> e.value.sumOf { it.amountMinor } }
        }
        val prior = (1..3).map { monthSpend(i.month.minusMonths(it.toLong())) }.filter { it.isNotEmpty() }
        val months: List<Map<Long, Long>> = when {
            prior.isNotEmpty() -> prior
            i.today.dayOfMonth >= 7 -> {
                val cur = monthSpend(i.month)
                val dim = i.month.lengthOfMonth()
                listOf(cur.mapValues { it.value * dim / i.today.dayOfMonth })
            }
            else -> emptyList()
        }
        val avgByCat = if (months.isEmpty()) emptyMap() else months.flatMap { it.keys }.distinct().associateWith { c -> months.sumOf { it[c] ?: 0L } / months.size }
        val ess = avgByCat.filter { it.key in essentialIds }.values.sum()
        val other = avgByCat.filter { it.key !in essentialIds }.values.sum()
        val flex = avgByCat.filter { it.key !in essentialIds }.maxByOrNull { it.value }
        return FinanceSnapshot(
            incomeOverride ?: Intelligence.monthlyIncome(i), ess, other,
            ObligationMath.subscriptionMonthly(i.subs), ObligationMath.loanMonthly(i.loans), ObligationMath.totalOutstanding(i.loans),
            months.isNotEmpty(), flex?.let { i.catName[it.key] }, flex?.value ?: 0L,
        )
    }

    private val AMOUNT_RE = Regex("""(\u20B9|rs\.?|inr)?\s*(\d[\d,]*(?:\.\d+)?)\s*(k|thousand|lakhs?|lacs?|crores?|cr|l)?\b\s*([a-z%]*)""")
    private val UNIT_WORDS = setOf("year", "years", "yr", "yrs", "month", "months", "mo", "day", "days", "%", "percent", "x")

    /** Amounts in minor units with their position in the text. Understands \u20B92,000, rs 5000, 2k, 5 lakh, 1.5 crore. */
    fun amountsWithPosition(text: String): List<Pair<Int, Long>> = AMOUNT_RE.findAll(text.lowercase()).mapNotNull { m ->
        val cur = m.groupValues[1]
        val num = m.groupValues[2].replace(",", "").toDoubleOrNull() ?: return@mapNotNull null
        val suf = m.groupValues[3]
        val next = m.groupValues[4]
        val unitWord = next in UNIT_WORDS
        if (cur.isEmpty() && suf.isEmpty() && (num < 100 || unitWord)) return@mapNotNull null
        if (unitWord && cur.isEmpty()) return@mapNotNull null
        val mult = when {
            suf.startsWith("k") || suf == "thousand" -> 1_000.0
            suf.startsWith("lakh") || suf.startsWith("lac") || suf == "l" -> 100_000.0
            suf.startsWith("crore") || suf == "cr" -> 10_000_000.0
            else -> 1.0
        }
        m.range.first to (num * mult * 100).roundToLong()
    }.toList()

    fun parseAmounts(text: String): List<Long> = amountsWithPosition(text).map { it.second }

    private val RATE_RE = Regex("""(\d+(?:\.\d+)?)\s*(%|percent)""")
    fun parseRate(text: String): Double? = RATE_RE.find(text.lowercase())?.groupValues?.get(1)?.toDoubleOrNull()

    private fun has(q: String, vararg w: String) = w.any { q.contains(it) }

    fun reply(question: String, ctx: AssistantContext): AssistantReply {
        val q = question.lowercase().trim()
        val i = ctx.input
        val amounts = amountsWithPosition(q)
        val first = amounts.firstOrNull()?.second
        val loanWord = has(q, "loan", "debt", "outstanding", "owe")
        return when {
            q.isBlank() -> unknown()
            has(q, "income") && loanWord && amounts.size >= 2 && has(q, "how long", "debt-free", "debt free", "years", "become", "clear") -> hypothetical(q, amounts, ctx)
            has(q, "lump", "one-time", "one time", "pay off", "settle") && first != null -> lumpSum(first, ctx)
            (has(q, "extra", "additional", "more every", "more each", "more per", "more a month", "increase my emi", "prepay") ||
                (has(q, "income") && has(q, "increase", "raise", "hike", "grows", "goes up")) ||
                (has(q, "cut", "reduce", "save") && has(q, "expense", "spending", "more"))) && first != null -> extraPayment(first, q, ctx)
            has(q, "what if") && has(q, "emi") && first != null && i.loans.count { it.status == LoanStatus.ACTIVE } == 1 -> changeEmi(first, ctx)
            has(q, "last emi", "emis finish", "emi finish", "emis be completed", "emi be completed", "emis complete", "when will all") || (has(q, "when") && has(q, "emi")) -> lastEmi(ctx)
            has(q, "faster", "speed up", "clear sooner", "clear my debt by", "increasing my payment", "reduce my repayment time", "shorten") -> faster(ctx)
            has(q, "interest") -> interest(ctx)
            has(q, "debt-free", "debt free", "how long", "how many years", "become free") -> debtFree(ctx)
            has(q, "committed") -> committed(ctx)
            has(q, "income") && has(q, "emi", "percent", "share") -> emiShare(ctx)
            has(q, "left", "remain", "after expenses", "spare", "save each month") -> moneyLeft(ctx)
            has(q, "outstanding", "total debt", "how much debt", "owe", "how much loan") -> outstanding(ctx)
            else -> unknown()
        }
    }

    private fun unknown() = AssistantReply(
        "I can help with debt and EMIs",
        listOf("I answer a fixed set of money questions using the data on your phone. I am not an AI, so I cannot answer anything outside these topics."),
        followUps = suggestions.take(4),
    )

    private fun activeInputs(i: IntelInput) = i.loans.filter { it.status == LoanStatus.ACTIVE && it.outstandingMinor > 0 }.map { it.toInput() }

    private fun noLoans() = AssistantReply(
        "No active loans", listOf("You have no active EMIs recorded, so there is no debt to clear. Add a loan under Settings, EMIs & loans."),
        followUps = listOf("How much of my income is already committed?", "How much money is left after expenses and EMIs?"),
    )

    private fun incomeMissing(what: String) = AssistantReply(
        "I need your income",
        listOf("To work out $what I need your monthly income. Record your salary as income, or tell me, for example: \"My monthly income is \u20B930,000. How long to be debt-free?\""),
    )

    private val BASE_ASSUMPTIONS = listOf(
        "Every loan keeps paying its current EMI until it is cleared.",
        "Interest uses each loan's saved rate and calculation type.",
    )

    // ---------- topics ----------

    private fun debtFree(ctx: AssistantContext): AssistantReply {
        val i = ctx.input
        val loans = activeInputs(i)
        if (loans.isEmpty()) return noLoans()
        val plan = DebtPlanner.plan(loans, i.todayDay)
        val lines = ArrayList<String>()
        val assumptions = BASE_ASSUMPTIONS.toMutableList()
        if (!plan.allFinished) {
            val stuck = plan.outcomes.filter { !it.finished }.joinToString { it.name }
            lines.add("At the current EMIs, $stuck will not be cleared because the EMI does not cover the interest charged. No debt-free date can be given.")
            lines.add("Raising the EMI above the monthly interest is the first step.")
        } else {
            val months = plan.monthsToDebtFree ?: 0
            lines.add("You could be debt-free by ${dateText(plan.debtFreeEpochDay!!)}, about ${durationText(months + 1)} from now.")
            if (plan.outcomes.size > 1) plan.outcomes.sortedBy { it.completionEpochDay }.forEach { lines.add("${it.name}: last EMI around ${dateText(it.completionEpochDay!!)}") }
            lines.add("Total interest still to pay: ${inr(plan.totalInterestMinor)} on ${inr(ObligationMath.totalOutstanding(i.loans))} outstanding.")
        }
        if (plan.approximate) assumptions.add("Some loans have no interest rate, so they are treated as interest free. Treat the date as an approximation.")
        assumptions.add("Subscriptions are not debt and are not part of this.")
        return AssistantReply("Your debt-free estimate", lines, assumptions, listOf("What if I pay \u20B92,000 extra every month?", "How much interest will I pay?"))
    }

    private fun lastEmi(ctx: AssistantContext): AssistantReply {
        val i = ctx.input
        val loans = activeInputs(i)
        if (loans.isEmpty()) return noLoans()
        val plan = DebtPlanner.plan(loans, i.todayDay)
        val lines = plan.outcomes.map {
            if (it.finished) "${it.name}: last EMI around ${dateText(it.completionEpochDay!!)} (${it.periods} EMIs left)" else "${it.name}: the EMI does not cover the interest, so it will not finish at this rate"
        }.toMutableList()
        if (plan.allFinished) lines.add("Your final EMI overall is around ${dateText(plan.debtFreeEpochDay!!)}.")
        return AssistantReply("When your EMIs finish", lines, BASE_ASSUMPTIONS + if (plan.approximate) listOf("Loans without a rate are treated as interest free (approximate).") else emptyList(), listOf("How long until I am debt-free?", "What if I pay \u20B92,000 extra every month?"))
    }

    private fun outstanding(ctx: AssistantContext): AssistantReply {
        val i = ctx.input
        val active = i.loans.filter { it.status == LoanStatus.ACTIVE }
        if (active.isEmpty()) return noLoans()
        val lines = ArrayList<String>()
        lines.add("You owe ${inr(ObligationMath.totalOutstanding(i.loans))} across ${active.size} loan${if (active.size == 1) "" else "s"}.")
        active.forEach { lines.add("${it.name}: ${inr(it.outstandingMinor)} left of ${inr(it.originalMinor)} (${ObligationMath.repaidPercent(it)}% repaid)") }
        return AssistantReply(
            "Your outstanding debt", lines,
            listOf("Only loans count as debt. Subscriptions (${inr(ObligationMath.subscriptionMonthly(i.subs))} a month) are recurring expenses, not debt."),
            listOf("How long until I am debt-free?", "How much interest will I pay?"),
        )
    }

    private fun interest(ctx: AssistantContext): AssistantReply {
        val i = ctx.input
        val loans = activeInputs(i)
        if (loans.isEmpty()) return noLoans()
        val plan = DebtPlanner.plan(loans, i.todayDay)
        val lines = ArrayList<String>()
        if (plan.allFinished) lines.add("If you keep paying your current EMIs you will pay about ${inr(plan.totalInterestMinor)} more in interest.")
        else lines.add("Some loans never clear at the current EMI, so the total interest cannot be fixed. So far the plan shows ${inr(plan.totalInterestMinor)} over 100 years, which is not meaningful.")
        plan.outcomes.forEach { lines.add("${it.name}: ${inr(it.interestMinor)}" + if (it.approximate) " (no rate saved, counted as interest free)" else "") }
        if (ctx.loanPayments.isNotEmpty()) lines.add("Interest in the EMIs you have already recorded: ${inr(ctx.loanPayments.sumOf { it.interestMinor })}.")
        return AssistantReply("Interest on your loans", lines, BASE_ASSUMPTIONS, listOf("How much faster can I clear my debt by paying more?", "What if I pay \u20B92,000 extra every month?"))
    }

    private fun emiShare(ctx: AssistantContext): AssistantReply {
        val s = snapshot(ctx.input)
        val income = s.incomeMinor ?: return incomeMissing("how much of your income goes to EMIs")
        if (s.emiMinor == 0L) return AssistantReply("EMIs and income", listOf("You have no active EMIs, so none of your ${inr(income)} monthly income goes to loan repayments."))
        val pct = s.emiMinor * 100 / income
        return AssistantReply(
            "EMIs take $pct% of your income",
            listOf("Your EMIs come to ${inr(s.emiMinor)} a month against an income of ${inr(income)}.", if (pct > 40) "Lenders and planners usually suggest keeping EMIs under about 40% of income." else "That is within the 40% of income that is commonly suggested as a ceiling."),
            listOf("Monthly income is your recorded income (the higher of this month and the recent average).", "Yearly EMIs are shown as one twelfth per month."),
            listOf("How much of my income is already committed?", "How much money is left after expenses and EMIs?"),
        )
    }

    private fun committed(ctx: AssistantContext): AssistantReply {
        val s = snapshot(ctx.input)
        val income = s.incomeMinor ?: return incomeMissing("how much of your income is committed")
        val total = s.subsMinor + s.emiMinor
        val lines = listOf(
            "EMIs (loan repayments): ${inr(s.emiMinor)} a month",
            "Subscriptions (recurring expenses, not debt): ${inr(s.subsMinor)} a month",
            "Committed in total: ${inr(total)}, which is ${total * 100 / income}% of your ${inr(income)} income.",
        )
        return AssistantReply("What is already committed", lines, listOf("Yearly subscriptions are shown as one twelfth per month."), listOf("How much money is left after expenses and EMIs?"))
    }

    private fun moneyLeft(ctx: AssistantContext): AssistantReply {
        val s = snapshot(ctx.input)
        val income = s.incomeMinor ?: return incomeMissing("how much is left each month")
        val left = s.leftMinor!!
        val lines = ArrayList<String>()
        lines.add("Income: ${inr(income)}")
        lines.add("Usual spending: ${inr(s.spendMinor)} (essentials ${inr(s.essentialsMinor)}, other ${inr(s.otherSpendMinor)})")
        lines.add("Subscriptions: ${inr(s.subsMinor)}")
        lines.add("EMIs: ${inr(s.emiMinor)}")
        lines.add(if (left >= 0) "Left over: ${inr(left)} a month." else "You are short by ${inr(-left)} a month.")
        if (left > 0) lines.add("After keeping ${inr(s.bufferMinor!!)} (10% of income) as emergency savings, about ${inr(s.capacityMinor!!)} could go towards extra loan repayment.")
        val assumptions = mutableListOf("Spending is your average over the last full months you recorded, without subscription or EMI payments (those are counted separately, so nothing is counted twice).", "Essentials means categories like food, bills, transport, health and education.")
        if (!s.hasSpendHistory) assumptions.add("No spending history is recorded yet, so spending shows as zero and the leftover is overstated.")
        return AssistantReply("What is left each month", lines, assumptions, listOf("What if I pay \u20B92,000 extra every month?", "How long until I am debt-free?"))
    }

    private fun extraPayment(extra: Long, q: String, ctx: AssistantContext): AssistantReply {
        val i = ctx.input
        val loans = activeInputs(i)
        if (loans.isEmpty()) return noLoans()
        val base = DebtPlanner.plan(loans, i.todayDay)
        val withExtra = DebtPlanner.plan(loans, i.todayDay, extra)
        val s = snapshot(i)
        val lines = ArrayList<String>()
        val wording = when {
            has(q, "income") -> "Putting an extra ${inr(extra)} a month of income towards debt"
            has(q, "cut", "reduce", "save") -> "Putting ${inr(extra)} a month of saved spending towards debt"
            else -> "Paying ${inr(extra)} extra every month"
        }
        if (loans.none { it.freq == BillFreq.MONTHLY }) {
            return AssistantReply("Extra payments", listOf("Extra monthly payments apply to monthly EMIs, and your loans are billed yearly, so I cannot model this."), BASE_ASSUMPTIONS)
        }
        if (base.allFinished && withExtra.allFinished) {
            val saved = (base.monthsToDebtFree ?: 0) - (withExtra.monthsToDebtFree ?: 0)
            lines.add("$wording moves your debt-free date from ${dateText(base.debtFreeEpochDay!!)} to ${dateText(withExtra.debtFreeEpochDay!!)}.")
            lines.add("That is ${durationText(saved)} sooner and saves about ${inr(base.totalInterestMinor - withExtra.totalInterestMinor)} of interest (${inr(base.totalInterestMinor)} down to ${inr(withExtra.totalInterestMinor)}).")
        } else if (!base.allFinished && withExtra.allFinished) {
            lines.add("$wording would clear loans that your current EMIs never clear, by ${dateText(withExtra.debtFreeEpochDay!!)}.")
        } else {
            lines.add("$wording still does not clear every loan, because the EMIs do not cover the interest on at least one.")
        }
        s.capacityMinor?.let {
            lines.add(if (extra <= it) "You have about ${inr(it)} spare after expenses, EMIs and a 10% emergency buffer, so this looks affordable." else "Careful: you only have about ${inr(it)} spare after expenses, EMIs and a 10% emergency buffer, so ${inr(extra)} is more than your recorded budget allows.")
        } ?: lines.add("I cannot check affordability without your income.")
        val assumptions = BASE_ASSUMPTIONS + listOf("The extra goes to the highest-interest monthly loan first, and each cleared loan's EMI rolls into the extra.") +
            (if (base.approximate) listOf("Loans without a rate are treated as interest free (approximate).") else emptyList())
        return AssistantReply("What if you pay ${inr(extra)} more", lines, assumptions, listOf("How much faster can I clear my debt by paying more?", "How much interest will I pay?"))
    }

    private fun lumpSum(lump: Long, ctx: AssistantContext): AssistantReply {
        val i = ctx.input
        val loans = activeInputs(i)
        if (loans.isEmpty()) return noLoans()
        val base = DebtPlanner.plan(loans, i.todayDay)
        val target = loans.maxByOrNull { it.annualPct ?: -1.0 }!!
        val applied = minOf(lump, target.balanceMinor)
        val reduced = loans.map { if (it.id == target.id) it.copy(balanceMinor = it.balanceMinor - applied) else it }.filter { it.balanceMinor > 0 }
        val after = DebtPlanner.plan(reduced, i.todayDay)
        val lines = ArrayList<String>()
        lines.add("A one-time payment of ${inr(applied)} on ${target.name} (your highest-interest loan) cuts its balance to ${inr(target.balanceMinor - applied)}.")
        if (base.allFinished && after.allFinished) {
            lines.add("Debt-free date moves from ${dateText(base.debtFreeEpochDay!!)} to ${dateText(after.debtFreeEpochDay ?: base.debtFreeEpochDay)} and interest falls by about ${inr(base.totalInterestMinor - after.totalInterestMinor)}.")
        } else if (after.allFinished) lines.add("With this payment every loan can be cleared, by ${after.debtFreeEpochDay?.let { dateText(it) } ?: "now"}.")
        if (lump > applied) lines.add("The loan needs only ${inr(applied)}, so ${inr(lump - applied)} is left over.")
        return AssistantReply("A one-time prepayment", lines, BASE_ASSUMPTIONS + listOf("Your EMI stays the same, so the loan finishes earlier instead of the EMI shrinking."), listOf("What if I pay \u20B92,000 extra every month?"))
    }

    private fun changeEmi(newEmi: Long, ctx: AssistantContext): AssistantReply {
        val i = ctx.input
        val loan = i.loans.first { it.status == LoanStatus.ACTIVE }
        val base = LoanMath.simulate(loan.outstandingMinor, loan.originalMinor, loan.interestType, loan.annualPct, loan.freq, loan.emiMinor)
        val alt = LoanMath.simulate(loan.outstandingMinor, loan.originalMinor, loan.interestType, loan.annualPct, loan.freq, newEmi)
        val unit = if (loan.freq == BillFreq.MONTHLY) "months" else "years"
        val lines = ArrayList<String>()
        if (!alt.finished) lines.add("An EMI of ${inr(newEmi)} does not cover the interest on ${loan.name}, so it would never be cleared.")
        else if (!base.finished) lines.add("At ${inr(newEmi)} ${loan.name} would be cleared in ${alt.periods} $unit with about ${inr(alt.totalInterestMinor)} interest.")
        else lines.add("At ${inr(newEmi)} instead of ${inr(loan.emiMinor)}, ${loan.name} takes ${alt.periods} $unit instead of ${base.periods}, and the interest changes from ${inr(base.totalInterestMinor)} to ${inr(alt.totalInterestMinor)}.")
        return AssistantReply("If your EMI were ${inr(newEmi)}", lines, BASE_ASSUMPTIONS, listOf("How long until I am debt-free?"))
    }

    private fun faster(ctx: AssistantContext): AssistantReply {
        val i = ctx.input
        val loans = activeInputs(i)
        if (loans.isEmpty()) return noLoans()
        val base = DebtPlanner.plan(loans, i.todayDay)
        val s = snapshot(i)
        val options = mutableListOf(100_000L, 200_000L, 500_000L)
        s.capacityMinor?.takeIf { it >= 50_000 && it !in options }?.let { options.add(it / 100 * 100) }
        val lines = ArrayList<String>()
        if (!base.allFinished) lines.add("Some loans are not cleared at the current EMIs, so raise those first.")
        for (extra in options.distinct().sorted()) {
            val p = DebtPlanner.plan(loans, i.todayDay, extra)
            if (base.allFinished && p.allFinished) {
                lines.add("+${inr(extra)} a month: ${durationText((base.monthsToDebtFree ?: 0) - (p.monthsToDebtFree ?: 0))} sooner, ${inr(base.totalInterestMinor - p.totalInterestMinor)} less interest")
            } else if (p.allFinished) lines.add("+${inr(extra)} a month: clears every loan by ${dateText(p.debtFreeEpochDay!!)}")
        }
        if (s.topFlexibleName != null && s.topFlexibleMinor > 0) {
            val trim = s.topFlexibleMinor / 5
            lines.add("Your largest non-essential category is ${s.topFlexibleName} at about ${inr(s.topFlexibleMinor)} a month. Trimming 20% frees ${inr(trim)} a month for debt.")
        }
        return AssistantReply("Clearing debt faster", lines, BASE_ASSUMPTIONS + listOf("Extra money goes to the highest-interest monthly loan first."), listOf("What if I pay \u20B95,000 extra every month?"))
    }

    private fun hypothetical(q: String, amounts: List<Pair<Int, Long>>, ctx: AssistantContext): AssistantReply {
        val incomeIdx = q.indexOf("income")
        val loanIdx = listOf("loan", "debt", "outstanding", "owe").map { q.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: 0
        val income = amounts.firstOrNull { it.first > incomeIdx }?.second ?: amounts[0].second
        val loan = amounts.firstOrNull { it.first > loanIdx && it.second != income }?.second ?: amounts.last().second
        val s = snapshot(ctx.input, incomeOverride = income)
        val rate = parseRate(q)
        val lines = ArrayList<String>()
        lines.add("Income: ${inr(income)} a month")
        lines.add(if (s.hasSpendHistory) "Usual spending from your records: ${inr(s.spendMinor)}" else "No spending is recorded yet, so I used zero for spending")
        lines.add("Subscriptions: ${inr(s.subsMinor)}, current EMIs: ${inr(s.emiMinor)}")
        val left = s.leftMinor!!
        lines.add(if (left >= 0) "Left after those: ${inr(left)}" else "Your recorded spending and commitments already exceed this income by ${inr(-left)}")
        val buffer = s.bufferMinor!!
        val capacity = s.capacityMinor!!
        lines.add("Keeping ${inr(buffer)} (10% of income) as emergency savings leaves ${inr(capacity)} a month for repaying ${inr(loan)}")
        val assumptions = mutableListOf("The loans you mentioned are treated as one loan of ${inr(loan)}, repaid with the money available after expenses, commitments and a 10% emergency buffer.")
        val today = ctx.input.todayDay
        if (capacity <= 0) {
            lines.add("With nothing spare after your expenses, I cannot give a debt-free date. Reducing spending or raising income comes first.")
            return AssistantReply("Your debt-free estimate", lines, assumptions, listOf("What if I pay \u20B92,000 extra every month?"))
        }
        if (rate != null) {
            val sim = LoanMath.simulate(loan, loan, InterestType.REDUCING, rate, BillFreq.MONTHLY, capacity)
            assumptions.add("Interest of $rate% a year on a reducing balance, as you stated.")
            if (sim.finished) {
                lines.add("Estimated debt-free date: ${dateText(LocalDate.ofEpochDay(today).plusMonths(sim.periods.toLong()).toEpochDay())}, about ${durationText(sim.periods)}, with roughly ${inr(sim.totalInterestMinor)} interest.")
            } else lines.add("${inr(capacity)} a month does not cover the interest at $rate%, so the loan would not be cleared.")
        } else {
            val months = ceil(loan.toDouble() / capacity).toInt()
            lines.add("Estimated debt-free date: ${dateText(LocalDate.ofEpochDay(today).plusMonths(months.toLong()).toEpochDay())}, about ${durationText(months)}.")
            assumptions.add("You gave no interest rate, so this assumes zero interest. It is an approximation and the real time will be longer. Add a rate, for example \"at 10%\", for a closer estimate.")
        }
        if (s.topFlexibleName != null && s.topFlexibleMinor > 0) lines.add("Practical tip: ${s.topFlexibleName} is your biggest non-essential spend at about ${inr(s.topFlexibleMinor)} a month. Trimming 20% frees ${inr(s.topFlexibleMinor / 5)} more for the loan.")
        return AssistantReply("Your debt-free estimate", lines, assumptions, listOf("What if I pay \u20B92,000 extra every month?"))
    }
}

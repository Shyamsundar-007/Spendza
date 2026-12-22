package com.spendza.app.data

import java.time.LocalDate

/**
 * Turns an understood question into an answer using only the data on this device. No AI, no network.
 * The router (this file) resolves follow-ups from [ConvState]; [Handlers] calculate every figure from the records.
 */
object AssistantEngine {
    internal class Env(
        val ctx: AssistantContext, val p: Parsed, val period: Period?, val cat: CategoryEntity?, val amount: Long?,
        val loan: LoanEntity?, val against: Period?, val raw: String,
    ) {
        val i: IntelInput get() = ctx.input
        val today: LocalDate get() = i.today
        val linked: Set<Long> by lazy { Facts.linkedIds(ctx) }
        val month: Period get() = Periods.month(i.month, today)
        val per: Period get() = period ?: month
        val activeLoans: List<LoanEntity> get() = i.loans.filter { it.status == LoanStatus.ACTIVE && it.outstandingMinor > 0 }
        val snap: FinanceSnapshot by lazy { Assistant.snapshot(i, linked = linked) }
        val hasSample: Boolean get() = i.txs.any { it.isSample }
        fun name(id: Long) = i.catName[id] ?: "Category"
        fun has(vararg c: String) = c.any { it in p.concepts }
    }

    private val CAT_FAMILY = setOf(
        AssistantIntent.EXPENSE_TOTAL, AssistantIntent.CATEGORY_SPEND, AssistantIntent.CATEGORY_COMPARE, AssistantIntent.CATEGORY_TOP,
        AssistantIntent.CATEGORY_INCREASE, AssistantIntent.EXPENSE_WHERE, AssistantIntent.TX_LIST_PERIOD, AssistantIntent.EXPENSE_AVG,
    )
    private val PERIOD_AWARE = CAT_FAMILY + setOf(
        AssistantIntent.INCOME_TOTAL, AssistantIntent.INCOME_COMPARE, AssistantIntent.COMPARE_MONTHS, AssistantIntent.SAVINGS_RECORDED,
        AssistantIntent.TX_BIGGEST, AssistantIntent.TX_COUNT, AssistantIntent.TX_RECENT, AssistantIntent.INCOME_AND_EXPENSE,
    )
    private val COMPARISONS = setOf(
        AssistantIntent.INCOME_COMPARE, AssistantIntent.CATEGORY_COMPARE, AssistantIntent.COMPARE_MONTHS, AssistantIntent.CATEGORY_INCREASE,
    )
    private val AGAINST_PREVIOUS = Regex("\\b(with|to|than|vs\\.?|versus|against|from)\\s+(the\\s+)?(last|previous)\\s+(week|month|year)\\b", RegexOption.IGNORE_CASE)
    private val AMOUNT_AWARE = setOf(
        AssistantIntent.LOAN_EXTRA, AssistantIntent.LOAN_LUMP, AssistantIntent.LOAN_CHANGE_EMI, AssistantIntent.AFFORD_NEW,
        AssistantIntent.WHATIF_REDUCE, AssistantIntent.WHATIF_INCOME,
    )

    private val EXAMPLES = mapOf(
        AssistantIntent.INCOME_TOTAL to "How much did I earn this month?",
        AssistantIntent.EXPENSE_TOTAL to "How much did I spend this month?",
        AssistantIntent.CATEGORY_SPEND to "How much did I spend on food?",
        AssistantIntent.CATEGORY_TOP to "What is my biggest expense category?",
        AssistantIntent.MONEY_LEFT to "How much money is left after expenses and EMIs?",
        AssistantIntent.CAN_SAVE to "How much can I save?",
        AssistantIntent.BUDGET_STATUS to "Am I within my budget?",
        AssistantIntent.DAILY_LIMIT to "How much can I spend daily?",
        AssistantIntent.SUBS_COST to "How much do my subscriptions cost?",
        AssistantIntent.LOAN_OUTSTANDING to "How much debt do I have?",
        AssistantIntent.LOAN_EMI_MONTHLY to "How much EMI do I pay monthly?",
        AssistantIntent.DEBT_FREE to "How long until I am debt-free?",
        AssistantIntent.LOAN_EXTRA to "What if I pay \u20B92,000 extra every month?",
        AssistantIntent.HEALTH_SCORE to "How healthy are my finances?",
        AssistantIntent.FORECAST_SPEND to "How much will I spend this month?",
        AssistantIntent.COMPARE_MONTHS to "Compare this month with last month",
        AssistantIntent.TX_LAST to "What was my last transaction?",
        AssistantIntent.TX_BIGGEST to "What was my biggest expense?",
    )

    fun respond(question: String, ctx: AssistantContext, state: ConvState): Pair<AssistantReply, ConvState> {
        val q = question.trim()
        if (q.isBlank()) return Assistant.unknown() to state
        val i = ctx.input
        val whole = Intents.classify(q, i)
        if (whole.score < 11.0 && !(whole.parsed.pronoun && "compare" in whole.parsed.concepts)) {
            val parts = splitClauses(q)
            if (parts != null) {
                val us = parts.map { Intents.classify(it, i) }
                if (us.all { it.score >= Intents.ACCEPT && it.intent != AssistantIntent.UNKNOWN } && us.map { it.intent }.distinct().size == us.size) return multi(us, ctx, state)
            }
        }
        return answer(whole, ctx, state, null)
    }

    private val SPLIT = Regex("\\?|;|\\band also\\b|\\balso\\b|\\band then\\b|\\bthen\\b|\\bplus\\b|\\band\\b", RegexOption.IGNORE_CASE)

    private fun splitClauses(q: String): List<String>? {
        val parts = q.split(SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size !in 2..3) return null
        if (parts.any { it.split(Regex("\\s+")).size < 3 }) return null
        return parts
    }

    private fun multi(us: List<Understanding>, ctx: AssistantContext, state: ConvState): Pair<AssistantReply, ConvState> {
        val shared = us.firstNotNullOfOrNull { it.parsed.period }
        var st = state
        val replies = ArrayList<AssistantReply>()
        for (u in us) {
            val (r, ns) = answer(u, ctx, st, shared)
            replies.add(r)
            st = ns
        }
        val lines = ArrayList<String>()
        replies.forEachIndexed { n, r ->
            lines.add("${n + 1}. ${r.title}")
            lines.addAll(r.lines.take(3))
        }
        return AssistantReply("Answers to your ${replies.size} questions", lines, replies.flatMap { it.assumptions }.distinct().take(4), replies.last().followUps) to st
    }

    private data class Follow(val intent: AssistantIntent, val cat: CategoryEntity?, val period: Period?, val amount: Long?, val loan: LoanEntity?)

    private fun compareFor(last: AssistantIntent): AssistantIntent? = when (last) {
        AssistantIntent.INCOME_TOTAL, AssistantIntent.INCOME_COMPARE -> AssistantIntent.INCOME_COMPARE
        AssistantIntent.CATEGORY_SPEND, AssistantIntent.CATEGORY_COMPARE -> AssistantIntent.CATEGORY_COMPARE
        AssistantIntent.EXPENSE_TOTAL, AssistantIntent.COMPARE_MONTHS, AssistantIntent.EXPENSE_WHERE, AssistantIntent.CATEGORY_TOP, AssistantIntent.TX_LIST_PERIOD -> AssistantIntent.COMPARE_MONTHS
        else -> null
    }

    private fun followUp(p: Parsed, state: ConvState, i: IntelInput): Follow? {
        val last = state.intent ?: return null
        val lastCat = state.categoryId?.let { id -> i.cats.firstOrNull { it.id == id } }
        return when {
            p.category != null -> Follow(if (last == AssistantIntent.CATEGORY_COMPARE) last else AssistantIntent.CATEGORY_SPEND, p.category, p.period ?: state.period, null, null)
            p.period != null && last in PERIOD_AWARE -> Follow(last, lastCat, p.period, state.amountMinor, null)
            p.amounts.isNotEmpty() && last in AMOUNT_AWARE -> Follow(last, lastCat, state.period, p.amounts.first(), p.loan)
            else -> null
        }
    }

    private fun clarify(title: String, msg: String, options: List<String>) = AssistantReply(title, listOf(msg), followUps = options)

    private fun clarifyFor(u: Understanding): AssistantReply {
        val options = u.alternatives.take(2).mapNotNull { EXAMPLES[it.first] }
        return clarify(
            "Which do you mean?",
            "I am not sure what you are asking. " + if (options.isEmpty()) "Try one of these." else "Did you mean one of these?",
            options.ifEmpty { listOf("How much did I spend this month?", "How much debt do I have?") },
        )
    }

    private fun answer(u: Understanding, ctx: AssistantContext, state: ConvState, shared: Period?): Pair<AssistantReply, ConvState> {
        val p = u.parsed
        val i = ctx.input
        var intent = u.intent
        var period = p.period ?: shared
        var cat = p.category
        var amount = p.amounts.firstOrNull()
        var loan = p.loan
        var against: Period? = null
        var fromContext = false
        val last = state.intent

        if (p.pronoun && "compare" in p.concepts && last != null && compareFor(last) != null) {
            intent = compareFor(last)!!
            cat = cat ?: state.categoryId?.let { id -> i.cats.firstOrNull { it.id == id } }
            val base = state.period ?: Periods.month(i.month, i.today)
            val prev = Periods.previous(base, i.today)
            val explicit = p.period
            if (explicit != null && prev != null && explicit != prev && explicit.from != base.from) against = explicit
            period = base
            fromContext = true
        } else if (p.pronoun && "compare" in p.concepts) {
            return clarify(
                "Compare what?", "I am not sure what to compare. Ask for example \"Compare my food spending with last month\" or \"Compare my income with last month\".",
                listOf("Compare my income with last month", "Compare this month with last month"),
            ) to state
        } else if (intent == AssistantIntent.UNKNOWN || u.score < Intents.ACCEPT) {
            val f = followUp(p, state, i)
            when {
                f != null -> {
                    intent = f.intent; cat = f.cat ?: cat; period = f.period ?: period; amount = f.amount ?: amount; loan = f.loan ?: loan; fromContext = true
                }
                p.category != null -> intent = AssistantIntent.CATEGORY_SPEND
                u.score >= Intents.CLARIFY && u.alternatives.isNotEmpty() -> return clarifyFor(u) to state
                (p.period != null || p.amounts.isNotEmpty() || p.pronoun) && last == null && u.intent == AssistantIntent.UNKNOWN && p.wordCount <= 6 ->
                    return clarify("What would you like to know?", "I do not have an earlier question to build on. Ask a full question, for example:", listOf("How much did I spend this month?", "How much did I earn this month?")) to state
                else -> return Assistant.unknown() to state
            }
        } else {
            val alt = u.alternatives
            if (alt.size >= 2 && alt[0].second - alt[1].second < 0.3 && alt[0].second < 9.5) {
                if (setOf(alt[0].first, alt[1].first) == setOf(AssistantIntent.INCOME_TOTAL, AssistantIntent.EXPENSE_TOTAL)) intent = AssistantIntent.INCOME_AND_EXPENSE
                else return clarifyFor(u) to state
            }
        }

        if (!fromContext && cat == null && p.unknownTopic != null &&
            intent in setOf(AssistantIntent.EXPENSE_TOTAL, AssistantIntent.CATEGORY_SPEND, AssistantIntent.TX_LIST_PERIOD, AssistantIntent.EXPENSE_WHERE)
        ) {
            val names = i.cats.filter { it.kind == TxType.EXPENSE && !it.name.equals("Other", true) }.take(6).joinToString(", ") { it.name }
            return AssistantReply(
                "I could not find that category",
                listOf("There is no category called \"${p.unknownTopic}\" in your records, so I did not guess.", "Your categories include: $names."),
                followUps = listOf("How much did I spend this month?", "What is my biggest expense category?"),
            ) to state
        }

        // "... with last month" names the thing to compare against, so the period being asked about is the current one.
        if (!fromContext && intent in COMPARISONS && period != null && period.to < i.todayDay && AGAINST_PREVIOUS.containsMatchIn(p.raw)) {
            period = when (period.kind) {
                PeriodKind.MONTH -> Periods.month(i.month, i.today)
                PeriodKind.WEEK -> Periods.weekOf(i.today, i.today)
                PeriodKind.YEAR -> Periods.year(i.today.year, i.today)
                else -> period
            }
        }

        val env = Env(ctx, p, period, cat, amount, loan, against, p.raw)
        val reply = handle(intent, env)
        val keepPeriod = period ?: if (intent in PERIOD_AWARE) env.month else null
        return reply to ConvState(intent, cat?.id, keepPeriod, amount, loan?.id)
    }

    private fun handle(intent: AssistantIntent, e: Env): AssistantReply = when (intent) {
        AssistantIntent.INCOME_TOTAL -> Handlers.incomeTotal(e)
        AssistantIntent.INCOME_COMPARE -> Handlers.incomeCompare(e)
        AssistantIntent.INCOME_AND_EXPENSE -> Handlers.incomeAndExpense(e)
        AssistantIntent.EXPENSE_TOTAL -> Handlers.expenseTotal(e)
        AssistantIntent.EXPENSE_WHERE -> Handlers.expenseWhere(e)
        AssistantIntent.EXPENSE_UNUSUAL -> Handlers.expenseUnusual(e)
        AssistantIntent.EXPENSE_AVG -> Handlers.expenseAverage(e)
        AssistantIntent.EXPENSE_HIGHEST_MONTH -> Handlers.highestMonth(e)
        AssistantIntent.CATEGORY_SPEND -> Handlers.categorySpend(e)
        AssistantIntent.CATEGORY_TOP -> Handlers.categoryTop(e)
        AssistantIntent.CATEGORY_COMPARE -> Handlers.categoryCompare(e)
        AssistantIntent.CATEGORY_INCREASE -> Handlers.categoryIncrease(e)
        AssistantIntent.CATEGORY_REDUCE -> Handlers.categoryReduce(e)
        AssistantIntent.CAN_SAVE -> Handlers.canSave(e)
        AssistantIntent.MONEY_LEFT -> Assistant.moneyLeft(e.ctx)
        AssistantIntent.SAVINGS_RECORDED -> Handlers.savingsRecorded(e)
        AssistantIntent.SAVINGS_ENOUGH -> Handlers.savingsEnough(e)
        AssistantIntent.KEEP_ASIDE -> Handlers.keepAside(e)
        AssistantIntent.SAVE_FUTURE -> Handlers.saveFuture(e)
        AssistantIntent.MONEY_BALANCE -> Handlers.balance(e)
        AssistantIntent.BUDGET_STATUS -> Handlers.budgetStatus(e)
        AssistantIntent.BUDGET_REMAINING -> Handlers.budgetRemaining(e)
        AssistantIntent.BUDGET_CATEGORY_EXCEEDED -> Handlers.budgetCategories(e)
        AssistantIntent.DAILY_LIMIT -> Handlers.dailyLimit(e)
        AssistantIntent.WHATIF_REDUCE -> Handlers.whatIfReduce(e)
        AssistantIntent.TX_LAST -> Handlers.txLast(e)
        AssistantIntent.TX_BIGGEST -> Handlers.txBiggest(e)
        AssistantIntent.TX_RECENT -> Handlers.txRecent(e)
        AssistantIntent.TX_LIST_PERIOD -> Handlers.txList(e)
        AssistantIntent.TX_COUNT -> Handlers.txCount(e)
        AssistantIntent.SUBS_COST -> Handlers.subsCost(e)
        AssistantIntent.SUBS_LIST -> Handlers.subsList(e)
        AssistantIntent.SUBS_TOP -> Handlers.subsTop(e)
        AssistantIntent.SUBS_NEXT -> Handlers.dueNextMonth(e)
        AssistantIntent.SUBS_ANNUAL -> Handlers.subsAnnual(e)
        AssistantIntent.LOAN_COUNT -> Handlers.loanCount(e)
        AssistantIntent.LOAN_OUTSTANDING -> Assistant.outstanding(e.ctx)
        AssistantIntent.LOAN_EMI_MONTHLY -> Handlers.emiMonthly(e)
        AssistantIntent.LOAN_FINISH -> Assistant.lastEmi(e.ctx)
        AssistantIntent.LOAN_REMAINING -> Handlers.remainingPayments(e)
        AssistantIntent.DEBT_FREE -> Assistant.debtFree(e.ctx)
        AssistantIntent.LOAN_PRIORITY -> Handlers.loanPriority(e)
        AssistantIntent.LOAN_INTEREST -> Assistant.interest(e.ctx)
        AssistantIntent.LOAN_EXTRA -> Handlers.loanExtra(e)
        AssistantIntent.LOAN_LUMP -> Handlers.loanLump(e)
        AssistantIntent.LOAN_CHANGE_EMI -> Handlers.changeEmi(e)
        AssistantIntent.LOAN_FASTER -> Assistant.faster(e.ctx)
        AssistantIntent.AFFORD_NEW -> Handlers.affordNew(e)
        AssistantIntent.LOAN_QUOTE -> Handlers.loanQuote(e)
        AssistantIntent.HYPOTHETICAL -> Assistant.hypothetical(e.raw.lowercase().trim(), Assistant.amountsWithPosition(e.raw.lowercase().trim()), e.ctx)
        AssistantIntent.COMMITTED -> Assistant.committed(e.ctx)
        AssistantIntent.EMI_SHARE -> Assistant.emiShare(e.ctx)
        AssistantIntent.HEALTH_SCORE -> Handlers.healthScore(e)
        AssistantIntent.HEALTH_TOO_MUCH -> Handlers.tooMuch(e)
        AssistantIntent.HEALTH_IMPROVE -> Handlers.improve(e)
        AssistantIntent.HEALTH_PROBLEM -> Handlers.problem(e)
        AssistantIntent.HEALTH_SUMMARY -> Handlers.summary(e)
        AssistantIntent.FORECAST_SPEND -> Handlers.forecastSpend(e)
        AssistantIntent.FORECAST_LEFT -> Handlers.forecastLeft(e)
        AssistantIntent.FORECAST_BUDGET -> Handlers.forecastBudget(e)
        AssistantIntent.COMPARE_MONTHS -> Handlers.compareMonths(e)
        AssistantIntent.WHATIF_INCOME -> Handlers.whatIfIncome(e)
        AssistantIntent.HELP -> Handlers.help()
        AssistantIntent.GREETING -> Handlers.greeting()
        AssistantIntent.UNKNOWN -> Assistant.unknown()
    }
}

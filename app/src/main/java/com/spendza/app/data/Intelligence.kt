package com.spendza.app.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Spendza Intelligence: free, offline and rule based. Everything here is plain arithmetic and
 * statistics over the transactions, budgets, subscriptions and loans stored on this device.
 * There is no AI model, no network call and nothing is sent anywhere.
 */
data class IntelInput(
    val txs: List<TransactionEntity>,
    val cats: List<CategoryEntity>,
    val budgets: List<BudgetEntity>,
    val subs: List<SubscriptionEntity>,
    val loans: List<LoanEntity>,
    val today: LocalDate,
    /** Budget usage (percent) at which a category is flagged as approaching its limit. */
    val warnPct: Int = 80,
    /** Ids of transactions recorded by marking a subscription or EMI paid. */
    val linked: Set<Long> = emptySet(),
) {
    val todayDay: Long get() = today.toEpochDay()
    val month: YearMonth get() = YearMonth.from(today)
    val catName: Map<Long, String> by lazy { cats.associate { it.id to it.name } }
}

/** Whole-rupee text for explanations, e.g. "\u20B91,250". */
fun inr(minor: Long): String {
    val rounded = ((abs(minor) + 50) / 100) * 100
    return (if (minor < 0) "-" else "") + Money.format(rounded, Currencies.INR, decimals = false)
}

private fun mean(v: List<Long>) = v.sum().toDouble() / v.size
private fun std(v: List<Long>): Double {
    val m = mean(v)
    return sqrt(v.sumOf { (it - m) * (it - m) } / v.size)
}
private fun median(v: List<Long>): Double {
    val s = v.sorted()
    val n = s.size
    return if (n % 2 == 1) s[n / 2].toDouble() else (s[n / 2 - 1] + s[n / 2]) / 2.0
}
private fun clamp100(x: Double) = x.coerceIn(0.0, 100.0).roundToInt()
private val DAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")
private fun dayText(epochDay: Long) = LocalDate.ofEpochDay(epochDay).format(DAY_FMT)

private fun IntelInput.expenseTx(from: Long, to: Long) = txs.filter { it.type == TxType.EXPENSE && it.epochDay in from..to }

private fun IntelInput.catSpend(ym: YearMonth, throughDay: Int = 31): Map<Long, Long> {
    val a = ym.atDay(1).toEpochDay()
    val b = ym.atDay(min(throughDay, ym.lengthOfMonth())).toEpochDay()
    return expenseTx(a, b).groupBy { it.categoryId }.mapValues { e -> e.value.sumOf { it.amountMinor } }
}

private fun IntelInput.monthTotals(ym: YearMonth): Totals {
    val (a, b) = Stats.monthBounds(ym)
    return Stats.totals(txs, a, b)
}

// ---------- 1. daily spending limit ----------

data class DailyLimit(
    val hasBudget: Boolean, val budgetMinor: Long, val spentMinor: Long, val remainingMinor: Long,
    val daysLeft: Int, val perDayMinor: Long, val overBudget: Boolean, val explanation: String,
)

// ---------- 2. prediction ----------

data class Prediction(
    val enoughData: Boolean, val spentMinor: Long, val daysElapsed: Int, val daysInMonth: Int, val avgPerDayMinor: Long,
    val projectedMinor: Long, val budgetMinor: Long?, val diffMinor: Long?, val willOverspend: Boolean?, val explanation: String,
)

// ---------- 3. overspending ----------

enum class BudgetLevel { OK, NEAR, EXCEEDED }

data class CategoryAlert(
    val categoryId: Long, val name: String, val spentMinor: Long, val limitMinor: Long, val pct: Int,
    val level: BudgetLevel, val onPaceToExceed: Boolean, val message: String,
)

// ---------- 4. recurring detection ----------

data class RecurringCandidate(
    val key: String, val label: String, val amountMinor: Long, val freq: BillFreq, val occurrences: Int,
    val lastEpochDay: Long, val nextExpectedEpochDay: Long, val categoryId: Long, val evidence: String,
)

// ---------- 5. unusual spending ----------

enum class UnusualKind { LARGE_PURCHASE, CATEGORY_SPIKE }

data class UnusualFlag(val kind: UnusualKind, val title: String, val detail: String, val categoryId: Long, val amountMinor: Long)

data class UnusualResult(val enoughHistory: Boolean, val flags: List<UnusualFlag>, val note: String?)

// ---------- 6. savings ----------

data class SavingTip(val title: String, val detail: String, val evidence: String, val monthlySavingMinor: Long)

// ---------- 7. health score ----------

data class ScoreComponent(val name: String, val score: Int?, val weight: Int, val explanation: String)

data class HealthScore(val enoughData: Boolean, val score: Int?, val band: String, val components: List<ScoreComponent>, val summary: String)

// ---------- 8. category intelligence ----------

data class CategoryInsight(
    val categoryId: Long, val name: String, val thisMonthMinor: Long, val lastMonthMinor: Long,
    val lastSamePeriodMinor: Long, val changePct: Int?, val sharePct: Int, val trend: List<Long>,
)

// ---------- 9. reports ----------

data class BudgetLine(val name: String, val spentMinor: Long, val limitMinor: Long)

data class Report(
    val title: String, val fromEpochDay: Long, val toEpochDay: Long, val incomeMinor: Long, val expenseMinor: Long,
    val categories: List<Pair<String, Long>>, val dailyExpense: List<Long>, val budgetLines: List<BudgetLine>,
    val previousExpenseMinor: Long, val txCount: Int, val observations: List<String>,
) {
    val netMinor: Long get() = incomeMinor - expenseMinor
}

object Intelligence {
    private fun overallBudget(i: IntelInput): Long? =
        i.budgets.firstOrNull { it.categoryId == OVERALL_BUDGET_ID }?.amountMinor
            ?: i.budgets.filter { it.categoryId != OVERALL_BUDGET_ID }.sumOf { it.amountMinor }.takeIf { it > 0 }

    /** Expected monthly income: the larger of this month's income and the average of the last three months. */
    fun monthlyIncome(i: IntelInput): Long? {
        val prev = (1..3).map { i.monthTotals(i.month.minusMonths(it.toLong())).income }.filter { it > 0 }
        val avgPrev = if (prev.isEmpty()) 0L else prev.sum() / prev.size
        val cur = i.monthTotals(i.month).income
        return max(cur, avgPrev).takeIf { it > 0 }
    }

    // ---------- 1 ----------
    fun dailyLimit(i: IntelInput): DailyLimit {
        val (a, b) = Stats.monthBounds(i.month)
        val spent = Stats.totals(i.txs, a, b).expense
        val daysLeft = (b - i.todayDay + 1).toInt()
        val budget = overallBudget(i)
            ?: return DailyLimit(false, 0, spent, 0, daysLeft, 0, false, "Set a monthly budget in the Budgets tab to see a daily spending limit.")
        val remaining = budget - spent
        val per = if (remaining > 0) remaining / daysLeft else 0
        val text = if (remaining >= 0) {
            "${inr(remaining)} is left of your ${inr(budget)} budget. Spread over the $daysLeft days left this month (including today) that is ${inr(per)} a day."
        } else {
            "You are ${inr(-remaining)} over your ${inr(budget)} monthly budget, so there is no daily allowance left this month."
        }
        return DailyLimit(true, budget, spent, remaining, daysLeft, per, remaining < 0, text)
    }

    // ---------- 2 ----------
    /** This month's expected spending. Recorded obligations and unpaid dues are added as they are; only other spending is paced. */
    data class Projection(val total: Long, val spent: Long, val unpaid: Long, val later: Long, val everyday: Long, val paced: Boolean)

    /** The one month-end calculation, shared by the Intelligence screen, Home and the chat. */
    fun projection(i: IntelInput): Projection {
        val (a, b) = Stats.monthBounds(i.month)
        val soFar = i.expenseTx(a, i.todayDay)
        val variable = soFar.filter { !Facts.isObligation(it, i.linked) }
        val spent = soFar.sumOf { it.amountMinor }
        val later = i.expenseTx(i.todayDay + 1, b).sumOf { it.amountMinor }
        val unpaid = ObligationMath.unpaidInMonth(i.subs, i.loans, i.month).total
        val elapsed = i.today.dayOfMonth
        val paced = elapsed >= 3 && variable.size >= 3
        val everyday = variable.sumOf { it.amountMinor }
        val rest = if (paced) everyday * (i.month.lengthOfMonth() - elapsed) / elapsed else 0L
        return Projection(spent + rest + later + unpaid, spent, unpaid, later, everyday, paced)
    }

    fun prediction(i: IntelInput): Prediction {
        val x = projection(i)
        val spent = x.spent
        val elapsed = i.today.dayOfMonth
        val dim = i.month.lengthOfMonth()
        val budget = overallBudget(i)
        if (!x.paced) {
            return Prediction(false, spent, elapsed, dim, 0, 0, budget, null, null, "A prediction needs at least 3 days and 3 everyday expenses this month. Keep recording and it will appear.")
        }
        val avg = x.everyday / elapsed
        val projected = x.total
        val diff = budget?.let { projected - it }
        val known = x.unpaid + x.later
        val base = if (known == 0L && x.everyday == spent) {
            "You have spent ${inr(spent)} in $elapsed days, about ${inr(avg)} a day. At that pace, ${inr(avg)} x $dim days comes to ${inr(projected)} by month end."
        } else {
            "You have spent ${inr(spent)} in $elapsed days. Everyday spending is about ${inr(avg)} a day. Keeping that pace and adding ${inr(known)} still due or already dated comes to ${inr(projected)} by month end. EMIs and subscriptions are not paced."
        }
        val text = when {
            diff == null -> "$base Set a monthly budget to compare."
            diff > 0 -> "$base That is ${inr(diff)} above your ${inr(budget)} budget, so you are likely to overspend."
            else -> "$base That is ${inr(-diff)} below your ${inr(budget)} budget, so you are likely to stay within it."
        }
        return Prediction(true, spent, elapsed, dim, avg, projected, budget, diff, diff?.let { it > 0 }, text)
    }

    // ---------- 3 ----------
    fun categoryAlerts(i: IntelInput): List<CategoryAlert> {
        val spent = i.catSpend(i.month)
        val elapsed = i.today.dayOfMonth
        val dim = i.month.lengthOfMonth()
        val daysLeft = dim - elapsed + 1
        return i.budgets.filter { it.categoryId != OVERALL_BUDGET_ID && it.amountMinor > 0 }.map { bud ->
            val name = i.catName[bud.categoryId] ?: "Category"
            val s = spent[bud.categoryId] ?: 0L
            val pct = (s * 100 / bud.amountMinor).toInt()
            val level = when { pct >= 100 -> BudgetLevel.EXCEEDED; pct >= i.warnPct -> BudgetLevel.NEAR; else -> BudgetLevel.OK }
            val pace = if (elapsed >= 5) s * dim / elapsed else 0L
            val onPace = level == BudgetLevel.OK && pace > bud.amountMinor
            val msg = when {
                level == BudgetLevel.EXCEEDED -> "$name is ${inr(s - bud.amountMinor)} over its ${inr(bud.amountMinor)} budget."
                level == BudgetLevel.NEAR -> "$name has used $pct% of its ${inr(bud.amountMinor)} budget. ${inr(bud.amountMinor - s)} is left for $daysLeft days."
                onPace -> "$name is on pace to reach ${inr(pace)} this month, above its ${inr(bud.amountMinor)} budget."
                else -> "$name is at $pct% of its ${inr(bud.amountMinor)} budget."
            }
            CategoryAlert(bud.categoryId, name, s, bud.amountMinor, pct, level, onPace, msg)
        }.sortedByDescending { it.pct }
    }

    // ---------- 4 ----------
    private fun normalise(note: String) = note.lowercase().replace(Regex("[^a-z ]"), " ").replace(Regex("\\s+"), " ").trim()

    fun recurringCandidates(i: IntelInput, dismissed: Set<String> = emptySet()): List<RecurringCandidate> {
        val known = i.subs.map { normalise(it.name) }.filter { it.isNotEmpty() }
        val pool = i.txs.filter {
            it.type == TxType.EXPENSE && it.recurringId == null && !it.isSample && it.note.isNotBlank() &&
                !it.note.endsWith(" subscription") && !it.note.endsWith(" EMI")
        }
        val out = ArrayList<RecurringCandidate>()
        for ((label, group) in pool.groupBy { normalise(it.note) }) {
            if (label.length < 2 || known.any { it == label || it.contains(label) || label.contains(it) }) continue
            val sorted = group.sortedBy { it.epochDay }
            val amounts = sorted.map { it.amountMinor }
            val med = median(amounts)
            if (amounts.max() - amounts.min() > med * 0.10) continue
            val gaps = sorted.zipWithNext { x, y -> y.epochDay - x.epochDay }
            if (gaps.isEmpty()) continue
            val medGap = median(gaps)
            val freq = when {
                sorted.size >= 3 && medGap in 26.0..35.0 && gaps.count { it in 25..37 } * 4 >= gaps.size * 3 -> BillFreq.MONTHLY
                sorted.size >= 2 && medGap in 355.0..375.0 -> BillFreq.YEARLY
                else -> continue
            }
            val key = "$label|${freq.name}"
            if (key in dismissed) continue
            val last = sorted.last()
            val next = BillSchedule.firstOnOrAfter(last.epochDay, freq, i.todayDay)
            val every = if (freq == BillFreq.MONTHLY) "about every month" else "about once a year"
            out.add(
                RecurringCandidate(
                    key, group.maxByOrNull { it.epochDay }!!.note.trim(), med.toLong(), freq, sorted.size, last.epochDay, next, last.categoryId,
                    "${sorted.size} payments of about ${inr(med.toLong())}, $every. The last was on ${dayText(last.epochDay)}.",
                ),
            )
        }
        return out.sortedByDescending { it.amountMinor }
    }

    // ---------- 5 ----------
    fun unusualSpending(i: IntelInput): UnusualResult {
        val all = i.txs.filter { it.type == TxType.EXPENSE }
        val earliest = all.minOfOrNull { it.epochDay }
        if (all.size < 15 || earliest == null || i.todayDay - earliest < 30) {
            return UnusualResult(false, emptyList(), "Unusual spending alerts need about a month of history and at least 15 expenses, so nothing is flagged yet.")
        }
        val flags = ArrayList<UnusualFlag>()
        val recentFrom = i.todayDay - 13
        for (t in all.filter { it.epochDay in recentFrom..i.todayDay }) {
            val hist = all.filter { it.categoryId == t.categoryId && it.epochDay < recentFrom && it.epochDay >= i.todayDay - 120 }.map { it.amountMinor }
            if (hist.size < 5) continue
            val m = mean(hist)
            val sd = std(hist)
            val med = median(hist)
            if (t.amountMinor > m + 3 * sd && t.amountMinor >= 2.5 * med && t.amountMinor >= 50_000) {
                val name = i.catName[t.categoryId] ?: "this category"
                val times = ((t.amountMinor / med) * 10).roundToInt() / 10.0
                flags.add(
                    UnusualFlag(
                        UnusualKind.LARGE_PURCHASE, "Large $name expense",
                        "${inr(t.amountMinor)} on ${dayText(t.epochDay)} is about $times times your typical ${inr(med.toLong())} for $name (based on ${hist.size} earlier expenses).",
                        t.categoryId, t.amountMinor,
                    ),
                )
            }
        }
        val elapsed = i.today.dayOfMonth
        val cur = i.catSpend(i.month)
        val prevMonths = (1..3).map { i.month.minusMonths(it.toLong()) }
        if (elapsed >= 10) for ((cid, s) in cur) {
            val prev = prevMonths.map { i.catSpend(it, elapsed)[cid] ?: 0L }
            val withData = prev.filter { it > 0 }
            if (withData.size < 2) continue
            val avg = withData.sum() / withData.size
            if (s >= avg * 3 / 2 && s - avg >= 50_000) {
                val name = i.catName[cid] ?: "Category"
                val pct = ((s - avg) * 100 / avg).toInt()
                flags.add(
                    UnusualFlag(
                        UnusualKind.CATEGORY_SPIKE, "$name spending is up",
                        "$name is ${inr(s)} so far, compared with an average of ${inr(avg)} for the same days in the previous ${withData.size} months (+$pct%).",
                        cid, s,
                    ),
                )
            }
        }
        return UnusualResult(true, flags.sortedByDescending { it.amountMinor }, if (flags.isEmpty()) "Nothing unusual compared with your usual spending." else null)
    }

    // ---------- 6 ----------
    fun savingsOpportunities(i: IntelInput): List<SavingTip> {
        val tips = ArrayList<SavingTip>()
        val last = i.month.minusMonths(1)
        val lastSpend = i.catSpend(last)
        val before = (2..4).map { i.catSpend(i.month.minusMonths(it.toLong())) }
        for ((cid, s) in lastSpend) {
            val prior = before.map { it[cid] ?: 0L }.filter { it > 0 }
            if (prior.size < 2) continue
            val avg = prior.sum() / prior.size
            val excess = s - avg
            if (excess >= 50_000 && s * 100 >= avg * 125) {
                val name = i.catName[cid] ?: "Category"
                tips.add(
                    SavingTip(
                        "Bring $name back to normal",
                        "$name was ${inr(s)} last month, ${inr(excess)} above your usual ${inr(avg)}. Returning to your average would save about ${inr(excess)} a month.",
                        "Last month ${inr(s)} versus ${inr(avg)} average over the ${prior.size} months before it.", excess,
                    ),
                )
            }
        }
        val from = i.todayDay - 29
        val small = i.expenseTx(from, i.todayDay).filter { it.amountMinor <= 30_000 }.groupBy { it.categoryId }
        for ((cid, list) in small) {
            val total = list.sumOf { it.amountMinor }
            if (list.size >= 8 && total >= 150_000) {
                val name = i.catName[cid] ?: "Category"
                tips.add(
                    SavingTip(
                        "Small $name purchases add up",
                        "${list.size} purchases of ${inr(30_000)} or less in $name came to ${inr(total)} in the last 30 days. Skipping one in three would save about ${inr(total / 3)} a month.",
                        "${list.size} purchases, ${inr(total)} in total, last 30 days.", total / 3,
                    ),
                )
            }
        }
        val activeSubs = i.subs.filter { it.status == SubStatus.ACTIVE }
        if (activeSubs.size >= 2) {
            val top = activeSubs.maxByOrNull { BillSchedule.monthlyEquivalent(it.amountMinor, it.freq) }!!
            val monthly = BillSchedule.monthlyEquivalent(top.amountMinor, top.freq)
            tips.add(
                SavingTip(
                    "Review your subscriptions",
                    "Your ${activeSubs.size} active subscriptions cost ${inr(ObligationMath.subscriptionMonthly(i.subs))} a month (${inr(ObligationMath.subscriptionYearly(i.subs))} a year). Your largest, ${top.name}, is ${inr(monthly)} a month. Only cancel what you no longer use.",
                    "${activeSubs.size} active subscriptions.", monthly,
                ),
            )
        }
        for (l in i.loans.filter { it.status == LoanStatus.ACTIVE && it.freq == BillFreq.MONTHLY && it.annualPct != null && it.interestType != InterestType.NONE }) {
            val base = LoanMath.simulate(l.outstandingMinor, l.originalMinor, l.interestType, l.annualPct, l.freq, l.emiMinor)
            val faster = LoanMath.simulate(l.outstandingMinor, l.originalMinor, l.interestType, l.annualPct, l.freq, l.emiMinor, extraPerPeriodMinor = 100_000)
            if (base.finished && faster.finished && base.totalInterestMinor - faster.totalInterestMinor >= 100_000) {
                val saved = base.totalInterestMinor - faster.totalInterestMinor
                tips.add(
                    SavingTip(
                        "Pay ${l.name} off sooner",
                        "Adding ${inr(100_000)} to each ${l.name} EMI would save about ${inr(saved)} of interest and finish ${base.periods - faster.periods} months earlier.",
                        "${inr(l.outstandingMinor)} outstanding at ${l.annualPct}% a year.", saved / max(1, faster.periods),
                    ),
                )
            }
        }
        return tips.sortedByDescending { it.monthlySavingMinor }
    }

    // ---------- 7 ----------
    fun healthScore(i: IntelInput): HealthScore {
        val expenses = i.txs.filter { it.type == TxType.EXPENSE }
        val earliest = i.txs.minOfOrNull { it.epochDay }
        if (expenses.size < 10 || earliest == null || i.todayDay - earliest < 14) {
            return HealthScore(false, null, "Not enough data", emptyList(), "A health score needs at least 10 expenses spread over two weeks. Keep recording and it will appear here.")
        }
        val comps = ArrayList<ScoreComponent>()
        val elapsed = i.today.dayOfMonth
        val dim = i.month.lengthOfMonth()
        val cur = i.monthTotals(i.month)

        // budget management
        val budget = overallBudget(i)
        comps.add(
            if (budget == null || elapsed < 3) ScoreComponent("Budget management", null, 25, "Set an overall monthly budget to include this.")
            else {
                val ratio = (cur.expense * dim / elapsed).toDouble() / budget
                val s = clamp100(100 - (ratio - 0.9) / 0.4 * 100)
                ScoreComponent("Budget management", s, 25, "Projected spending is ${(ratio * 100).roundToInt()}% of your ${inr(budget)} budget. 90% or less scores full marks.")
            },
        )
        // savings rate
        val period = if (elapsed >= 10) cur else i.monthTotals(i.month.minusMonths(1))
        comps.add(
            if (period.income <= 0) ScoreComponent("Savings rate", null, 25, "Record your income to include this.")
            else {
                val rate = (period.income - period.expense).toDouble() / period.income
                ScoreComponent("Savings rate", clamp100(rate / 0.2 * 100), 25, "You kept ${(rate * 100).roundToInt()}% of income. Saving 20% or more scores full marks.")
            },
        )
        // consistency
        val monday = i.today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay()
        val weekly = (1..8).map { w -> i.expenseTx(monday - 7L * w, monday - 7L * w + 6).sumOf { it.amountMinor } }.filter { it > 0 }
        comps.add(
            if (weekly.size < 4) ScoreComponent("Spending consistency", null, 15, "Needs about four weeks of spending to include this.")
            else {
                val cv = std(weekly) / mean(weekly)
                ScoreComponent("Spending consistency", clamp100(100 - (cv - 0.3) / 0.7 * 100), 15, "Your weekly spending varies by about ${(cv * 100).roundToInt()}%. Steady weeks score higher.")
            },
        )
        // category discipline
        val alerts = categoryAlerts(i)
        comps.add(
            if (alerts.isEmpty()) ScoreComponent("Category budgets", null, 20, "Set category budgets to include this.")
            else {
                val ok = alerts.count { it.level != BudgetLevel.EXCEEDED }
                ScoreComponent("Category budgets", clamp100(ok * 100.0 / alerts.size), 20, "$ok of ${alerts.size} category budgets are within their limit this month.")
            },
        )
        // recurring burden
        val income = monthlyIncome(i)
        val committed = ObligationMath.subscriptionMonthly(i.subs) + ObligationMath.loanMonthly(i.loans)
        comps.add(
            if (income == null) ScoreComponent("Recurring burden", null, 15, "Record your income to include this.")
            else {
                val share = committed.toDouble() / income
                ScoreComponent("Recurring burden", clamp100(100 - (share - 0.2) / 0.4 * 100), 15, "Subscriptions and EMIs take ${(share * 100).roundToInt()}% of your monthly income (${inr(committed)}). 20% or less scores full marks.")
            },
        )
        val used = comps.filter { it.score != null }
        if (used.size < 2) {
            return HealthScore(false, null, "Not enough data", comps, "Add your income and a monthly budget so at least two factors can be scored.")
        }
        val score = (used.sumOf { it.score!! * it.weight }.toDouble() / used.sumOf { it.weight }).roundToInt()
        val band = when { score >= 80 -> "Strong"; score >= 60 -> "Good"; score >= 40 -> "Fair"; else -> "Needs attention" }
        return HealthScore(true, score, band, comps, "Based on ${used.size} of 5 factors. This is a Spendza budgeting score, not a credit score.")
    }

    // ---------- 8 ----------
    fun categoryInsights(i: IntelInput): List<CategoryInsight> {
        val elapsed = i.today.dayOfMonth
        val cur = i.catSpend(i.month)
        val last = i.catSpend(i.month.minusMonths(1))
        val lastSame = i.catSpend(i.month.minusMonths(1), elapsed)
        val trendMonths = (3 downTo 0).map { i.catSpend(i.month.minusMonths(it.toLong())) }
        val total = cur.values.sum().coerceAtLeast(1)
        return (cur.keys + last.keys).distinct().map { cid ->
            val c = cur[cid] ?: 0L
            val ls = lastSame[cid] ?: 0L
            CategoryInsight(
                cid, i.catName[cid] ?: "Category", c, last[cid] ?: 0L, ls,
                if (ls > 0) ((c - ls) * 100 / ls).toInt() else null,
                (c * 100 / total).toInt(), trendMonths.map { it[cid] ?: 0L },
            )
        }.sortedWith(compareByDescending<CategoryInsight> { it.thisMonthMinor }.thenByDescending { it.lastMonthMinor })
    }

    // ---------- 9 ----------
    private fun buildReport(i: IntelInput, title: String, from: Long, to: Long, prevFrom: Long, prevTo: Long, withBudgets: Boolean, periodWord: String): Report {
        val last = min(to, i.todayDay)
        val inRange = i.txs.filter { it.epochDay in from..last }
        val expenses = inRange.filter { it.type == TxType.EXPENSE }
        val income = inRange.filter { it.type == TxType.INCOME }.sumOf { it.amountMinor }
        val expense = expenses.sumOf { it.amountMinor }
        val prevExpense = Stats.totals(i.txs, prevFrom, min(prevTo, i.todayDay)).expense.let { _ ->
            val span = (last - from).toInt()
            Stats.totals(i.txs, prevFrom, prevFrom + span).expense
        }
        val byCat = expenses.groupBy { it.categoryId }.map { (id, l) -> (i.catName[id] ?: "Category") to l.sumOf { it.amountMinor } }.sortedByDescending { it.second }
        val daily = Stats.daily(i.txs, from, to, TxType.EXPENSE).toList()
        val lines = if (!withBudgets) emptyList() else {
            val spent = i.catSpend(YearMonth.from(LocalDate.ofEpochDay(from)))
            i.budgets.filter { it.categoryId != OVERALL_BUDGET_ID }.map { BudgetLine(i.catName[it.categoryId] ?: "Category", spent[it.categoryId] ?: 0L, it.amountMinor) }
        }
        val obs = ArrayList<String>()
        if (inRange.isEmpty()) {
            obs.add("No transactions are recorded in this period yet.")
        } else {
            if (expense > 0) obs.add("You spent ${inr(expense)} across ${expenses.size} expense${if (expenses.size == 1) "" else "s"}.")
            byCat.firstOrNull()?.let { obs.add("${it.first} was your biggest category at ${inr(it.second)} (${it.second * 100 / max(1, expense)}% of spending).") }
            if (prevExpense > 0 && expense > 0) {
                val pct = ((expense - prevExpense) * 100 / prevExpense).toInt()
                obs.add("Spending is ${if (pct >= 0) "up" else "down"} ${abs(pct)}% compared with the same days of the $periodWord before (${inr(prevExpense)}).")
            }
            val peak = daily.withIndex().maxByOrNull { it.value }
            if (peak != null && peak.value > 0) obs.add("Your highest spending day was ${dayText(from + peak.index)} at ${inr(peak.value)}.")
            if (income > 0) {
                val net = income - expense
                obs.add(if (net >= 0) "You kept ${inr(net)}, which is ${net * 100 / income}% of the income you recorded." else "Expenses were ${inr(-net)} more than the income you recorded.")
            }
            if (lines.isNotEmpty()) {
                val over = lines.count { it.spentMinor > it.limitMinor }
                obs.add(if (over == 0) "All ${lines.size} category budgets are within their limits." else "$over of ${lines.size} category budgets are over their limits.")
            }
        }
        return Report(title, from, to, income, expense, byCat, daily, lines, prevExpense, inRange.size, obs)
    }

    fun weeklyReport(i: IntelInput): Report {
        val monday = i.today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay()
        return buildReport(i, "This week", monday, monday + 6, monday - 7, monday - 1, false, "week")
    }

    fun monthlyReport(i: IntelInput): Report {
        val (a, b) = Stats.monthBounds(i.month)
        val (pa, pb) = Stats.monthBounds(i.month.minusMonths(1))
        return buildReport(i, "This month", a, b, pa, pb, true, "month")
    }
}

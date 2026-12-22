package com.spendza.app.data

import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private typealias E = AssistantEngine.Env

private const val RECORDED = "Based only on the transactions you recorded in Spendza."

private fun r(title: String, lines: List<String>, assumptions: List<String> = emptyList(), chips: List<String> = emptyList()) = AssistantReply(title, lines, assumptions, chips)
private fun sampleNote(e: E) = if (e.hasSample) listOf("Sample data you have not removed yet is included.") else emptyList()
private fun pct(a: Long, b: Long): Int = if (b <= 0) 0 else Math.round(a * 100.0 / b).toInt()

private fun txLine(e: E, t: TransactionEntity): String =
    "${dt(t.epochDay)}: ${if (t.type == TxType.INCOME) "+" else ""}${inr(t.amountMinor)} \u00B7 ${e.name(t.categoryId)}" + if (t.note.isNotBlank()) " \u00B7 ${t.note}" else ""

private fun newestFirst(l: List<TransactionEntity>) =
    l.sortedWith(compareByDescending<TransactionEntity> { it.epochDay }.thenByDescending { it.createdAt }.thenByDescending { it.id })

/** The comparison window for the period being asked about, or against an explicit second period when the user named one. */
private fun win(e: E, p: Period): Win? {
    val a = e.against ?: return windows(p, e.today)
    val inProgress = e.today.toEpochDay() in p.from..p.to
    val curTo = if (inProgress) e.today.toEpochDay() else p.to
    val pTo = if (inProgress) min(a.to, a.from + (curTo - p.from)) else a.to
    return Win(p.from, curTo, a.from, pTo, a.label, inProgress)
}

private fun compareLines(label: String, cur: Long, prev: Long, p: Period, w: Win): List<String> {
    val so = if (w.likeForLike) " so far" else ""
    val same = if (w.likeForLike) " (same days)" else ""
    return listOf("$label ${at(p)}$so: ${inr(cur)}", "$label ${w.prevLabel}$same: ${inr(prev)}", "Difference: ${change(cur, prev)}.")
}

private fun likeNote(w: Win) = if (w.likeForLike) listOf("The period is not over yet, so it is compared with the same number of days of the earlier one.") else emptyList()

private fun noEarlier(what: String) = r("Nothing to compare with", listOf("All-time $what has no earlier period to compare with. Ask about a month, week or year instead."), emptyList(), listOf("Compare this month with last month"))

private fun needCategory(e: E, ask: String): AssistantReply {
    val names = e.i.cats.filter { it.kind == TxType.EXPENSE && !it.name.equals("Other", true) }.take(8).joinToString(", ") { it.name }
    return r("Which category?", listOf("Which category do you mean? $ask", "Your categories include: $names."), emptyList(), listOf("How much did I spend on food?", "What is my biggest expense category?"))
}

internal object Handlers {
    // ------------------------------------------------------------ income and expenses

    fun incomeTotal(e: E): AssistantReply {
        val p = e.per
        val list = Facts.incomes(e.i, p.from, p.to)
        val total = Facts.sum(list)
        val lines = ArrayList<String>()
        if (total == 0L) {
            lines.add("No income is recorded ${at(p)}.")
            Intelligence.monthlyIncome(e.i)?.let { lines.add("Your usual monthly income from earlier months is about ${inr(it)} (an estimate, not a recorded amount).") }
        } else {
            lines.add("You recorded ${inr(total)} of income ${at(p)}.")
            val by = Facts.byCategory(list).entries.sortedByDescending { it.value }
            if (by.size > 1) lines.add("Sources: " + by.take(4).joinToString(", ") { "${e.name(it.key)} ${inr(it.value)}" })
            lines.add("${list.size} income entr${if (list.size == 1) "y" else "ies"}.")
        }
        return r("Your income", lines, listOf("Income is whatever you recorded as income; it is not assumed to repeat every month.") + sampleNote(e),
            listOf("Compare my income with last month", "How much did I spend this month?"))
    }

    fun incomeCompare(e: E): AssistantReply {
        val p = e.per
        val w = win(e, p) ?: return noEarlier("income")
        val cur = Facts.sum(Facts.incomes(e.i, w.from, w.to))
        val prev = Facts.sum(Facts.incomes(e.i, w.pFrom, w.pTo))
        if (cur == 0L && prev == 0L) return r("Income comparison", listOf("No income is recorded ${at(p)} or ${w.prevLabel}, so there is nothing to compare."), listOf(RECORDED))
        return r("Income comparison", compareLines("Income", cur, prev, p, w), likeNote(w) + listOf(RECORDED) + sampleNote(e), listOf("Compare this month with last month", "How much did I earn this month?"))
    }

    fun incomeAndExpense(e: E): AssistantReply {
        val p = e.per
        val inc = Facts.sum(Facts.incomes(e.i, p.from, p.to))
        val exp = Facts.sum(Facts.expenses(e.i, p.from, p.to))
        return r("Income and spending ${at(p)}", listOf(
            "Income: ${inr(inc)}", "Spending: ${inr(exp)}",
            if (inc >= exp) "Recorded income minus recorded spending: ${inr(inc - exp)}." else "You spent ${inr(exp - inc)} more than the income recorded ${at(p)}.",
        ), listOf(RECORDED) + sampleNote(e), listOf("Where does my money go?", "Compare this month with last month"))
    }

    fun expenseTotal(e: E): AssistantReply {
        val p = e.per
        val list = Facts.expenses(e.i, p.from, p.to)
        val total = Facts.sum(list)
        if (total == 0L) return r("Your spending", listOf("No spending is recorded ${at(p)}."), listOf(RECORDED), listOf("How much did I spend last month?", "How much did I earn this month?"))
        val lines = ArrayList<String>()
        lines.add("You spent ${inr(total)} ${at(p)}.")
        lines.add("${list.size} transaction${if (list.size == 1) "" else "s"}.")
        val elapsed = (min(p.to, e.today.toEpochDay()) - p.from + 1).toInt()
        if (elapsed >= 2 && p.kind != PeriodKind.DAY && p.kind != PeriodKind.ALL) lines.add("About ${inr(total / elapsed)} a day over $elapsed days.")
        val obl = Facts.sum(list.filter { Facts.isObligation(it, e.linked) })
        if (obl > 0) lines.add("Of this, ${inr(obl)} is EMI and subscription payments you recorded.")
        Facts.byCategory(list).maxByOrNull { it.value }?.let { lines.add("Biggest category: ${e.name(it.key)} ${inr(it.value)} (${pct(it.value, total)}%).") }
        if (p.label == "this month") Facts.overallBudget(e.i)?.let { b -> lines.add("Budget: ${inr(total)} of ${inr(b)} used (${pct(total, b)}%).") }
        return r("Your spending", lines, listOf(RECORDED) + sampleNote(e), listOf("Where does my money go?", "Compare this month with last month"))
    }

    fun expenseWhere(e: E): AssistantReply {
        val p = e.per
        val list = Facts.expenses(e.i, p.from, p.to)
        val total = Facts.sum(list)
        if (total == 0L) return r("Where your money goes", listOf("No spending is recorded ${at(p)}."), listOf(RECORDED))
        val by = Facts.byCategory(list).entries.sortedByDescending { it.value }
        val lines = ArrayList<String>()
        lines.add("Of ${inr(total)} spent ${at(p)}, the most went to ${e.name(by[0].key)} (${pct(by[0].value, total)}%).")
        by.take(6).forEach { lines.add("${e.name(it.key)}: ${inr(it.value)} (${pct(it.value, total)}%)") }
        if (by.size > 6) lines.add("${by.size - 6} smaller categories: ${inr(by.drop(6).sumOf { it.value })}")
        return r("Where your money goes", lines, listOf(RECORDED) + sampleNote(e), listOf("Which category can I reduce?", "Compare this month with last month"))
    }

    fun expenseUnusual(e: E): AssistantReply {
        val i = e.i
        val tracked = Facts.trackedMonths(i, e.linked).filter { it.status != MonthStatus.NO_RECORDS }
        if (tracked.size < 2) return r("Spending compared with usual", listOf("I need at least two full months of records to say what is usual for you. You have ${tracked.size}."), listOf(RECORDED), listOf("How much did I spend this month?"))
        val avg = tracked.sumOf { it.spendMinor } / tracked.size
        val (a, b) = Stats.monthBounds(i.month)
        val so = Facts.sum(Facts.expenses(i, a, min(b, e.today.toEpochDay())))
        val elapsed = e.today.dayOfMonth
        val lines = ArrayList<String>()
        if (elapsed < 5) {
            lines.add("It is too early in the month to tell: only $elapsed day${if (elapsed == 1) "" else "s"} are recorded so far (${inr(so)}).")
        } else {
            val proj = so * i.month.lengthOfMonth() / elapsed
            val diff = if (avg > 0) Math.round((proj - avg) * 100.0 / avg).toInt() else 0
            lines.add(when {
                avg <= 0L -> "Your earlier months show no spending, so there is no usual level to compare with."
                diff > 15 -> "Yes: this month is on pace for about ${inr(proj)}, around $diff% above your usual ${inr(avg)}."
                diff < -15 -> "No: this month is on pace for about ${inr(proj)}, around ${-diff}% below your usual ${inr(avg)}."
                else -> "About usual: on pace for ${inr(proj)} against your usual ${inr(avg)}."
            })
            lines.add("So far this month: ${inr(so)} in $elapsed days.")
        }
        val flags = Intelligence.unusualSpending(i).flags.take(2)
        flags.forEach { lines.add("${it.title}: ${it.detail}") }
        val zero = tracked.count { it.status == MonthStatus.ZERO_SPEND }
        return r("Spending compared with usual", lines, listOf(
            "Usual = average of ${tracked.size} full months" + (if (zero > 0) " (including $zero with no spending recorded)" else "") + ".",
            "The pace is an estimate: it assumes the rest of the month looks like the days so far.",
        ) + sampleNote(e), listOf("Which category increased the most?", "How much will I spend this month?"))
    }

    fun expenseAverage(e: E): AssistantReply {
        val months = Facts.trackedMonths(e.i, e.linked)
        val used = months.filter { it.status != MonthStatus.NO_RECORDS }
        val (a, b) = Stats.monthBounds(e.i.month)
        val so = Facts.sum(Facts.expenses(e.i, a, min(b, e.today.toEpochDay())))
        if (used.isEmpty()) {
            val lines = if (so > 0) listOf("No full month is recorded yet. So far this month you spent ${inr(so)} in ${e.today.dayOfMonth} days (about ${inr(so / e.today.dayOfMonth)} a day).")
            else listOf("No spending is recorded yet, so there is no average to calculate.")
            return r("Average spending", lines, listOf(RECORDED), listOf("How much did I spend this month?"))
        }
        val total = used.sumOf { it.spendMinor }
        val avg = total / used.size
        val zero = used.count { it.status == MonthStatus.ZERO_SPEND }
        val skipped = months.size - used.size
        val lines = ArrayList<String>()
        if (e.has("daily")) {
            val days = used.sumOf { it.ym.lengthOfMonth() }
            lines.add("You spend about ${inr(total / days)} a day on average (${inr(avg)} a month).")
        } else lines.add("Your average monthly spending is ${inr(avg)} over ${used.size} month${if (used.size == 1) "" else "s"}.")
        used.maxByOrNull { it.spendMinor }?.let { lines.add("Highest month: ${Periods.monthName(it.ym, e.i.month)} ${inr(it.spendMinor)}.") }
        used.minByOrNull { it.spendMinor }?.let { if (used.size > 1) lines.add("Lowest month: ${Periods.monthName(it.ym, e.i.month)} ${inr(it.spendMinor)}.") }
        if (so > 0) lines.add("This month so far: ${inr(so)} (not in the average because the month is not over).")
        val assumptions = mutableListOf("Includes everything you recorded as spending, including EMI and subscription payments.")
        if (zero > 0) assumptions.add("$zero of the months had other records but no spending, so they count as zero.")
        if (skipped > 0) assumptions.add("$skipped month${if (skipped == 1) "" else "s"} with no records at all ${if (skipped == 1) "was" else "were"} left out, because I cannot tell whether nothing was spent or nothing was recorded.")
        return r("Average spending", lines, assumptions + sampleNote(e), listOf("Am I spending more than usual?", "What was my highest spending month?"))
    }

    fun highestMonth(e: E): AssistantReply {
        val by = e.i.txs.filter { it.type == TxType.EXPENSE }.groupBy { YearMonth.from(java.time.LocalDate.ofEpochDay(it.epochDay)) }
            .mapValues { x -> x.value.sumOf { it.amountMinor } }.entries.sortedByDescending { it.value }
        if (by.isEmpty()) return r("Highest spending month", listOf("No spending is recorded yet."), listOf(RECORDED))
        val lines = ArrayList<String>()
        val top = by[0]
        lines.add("Your highest spending month was ${Periods.monthName(top.key, e.i.month)}: ${inr(top.value)}" + if (top.key == e.i.month) " so far (the month is not over)." else ".")
        by.drop(1).take(2).forEachIndexed { n, m -> lines.add("${n + 2}. ${Periods.monthName(m.key, e.i.month)}: ${inr(m.value)}") }
        return r("Highest spending month", lines, listOf(RECORDED) + sampleNote(e), listOf("What is my average monthly spending?"))
    }

    // ------------------------------------------------------------ categories

    fun categorySpend(e: E): AssistantReply {
        val c = e.cat ?: return needCategory(e, "For example: \"How much did I spend on food?\"")
        val p = e.per
        val list = e.i.txs.filter { it.categoryId == c.id && it.epochDay in p.from..p.to }
        val total = Facts.sum(list)
        val income = c.kind == TxType.INCOME
        val lines = ArrayList<String>()
        if (total == 0L) {
            lines.add(if (income) "No income is recorded under ${c.name} ${at(p)}." else "No spending is recorded on ${c.name} ${at(p)}.")
        } else {
            lines.add(if (income) "You received ${inr(total)} from ${c.name} ${at(p)}." else "You spent ${inr(total)} on ${c.name} ${at(p)}.")
            lines.add("${list.size} transaction${if (list.size == 1) "" else "s"}, about ${inr(total / list.size)} each.")
            if (!income) {
                val all = Facts.sum(Facts.expenses(e.i, p.from, p.to))
                if (all > 0) lines.add("That is ${pct(total, all)}% of everything you spent ${at(p)} (${inr(all)}).")
            }
        }
        val w = windows(p, e.today)
        if (w != null && p.kind != PeriodKind.ALL) {
            val pt = e.i.txs.filter { it.categoryId == c.id && it.epochDay in w.pFrom..w.pTo }.sumOf { it.amountMinor }
            val ct = e.i.txs.filter { it.categoryId == c.id && it.epochDay in w.from..w.to }.sumOf { it.amountMinor }
            if (ct > 0 || pt > 0) lines.add("Compared with ${w.prevLabel}${if (w.likeForLike) " (same days)" else ""}: ${change(ct, pt)}.")
        }
        if (!income && p.label == "this month") e.i.budgets.firstOrNull { it.categoryId == c.id }?.let { lines.add("Budget for ${c.name}: ${inr(total)} of ${inr(it.amountMinor)} used (${pct(total, it.amountMinor)}%).") }
        return r(c.name, lines, listOf(RECORDED) + sampleNote(e), listOf("Compare ${c.name.lowercase()} spending with last month", "What is my biggest expense category?"))
    }

    fun categoryTop(e: E): AssistantReply {
        val p = e.per
        val list = Facts.expenses(e.i, p.from, p.to)
        val total = Facts.sum(list)
        if (total == 0L) return r("Biggest category", listOf("No spending is recorded ${at(p)}."), listOf(RECORDED))
        val by = Facts.byCategory(list).entries.sortedByDescending { it.value }
        val lines = ArrayList<String>()
        lines.add("${e.name(by[0].key)} is your biggest expense category ${at(p)}: ${inr(by[0].value)} (${pct(by[0].value, total)}% of ${inr(total)}).")
        by.drop(1).take(2).forEachIndexed { n, m -> lines.add("${n + 2}. ${e.name(m.key)}: ${inr(m.value)} (${pct(m.value, total)}%)") }
        return r("Biggest category", lines, listOf(RECORDED) + sampleNote(e), listOf("Where does my money go?", "Which category can I reduce?"))
    }

    fun categoryCompare(e: E): AssistantReply {
        val c = e.cat ?: return categoryIncrease(e)
        val p = e.per
        val w = win(e, p) ?: return noEarlier("category figures")
        val cur = e.i.txs.filter { it.categoryId == c.id && it.epochDay in w.from..w.to }.sumOf { it.amountMinor }
        val prev = e.i.txs.filter { it.categoryId == c.id && it.epochDay in w.pFrom..w.pTo }.sumOf { it.amountMinor }
        if (cur == 0L && prev == 0L) return r(c.name, listOf("Nothing is recorded under ${c.name} ${at(p)} or ${w.prevLabel}."), listOf(RECORDED))
        return r("${c.name} comparison", compareLines(c.name, cur, prev, p, w), likeNote(w) + listOf(RECORDED) + sampleNote(e), listOf("What is my biggest expense category?", "Which category increased the most?"))
    }

    private fun categoryChanges(e: E, p: Period, w: Win): List<Triple<Long, Long, Long>> {
        val cur = Facts.byCategory(Facts.expenses(e.i, w.from, w.to))
        val prev = Facts.byCategory(Facts.expenses(e.i, w.pFrom, w.pTo))
        return (cur.keys + prev.keys).map { Triple(it, cur[it] ?: 0L, prev[it] ?: 0L) }
    }

    fun categoryIncrease(e: E): AssistantReply {
        val p = e.per
        val w = win(e, p) ?: return noEarlier("category figures")
        val ch = categoryChanges(e, p, w)
        val up = ch.filter { it.second > it.third }.sortedByDescending { it.second - it.third }
        if (up.isEmpty()) return r("Category changes", listOf("No category went up ${at(p)} compared with ${w.prevLabel}${if (w.likeForLike) " (same days)" else ""}."), likeNote(w) + RECORDED)
        val lines = ArrayList<String>()
        val t = up[0]
        lines.add("${e.name(t.first)} increased the most: ${inr(t.second)} ${at(p)} against ${inr(t.third)} ${w.prevLabel} (${change(t.second, t.third)}).")
        up.drop(1).take(2).forEach { lines.add("${e.name(it.first)}: ${inr(it.second)} against ${inr(it.third)} (${change(it.second, it.third)})") }
        ch.filter { it.second < it.third }.maxByOrNull { it.third - it.second }?.let { lines.add("Biggest drop: ${e.name(it.first)}, ${change(it.second, it.third)}.") }
        return r("Category changes", lines, likeNote(w) + listOf(RECORDED) + sampleNote(e), listOf("Which category can I reduce?", "Compare this month with last month"))
    }

    fun categoryReduce(e: E): AssistantReply {
        val i = e.i
        val infos = (1..3).map { Facts.monthInfo(i, e.linked, i.month.minusMonths(it.toLong()), excludeObligations = true, includeSamples = true) }.filter { it.status != MonthStatus.NO_RECORDS }
        val basis: Map<Long, Long>
        val basisText: String
        if (infos.isNotEmpty()) {
            basis = infos.flatMap { it.byCategory.keys }.distinct().associateWith { c -> infos.sumOf { it.byCategory[c] ?: 0L } / infos.size }
            basisText = "Based on your average over ${infos.size} full month${if (infos.size == 1) "" else "s"}, without EMI and subscription payments."
        } else {
            val cur = Facts.monthInfo(i, e.linked, i.month, excludeObligations = true, includeSamples = true)
            basis = cur.byCategory
            basisText = "No full month is recorded yet, so this uses what you spent so far this month."
        }
        if (basis.isEmpty() || basis.values.sum() == 0L) return r("Where you could cut", listOf("There is not enough recorded spending to suggest anything."), listOf(RECORDED))
        val cls = i.cats.associate { it.id to Facts.classOf(it) }
        fun group(c: CatClass) = basis.filter { (cls[it.key] ?: CatClass.UNCLASSIFIED) == c }.entries.sortedByDescending { it.value }
        val flex = group(CatClass.FLEXIBLE)
        val unc = group(CatClass.UNCLASSIFIED)
        val ess = group(CatClass.ESSENTIAL)
        val lines = ArrayList<String>()
        if (flex.isNotEmpty()) {
            lines.add("Flexible spending is the easiest to trim. ${e.name(flex[0].key)} is the largest at ${inr(flex[0].value)} a month.")
            flex.take(3).forEach { lines.add("${e.name(it.key)}: ${inr(it.value)} a month; trimming 10% would free ${inr(it.value / 10)}.") }
        } else lines.add("None of your categories is clearly optional (like shopping or entertainment), so I will not guess which one to cut.")
        if (unc.isNotEmpty()) lines.add("I cannot tell whether these are optional, so that is your call: " + unc.take(3).joinToString(", ") { "${e.name(it.key)} ${inr(it.value)}" } + ".")
        if (ess.isNotEmpty()) lines.add("Essentials (food, bills, transport and similar) total ${inr(ess.sumOf { it.value })} a month and are usually harder to reduce.")
        return r("Where you could cut", lines, listOf(basisText, "Built-in categories are classified as essential or flexible; custom categories and Other stay unclassified instead of being assumed non-essential.") + sampleNote(e),
            listOf("What happens if I reduce my spending?", "How much can I save?"))
    }

    // ------------------------------------------------------------ savings

    private fun recordedSavings(e: E, from: Long, to: Long): Long {
        val ids = e.i.cats.filter { Facts.isSavingsCategory(it) && it.kind == TxType.EXPENSE }.map { it.id }.toSet()
        return Facts.sum(Facts.expenses(e.i, from, to).filter { it.categoryId in ids })
    }

    private fun hasSavingsCategory(e: E) = e.i.cats.any { Facts.isSavingsCategory(it) && it.kind == TxType.EXPENSE }

    fun canSave(e: E): AssistantReply {
        val s = e.snap
        val income = s.incomeMinor ?: return Assistant.incomeMissing("how much you can save")
        val left = s.leftMinor!!
        val lines = ArrayList<String>()
        if (left > 0) {
            lines.add("About ${inr(left)} a month is left over after usual spending, subscriptions and EMIs (an estimate).")
            lines.add("Keeping ${inr(s.bufferMinor!!)} (10% of income) as emergency savings leaves about ${inr(s.capacityMinor!!)} you could save or spend.")
        } else lines.add("There is nothing left over to save at your usual levels: spending, subscriptions and EMIs come to ${inr(s.spendMinor + s.subsMinor + s.emiMinor)} against income of ${inr(income)}.")
        val to = e.today.toEpochDay()
        val rec = recordedSavings(e, to - 90, to)
        lines.add(if (hasSavingsCategory(e)) "Actually recorded as savings or investments in the last 90 days: ${inr(rec)}." else "No savings or investment category is recorded, so I cannot say how much you have actually saved.")
        return r("How much you can save", lines, listOf("This is an estimate from your usual income and spending, not money you have already saved.", "Money left over only becomes savings if you set it aside.") + sampleNote(e),
            listOf("Am I saving enough?", "How much should I keep aside?"))
    }

    fun savingsRecorded(e: E): AssistantReply {
        val p = e.period ?: Periods.month(e.i.month.minusMonths(1), e.today)
        val sav = recordedSavings(e, p.from, p.to)
        val inc = Facts.sum(Facts.incomes(e.i, p.from, p.to))
        val exp = Facts.sum(Facts.expenses(e.i, p.from, p.to))
        val lines = ArrayList<String>()
        if (hasSavingsCategory(e)) lines.add("You recorded ${inr(sav)} as savings or investments ${at(p)}.")
        else lines.add("No savings or investment category is recorded, so I cannot say how much you saved ${at(p)}.")
        if (inc > 0 || exp > 0) lines.add("For reference, income ${inr(inc)} minus spending ${inr(exp - sav)} (not counting savings) leaves ${inr(inc - (exp - sav))} unspent. Unspent money is not the same as saved money.")
        return r("Recorded savings", lines, listOf("Savings means money you recorded in a category named like Savings, Investment, SIP or Emergency fund.", "Unspent money only counts as saved if you actually set it aside.") + sampleNote(e),
            listOf("How much can I save?", "Am I saving enough?"))
    }

    fun savingsEnough(e: E): AssistantReply {
        val s = e.snap
        val income = s.incomeMinor ?: return Assistant.incomeMissing("whether you are saving enough")
        val to = e.today.toEpochDay()
        val rec = recordedSavings(e, to - 90, to) / 3
        val left = s.leftMinor ?: 0L
        val lines = ArrayList<String>()
        val recRate = pct(rec, income)
        val leftRate = if (left > 0) pct(left, income) else 0
        if (hasSavingsCategory(e)) {
            lines.add("You record about ${inr(rec)} a month as savings or investments, which is $recRate% of your income (${inr(income)}).")
            lines.add(when { recRate >= 20 -> "That meets the common guideline of saving about 20% of income."; recRate >= 10 -> "That is partway to the common guideline of about 20% of income."; else -> "That is below the common guideline of about 20% of income." })
        } else lines.add("No savings or investment category is recorded, so I cannot measure what you actually save.")
        lines.add(if (left > 0) "Estimated money left over each month: ${inr(left)} ($leftRate% of income). That is room to save, not savings already made." else "At your usual levels nothing is left over each month, so there is no room to save without changing spending.")
        return r("Are you saving enough?", lines, listOf("The 20% figure is a rule of thumb, not advice for your situation.", "Recorded savings come from categories named like Savings, Investment, SIP or Emergency fund.") + sampleNote(e),
            listOf("How much should I keep aside?", "How much can I save?"))
    }

    fun keepAside(e: E): AssistantReply {
        val s = e.snap
        val lines = ArrayList<String>()
        s.incomeMinor?.let { lines.add("Spendza's own rule keeps 10% of income as an emergency buffer: ${inr(it / 10)} a month.") }
        val must = s.essentialsMinor + s.emiMinor
        if (must > 0) lines.add("A common emergency fund guideline is 3 to 6 months of essential costs. Your essentials and EMIs come to about ${inr(must)} a month, so that is ${inr(must * 3)} to ${inr(must * 6)}.")
        if (lines.isEmpty()) return Assistant.incomeMissing("how much to keep aside")
        return r("How much to keep aside", lines, listOf("These are guidelines, not personal advice. Essentials means categories like food, bills, transport, health and education; custom categories are not counted.") + sampleNote(e),
            listOf("How much can I save?", "Am I saving enough?"))
    }

    fun saveFuture(e: E): AssistantReply {
        val s = e.snap
        val months = e.p.horizonMonths ?: 6
        val income = s.incomeMinor ?: return Assistant.incomeMissing("how much you could save over time")
        val left = s.leftMinor!!
        if (left <= 0) return r("Saving over $months months", listOf("At your usual levels nothing is left over each month, so I would not expect to save anything in $months months."), listOf("Estimate from your usual income (${inr(income)}) and spending."))
        val cap = s.capacityMinor!!
        return r("Saving over $months months", listOf(
            "If your usual income and spending continue, about ${inr(left * months)} would be left over in $months months (${inr(left)} a month).",
            "Keeping 10% of income as emergency savings, about ${inr(cap * months)} of that is free to save or spend.",
        ), listOf("This is an estimate, not a guarantee. It assumes no change in income, spending, subscriptions or EMIs, and no interest or returns.", "Left over only becomes savings if you set it aside.") + sampleNote(e),
            listOf("What happens if my income increases?", "Am I saving enough?"))
    }

    fun balance(e: E): AssistantReply {
        val inc = Facts.sum(e.i.txs.filter { it.type == TxType.INCOME })
        val exp = Facts.sum(e.i.txs.filter { it.type == TxType.EXPENSE })
        return r("Recorded balance", listOf("Income recorded: ${inr(inc)}", "Spending recorded: ${inr(exp)}", "Recorded balance: ${inr(inc - exp)}"),
            listOf("This is only what you recorded in Spendza. It is not your bank balance and does not include any opening balance.") + sampleNote(e), listOf("How much money is left after expenses and EMIs?"))
    }

    // ------------------------------------------------------------ budget

    fun budgetStatus(e: E): AssistantReply {
        val d = Intelligence.dailyLimit(e.i)
        val alerts = Intelligence.categoryAlerts(e.i)
        if (!d.hasBudget && alerts.isEmpty()) return r("Your budget", listOf("You have not set a budget yet, so I cannot say whether you are over it.", "You can set one in the Budgets tab."), emptyList(), listOf("How much did I spend this month?"))
        val lines = ArrayList<String>()
        if (d.hasBudget) lines.add(if (d.overBudget) "You are over your monthly budget: ${inr(d.spentMinor)} spent of ${inr(d.budgetMinor)} (${inr(d.spentMinor - d.budgetMinor)} over)." else "You are within your monthly budget: ${inr(d.spentMinor)} spent of ${inr(d.budgetMinor)} (${pct(d.spentMinor, d.budgetMinor)}%), ${inr(d.remainingMinor)} remaining.")
        val over = alerts.filter { it.level == BudgetLevel.EXCEEDED }
        val near = alerts.filter { it.level == BudgetLevel.NEAR }
        if (over.isNotEmpty()) lines.add("Over budget: " + over.joinToString(", ") { "${it.name} (${inr(it.spentMinor)} of ${inr(it.limitMinor)})" })
        if (near.isNotEmpty()) lines.add("Close to the limit: " + near.joinToString(", ") { "${it.name} (${it.pct}%)" })
        if (over.isEmpty() && near.isEmpty() && alerts.isNotEmpty()) lines.add("Every category budget is within its limit.")
        return r("Your budget", lines, listOf("Uses this month's recorded spending against the budgets you set.") + sampleNote(e), listOf("How much budget is remaining?", "Will I exceed my budget?"))
    }

    fun budgetRemaining(e: E): AssistantReply {
        val d = Intelligence.dailyLimit(e.i)
        if (!d.hasBudget) return r("Budget remaining", listOf("You have not set an overall monthly budget, so there is nothing to subtract from."), emptyList(), listOf("How much did I spend this month?"))
        val lines = ArrayList<String>()
        lines.add(if (d.remainingMinor >= 0) "You have ${inr(d.remainingMinor)} of your ${inr(d.budgetMinor)} budget left this month, with ${d.daysLeft} day${if (d.daysLeft == 1) "" else "s"} to go." else "You have used all of your ${inr(d.budgetMinor)} budget and are ${inr(-d.remainingMinor)} over.")
        if (d.remainingMinor > 0 && d.daysLeft > 0) lines.add("That is about ${inr(d.perDayMinor)} a day.")
        Intelligence.categoryAlerts(e.i).take(4).forEach { lines.add("${it.name}: ${inr(max(0, it.limitMinor - it.spentMinor))} left of ${inr(it.limitMinor)}") }
        return r("Budget remaining", lines, listOf("Uses this month's recorded spending.") + sampleNote(e), listOf("How much can I spend daily?", "Am I over budget?"))
    }

    fun budgetCategories(e: E): AssistantReply {
        val alerts = Intelligence.categoryAlerts(e.i)
        if (alerts.isEmpty()) return r("Category budgets", listOf("You have not set any category budgets yet."), emptyList(), listOf("Am I over budget?"))
        val over = alerts.filter { it.level == BudgetLevel.EXCEEDED }
        val near = alerts.filter { it.level == BudgetLevel.NEAR }
        val lines = ArrayList<String>()
        if (over.isEmpty()) lines.add("No category has exceeded its budget this month.")
        else over.forEach { lines.add("${it.name} exceeded its budget: ${inr(it.spentMinor)} spent of ${inr(it.limitMinor)} (${inr(it.spentMinor - it.limitMinor)} over).") }
        near.forEach { lines.add("${it.name} is close: ${it.pct}% of ${inr(it.limitMinor)} used.") }
        return r("Category budgets", lines, listOf("Uses this month's recorded spending.") + sampleNote(e), listOf("Am I over budget?", "How much can I spend daily?"))
    }

    fun dailyLimit(e: E): AssistantReply {
        val d = Intelligence.dailyLimit(e.i)
        if (d.hasBudget) return r("Your daily limit", listOf(d.explanation), listOf("Based on this month's budget and recorded spending.") + sampleNote(e), listOf("How much budget is remaining?", "Will I exceed my budget?"))
        val s = e.snap
        val left = s.leftMinor
        if (left == null || left <= 0) return r("Your daily limit", listOf("You have not set a budget, and I cannot estimate a limit without income that exceeds your usual costs.", "Set a monthly budget in the Budgets tab to get a daily limit."), emptyList(), listOf("How much money is left after expenses and EMIs?"))
        val dim = e.i.month.lengthOfMonth()
        return r("Your daily limit", listOf("You have not set a budget. As a rough guide, the ${inr(left)} left each month after usual costs works out to about ${inr(left / dim)} a day of free spending (an estimate)."), listOf("Set a monthly budget in the Budgets tab for an exact daily limit.") + sampleNote(e), listOf("How much money is left after expenses and EMIs?"))
    }

    fun whatIfReduce(e: E): AssistantReply {
        val s = e.snap
        val base = s.spendMinor
        val scenarios: List<Pair<String, Long>> = when {
            e.amount != null -> listOf("Cutting ${inr(e.amount)} a month" to e.amount)
            e.p.rate != null && base > 0 -> listOf("Cutting ${e.p.rate.toInt()}% of your usual spending" to (base * e.p.rate / 100.0).toLong())
            base > 0 -> listOf("Cutting 10% of your usual spending" to base / 10, "Cutting 20% of your usual spending" to base / 5)
            else -> emptyList()
        }
        if (scenarios.isEmpty()) return r("If you reduce spending", listOf("I need some recorded spending, or an amount such as \"What if I reduce spending by \u20B95,000?\"."), listOf(RECORDED))
        val lines = ArrayList<String>()
        for ((label, save) in scenarios) lines.add("$label would free about ${inr(save)} a month, ${inr(save * 12)} a year.")
        val first = scenarios.first().second
        if (Assistant.activeInputs(e.i).isNotEmpty() && first > 0) {
            val ex = Assistant.extraPayment(first, "reduce spending", e.ctx)
            lines.add("If that went to your loans: " + ex.lines.take(2).joinToString(" "))
        }
        s.incomeMinor?.let { lines.add("Your usual spending is ${inr(base)} a month against income of ${inr(it)}.") }
        return r("If you reduce spending", lines, listOf("Based on your usual monthly spending without EMI and subscription payments. The saving is an estimate; it only helps if you actually spend less.") + sampleNote(e),
            listOf("Which category can I reduce?", "How much can I save?"))
    }

    // ------------------------------------------------------------ transactions

    private fun pastTxs(e: E) = e.i.txs.filter { it.epochDay <= e.today.toEpochDay() }

    fun txLast(e: E): AssistantReply {
        val pool = when {
            e.has("income") -> pastTxs(e).filter { it.type == TxType.INCOME }
            e.has("spend") -> pastTxs(e).filter { it.type == TxType.EXPENSE }
            else -> pastTxs(e)
        }
        val t = newestFirst(pool).firstOrNull() ?: return r("Last transaction", listOf("No transactions are recorded yet."), listOf(RECORDED))
        return r("Last transaction", listOf(txLine(e, t)), listOf("The latest dated record" + (if (e.has("spend")) " of spending" else "") + ". " + RECORDED) + sampleNote(e), listOf("Show my recent expenses", "What was my biggest expense?"))
    }

    fun txBiggest(e: E): AssistantReply {
        val p = e.per
        val inP = Facts.expenses(e.i, p.from, p.to)
        val lines = ArrayList<String>()
        newestFirst(inP).maxByOrNull { it.amountMinor }?.let { lines.add("Your biggest expense ${at(p)} was ${txLine(e, it)}") } ?: lines.add("No spending is recorded ${at(p)}.")
        if (e.period == null) newestFirst(e.i.txs.filter { it.type == TxType.EXPENSE }).maxByOrNull { it.amountMinor }?.let { lines.add("Biggest ever: ${txLine(e, it)}") }
        return r("Biggest expense", lines, listOf(RECORDED) + sampleNote(e), listOf("Show my recent expenses", "What is my biggest expense category?"))
    }

    fun txRecent(e: E): AssistantReply {
        val pool = if (e.has("spend")) pastTxs(e).filter { it.type == TxType.EXPENSE } else pastTxs(e)
        val l = newestFirst(pool).take(5)
        if (l.isEmpty()) return r("Recent transactions", listOf("No transactions are recorded yet."), listOf(RECORDED))
        return r(if (e.has("spend")) "Recent expenses" else "Recent transactions", l.map { txLine(e, it) }, listOf("Newest first. " + RECORDED) + sampleNote(e), listOf("What was my biggest expense?", "How many transactions did I make this month?"))
    }

    fun txList(e: E): AssistantReply {
        val p = e.per
        val l = Facts.expenses(e.i, p.from, p.to)
        if (l.isEmpty()) return r("Spending ${at(p)}", listOf("No spending is recorded ${at(p)}."), listOf(RECORDED))
        val lines = ArrayList<String>()
        lines.add("You spent ${inr(Facts.sum(l))} ${at(p)} across ${l.size} transaction${if (l.size == 1) "" else "s"}.")
        newestFirst(l).sortedByDescending { it.amountMinor }.take(5).forEach { lines.add(txLine(e, it)) }
        if (l.size > 5) lines.add("Showing the 5 largest of ${l.size}.")
        return r("Spending ${at(p)}", lines, listOf(RECORDED) + sampleNote(e), listOf("Where does my money go?", "Compare this month with last month"))
    }

    fun txCount(e: E): AssistantReply {
        val p = e.per
        val inP = e.i.txs.filter { it.epochDay in p.from..p.to }
        val ex = inP.count { it.type == TxType.EXPENSE }
        val inc = inP.size - ex
        return r("Transaction count", listOf("You recorded ${inP.size} transaction${if (inP.size == 1) "" else "s"} ${at(p)}: $ex expense${if (ex == 1) "" else "s"} and $inc income entr${if (inc == 1) "y" else "ies"}."), listOf(RECORDED) + sampleNote(e), listOf("Show my recent expenses", "How much did I spend this month?"))
    }
}

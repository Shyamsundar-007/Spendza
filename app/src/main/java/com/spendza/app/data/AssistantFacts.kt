package com.spendza.app.data

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.min

/** What the assistant remembers between questions: the last topic and the category, period, amount and loan it was about. Kept in memory only. */
data class ConvState(
    val intent: AssistantIntent? = null,
    val categoryId: Long? = null,
    val period: Period? = null,
    val amountMinor: Long? = null,
    val loanId: Long? = null,
)

enum class CatClass(val label: String) { ESSENTIAL("essential"), FLEXIBLE("flexible"), UNCLASSIFIED("unclassified") }
enum class MonthStatus { NO_RECORDS, ZERO_SPEND, SPEND }
data class MonthInfo(val ym: YearMonth, val status: MonthStatus, val byCategory: Map<Long, Long>) {
    val spendMinor: Long get() = byCategory.values.sum()
}

/** Shared, deterministic facts about the user's records. Every answer is built from these so numbers always agree. */
object Facts {
    private val ESS = listOf(
        "food", "grocer", "bill", "rent", "utilit", "health", "medic", "transport", "fuel", "education", "insurance",
        "tuition", "school", "electric", "water", "pharma", "emi", "loan", "tax", "maintenance",
    )
    private val FLEX = listOf(
        "shopping", "entertain", "travel", "dining", "restaurant", "movie", "game", "gaming", "personal care", "gift", "hobby", "gadget",
        "cloth", "fashion", "beauty", "salon", "party", "coffee", "outing", "holiday", "streaming", "alcohol", "luxury", "spa",
    )
    private val SAVINGS = Regex("\\b(saving|savings|invest|investment|investments|sip|mutual fund|fd|fixed deposit|rd|ppf|nps|emergency fund|stocks|gold)\\b")

    /** Built-in names are classified; anything else (custom categories, "Other") stays unclassified rather than being guessed. */
    fun classOf(c: CategoryEntity): CatClass {
        val n = c.name.lowercase()
        return when {
            ESS.any { n.contains(it) } -> CatClass.ESSENTIAL
            FLEX.any { n.contains(it) } -> CatClass.FLEXIBLE
            else -> CatClass.UNCLASSIFIED
        }
    }

    fun isSavingsCategory(c: CategoryEntity) = SAVINGS.containsMatchIn(c.name.lowercase())

    /** Transaction ids that the subscription and loan payment tables point at: the reliable link to an obligation payment. */
    fun linkedIds(ctx: AssistantContext): Set<Long> =
        (ctx.loanPayments.mapNotNull { it.transactionId } + ctx.subPayments.mapNotNull { it.transactionId }).toSet()

    /** A recorded subscription or EMI payment. Linked ids come first; the note suffix is only a fallback for older records. */
    fun isObligation(t: TransactionEntity, linked: Set<Long>) = t.id in linked || t.note.endsWith(" subscription") || t.note.endsWith(" EMI")

    fun expenses(i: IntelInput, from: Long, to: Long) = i.txs.filter { it.type == TxType.EXPENSE && it.epochDay in from..to }
    fun incomes(i: IntelInput, from: Long, to: Long) = i.txs.filter { it.type == TxType.INCOME && it.epochDay in from..to }
    fun sum(l: List<TransactionEntity>) = l.sumOf { it.amountMinor }
    fun byCategory(l: List<TransactionEntity>): Map<Long, Long> = l.groupBy { it.categoryId }.mapValues { e -> e.value.sumOf { it.amountMinor } }

    /**
     * One month's spending by category and whether it can be trusted:
     * NO_RECORDS = nothing recorded at all (left out of averages), ZERO_SPEND = other records exist but no spending (counts as zero),
     * SPEND = spending recorded. A month holding only EMI or subscription payments counts as NO_RECORDS because nothing else was tracked.
     */
    fun monthInfo(i: IntelInput, linked: Set<Long>, ym: YearMonth, excludeObligations: Boolean, includeSamples: Boolean): MonthInfo {
        val (a, b) = Stats.monthBounds(ym)
        val inMonth = i.txs.filter { it.epochDay in a..b && (includeSamples || !it.isSample) }
        if (inMonth.none { !isObligation(it, linked) }) return MonthInfo(ym, MonthStatus.NO_RECORDS, emptyMap())
        val spend = inMonth.filter { it.type == TxType.EXPENSE && (!excludeObligations || !isObligation(it, linked)) }
        val by = byCategory(spend)
        return MonthInfo(ym, if (by.values.sum() > 0) MonthStatus.SPEND else MonthStatus.ZERO_SPEND, by)
    }

    /** Full months before the current one, from the first month anything was recorded (at most [maxBack] months back). */
    fun trackedMonths(i: IntelInput, linked: Set<Long>, includeSamples: Boolean = true, maxBack: Int = 12): List<MonthInfo> {
        val firstDay = i.txs.filter { (includeSamples || !it.isSample) && !isObligation(it, linked) }.minOfOrNull { it.epochDay } ?: return emptyList()
        val first = YearMonth.from(LocalDate.ofEpochDay(firstDay))
        val last = i.month.minusMonths(1)
        val start = if (first.isAfter(i.month.minusMonths(maxBack.toLong()))) first else i.month.minusMonths(maxBack.toLong())
        if (start.isAfter(last)) return emptyList()
        return generateSequence(start) { it.plusMonths(1) }.takeWhile { !it.isAfter(last) }
            .map { monthInfo(i, linked, it, excludeObligations = false, includeSamples = includeSamples) }.toList()
    }

    fun overallBudget(i: IntelInput): Long? =
        i.budgets.firstOrNull { it.categoryId == OVERALL_BUDGET_ID }?.amountMinor
            ?: i.budgets.filter { it.categoryId != OVERALL_BUDGET_ID }.sumOf { it.amountMinor }.takeIf { it > 0 }
}

/** The previous comparable window for a period. A period still in progress is compared with the same number of days of the one before. */
internal data class Win(val from: Long, val to: Long, val pFrom: Long, val pTo: Long, val prevLabel: String, val likeForLike: Boolean)

internal fun windows(p: Period, today: LocalDate): Win? {
    val prev = Periods.previous(p, today) ?: return null
    val inProgress = today.toEpochDay() in p.from..p.to
    val curTo = if (inProgress) today.toEpochDay() else p.to
    val pTo = if (inProgress) min(prev.to, prev.from + (curTo - p.from)) else prev.to
    return Win(p.from, curTo, prev.from, pTo, prev.label, inProgress)
}

internal fun change(cur: Long, prev: Long): String {
    val d = cur - prev
    if (prev == 0L) return if (cur == 0L) "no change" else "${inr(cur)} more (nothing in the earlier period to compare with)"
    val pc = Math.round(abs(d) * 100.0 / prev).toInt()
    return when {
        d > 0 -> "${inr(d)} more (+$pc%)"
        d < 0 -> "${inr(-d)} less (-$pc%)"
        else -> "no change"
    }
}

/** "this month", "in March", "on 5 Jun", "over the last 7 days": the period phrased to follow a verb. */
internal fun at(p: Period): String = when (p.kind) {
    PeriodKind.ALL -> "in total"
    PeriodKind.DAYS -> "over ${p.label}"
    PeriodKind.DAY -> if (p.label == "today" || p.label == "yesterday") p.label else "on ${p.label}"
    else -> if (p.label.startsWith("this ") || p.label.startsWith("last ") || p.label.startsWith("the ")) p.label else "in ${p.label}"
}

private val DF: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")
internal fun dt(day: Long): String = LocalDate.ofEpochDay(day).format(DF)

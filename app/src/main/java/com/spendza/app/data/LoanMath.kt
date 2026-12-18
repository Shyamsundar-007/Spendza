package com.spendza.app.data

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

object LoanMath {
    /** Interest rate for one billing period. Monthly: annual / 12. Yearly: annual. */
    fun periodRate(annualPct: Double, freq: BillFreq): Double = annualPct / 100.0 * freq.monthsPerPeriod / 12.0

    /** Standard reducing-balance EMI: P*r*(1+r)^n / ((1+r)^n - 1). */
    fun emi(principalMinor: Long, annualPct: Double, periods: Int, freq: BillFreq = BillFreq.MONTHLY): Long {
        require(principalMinor > 0 && periods > 0)
        val r = periodRate(annualPct, freq)
        if (r <= 0.0) return (principalMinor + periods - 1) / periods
        val f = (1 + r).pow(periods)
        return (principalMinor * r * f / (f - 1)).roundToLong()
    }

    fun interestFor(type: InterestType, balanceMinor: Long, originalMinor: Long, annualPct: Double?, freq: BillFreq): Long {
        val pct = annualPct ?: return 0
        if (type == InterestType.NONE || pct <= 0.0) return 0
        val r = periodRate(pct, freq)
        val base = if (type == InterestType.FLAT) originalMinor else balanceMinor
        return (base * r).roundToLong()
    }

    data class Split(val interestMinor: Long, val principalMinor: Long) {
        val totalMinor get() = interestMinor + principalMinor
    }

    /** Splits a payment of up to [paymentMinor] into interest and principal without overpaying the balance. */
    fun split(type: InterestType, balanceMinor: Long, originalMinor: Long, annualPct: Double?, freq: BillFreq, paymentMinor: Long): Split {
        val interest = interestFor(type, balanceMinor, originalMinor, annualPct, freq)
        val pay = min(paymentMinor, balanceMinor + interest)
        val i = min(interest, pay)
        val p = min(pay - i, balanceMinor)
        return Split(i, p)
    }

    data class Simulation(val periods: Int, val totalInterestMinor: Long, val totalPaidMinor: Long, val finished: Boolean)

    /** Runs one loan to zero. finished=false when the payment never covers the interest. */
    fun simulate(
        balanceMinor: Long, originalMinor: Long, type: InterestType, annualPct: Double?, freq: BillFreq,
        paymentMinor: Long, extraPerPeriodMinor: Long = 0, maxPeriods: Int = 1200,
    ): Simulation {
        var bal = balanceMinor
        var n = 0
        var interest = 0L
        var paid = 0L
        while (bal > 0 && n < maxPeriods) {
            val s = split(type, bal, originalMinor, annualPct, freq, paymentMinor + extraPerPeriodMinor)
            if (s.principalMinor <= 0) return Simulation(n, interest, paid, false)
            bal -= s.principalMinor
            interest += s.interestMinor
            paid += s.totalMinor
            n++
        }
        return Simulation(n, interest, paid, bal <= 0)
    }
}

data class LoanInput(
    val id: Long, val name: String, val balanceMinor: Long, val originalMinor: Long, val emiMinor: Long,
    val freq: BillFreq, val annualPct: Double?, val type: InterestType,
    val nextDueEpochDay: Long, val anchorEpochDay: Long,
) {
    val rateKnown get() = annualPct != null && type != InterestType.NONE
}

fun LoanEntity.toInput() = LoanInput(id, name, outstandingMinor, originalMinor, emiMinor, freq, annualPct, interestType, nextDueEpochDay, anchorEpochDay)

enum class Strategy(val label: String) { AVALANCHE("Highest interest first"), SNOWBALL("Smallest balance first") }

data class LoanOutcome(
    val id: Long, val name: String, val periods: Int, val interestMinor: Long, val paidMinor: Long,
    val finished: Boolean, val completionEpochDay: Long?, val approximate: Boolean,
)

data class DebtPlan(
    val outcomes: List<LoanOutcome>, val totalInterestMinor: Long, val allFinished: Boolean,
    val debtFreeEpochDay: Long?, val monthsToDebtFree: Int?, val approximate: Boolean,
)

/**
 * Month-by-month simulation of every loan together. Each loan is amortised on its own balance,
 * rate and schedule. Optional extra money goes to one loan at a time and, when [rollFreed] is
 * set, the EMIs of finished monthly loans roll into that extra pool. Extra payments apply to
 * monthly-frequency loans only.
 */
object DebtPlanner {
    private const val MAX_MONTHS = 1200

    private fun monthsUntil(today: Long, due: Long): Int =
        if (due <= today) 0 else ChronoUnit.MONTHS.between(LocalDate.ofEpochDay(today), LocalDate.ofEpochDay(due)).toInt()

    fun plan(
        loans: List<LoanInput>, today: Long, extraMonthlyMinor: Long = 0,
        strategy: Strategy = Strategy.AVALANCHE, rollFreed: Boolean = extraMonthlyMinor > 0,
    ): DebtPlan {
        val n = loans.size
        if (n == 0) return DebtPlan(emptyList(), 0, true, null, 0, false)
        val bal = LongArray(n) { loans[it].balanceMinor }
        val interest = LongArray(n)
        val paid = LongArray(n)
        val periods = IntArray(n)
        val done = IntArray(n) { if (loans[it].balanceMinor <= 0) 0 else -1 }
        val start = IntArray(n) { monthsUntil(today, loans[it].nextDueEpochDay) }

        var m = 0
        while (m < MAX_MONTHS && done.any { it < 0 }) {
            var freed = 0L
            for (i in 0 until n) {
                val l = loans[i]
                if (done[i] >= 0) { if (l.freq == BillFreq.MONTHLY) freed += l.emiMinor; continue }
                if (m < start[i]) continue
                if (l.freq == BillFreq.YEARLY && (m - start[i]) % 12 != 0) continue
                val s = LoanMath.split(l.type, bal[i], l.originalMinor, l.annualPct, l.freq, l.emiMinor)
                bal[i] -= s.principalMinor
                interest[i] += s.interestMinor
                paid[i] += s.totalMinor
                periods[i]++
                if (bal[i] <= 0) done[i] = m
            }
            var extra = extraMonthlyMinor + (if (rollFreed) freed else 0L)
            if (extra > 0) {
                val order = (0 until n)
                    .filter { done[it] < 0 && loans[it].freq == BillFreq.MONTHLY && m >= start[it] }
                    .sortedWith(
                        when (strategy) {
                            Strategy.AVALANCHE -> compareByDescending<Int> { loans[it].annualPct ?: -1.0 }.thenBy { bal[it] }
                            Strategy.SNOWBALL -> compareBy<Int> { bal[it] }
                        },
                    )
                for (i in order) {
                    if (extra <= 0) break
                    val a = min(extra, bal[i])
                    bal[i] -= a
                    paid[i] += a
                    extra -= a
                    if (bal[i] <= 0) done[i] = m
                }
            }
            m++
        }

        val outcomes = loans.indices.map { i ->
            val l = loans[i]
            val finished = done[i] >= 0
            val completion = if (!finished) null else {
                val k0 = BillSchedule.indexOf(l.anchorEpochDay, l.freq, l.nextDueEpochDay)
                val steps = ((done[i] - start[i]).coerceAtLeast(0)) / l.freq.monthsPerPeriod
                BillSchedule.occurrence(l.anchorEpochDay, l.freq, k0 + steps)
            }
            LoanOutcome(l.id, l.name, periods[i], interest[i], paid[i], finished, completion, !l.rateKnown)
        }
        val all = outcomes.all { it.finished }
        return DebtPlan(
            outcomes = outcomes,
            totalInterestMinor = outcomes.sumOf { it.interestMinor },
            allFinished = all,
            debtFreeEpochDay = if (all) outcomes.mapNotNull { it.completionEpochDay }.maxOrNull() else null,
            monthsToDebtFree = if (all) done.max() else null,
            approximate = outcomes.any { it.approximate },
        )
    }
}

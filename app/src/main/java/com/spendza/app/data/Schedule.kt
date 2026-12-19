package com.spendza.app.data

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Shared monthly / yearly scheduling used by both Subscriptions and EMIs. */
object BillSchedule {
    /** k-th billing date. Derived from the anchor each time, so Jan 31 gives Feb 28 then Mar 31. */
    fun occurrence(anchorEpochDay: Long, freq: BillFreq, k: Int): Long =
        LocalDate.ofEpochDay(anchorEpochDay).plusMonths(freq.monthsPerPeriod.toLong() * k).toEpochDay()

    /** Index of the first billing date on or after [day]. */
    fun indexOf(anchorEpochDay: Long, freq: BillFreq, day: Long): Int {
        if (day <= anchorEpochDay) return 0
        val months = ChronoUnit.MONTHS.between(LocalDate.ofEpochDay(anchorEpochDay), LocalDate.ofEpochDay(day))
        var k = (months / freq.monthsPerPeriod).toInt().coerceAtLeast(1) - 1
        while (occurrence(anchorEpochDay, freq, k) < day) k++
        return k
    }

    /** First billing date strictly after [after]. */
    fun nextAfter(anchorEpochDay: Long, freq: BillFreq, after: Long): Long =
        occurrence(anchorEpochDay, freq, indexOf(anchorEpochDay, freq, after + 1))

    fun firstOnOrAfter(anchorEpochDay: Long, freq: BillFreq, day: Long): Long =
        occurrence(anchorEpochDay, freq, indexOf(anchorEpochDay, freq, day))

    /** Billing dates within [from, to] inclusive. */
    fun between(anchorEpochDay: Long, freq: BillFreq, from: Long, to: Long): List<Long> {
        val out = ArrayList<Long>()
        var k = indexOf(anchorEpochDay, freq, from)
        while (out.size < 2000) {
            val d = occurrence(anchorEpochDay, freq, k++)
            if (d > to) break
            out.add(d)
        }
        return out
    }

    /** Unpaid billing dates that are already in the past. */
    fun missedCount(anchorEpochDay: Long, freq: BillFreq, nextDue: Long, today: Long): Int =
        if (nextDue >= today) 0 else between(anchorEpochDay, freq, nextDue, today - 1).size

    fun monthlyEquivalent(amountMinor: Long, freq: BillFreq): Long = when (freq) {
        BillFreq.MONTHLY -> amountMinor
        BillFreq.YEARLY -> (amountMinor + 6) / 12
    }

    fun yearlyEquivalent(amountMinor: Long, freq: BillFreq): Long = when (freq) {
        BillFreq.MONTHLY -> amountMinor * 12
        BillFreq.YEARLY -> amountMinor
    }
}

data class Commitments(val subscriptionsMinor: Long, val emisMinor: Long) {
    val total get() = subscriptionsMinor + emisMinor
}

/**
 * Subscriptions are recurring expenses; loans are debt. They are summed separately and only
 * the loan list ever feeds outstanding debt.
 */
object ObligationMath {
    fun subscriptionMonthly(subs: List<SubscriptionEntity>): Long =
        subs.filter { it.status == SubStatus.ACTIVE }.sumOf { BillSchedule.monthlyEquivalent(it.amountMinor, it.freq) }

    fun subscriptionYearly(subs: List<SubscriptionEntity>): Long =
        subs.filter { it.status == SubStatus.ACTIVE }.sumOf { BillSchedule.yearlyEquivalent(it.amountMinor, it.freq) }

    fun loanMonthly(loans: List<LoanEntity>): Long =
        loans.filter { it.status == LoanStatus.ACTIVE }.sumOf { BillSchedule.monthlyEquivalent(it.emiMinor, it.freq) }

    fun loanYearly(loans: List<LoanEntity>): Long =
        loans.filter { it.status == LoanStatus.ACTIVE }.sumOf { BillSchedule.yearlyEquivalent(it.emiMinor, it.freq) }

    fun totalOutstanding(loans: List<LoanEntity>): Long =
        loans.filter { it.status == LoanStatus.ACTIVE }.sumOf { it.outstandingMinor }

    fun repaidPercent(l: LoanEntity): Int =
        if (l.originalMinor <= 0) 0 else (((l.originalMinor - l.outstandingMinor) * 100) / l.originalMinor).toInt().coerceIn(0, 100)

    /**
     * Still-unpaid dues up to the end of [month], including overdue ones. Paid cycles already live
     * in the transaction list (and nextDue has moved past them), so nothing is counted twice.
     * Use for forecasting only; never add this to recorded spending.
     */
    fun unpaidInMonth(subs: List<SubscriptionEntity>, loans: List<LoanEntity>, month: YearMonth): Commitments {
        val end = month.atEndOfMonth().toEpochDay()
        val s = subs.filter { it.status == SubStatus.ACTIVE && it.nextDueEpochDay <= end }.sumOf {
            BillSchedule.between(it.anchorEpochDay, it.freq, it.nextDueEpochDay, end).size * it.amountMinor
        }
        val e = loans.filter { it.status == LoanStatus.ACTIVE && it.nextDueEpochDay <= end }.sumOf {
            minOf(it.outstandingMinor, BillSchedule.between(it.anchorEpochDay, it.freq, it.nextDueEpochDay, end).size * it.emiMinor)
        }
        return Commitments(s, e)
    }
}

enum class ReminderKind { SUBSCRIPTION, EMI }

data class Reminder(
    val kind: ReminderKind, val itemId: Long, val dueEpochDay: Long, val key: String,
    val title: String, val body: String, val subText: String, val overdue: Boolean,
)

object Reminders {
    fun amountText(minor: Long): String = Money.format(minor, Currencies.INR, decimals = minor % 100L != 0L)

    /**
     * Keeps only sent-reminder keys that can still matter (dated within the last 90 days). An overdue key is
     * dated by the day it was sent, so a long-overdue item is still not notified twice on the same day.
     */
    fun pruneSent(sent: Set<String>, today: Long): Set<String> = sent.filter { key ->
        val p = key.split(':')
        val day = (if (p.getOrNull(3) == "late") p.getOrNull(4) else p.getOrNull(2))?.toLongOrNull() ?: today
        day >= today - 90
    }.toSet()

    /** Reminders to show today. [alreadySent] holds keys of reminders delivered earlier. */
    fun build(subs: List<SubscriptionEntity>, loans: List<LoanEntity>, today: Long, alreadySent: Set<String>): List<Reminder> {
        val out = ArrayList<Reminder>()
        for (s in subs) {
            if (s.status != SubStatus.ACTIVE || !s.reminderOn) continue
            val pre = "sub:${s.id}:${s.nextDueEpochDay}:pre"
            val amt = amountText(s.amountMinor)
            when {
                s.nextDueEpochDay == today + 1 && pre !in alreadySent -> out.add(
                    Reminder(ReminderKind.SUBSCRIPTION, s.id, s.nextDueEpochDay, pre, "Upcoming Payment Reminder",
                        "Your ${s.name} subscription of $amt is due tomorrow.", "", false),
                )
                s.nextDueEpochDay == today && pre !in alreadySent -> out.add(
                    Reminder(ReminderKind.SUBSCRIPTION, s.id, s.nextDueEpochDay, pre, "Upcoming Payment Reminder",
                        "Your ${s.name} subscription of $amt is due today.", "", false),
                )
                s.nextDueEpochDay < today -> {
                    val key = "sub:${s.id}:${s.nextDueEpochDay}:late:$today"
                    if (key !in alreadySent) out.add(
                        Reminder(ReminderKind.SUBSCRIPTION, s.id, s.nextDueEpochDay, key, "Payment overdue",
                            "Your ${s.name} subscription of $amt is overdue. Mark it as paid once it is done.", "", true),
                    )
                }
            }
        }
        for (l in loans) {
            if (l.status != LoanStatus.ACTIVE || !l.reminderOn) continue
            val pre = "emi:${l.id}:${l.nextDueEpochDay}:pre"
            val amt = amountText(l.emiMinor)
            when {
                l.nextDueEpochDay == today + 1 && pre !in alreadySent -> out.add(
                    Reminder(ReminderKind.EMI, l.id, l.nextDueEpochDay, pre, "EMI Reminder", "Your $amt EMI is due tomorrow.", l.name, false),
                )
                l.nextDueEpochDay == today && pre !in alreadySent -> out.add(
                    Reminder(ReminderKind.EMI, l.id, l.nextDueEpochDay, pre, "EMI Reminder", "Your $amt EMI is due today.", l.name, false),
                )
                l.nextDueEpochDay < today -> {
                    val key = "emi:${l.id}:${l.nextDueEpochDay}:late:$today"
                    if (key !in alreadySent) out.add(
                        Reminder(ReminderKind.EMI, l.id, l.nextDueEpochDay, key, "EMI overdue",
                            "Your $amt EMI is overdue. Mark it as paid once it is done.", l.name, true),
                    )
                }
            }
        }
        return out
    }
}

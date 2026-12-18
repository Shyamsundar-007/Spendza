package com.spendza.app

import com.spendza.app.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class ScheduleTest {
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day).toEpochDay()

    @Test fun monthEndClampsWithoutDrifting() {
        val a = d(2025, 1, 31)
        assertEquals(d(2025, 2, 28), BillSchedule.nextAfter(a, BillFreq.MONTHLY, a))
        assertEquals(d(2025, 3, 31), BillSchedule.nextAfter(a, BillFreq.MONTHLY, d(2025, 2, 28)))
        assertEquals(d(2025, 4, 30), BillSchedule.nextAfter(a, BillFreq.MONTHLY, d(2025, 3, 31)))
    }

    @Test fun leapYearYearlyBilling() {
        val a = d(2024, 2, 29)
        assertEquals(d(2025, 2, 28), BillSchedule.nextAfter(a, BillFreq.YEARLY, a))
        assertEquals(d(2028, 2, 29), BillSchedule.nextAfter(a, BillFreq.YEARLY, d(2027, 2, 28)))
    }

    @Test fun dateBeforeAnchorReturnsAnchor() {
        val a = d(2025, 6, 10)
        assertEquals(a, BillSchedule.nextAfter(a, BillFreq.MONTHLY, d(2025, 1, 1)))
        assertEquals(a, BillSchedule.firstOnOrAfter(a, BillFreq.MONTHLY, d(2025, 1, 1)))
    }

    @Test fun betweenListsOccurrences() {
        val a = d(2025, 1, 15)
        assertEquals(
            listOf(d(2025, 2, 15), d(2025, 3, 15), d(2025, 4, 15)),
            BillSchedule.between(a, BillFreq.MONTHLY, d(2025, 2, 1), d(2025, 4, 30)),
        )
        assertEquals(listOf(a), BillSchedule.between(a, BillFreq.MONTHLY, a, a))
        assertTrue(BillSchedule.between(a, BillFreq.YEARLY, d(2025, 2, 1), d(2025, 12, 31)).isEmpty())
    }

    @Test fun equivalentsKeepBillingFrequency() {
        assertEquals(19_900L, BillSchedule.monthlyEquivalent(19_900, BillFreq.MONTHLY))
        assertEquals(10_000L, BillSchedule.monthlyEquivalent(120_000, BillFreq.YEARLY))
        assertEquals(238_800L, BillSchedule.yearlyEquivalent(19_900, BillFreq.MONTHLY))
        assertEquals(120_000L, BillSchedule.yearlyEquivalent(120_000, BillFreq.YEARLY))
    }

    @Test fun missedPaymentsCounted() {
        val a = d(2025, 1, 10)
        assertEquals(0, BillSchedule.missedCount(a, BillFreq.MONTHLY, a, a))
        assertEquals(1, BillSchedule.missedCount(a, BillFreq.MONTHLY, a, d(2025, 1, 11)))
        assertEquals(3, BillSchedule.missedCount(a, BillFreq.MONTHLY, a, d(2025, 3, 20)))
    }

    private fun sub(id: Long, name: String, amt: Long, freq: BillFreq, next: Long, status: SubStatus = SubStatus.ACTIVE, rem: Boolean = true) =
        SubscriptionEntity(id = id, name = name, amountMinor = amt, freq = freq, anchorEpochDay = next, nextDueEpochDay = next, categoryId = 1, status = status, reminderOn = rem)

    private fun loan(id: Long, name: String, out: Long, emi: Long, next: Long, status: LoanStatus = LoanStatus.ACTIVE, rem: Boolean = true) =
        LoanEntity(id = id, name = name, originalMinor = out, outstandingMinor = out, emiMinor = emi, freq = BillFreq.MONTHLY, anchorEpochDay = next,
            nextDueEpochDay = next, startEpochDay = next, categoryId = 1, status = status, reminderOn = rem)

    @Test fun subscriptionsAreNeverDebt() {
        val subs = listOf(sub(1, "Netflix", 19_900, BillFreq.MONTHLY, 100), sub(2, "Prime", 149_900, BillFreq.YEARLY, 100))
        val loans = listOf(loan(1, "Bike", 5_000_000, 450_000, 100))
        assertEquals(19_900L + 12_492L, ObligationMath.subscriptionMonthly(subs))
        assertEquals(19_900L * 12 + 149_900L, ObligationMath.subscriptionYearly(subs))
        assertEquals(5_000_000L, ObligationMath.totalOutstanding(loans))
        assertEquals(450_000L, ObligationMath.loanMonthly(loans))
        assertEquals(0L, ObligationMath.totalOutstanding(emptyList()))
    }

    @Test fun cancelledPausedAndClosedAreExcluded() {
        val subs = listOf(sub(1, "A", 10_000, BillFreq.MONTHLY, 1, SubStatus.PAUSED), sub(2, "B", 10_000, BillFreq.MONTHLY, 1, SubStatus.CANCELLED))
        val loans = listOf(loan(1, "Old", 100_000, 10_000, 1, LoanStatus.CLOSED))
        assertEquals(0L, ObligationMath.subscriptionMonthly(subs))
        assertEquals(0L, ObligationMath.loanMonthly(loans))
        assertEquals(0L, ObligationMath.totalOutstanding(loans))
    }

    @Test fun reminderTextsMatchSpec() {
        val today = d(2025, 5, 9)
        val r = Reminders.build(
            listOf(sub(1, "Netflix", 19_900, BillFreq.MONTHLY, today + 1)),
            listOf(loan(2, "Bike loan", 5_000_000, 450_000, today + 1)), today, emptySet(),
        )
        assertEquals(2, r.size)
        val s = r.first { it.kind == ReminderKind.SUBSCRIPTION }
        assertEquals("Upcoming Payment Reminder", s.title)
        assertEquals("Your Netflix subscription of \u20B9199 is due tomorrow.", s.body)
        val e = r.first { it.kind == ReminderKind.EMI }
        assertEquals("EMI Reminder", e.title)
        assertEquals("Your \u20B94,500 EMI is due tomorrow.", e.body)
    }

    @Test fun noDuplicateOrDisabledOrInactiveReminders() {
        val today = d(2025, 5, 9)
        val s = sub(1, "Netflix", 19_900, BillFreq.MONTHLY, today + 1)
        val first = Reminders.build(listOf(s), emptyList(), today, emptySet())
        assertEquals(1, first.size)
        assertTrue(Reminders.build(listOf(s), emptyList(), today, setOf(first[0].key)).isEmpty())
        assertTrue(Reminders.build(listOf(s.copy(reminderOn = false)), emptyList(), today, emptySet()).isEmpty())
        assertTrue(Reminders.build(listOf(s.copy(status = SubStatus.CANCELLED)), emptyList(), today, emptySet()).isEmpty())
        assertTrue(Reminders.build(listOf(s.copy(status = SubStatus.PAUSED)), emptyList(), today, emptySet()).isEmpty())
        assertTrue(Reminders.build(emptyList(), listOf(loan(1, "L", 1000, 100, today + 1, LoanStatus.CLOSED)), today, emptySet()).isEmpty())
        assertTrue(Reminders.build(listOf(s.copy(nextDueEpochDay = today + 5)), emptyList(), today, emptySet()).isEmpty())
    }

    @Test fun overdueGetsOneReminderPerDay() {
        val today = d(2025, 5, 9)
        val s = sub(1, "Netflix", 19_900, BillFreq.MONTHLY, today - 3)
        val r = Reminders.build(listOf(s), emptyList(), today, emptySet())
        assertEquals(1, r.size)
        assertTrue(r[0].overdue)
        assertTrue(Reminders.build(listOf(s), emptyList(), today, setOf(r[0].key)).isEmpty())
        assertEquals(1, Reminders.build(listOf(s), emptyList(), today + 1, setOf(r[0].key)).size)
    }

    @Test fun dueTodayStillRemindsWhenTomorrowWasMissed() {
        val today = d(2025, 5, 9)
        val r = Reminders.build(listOf(sub(1, "Netflix", 19_900, BillFreq.MONTHLY, today)), emptyList(), today, emptySet())
        assertEquals("Your Netflix subscription of \u20B9199 is due today.", r[0].body)
    }

    @Test fun unpaidCommitmentsAreForecastOnlyAndNotDoubleCounted() {
        val ym = YearMonth.of(2025, 5)
        val s = sub(1, "Netflix", 19_900, BillFreq.MONTHLY, d(2025, 5, 20))
        val l = loan(1, "Bike", 5_000_000, 450_000, d(2025, 5, 25))
        val c = ObligationMath.unpaidInMonth(listOf(s), listOf(l), ym)
        assertEquals(19_900L, c.subscriptionsMinor)
        assertEquals(450_000L, c.emisMinor)
        // after both are paid their nextDue moves to June, so nothing remains for May
        val paid = ObligationMath.unpaidInMonth(listOf(s.copy(nextDueEpochDay = d(2025, 6, 20))), listOf(l.copy(nextDueEpochDay = d(2025, 6, 25))), ym)
        assertEquals(0L, paid.total)
    }

    @Test fun loanCommitmentNeverExceedsBalance() {
        val l = loan(1, "Tiny", 100_000, 450_000, d(2025, 5, 25))
        assertEquals(100_000L, ObligationMath.unpaidInMonth(emptyList(), listOf(l), YearMonth.of(2025, 5)).emisMinor)
    }
}

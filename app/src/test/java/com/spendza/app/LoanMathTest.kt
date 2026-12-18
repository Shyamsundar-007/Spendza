package com.spendza.app

import com.spendza.app.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import kotlin.math.abs

class LoanMathTest {
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day).toEpochDay()

    @Test fun reducingBalanceEmiMatchesFormula() {
        // Rs 1,00,000 at 12% p.a. for 12 months is Rs 8,884.88 per month.
        val emi = LoanMath.emi(10_000_000, 12.0, 12)
        assertTrue("emi=$emi", abs(emi - 888_488L) <= 2)
        assertEquals(833_334L, LoanMath.emi(10_000_000, 0.0, 12))
    }

    @Test fun firstPaymentSplitsInterestAndPrincipal() {
        val s = LoanMath.split(InterestType.REDUCING, 10_000_000, 10_000_000, 12.0, BillFreq.MONTHLY, 888_488)
        assertEquals(100_000L, s.interestMinor)
        assertEquals(788_488L, s.principalMinor)
    }

    @Test fun reducingLoanAmortisesToZero() {
        val sim = LoanMath.simulate(10_000_000, 10_000_000, InterestType.REDUCING, 12.0, BillFreq.MONTHLY, 888_488)
        assertTrue(sim.finished)
        assertTrue("periods=${sim.periods}", sim.periods in 12..13)
        assertTrue("interest=${sim.totalInterestMinor}", sim.totalInterestMinor in 661_000..663_500)
        assertEquals(10_000_000L + sim.totalInterestMinor, sim.totalPaidMinor)
    }

    @Test fun flatRateInterestIsFixedOnOriginal() {
        val sim = LoanMath.simulate(10_000_000, 10_000_000, InterestType.FLAT, 10.0, BillFreq.MONTHLY, 916_667)
        assertTrue(sim.finished)
        assertEquals(12, sim.periods)
        assertTrue("interest=${sim.totalInterestMinor}", sim.totalInterestMinor in 999_900..1_000_100)
    }

    @Test fun missingInterestIsTreatedAsZero() {
        val sim = LoanMath.simulate(1_000_000, 1_000_000, InterestType.NONE, null, BillFreq.MONTHLY, 100_000)
        assertTrue(sim.finished)
        assertEquals(10, sim.periods)
        assertEquals(0L, sim.totalInterestMinor)
    }

    @Test fun paymentBelowInterestNeverFinishes() {
        val sim = LoanMath.simulate(10_000_000, 10_000_000, InterestType.REDUCING, 12.0, BillFreq.MONTHLY, 50_000)
        assertFalse(sim.finished)
    }

    @Test fun yearlyLoanUsesAnnualRate() {
        val sim = LoanMath.simulate(10_000_000, 10_000_000, InterestType.REDUCING, 10.0, BillFreq.YEARLY, 6_000_000)
        assertTrue(sim.finished)
        assertEquals(2, sim.periods)
        // year 1 interest 10% of 1,00,000 = 10,000; balance 50,000 after paying 60,000 principal part 50,000
        assertTrue(sim.totalInterestMinor in 1_100_000..1_600_000)
    }

    private fun input(id: Long, bal: Long, emi: Long, pct: Double?, next: Long, today: Long = d(2025, 1, 1)) =
        LoanInput(id, "L$id", bal, bal, emi, BillFreq.MONTHLY, pct, if (pct == null) InterestType.NONE else InterestType.REDUCING, next, next)

    @Test fun debtFreeIsNotTotalDividedByEmi() {
        // Rs 10,00,000 at 12% with Rs 20,000 EMI: naive 50 months, true is about 70
        val today = d(2025, 1, 1)
        val plan = DebtPlanner.plan(listOf(input(1, 100_000_000, 2_000_000, 12.0, d(2025, 2, 1))), today)
        assertTrue(plan.allFinished)
        assertTrue("periods=${plan.outcomes[0].periods}", plan.outcomes[0].periods in 69..71)
        assertFalse(plan.approximate)
    }

    @Test fun extraPaymentsShortenTimeAndSaveInterest() {
        val today = d(2025, 1, 1)
        val loans = listOf(input(1, 100_000_000, 2_000_000, 12.0, d(2025, 2, 1)))
        val base = DebtPlanner.plan(loans, today)
        val extra = DebtPlanner.plan(loans, today, extraMonthlyMinor = 200_000)
        assertTrue(extra.allFinished)
        assertTrue(extra.outcomes[0].periods < base.outcomes[0].periods)
        assertTrue(extra.totalInterestMinor < base.totalInterestMinor)
        assertTrue(extra.debtFreeEpochDay!! < base.debtFreeEpochDay!!)
    }

    @Test fun multipleLoansTrackIndividualAndFinalDates() {
        val today = d(2025, 1, 1)
        val a = input(1, 6_000_000, 1_000_000, null, d(2025, 2, 1))   // 6 months, no interest
        val b = input(2, 24_000_000, 1_000_000, null, d(2025, 2, 1))  // 24 months
        val plan = DebtPlanner.plan(listOf(a, b), today)
        assertEquals(6, plan.outcomes[0].periods)
        assertEquals(24, plan.outcomes[1].periods)
        assertEquals(plan.outcomes[1].completionEpochDay, plan.debtFreeEpochDay)
        assertEquals(d(2027, 1, 1), plan.debtFreeEpochDay)
        assertTrue(plan.approximate)
        assertEquals(0L, plan.totalInterestMinor)
    }

    @Test fun extraMoneyGoesToHighestInterestLoanFirst() {
        val today = d(2025, 1, 1)
        val low = input(1, 10_000_000, 500_000, 6.0, d(2025, 2, 1))
        val high = input(2, 10_000_000, 500_000, 24.0, d(2025, 2, 1))
        val av = DebtPlanner.plan(listOf(low, high), today, 500_000, Strategy.AVALANCHE)
        val sn = DebtPlanner.plan(listOf(low, high), today, 500_000, Strategy.SNOWBALL)
        assertTrue(av.totalInterestMinor <= sn.totalInterestMinor)
        val none = DebtPlanner.plan(listOf(low, high), today)
        assertTrue(av.totalInterestMinor < none.totalInterestMinor)
    }

    @Test fun impossibleRepaymentIsNotGivenADate() {
        val plan = DebtPlanner.plan(listOf(input(1, 100_000_000, 500_000, 12.0, d(2025, 2, 1))), d(2025, 1, 1))
        assertFalse(plan.allFinished)
        assertNull(plan.debtFreeEpochDay)
        assertNull(plan.monthsToDebtFree)
    }

    @Test fun noLoansMeansNothingToPlan() {
        val plan = DebtPlanner.plan(emptyList(), d(2025, 1, 1))
        assertTrue(plan.allFinished)
        assertNull(plan.debtFreeEpochDay)
    }
}

package com.spendza.app

import com.spendza.app.data.*
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Property checks for the debt simulation over many generated loans.
 * Assumptions: monthly rate = annual / 12, yearly loans use the annual rate; flat interest is charged on the original
 * amount every period; a missing rate or "no interest" type is interest free; the plan stops after 100 years.
 */
class DebtSimulationTest {
    private val today = LocalDate.of(2025, 6, 20).toEpochDay()
    private val rnd = java.util.Random(42)

    private data class Case(val bal: Long, val orig: Long, val emi: Long, val rate: Double?, val type: InterestType, val freq: BillFreq)

    private fun case(): Case {
        val orig = 1_000_00L + (rnd.nextDouble() * 2_000_000_00L).toLong()
        val bal = 1L + (rnd.nextDouble() * orig).toLong()
        val emi = orig / (2 + rnd.nextInt(120)) + 1
        val rate = if (rnd.nextInt(5) == 0) null else if (rnd.nextInt(8) == 0) 0.0 else rnd.nextInt(3600) / 100.0
        return Case(bal, orig, emi, rate, InterestType.entries[rnd.nextInt(3)], if (rnd.nextInt(6) == 0) BillFreq.YEARLY else BillFreq.MONTHLY)
    }

    private fun input(id: Long, c: Case, due: LocalDate = LocalDate.of(2025, 7, 5)) =
        LoanInput(id, "L$id", c.bal, c.orig, c.emi, c.freq, c.rate, c.type, due.toEpochDay(), due.toEpochDay())

    @Test fun balanceNeverGoesNegativeAndPaymentsAddUp() = repeat(2000) {
        val c = case()
        var bal = c.bal
        var n = 0
        while (bal > 0 && n < 1200) {
            val s = LoanMath.split(c.type, bal, c.orig, c.rate, c.freq, c.emi)
            assertTrue("$c", s.interestMinor >= 0 && s.principalMinor >= 0 && s.totalMinor <= c.emi)
            assertTrue("$c", s.principalMinor <= bal)
            if (s.principalMinor == 0L) break
            bal -= s.principalMinor
            n++
        }
        assertTrue("$c", bal >= 0)
    }

    @Test fun clearedLoansPayExactlyBalancePlusInterest() = repeat(2000) {
        val c = case()
        val s = LoanMath.simulate(c.bal, c.orig, c.type, c.rate, c.freq, c.emi)
        if (s.finished) assertEquals("$c", c.bal + s.totalInterestMinor, s.totalPaidMinor)
        assertTrue("$c", s.periods <= 1200)
    }

    @Test fun planPaysExactlyBalancePlusInterestWithAndWithoutExtra() = repeat(600) {
        val cs = List(1 + rnd.nextInt(4)) { case() }
        val loans = cs.mapIndexed { n, c -> input(n + 1L, c) }
        for (extra in listOf(0L, 100_00L + rnd.nextInt(50_000_00))) {
            val p = DebtPlanner.plan(loans, today, extra)
            p.outcomes.forEachIndexed { n, o ->
                assertTrue("$cs", o.interestMinor >= 0)
                assertTrue("overpaid $cs", o.paidMinor <= loans[n].balanceMinor + o.interestMinor)
                if (o.finished) assertEquals("$cs extra $extra", loans[n].balanceMinor + o.interestMinor, o.paidMinor)
            }
        }
    }

    @Test fun extraPaymentNeverMakesThingsWorse() = repeat(1500) {
        val cs = List(1 + rnd.nextInt(4)) { case() }
        val loans = cs.mapIndexed { n, c -> input(n + 1L, c) }
        val extra = 100_00L + rnd.nextInt(50_000_00)
        for (strategy in Strategy.entries) {
            val base = DebtPlanner.plan(loans, today)
            val more = DebtPlanner.plan(loans, today, extra, strategy)
            if (base.allFinished) {
                assertTrue("$cs", more.allFinished)
                assertTrue("$cs extra $extra", more.totalInterestMinor <= base.totalInterestMinor)
                assertTrue("$cs extra $extra", more.monthsToDebtFree!! <= base.monthsToDebtFree!!)
            }
        }
    }

    @Test fun flatInterestIsChargedOnTheOriginalAmount() {
        val flat = LoanMath.simulate(100_000_00, 100_000_00, InterestType.FLAT, 12.0, BillFreq.MONTHLY, 10_000_00)
        val reducing = LoanMath.simulate(100_000_00, 100_000_00, InterestType.REDUCING, 12.0, BillFreq.MONTHLY, 10_000_00)
        assertEquals(flat.periods * 1_000_00L, flat.totalInterestMinor)
        assertTrue(flat.totalInterestMinor > reducing.totalInterestMinor)
    }

    @Test fun zeroAndMissingRatesAreInterestFreeAndTheLastPaymentIsPartial() {
        for ((rate, type) in listOf(null to InterestType.REDUCING, 0.0 to InterestType.REDUCING, 10.0 to InterestType.NONE)) {
            val s = LoanMath.simulate(1_050_00, 1_050_00, type, rate, BillFreq.MONTHLY, 500_00)
            assertTrue(s.finished)
            assertEquals(3, s.periods)
            assertEquals(0L, s.totalInterestMinor)
            assertEquals(1_050_00L, s.totalPaidMinor)
        }
    }

    @Test fun yearlyLoanUsesTheAnnualRateOncePerYear() {
        val c = Case(100_000_00, 100_000_00, 60_000_00, 10.0, InterestType.REDUCING, BillFreq.YEARLY)
        val p = DebtPlanner.plan(listOf(input(1, c)), today)
        assertEquals(2, p.outcomes[0].periods)
        assertEquals(10_000_00L + 5_000_00L, p.totalInterestMinor)
        assertEquals(LocalDate.of(2026, 7, 5).toEpochDay(), p.debtFreeEpochDay)
    }

    @Test fun uncoveredInterestIsReportedAsUncleared() {
        val c = Case(1_000_000_00, 1_000_000_00, 1_00, 24.0, InterestType.REDUCING, BillFreq.MONTHLY)
        assertFalse(LoanMath.simulate(c.bal, c.orig, c.type, c.rate, c.freq, c.emi).finished)
        val p = DebtPlanner.plan(listOf(input(1, c)), today)
        assertFalse(p.allFinished)
        assertNull(p.debtFreeEpochDay)
        assertNull(p.monthsToDebtFree)
    }

    @Test fun planStopsAtTheHorizon() {
        val c = Case(10_000_000_00, 10_000_000_00, 1_00, null, InterestType.NONE, BillFreq.MONTHLY)
        val p = DebtPlanner.plan(listOf(input(1, c)), today)
        assertFalse(p.allFinished)
        assertTrue(p.outcomes[0].periods <= 1200)
    }

    @Test fun completionDatesFollowMonthEndBilling() {
        val c = Case(3_000_00, 3_000_00, 1_000_00, null, InterestType.NONE, BillFreq.MONTHLY)
        val p = DebtPlanner.plan(listOf(input(1, c, LocalDate.of(2025, 12, 31))), today)
        assertEquals(LocalDate.of(2026, 2, 28).toEpochDay(), p.debtFreeEpochDay)
    }
}

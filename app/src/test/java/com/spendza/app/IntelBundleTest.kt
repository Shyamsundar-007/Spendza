package com.spendza.app

import com.spendza.app.data.BillFreq
import com.spendza.app.data.InterestType
import com.spendza.app.data.IntelBundleBuilder
import com.spendza.app.data.IntelInput
import com.spendza.app.data.Intelligence
import com.spendza.app.data.LoanEntity
import com.spendza.app.data.LoanStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class IntelBundleTest {
    private val today = LocalDate.of(2026, 12, 19)
    private val day = today.toEpochDay()

    private fun input(loans: List<LoanEntity> = emptyList()) =
        IntelInput(emptyList(), emptyList(), emptyList(), emptyList(), loans, today)

    private fun loan(id: Long, status: LoanStatus, outstanding: Long) = LoanEntity(
        id = id, name = "Loan $id", originalMinor = outstanding, outstandingMinor = outstanding, emiMinor = 1_000_000L,
        freq = BillFreq.MONTHLY, annualRateBps = 1000, interestType = InterestType.REDUCING,
        anchorEpochDay = day + 10, nextDueEpochDay = day + 10, startEpochDay = day - 20, status = status, categoryId = 1L,
    )

    @Test fun emptyInputGivesEmptyStatesWithoutCrashing() {
        val b = IntelBundleBuilder.build(input(), emptySet())
        assertFalse(b.health.enoughData)
        assertFalse(b.daily.hasBudget)
        assertFalse(b.prediction.enoughData)
        assertTrue(b.alerts.isEmpty())
        assertTrue(b.recurring.isEmpty())
        assertNull(b.debtPlan)
        assertEquals(0, b.activeLoans)
        assertEquals(0L, b.outstandingMinor)
    }

    @Test fun closedLoansAreNotCountedAsDebt() {
        val b = IntelBundleBuilder.build(input(listOf(loan(1, LoanStatus.ACTIVE, 10_000_000L), loan(2, LoanStatus.CLOSED, 5_000_000L))), emptySet())
        assertEquals(1, b.activeLoans)
        assertEquals(10_000_000L, b.outstandingMinor)
        assertNotNull(b.debtPlan)
    }

    @Test fun debtPlanFinishesWhenEmiCoversInterest() {
        val plan = IntelBundleBuilder.build(input(listOf(loan(1, LoanStatus.ACTIVE, 10_000_000L))), emptySet()).debtPlan!!
        assertTrue(plan.allFinished)
        assertTrue((plan.monthsToDebtFree ?: -1) in 9..12)
    }

    @Test fun bundleMatchesTheIndividualFunctions() {
        val i = input(listOf(loan(1, LoanStatus.ACTIVE, 10_000_000L)))
        val b = IntelBundleBuilder.build(i, emptySet())
        assertEquals(Intelligence.dailyLimit(i), b.daily)
        assertEquals(Intelligence.prediction(i), b.prediction)
        assertEquals(Intelligence.healthScore(i), b.health)
        assertEquals(Intelligence.categoryAlerts(i), b.alerts)
    }
}

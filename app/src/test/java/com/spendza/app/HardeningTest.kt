package com.spendza.app

import androidx.biometric.BiometricManager
import com.spendza.app.data.*
import org.junit.Assert.*
import org.junit.Test
import java.security.GeneralSecurityException
import java.time.LocalDate
import java.time.YearMonth
import kotlin.system.measureTimeMillis

class HardeningTest {
    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day).toEpochDay()

    // ---- amount parsing (regression: BigDecimal.toLong() used to wrap around on overflow) ----
    @Test fun moneyParseRejectsValuesThatWouldOverflowALong() {
        assertNull(Money.parse("184467440737095516.17"))
        assertNull(Money.parse("99999999999999999999999"))
        assertNull(Money.parse("1000000000.00"))
    }

    @Test fun moneyParseBoundariesAndInvalidInput() {
        assertEquals(99_999_999_999L, Money.parse("999999999.99"))
        assertEquals(12_345_678L, Money.parse("1,23,456.78"))
        assertEquals(1200L, Money.parse("12."))
        assertEquals(5000L, Money.parse("  50 "))
        listOf("", "0", "0.00", "-5", "abc", "1.234", ".5", "1e5", "1 000").forEach { assertNull("'$it'", Money.parse(it)) }
    }

    // ---- duplicate guard (regression: a failed save must not swallow the retry) ----
    @Test fun duplicateGuardLetsARetryThroughAfterForget() {
        var now = 1_000L
        val g = DuplicateGuard(3_000L) { now }
        assertFalse(g.isDuplicate("a"))
        g.forget("a")
        now += 100
        assertFalse(g.isDuplicate("a"))
        now += 100
        assertTrue(g.isDuplicate("a"))
    }

    // ---- reminder bookkeeping (regression: late keys were pruned the moment they were stored) ----
    @Test fun sentReminderKeysArePrunedByTheirRealDate() {
        val kept = Reminders.pruneSent(
            setOf("sub:1:1000:pre", "sub:1:800:pre", "emi:2:100:late:1000", "emi:2:100:late:800", "garbage"), 1000L,
        )
        assertEquals(setOf("sub:1:1000:pre", "emi:2:100:late:1000", "garbage"), kept)
    }

    @Test fun reminderIsRaisedAcrossTheNewYearBoundaryExactlyOnce() {
        val s = SubscriptionEntity(
            id = 1, name = "Netflix", amountMinor = 19_900, freq = BillFreq.MONTHLY,
            anchorEpochDay = d(2026, 1, 1), nextDueEpochDay = d(2026, 1, 1), categoryId = 1, reminderOn = true,
        )
        val r = Reminders.build(listOf(s), emptyList(), d(2025, 12, 31), emptySet())
        assertEquals(1, r.size)
        assertTrue(r[0].body.contains("due tomorrow"))
        assertTrue(Reminders.build(listOf(s), emptyList(), d(2025, 12, 31), setOf(r[0].key)).isEmpty())
    }

    // ---- app lock policy (regression: removing the screen lock used to lock the user out of their data) ----
    @Test fun lockIsOnlyAbandonedWhenAuthenticationCanNeverSucceed() {
        assertTrue(LockPolicy.lockIsUnrecoverable(BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED))
        assertTrue(LockPolicy.lockIsUnrecoverable(BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE))
        assertFalse(LockPolicy.lockIsUnrecoverable(BiometricManager.BIOMETRIC_SUCCESS))
        assertFalse(LockPolicy.lockIsUnrecoverable(BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE))
        assertFalse(LockPolicy.lockIsUnrecoverable(BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED))
    }

    // ---- month rollover while the app stays alive ----
    @Test fun monthFollowsTheCalendarOnlyWhenTheUserWasOnTheCurrentMonth() {
        val jan = YearMonth.of(2026, 1); val feb = YearMonth.of(2026, 2); val mar = YearMonth.of(2026, 3)
        assertEquals(feb, MonthRoll.next(jan, jan, feb))
        assertEquals(mar, MonthRoll.next(mar, jan, feb))
        assertEquals(jan, MonthRoll.next(jan, jan, jan))
    }

    // ---- backup encryption ----
    @Test fun backupCryptoRoundTripWrongPasswordTamperingAndTruncation() {
        val plain = "{\"version\":2}".toByteArray()
        val pw = "pw123".toCharArray()
        val enc = BackupCrypto.encrypt(plain, pw)
        assertTrue(BackupCrypto.isEncrypted(enc))
        assertFalse(BackupCrypto.isEncrypted(plain))
        assertArrayEquals(plain, BackupCrypto.decrypt(enc, pw))
        assertFalse(enc.contentEquals(BackupCrypto.encrypt(plain, pw)))
        assertThrows(GeneralSecurityException::class.java) { BackupCrypto.decrypt(enc, "wrong".toCharArray()) }
        val tampered = enc.copyOf()
        tampered[tampered.size - 1] = (tampered[tampered.size - 1].toInt() xor 1).toByte()
        assertThrows(GeneralSecurityException::class.java) { BackupCrypto.decrypt(tampered, pw) }
        assertThrows(GeneralSecurityException::class.java) { BackupCrypto.decrypt(enc.copyOf(9), pw) }
        assertThrows(GeneralSecurityException::class.java) { BackupCrypto.decrypt(enc.copyOf(40), pw) }
    }

    // ---- date boundaries ----
    @Test fun scheduleHandlesMonthEndsLeapYearsAndYearBoundaries() {
        val jan31 = d(2025, 1, 31)
        assertEquals(d(2025, 2, 28), BillSchedule.occurrence(jan31, BillFreq.MONTHLY, 1))
        assertEquals(d(2025, 3, 31), BillSchedule.occurrence(jan31, BillFreq.MONTHLY, 2))
        assertEquals(d(2025, 3, 31), BillSchedule.nextAfter(jan31, BillFreq.MONTHLY, d(2025, 2, 28)))
        assertEquals(
            listOf(d(2025, 1, 31), d(2025, 2, 28), d(2025, 3, 31), d(2025, 4, 30)),
            BillSchedule.between(jan31, BillFreq.MONTHLY, d(2025, 1, 1), d(2025, 4, 30)),
        )
        val dec15 = d(2025, 12, 15)
        assertEquals(d(2026, 1, 15), BillSchedule.nextAfter(dec15, BillFreq.MONTHLY, dec15))
        assertEquals(dec15, BillSchedule.firstOnOrAfter(dec15, BillFreq.MONTHLY, dec15))
        val leap = d(2024, 2, 29)
        assertEquals(d(2025, 2, 28), BillSchedule.occurrence(leap, BillFreq.YEARLY, 1))
        assertEquals(d(2028, 2, 29), BillSchedule.occurrence(leap, BillFreq.YEARLY, 4))
    }

    // ---- loan arithmetic invariants ----
    @Test fun loanSimulationConservesMoneyAcrossSizesAndRates() {
        listOf(
            Triple(10_000_000L, 12.0, 24), Triple(50_000_000L, 8.5, 60), Triple(123_456_789L, 0.0, 36),
            Triple(99_999_999_999L, 12.0, 360), Triple(100L, 18.0, 3),
        ).forEach { (p, rate, n) ->
            val emi = LoanMath.emi(p, rate, n)
            val sim = LoanMath.simulate(p, p, InterestType.REDUCING, rate, BillFreq.MONTHLY, emi)
            assertTrue("finished $p $rate $n", sim.finished)
            assertTrue("periods ${sim.periods} for $n", sim.periods in (n - 1)..(n + 1))
            assertEquals("paid = principal + interest for $p $rate $n", p + sim.totalInterestMinor, sim.totalPaidMinor)
        }
    }

    @Test fun anEmiThatDoesNotCoverTheInterestNeverFinishes() {
        val s = LoanMath.simulate(10_000_000L, 10_000_000L, InterestType.REDUCING, 36.0, BillFreq.MONTHLY, 100_000L)
        assertFalse(s.finished)
    }

    // ---- large dataset ----
    @Test fun intelligenceHandlesAThirtyThousandTransactionHistoryQuickly() {
        val today = LocalDate.of(2026, 12, 19)
        val cats = DefaultCategories.build().mapIndexed { i, c -> c.copy(id = i + 1L) }
        val ids = cats.map { it.id }
        val txs = (0 until 30_000).map { i ->
            TransactionEntity(
                id = i + 1L, type = if (i % 9 == 0) TxType.INCOME else TxType.EXPENSE,
                amountMinor = 5_000L + (i * 37L) % 400_000L, categoryId = ids[i % ids.size],
                epochDay = today.toEpochDay() - (i % 420), note = "note ${i % 50}",
            )
        }
        val budgets = listOf(BudgetEntity(ids[0], 5_000_000L), BudgetEntity(ids[1], 2_000_000L))
        val input = IntelInput(txs, cats, budgets, emptyList(), emptyList(), today)
        val ms = measureTimeMillis { IntelBundleBuilder.build(input, emptySet()) }
        assertTrue("took $ms ms", ms < 15_000)
    }
}

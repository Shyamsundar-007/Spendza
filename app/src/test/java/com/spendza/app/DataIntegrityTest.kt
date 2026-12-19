package com.spendza.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spendza.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataIntegrityTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var ob: ObligationRepository
    private var bills = 0L
    private val today = LocalDate.of(2025, 3, 10).toEpochDay()

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db)
        ob = ObligationRepository(db)
        runBlocking { repo.ensureDefaults(); bills = db.categoryDao().getAll().first { it.name == "Bills" }.id }
    }

    @After fun tearDown() { db.close() }

    private fun sub() = SubscriptionEntity(
        name = "Netflix", amountMinor = 19_900, freq = BillFreq.MONTHLY, anchorEpochDay = today, nextDueEpochDay = today, categoryId = bills,
    )

    private fun loan() = LoanEntity(
        name = "Bike loan", originalMinor = 10_000_000, outstandingMinor = 10_000_000, emiMinor = 888_488, freq = BillFreq.MONTHLY,
        annualRateBps = 1200, interestType = InterestType.REDUCING, anchorEpochDay = today, nextDueEpochDay = today,
        startEpochDay = today, categoryId = bills,
    )

    private fun bad(block: suspend () -> Unit) {
        assertThrows(IllegalArgumentException::class.java) { runBlocking { block() } }
    }

    // ---- restore must be idempotent and must not corrupt payment history ----
    @Test fun restoringTheSameBackupTwiceDoesNotDuplicateOrCorruptAnything() = runBlocking {
        val sid = ob.addSubscription(sub()); ob.markSubscriptionPaid(sid, today)
        val lid = ob.addLoan(loan()); ob.payLoan(lid, today)
        val saved = BackupCodec.decode(repo.backupJson())
        repo.restore(saved)
        repo.restore(saved)
        val after = BackupCodec.decode(repo.backupJson())
        assertEquals(saved.transactions.sortedBy { it.id }, after.transactions.sortedBy { it.id })
        assertEquals(saved.subscriptions.sortedBy { it.id }, after.subscriptions.sortedBy { it.id })
        assertEquals(saved.subscriptionPayments.sortedBy { it.id }, after.subscriptionPayments.sortedBy { it.id })
        assertEquals(saved.loans.sortedBy { it.id }, after.loans.sortedBy { it.id })
        assertEquals(saved.loanPayments.sortedBy { it.id }, after.loanPayments.sortedBy { it.id })
        assertEquals(saved.categories.size, after.categories.size)
        val l = after.loans.single()
        val p = after.loanPayments.single()
        assertEquals(l.originalMinor - p.principalMinor, l.outstandingMinor)
        assertEquals(p.balanceAfterMinor, l.outstandingMinor)
        // After a restore the paid cycle must stay paid: paying again is refused and nothing is added.
        assertEquals(PayResult.TOO_EARLY, ob.payLoan(l.id, today))
        assertEquals(PayResult.TOO_EARLY, ob.markSubscriptionPaid(after.subscriptions.single().id, today))
        assertEquals(2, db.transactionDao().getAll().size)
    }

    @Test fun largeBackupRoundTripKeepsEveryRecord() = runBlocking {
        val cat = db.categoryDao().getAll().first().id
        val list = (1..5000).map {
            TransactionEntity(type = TxType.EXPENSE, amountMinor = 100L + it, categoryId = cat, epochDay = today - (it % 300), note = "n$it")
        }
        db.transactionDao().insertAll(list)
        val data = BackupCodec.decode(repo.backupJson())
        assertEquals(5000, data.transactions.size)
        repo.restore(data)
        val all = db.transactionDao().getAll()
        assertEquals(5000, all.size)
        assertEquals(data.transactions.sumOf { it.amountMinor }, all.sumOf { it.amountMinor })
    }

    @Test fun emptyDatabaseExportsAndBacksUpCleanly() = runBlocking {
        assertEquals("Date,Type,Category,Amount,Note\n", repo.csv())
        val data = BackupCodec.decode(repo.backupJson())
        assertTrue(data.transactions.isEmpty() && data.subscriptions.isEmpty() && data.loans.isEmpty())
        assertTrue(data.categories.isNotEmpty())
        repo.restore(data)
        assertTrue(db.transactionDao().getAll().isEmpty())
    }

    // ---- invalid input ----
    @Test fun invalidInputsAreRejectedWithoutWritingAnything() {
        bad { repo.saveTransaction(TransactionEntity(type = TxType.EXPENSE, amountMinor = 0, categoryId = bills, epochDay = today, note = "")) }
        bad { repo.saveTransaction(TransactionEntity(type = TxType.EXPENSE, amountMinor = Money.MAX_MINOR + 1, categoryId = bills, epochDay = today, note = "")) }
        bad { repo.setBudget(bills, 0) }
        bad { ob.addSubscription(sub().copy(amountMinor = 0)) }
        bad { ob.addSubscription(sub().copy(name = "  ")) }
        bad { ob.addSubscription(sub().copy(name = "x".repeat(61))) }
        bad { ob.addLoan(loan().copy(outstandingMinor = loan().originalMinor + 1)) }
        bad { ob.addLoan(loan().copy(outstandingMinor = 0)) }
        bad { ob.addLoan(loan().copy(annualRateBps = 10_001)) }
        bad { ob.addLoan(loan().copy(tenurePeriods = 0)) }
        bad { ob.addLoan(loan().copy(emiMinor = 0)) }
        bad { ob.addLoan(loan().copy(endEpochDay = today - 1)) }
        runBlocking {
            assertTrue(db.transactionDao().getAll().isEmpty())
            assertTrue(db.subscriptionDao().getAll().isEmpty())
            assertTrue(db.loanDao().getAll().isEmpty())
            assertTrue(db.budgetDao().getAll().isEmpty())
        }
    }

    // ---- unusual user actions ----
    @Test fun threeOverdueCyclesArePaidOneAtATimeThenTheNextIsTooEarly() = runBlocking {
        val sid = ob.addSubscription(sub().copy(anchorEpochDay = today - 65, nextDueEpochDay = today - 65))
        val results = (1..4).map { ob.markSubscriptionPaid(sid, today) }
        assertEquals(listOf(PayResult.PAID, PayResult.PAID, PayResult.PAID, PayResult.TOO_EARLY), results)
        assertEquals(3, db.subscriptionDao().getAllPayments().map { it.dueEpochDay }.toSet().size)
        assertEquals(3, db.transactionDao().getAll().size)
    }

    @Test fun paymentsFarInTheFutureAreRefused() = runBlocking {
        val sid = ob.addSubscription(sub().copy(anchorEpochDay = today + 30, nextDueEpochDay = today + 30))
        assertEquals(PayResult.TOO_EARLY, ob.markSubscriptionPaid(sid, today))
        assertTrue(db.transactionDao().getAll().isEmpty())
    }

    @Test fun pausedSubscriptionCannotBePaidAndResumingDoesNotBackBill() = runBlocking {
        val sid = ob.addSubscription(sub().copy(anchorEpochDay = today - 65, nextDueEpochDay = today - 65))
        ob.setSubscriptionStatus(sid, SubStatus.PAUSED, today)
        assertEquals(PayResult.NOT_ACTIVE, ob.markSubscriptionPaid(sid, today))
        ob.setSubscriptionStatus(sid, SubStatus.ACTIVE, today)
        assertTrue(db.subscriptionDao().get(sid)!!.nextDueEpochDay >= today)
        assertTrue(db.transactionDao().getAll().isEmpty())
    }

    @Test fun lastEmiIsClampedToTheRemainingBalanceAndClosesTheLoan() = runBlocking {
        val lid = ob.addLoan(loan().copy(outstandingMinor = 50_000))
        assertEquals(PayResult.PAID, ob.payLoan(lid, today))
        val l = db.loanDao().get(lid)!!
        val p = db.loanDao().getAllPayments().single()
        assertEquals(0L, l.outstandingMinor)
        assertEquals(LoanStatus.CLOSED, l.status)
        assertEquals(50_000L, p.principalMinor)
        assertEquals(500L, p.interestMinor)
        assertEquals(50_500L, db.transactionDao().getAll().single().amountMinor)
        assertEquals(PayResult.NOT_ACTIVE, ob.payLoan(lid, today))
    }

    @Test fun emiPaidOnTheLastDayOfTheYearRollsToJanuary() = runBlocking {
        val dec31 = LocalDate.of(2025, 12, 31).toEpochDay()
        val lid = ob.addLoan(loan().copy(anchorEpochDay = dec31, nextDueEpochDay = dec31, startEpochDay = dec31))
        assertEquals(PayResult.PAID, ob.payLoan(lid, dec31))
        assertEquals(LocalDate.of(2026, 1, 31).toEpochDay(), db.loanDao().get(lid)!!.nextDueEpochDay)
    }
}

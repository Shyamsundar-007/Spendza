package com.spendza.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spendza.app.data.*
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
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
class BackupObligationsTest {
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

    private fun seed() = runBlocking {
        val sid = ob.addSubscription(SubscriptionEntity(name = "Netflix", amountMinor = 19_900, freq = BillFreq.MONTHLY, anchorEpochDay = 0, nextDueEpochDay = today, categoryId = bills))
        ob.markSubscriptionPaid(sid, today)
        val lid = ob.addLoan(
            LoanEntity(
                name = "Bike loan", originalMinor = 10_000_000, outstandingMinor = 10_000_000, emiMinor = 888_488, freq = BillFreq.MONTHLY,
                annualRateBps = 1200, anchorEpochDay = 0, nextDueEpochDay = today, startEpochDay = today, categoryId = bills,
            ),
        )
        ob.payLoan(lid, today)
    }

    private fun snapshot() = runBlocking { BackupCodec.decode(repo.backupJson()) }

    @Test fun backupContainsSubscriptionsLoansAndPayments() {
        seed()
        val d = snapshot()
        assertEquals(1, d.subscriptions.size)
        assertEquals(1, d.subscriptionPayments.size)
        assertEquals(1, d.loans.size)
        assertEquals(1, d.loanPayments.size)
        assertEquals(2, d.transactions.size)
    }

    @Test fun encodeDecodeRoundTripIsLossless() {
        seed()
        val d = snapshot()
        assertEquals(d, BackupCodec.decode(BackupCodec.encode(d)))
    }

    @Test fun restoreReplacesObligationsWithTheBackup() = runBlocking {
        seed()
        val saved = snapshot()
        ob.deleteSubscription(saved.subscriptions.single().id)
        ob.addLoan(saved.loans.single().copy(id = 0, name = "Extra loan"))
        repo.restore(saved)
        val after = snapshot()
        assertEquals(saved.subscriptions.sortedBy { it.id }, after.subscriptions.sortedBy { it.id })
        assertEquals(saved.subscriptionPayments.sortedBy { it.id }, after.subscriptionPayments.sortedBy { it.id })
        assertEquals(saved.loans.sortedBy { it.id }, after.loans.sortedBy { it.id })
        assertEquals(saved.loanPayments.sortedBy { it.id }, after.loanPayments.sortedBy { it.id })
        assertEquals(saved.transactions.size, after.transactions.size)
    }

    @Test fun version1BackupsStillRestoreWithoutObligations() = runBlocking {
        seed()
        val o = JSONObject(repo.backupJson())
        o.put("version", 1)
        listOf("subscriptions", "subscriptionPayments", "loans", "loanPayments").forEach { o.remove(it) }
        val d = BackupCodec.decode(o.toString())
        assertTrue(d.subscriptions.isEmpty() && d.loans.isEmpty())
        repo.restore(d)
        assertTrue(db.subscriptionDao().getAll().isEmpty())
        assertTrue(db.loanDao().getAll().isEmpty())
    }

    @Test fun exportWipeImportRestoresEveryRecord() = runBlocking {
        seed()
        val before = snapshot()
        val json = repo.backupJson()
        repo.restore(BackupData(emptyList(), emptyList(), emptyList(), emptyList()))
        repo.restore(BackupCodec.decode(json))
        assertEquals(before, snapshot())
    }

    @Test fun failedRestoreLeavesExistingDataUntouched() = runBlocking {
        seed()
        val before = snapshot()
        val broken = before.copy(subscriptions = before.subscriptions + before.subscriptions)
        assertTrue(runCatching { repo.restore(broken) }.isFailure)
        assertEquals(before, snapshot())
    }

    @Test fun failureAtTheVeryLastRestoreStepRollsEverythingBack() = runBlocking {
        seed()
        val before = snapshot()
        val exploding = object : AbstractList<BudgetEntity>() {
            override val size = 1
            override fun get(index: Int): BudgetEntity = throw IllegalStateException("interrupted")
        }
        val replacement = BackupData(before.categories, emptyList(), exploding, emptyList())
        assertTrue(runCatching { repo.restore(replacement) }.isFailure)
        assertEquals(before, snapshot())
    }

    @Test fun recordsTheAppItselfProducesPassTheStricterRestoreChecks() = runBlocking {
        seed()
        val cid = snapshot().categories.first { it.kind == TxType.EXPENSE }.id
        val first = java.time.LocalDate.of(1900, 1, 1).toEpochDay()
        val last = java.time.LocalDate.of(2100, 12, 31).toEpochDay()
        repo.saveTransaction(TransactionEntity(type = TxType.EXPENSE, amountMinor = 1, categoryId = cid, epochDay = first))
        repo.saveTransaction(TransactionEntity(type = TxType.EXPENSE, amountMinor = Money.MAX_MINOR, categoryId = cid, epochDay = last))
        for (type in InterestType.values()) {
            val id = ob.addLoan(
                LoanEntity(name = "L $type", originalMinor = 100_000, outstandingMinor = 100_000, emiMinor = 100, annualRateBps = 10_000,
                    interestType = type, freq = BillFreq.YEARLY, anchorEpochDay = 20_000, nextDueEpochDay = 20_000, startEpochDay = first,
                    endEpochDay = last, tenurePeriods = 1200, categoryId = cid),
            )
            ob.payLoan(id, today = 20_000)
        }
        val produced = snapshot()
        assertEquals(produced, BackupCodec.decode(repo.backupJson()))
    }

    @Test fun paymentForMissingSubscriptionIsRejected() {
        val o = JSONObject(repo.let { runBlocking { it.backupJson() } })
        o.put(
            "subscriptionPayments",
            JSONArray().put(JSONObject().put("id", 1).put("subscriptionId", 999).put("due", 1).put("paid", 1).put("amount", 100).put("transactionId", JSONObject.NULL)),
        )
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode(o.toString()) }
    }

    @Test fun csvListsSubscriptionsAndLoans() = runBlocking {
        seed()
        val csv = repo.csv()
        assertTrue(csv.contains("\nSubscriptions\n"))
        assertTrue(csv.contains("Netflix"))
        assertTrue(csv.contains("\nLoans and EMIs\n"))
        assertTrue(csv.contains("Bike loan"))
    }
}

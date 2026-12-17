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
class RepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db)
        runBlocking { repo.ensureDefaults() }
    }

    @After fun tearDown() { db.close() }

    private fun cat(name: String) = runBlocking { db.categoryDao().getAll().first { it.name == name } }
    private fun allTx() = runBlocking { db.transactionDao().getAll() }

    @Test fun defaultsSeededExactlyOnce() = runBlocking {
        repo.ensureDefaults()
        val all = db.categoryDao().getAll()
        assertEquals(14, all.size)
        assertEquals(11, all.count { it.kind == TxType.EXPENSE })
        assertEquals(setOf("Regular Income", "Gift", "Pocket Money"), all.filter { it.kind == TxType.INCOME }.map { it.name }.toSet())
    }

    @Test fun addEditDeleteTransaction() = runBlocking {
        val food = cat("Food")
        repo.saveTransaction(TransactionEntity(type = TxType.EXPENSE, amountMinor = 25_000, categoryId = food.id, epochDay = 100))
        var all = allTx()
        assertEquals(1, all.size)
        repo.saveTransaction(all[0].copy(amountMinor = 30_000, note = "edited"))
        all = allTx()
        assertEquals(1, all.size)
        assertEquals(30_000, all[0].amountMinor)
        assertEquals("edited", all[0].note)
        repo.deleteTransaction(all[0])
        assertTrue(allTx().isEmpty())
    }

    @Test fun undoRestoresSameRecord() = runBlocking {
        val food = cat("Food")
        repo.saveTransaction(TransactionEntity(type = TxType.EXPENSE, amountMinor = 100, categoryId = food.id, epochDay = 1))
        val t = allTx().single()
        repo.deleteTransaction(t)
        repo.restoreTransaction(t)
        assertEquals(t.id, allTx().single().id)
    }

    @Test fun rejectsInvalidAmounts() {
        val food = cat("Food")
        listOf(0L, -5L, Money.MAX_MINOR + 1).forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { repo.saveTransaction(TransactionEntity(type = TxType.EXPENSE, amountMinor = bad, categoryId = food.id, epochDay = 1)) }
            }
        }
        assertTrue(allTx().isEmpty())
    }

    @Test fun deletingCustomCategoryReassignsTransactions() = runBlocking {
        repo.saveCategory(CategoryEntity(name = "Pets", iconKey = "pets", color = 0xFF111111, kind = TxType.EXPENSE))
        val pets = cat("Pets")
        repo.saveTransaction(TransactionEntity(type = TxType.EXPENSE, amountMinor = 500, categoryId = pets.id, epochDay = 1))
        repo.setBudget(pets.id, 10_000)
        assertTrue(repo.deleteCategory(pets.id))
        assertEquals(cat("Other").id, allTx().single().categoryId)
        assertTrue(db.budgetDao().getAll().isEmpty())
    }

    @Test fun defaultCategoriesCannotBeDeleted() = runBlocking {
        assertFalse(repo.deleteCategory(cat("Food").id))
        assertEquals(14, db.categoryDao().getAll().size)
    }

    @Test fun recurringGeneratesEachOccurrenceOnce() = runBlocking {
        val today = LocalDate.of(2026, 12, 17)
        repo.addRecurring(
            RecurringEntity(type = TxType.EXPENSE, amountMinor = 9_900, categoryId = cat("Bills").id, freq = Freq.DAILY, startEpochDay = today.minusDays(4).toEpochDay()),
        )
        repo.processRecurring(today)
        repo.processRecurring(today)
        assertEquals(5, allTx().size)
        // A user-deleted occurrence is not resurrected.
        repo.deleteTransaction(allTx().first())
        repo.processRecurring(today)
        assertEquals(4, allTx().size)
        repo.processRecurring(today.plusDays(1))
        assertEquals(5, allTx().size)
    }

    @Test fun backupRoundTripRestoresEverything() = runBlocking {
        repo.saveTransaction(TransactionEntity(type = TxType.INCOME, amountMinor = 700_000, categoryId = cat("Gift").id, epochDay = 5, note = "hello, \"world\""))
        repo.setBudget(OVERALL_BUDGET_ID, 4_000_000)
        val json = repo.backupJson()
        val data = BackupCodec.decode(json)
        repo.saveTransaction(TransactionEntity(type = TxType.EXPENSE, amountMinor = 1, categoryId = cat("Food").id, epochDay = 6))
        repo.restore(data)
        val all = allTx()
        assertEquals(1, all.size)
        assertEquals("hello, \"world\"", all[0].note)
        assertEquals(4_000_000, db.budgetDao().getAll().single().amountMinor)
        assertEquals(14, db.categoryDao().getAll().size)
    }

    @Test fun corruptBackupIsRejectedBeforeAnythingChanges() {
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode("not json") }
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode("{\"app\":\"Other\"}") }
    }

    @Test fun encryptedBackupNeedsCorrectPassword() {
        val plain = "secret data".toByteArray()
        val enc = BackupCrypto.encrypt(plain, "hunter2".toCharArray())
        assertTrue(BackupCrypto.isEncrypted(enc))
        assertArrayEquals(plain, BackupCrypto.decrypt(enc, "hunter2".toCharArray()))
        assertThrows(java.security.GeneralSecurityException::class.java) { BackupCrypto.decrypt(enc, "wrong".toCharArray()) }
    }

    @Test fun csvQuotesAndNeutralisesFormulas() = runBlocking {
        repo.saveTransaction(TransactionEntity(type = TxType.EXPENSE, amountMinor = 12_345, categoryId = cat("Food").id, epochDay = LocalDate.of(2026, 12, 1).toEpochDay(), note = "=HYPERLINK(\"x\"),a"))
        val csv = repo.csv().trim().lines()
        assertEquals("Date,Type,Category,Amount,Note", csv[0])
        assertEquals("2026-12-01,Expense,Food,123.45,\"'=HYPERLINK(\"\"x\"\"),a\"", csv[1])
    }

    @Test fun legacySampleRowsRemovableAndRealDataKept() = runBlocking {
        repo.saveTransaction(TransactionEntity(type = TxType.EXPENSE, amountMinor = 100, categoryId = cat("Food").id, epochDay = 1))
        db.transactionDao().insertAll(listOf(TransactionEntity(type = TxType.EXPENSE, amountMinor = 500, categoryId = cat("Food").id, epochDay = 2, note = "old demo", isSample = true)))
        assertEquals(1, allTx().count { it.isSample })
        repo.removeSample()
        assertEquals(1, allTx().size)
        assertFalse(allTx().any { it.isSample })
    }

    @Test fun freshDatabaseHasNoTransactionsAfterSetup() = runBlocking {
        repo.ensureDefaults()
        assertEquals(0, allTx().size)
        assertEquals(0, db.budgetDao().getAll().size)
    }
}

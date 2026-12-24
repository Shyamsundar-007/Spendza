package com.spendza.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spendza.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CsvImportTest {
    private val open = mutableListOf<AppDatabase>()

    private fun fresh(): AppDatabase {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        runBlocking { Repository(db).ensureDefaults() }
        return db.also { open += it }
    }

    @After fun close() { open.forEach { it.close() } }

    private fun filled(): AppDatabase = fresh().also { db ->
        runBlocking {
            val repo = Repository(db)
            repo.saveCategory(CategoryEntity(name = "Chai, \"snacks\"", iconKey = "food", color = 1L, kind = TxType.EXPENSE))
            val custom = db.categoryDao().getAll().first { it.name.startsWith("Chai") }
            val income = db.categoryDao().getAll().first { it.name == "Income" }
            val tx = TransactionEntity(type = TxType.EXPENSE, amountMinor = 12_345, categoryId = custom.id, epochDay = 20_000, note = "=1+1, \"two\" ₹")
            repo.saveTransaction(tx)
            repo.saveTransaction(tx)
            repo.saveTransaction(TransactionEntity(type = TxType.INCOME, amountMinor = 5_000_000, categoryId = income.id, epochDay = 20_001, note = ""))
            db.subscriptionDao().insert(SubscriptionEntity(name = "Music", amountMinor = 11_900, freq = BillFreq.MONTHLY, anchorEpochDay = 20_100, nextDueEpochDay = 20_100, categoryId = custom.id))
            db.loanDao().insert(LoanEntity(name = "Car", originalMinor = 9_000_000, outstandingMinor = 4_000_000, emiMinor = 300_000, freq = BillFreq.MONTHLY, annualRateBps = 1050, anchorEpochDay = 20_100, nextDueEpochDay = 20_100, startEpochDay = 19_000, categoryId = custom.id))
        }
    }

    @Test fun exportThenImportIntoAnEmptyApp() = runBlocking {
        val csv = Repository(filled()).csv()
        val target = fresh()
        assertEquals(CsvResult(3, 1, 1, 0), CsvImport.merge(target, CsvImport.parse(csv)))
        assertEquals(csv, Repository(target).csv())
    }

    @Test fun importingAgainOrOverTheSameDataAddsNothing() = runBlocking {
        val source = filled()
        val data = CsvImport.parse(Repository(source).csv())
        assertEquals(CsvResult(0, 0, 0, 5), CsvImport.merge(source, data))
        val target = fresh()
        CsvImport.merge(target, data)
        assertEquals(CsvResult(0, 0, 0, 5), CsvImport.merge(target, data))
    }

    @Test fun acceptsSpreadsheetResaves() {
        val d = CsvImport.parse("\uFEFFDate,Type,Category,Amount,Note,,\r\n24/12/2026,expense,Food,\"1,250.5\",lunch,,\r\n,,,,,,\r\n")
        assertEquals(125_050L, d.transactions.single().minor)
    }

    @Test fun badFilesLeaveTheDatabaseUntouched() {
        val db = filled()
        val before = runBlocking { Repository(db).csv() }
        val head = "Date,Type,Category,Amount,Note\n2026-01-01,Expense,Food,10,ok\n"
        for (bad in listOf(
            "", "hello", head + "2026-13-01,Expense,Food,10,x\n", head + "2026-01-01,Expense,Food,-5,x\n",
            head + "2026-01-01,Expense,Food\n", head + "2026-01-01,Expense,,10,x\n", head + "2026-01-01,Expense,Food,10,\"cut",
        )) {
            val e = runCatching { runBlocking { CsvImport.merge(db, CsvImport.parse(bad)) } }.exceptionOrNull()
            assertTrue(bad, e is IllegalArgumentException)
        }
        assertEquals(before, runBlocking { Repository(db).csv() })
    }

    @Test fun emptyDatabaseRoundTripsBothFormats() = runBlocking {
        val db = fresh()
        assertEquals(CsvResult(0, 0, 0, 0), CsvImport.merge(db, CsvImport.parse(Repository(db).csv())))
        assertTrue(BackupCodec.decode(Repository(db).backupJson()).transactions.isEmpty())
    }
}

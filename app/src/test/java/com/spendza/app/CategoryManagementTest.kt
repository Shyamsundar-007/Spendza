package com.spendza.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CategoryManagementTest {
    private lateinit var ctx: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    private val expenseDefaults = listOf(
        "Food", "Groceries", "Shopping", "Transport", "Entertainment", "Bills", "Health", "Education", "Travel", "Personal Care",
    )

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db)
        runBlocking { repo.ensureDefaults() }
    }

    @After fun tearDown() { db.close() }

    private fun all() = runBlocking { db.categoryDao().getAll() }
    private fun names(kind: TxType, keepId: Long? = null) = CategoryPicker.options(all(), kind, keepId).map { it.name }
    private fun newCat(name: String, kind: TxType) = runBlocking {
        repo.saveCategory(CategoryEntity(name = name, iconKey = "wallet", color = 0xFF111111, kind = kind))
    }

    // ---- ordering and the Add tile ----

    @Test fun pickerShowsTheTenDefaultsInOrderAndHidesOther() {
        assertEquals(expenseDefaults, names(TxType.EXPENSE))
        assertTrue("the Other row must stay in the database", all().any { it.name == "Other" && it.isDefault })
    }

    @Test fun pickerKeepsOtherOnlyForATransactionThatAlreadyUsesIt() {
        val other = all().first { it.name == "Other" }
        assertEquals(expenseDefaults + "Other", names(TxType.EXPENSE, keepId = other.id))
    }

    @Test fun customExpenseCategoriesFollowTheDefaultsInCreationOrder() {
        newCat("Fitness", TxType.EXPENSE); newCat("Pets", TxType.EXPENSE); newCat("Gifts", TxType.EXPENSE)
        assertEquals(expenseDefaults + listOf("Fitness", "Pets", "Gifts"), names(TxType.EXPENSE))
    }

    @Test fun customIncomeCategoriesFollowTheDefaultsInCreationOrder() {
        newCat("Freelance", TxType.INCOME); newCat("Dividends", TxType.INCOME)
        assertEquals(listOf("Income", "Gift", "Pocket Money", "Freelance", "Dividends"), names(TxType.INCOME))
    }

    @Test fun interleavedCreationKeepsEachKindsOwnOrderAndTheKindsStaySeparate() {
        newCat("A", TxType.EXPENSE); newCat("B", TxType.INCOME); newCat("C", TxType.EXPENSE)
        assertEquals(expenseDefaults + listOf("A", "C"), names(TxType.EXPENSE))
        assertEquals(listOf("Income", "Gift", "Pocket Money", "B"), names(TxType.INCOME))
    }

    @Test fun addIsNeverACategory() {
        listOf("Add", "+ Add", "  add ", "+add", "ADD").forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) { newCat(bad, TxType.EXPENSE) }
        }
        assertTrue(all().none { CategoryPicker.isReservedName(it.name) })
        assertEquals(14, all().size)
        assertFalse(CategoryPicker.isReservedName("Address"))
        assertFalse(CategoryPicker.isReservedName("Add-ons"))
    }

    @Test fun renamingACategoryToAddIsRejectedButRecolouringStillWorks() = runBlocking {
        newCat("Fitness", TxType.EXPENSE)
        val f = all().first { it.name == "Fitness" }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.saveCategory(f.copy(name = "Add")) } }
        repo.saveCategory(f.copy(color = 0xFF222222))
        assertEquals(0xFF222222, all().first { it.id == f.id }.color)
    }

    // ---- Income rename ----

    @Test fun freshInstallSeedsIncomeNotRegularIncomeAndNeverDuplicates() = runBlocking {
        repo.ensureDefaults(); repo.ensureDefaults()
        val inc = all().filter { it.kind == TxType.INCOME }
        assertEquals(listOf("Income", "Gift", "Pocket Money"), inc.map { it.name })
        assertTrue(all().none { it.name == "Regular Income" })
        val d = inc.first()
        assertEquals("payments", d.iconKey)
        assertEquals(0xFF1F4D3A, d.color)
        assertTrue(d.isDefault)
        assertEquals(0, d.sortOrder)
        assertEquals(14, all().size)
    }

    // The JVM has no SQLCipher library, so these migration tests use a plain file database.
    private fun fileDb(name: String): AppDatabase {
        com.spendza.app.data.DbVault.requireForNewData = false
        return try { AppDatabase.build(ctx, name) } finally { com.spendza.app.data.DbVault.requireForNewData = true }
    }

    /** Turns a database created by this version into what a version-2 install looks like on disk. */
    private fun makeItLookLikeVersion2(name: String) {
        val sq = SQLiteDatabase.openDatabase(ctx.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            sq.execSQL("UPDATE categories SET name = 'Regular Income' WHERE isDefault = 1 AND kind = 'INCOME' AND name = 'Income'")
            sq.execSQL("PRAGMA user_version = 2")
        } finally { sq.close() }
    }

    @Test fun migrationRenamesRegularIncomeInPlaceAndKeepsEveryTransactionLinked() {
        val name = "mig-rename.db"
        ctx.deleteDatabase(name)
        var incomeId = 0L
        var txCount = 0
        var before: Map<Long, Long> = emptyMap()
        val d1 = fileDb(name)
        runBlocking {
            val r = Repository(d1); r.ensureDefaults()
            val inc = d1.categoryDao().getAll().first { it.name == "Income" }
            val food = d1.categoryDao().getAll().first { it.name == "Food" }
            incomeId = inc.id
            r.saveTransaction(TransactionEntity(type = TxType.INCOME, amountMinor = 5_000_000, categoryId = inc.id, epochDay = 100))
            r.saveTransaction(TransactionEntity(type = TxType.INCOME, amountMinor = 1_000_000, categoryId = inc.id, epochDay = 101, note = "bonus"))
            r.saveTransaction(TransactionEntity(type = TxType.EXPENSE, amountMinor = 25_000, categoryId = food.id, epochDay = 102))
            val txs = d1.transactionDao().getAll()
            txCount = txs.size
            before = Stats.categoryTotals(txs, Long.MIN_VALUE, Long.MAX_VALUE, TxType.INCOME).toMap()
        }
        d1.close()
        makeItLookLikeVersion2(name)

        val d2 = fileDb(name) // Room sees version 2 and must run MIGRATION_2_3
        runBlocking {
            val cats = d2.categoryDao().getAll()
            assertEquals(14, cats.size)
            assertEquals(1, cats.count { it.kind == TxType.INCOME && it.name == "Income" })
            assertTrue(cats.none { it.name == "Regular Income" })
            val inc = cats.first { it.id == incomeId }
            assertEquals("Income", inc.name)
            assertEquals("payments", inc.iconKey)
            assertEquals(0xFF1F4D3A, inc.color)
            assertTrue(inc.isDefault)
            assertEquals(0, inc.sortOrder)
            val txs = d2.transactionDao().getAll()
            assertEquals(txCount, txs.size)
            assertEquals(2, txs.count { it.categoryId == incomeId })
            assertEquals(before, Stats.categoryTotals(txs, Long.MIN_VALUE, Long.MAX_VALUE, TxType.INCOME).toMap())
            assertTrue("every transaction must reference a real category", txs.all { t -> cats.any { it.id == t.categoryId } })
        }
        d2.close()
        ctx.deleteDatabase(name)
    }

    @Test fun migrationRenamesAClashingCustomIncomeCategoryInsteadOfCreatingADuplicate() {
        val name = "mig-clash.db"
        ctx.deleteDatabase(name)
        var customId = 0L
        val d1 = fileDb(name)
        runBlocking {
            val r = Repository(d1); r.ensureDefaults()
            r.saveCategory(CategoryEntity(name = "Income", iconKey = "wallet", color = 0xFF111111, kind = TxType.INCOME))
            customId = d1.categoryDao().getAll().first { !it.isDefault && it.name == "Income" }.id
            r.saveTransaction(TransactionEntity(type = TxType.INCOME, amountMinor = 777, categoryId = customId, epochDay = 5))
        }
        d1.close()
        makeItLookLikeVersion2(name)
        val d2 = fileDb(name)
        runBlocking {
            val cats = d2.categoryDao().getAll()
            assertEquals(1, cats.count { it.kind == TxType.INCOME && it.name.equals("Income", ignoreCase = true) })
            assertTrue(cats.first { it.isDefault && it.kind == TxType.INCOME && it.sortOrder == 0 }.name == "Income")
            assertEquals("Income (" + customId + ")", cats.first { it.id == customId }.name)
            assertEquals(customId, d2.transactionDao().getAll().single().categoryId)
        }
        d2.close()
        ctx.deleteDatabase(name)
    }

    @Test fun migrationSqlChangesNothingOnAFreshDatabase() {
        val before = all().map { it.id to it.name }
        MIGRATION_2_3_SQL.forEach { db.openHelper.writableDatabase.execSQL(it) }
        assertEquals(before, all().map { it.id to it.name })
    }

    @Test fun oldBackupsRestoreWithIncomeAndKeepTheirTransactions() {
        val legacy = DefaultCategories.build().mapIndexed { i, c -> c.copy(id = (i + 1).toLong()) }
            .map { if (it.name == "Income") it.copy(name = "Regular Income") else it }
        val inc = legacy.first { it.name == "Regular Income" }
        val tx = TransactionEntity(id = 1, type = TxType.INCOME, amountMinor = 700_000, categoryId = inc.id, epochDay = 50)
        val decoded = BackupCodec.decode(BackupCodec.encode(BackupData(legacy, listOf(tx), emptyList(), emptyList())))
        assertEquals("Income", decoded.categories.first { it.id == inc.id }.name)
        assertTrue(decoded.categories.none { it.name == "Regular Income" })
        assertEquals(inc.id, decoded.transactions.single().categoryId)
        runBlocking { repo.restore(decoded) }
        assertEquals(1, all().count { it.kind == TxType.INCOME && it.name == "Income" })
        assertEquals(inc.id, runBlocking { db.transactionDao().getAll() }.single().categoryId)
    }

    @Test fun legacyNameNormalisationRenamesAClashingCustomCategoryAndLeavesNewBackupsAlone() {
        val d = CategoryEntity(id = 1, name = "Regular Income", iconKey = "payments", color = 1, kind = TxType.INCOME, isDefault = true)
        val c = CategoryEntity(id = 2, name = "income", iconKey = "wallet", color = 2, kind = TxType.INCOME)
        val out = LegacyNames.normalize(listOf(d, c))
        assertEquals(listOf("Income", "Income (2)"), out.map { it.name })
        val current = listOf(d.copy(name = "Income"), c.copy(name = "Side gig"))
        assertEquals(current, LegacyNames.normalize(current))
    }

    // ---- integrity and persistence ----

    @Test fun deletingACustomIncomeCategoryMovesItsTransactionsToIncome() = runBlocking {
        newCat("Freelance", TxType.INCOME)
        val f = all().first { it.name == "Freelance" }
        repo.saveTransaction(TransactionEntity(type = TxType.INCOME, amountMinor = 4_200, categoryId = f.id, epochDay = 9))
        assertTrue(repo.deleteCategory(f.id))
        val income = all().first { it.name == "Income" }
        assertEquals(income.id, db.transactionDao().getAll().single().categoryId)
    }

    @Test fun transactionsAlwaysReferenceRealCategoriesAfterCreateAndDelete() = runBlocking {
        newCat("Fitness", TxType.EXPENSE)
        val f = all().first { it.name == "Fitness" }
        repo.saveTransaction(TransactionEntity(type = TxType.EXPENSE, amountMinor = 1_000, categoryId = f.id, epochDay = 1))
        repo.deleteCategory(f.id)
        val ids = all().map { it.id }.toSet()
        assertTrue(db.transactionDao().getAll().all { it.categoryId in ids })
        assertTrue(all().none { CategoryPicker.isReservedName(it.name) })
    }

    @Test fun customCategoriesAndTheirOrderSurviveClosingAndReopeningTheDatabase() {
        val name = "persist-cats.db"
        ctx.deleteDatabase(name)
        val d1 = fileDb(name)
        runBlocking {
            val r = Repository(d1); r.ensureDefaults()
            r.saveCategory(CategoryEntity(name = "Fitness", iconKey = "wallet", color = 1, kind = TxType.EXPENSE))
            r.saveCategory(CategoryEntity(name = "Pets", iconKey = "wallet", color = 1, kind = TxType.EXPENSE))
            r.saveCategory(CategoryEntity(name = "Freelance", iconKey = "wallet", color = 1, kind = TxType.INCOME))
        }
        d1.close()
        val d2 = fileDb(name)
        runBlocking {
            Repository(d2).ensureDefaults()
            val cats = d2.categoryDao().getAll()
            assertEquals(17, cats.size)
            assertEquals(expenseDefaults + listOf("Fitness", "Pets"), CategoryPicker.options(cats, TxType.EXPENSE).map { it.name })
            assertEquals(listOf("Income", "Gift", "Pocket Money", "Freelance"), CategoryPicker.options(cats, TxType.INCOME).map { it.name })
        }
        d2.close()
        ctx.deleteDatabase(name)
    }
}

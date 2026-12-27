package com.spendza.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendza.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException

/** Full disk and setup failures, on throwaway database names. */
@RunWith(AndroidJUnit4::class)
class StorageFailureTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private fun file(name: String) = ctx.getDatabasePath(name)
    private fun clean(name: String) {
        file(name).parentFile?.listFiles()?.filter { it.name.startsWith(name) }?.forEach { it.delete() }
        File(ctx.noBackupFilesDir, "$name.key").delete()
    }
    private val cat = CategoryEntity(1, "Food", "food", 0, TxType.EXPENSE, true, 0)
    private fun txs(n: Int) = (1..n).map { TransactionEntity(it.toLong(), TxType.EXPENSE, 100L + it, 1, 20_000, "x".repeat(200), it.toLong(), null, false) }

    @Test fun aNewInstallNeverStartsUnencrypted() {
        val name = "fail-new.db"
        clean(name)
        DbVault.failSetup = { throw IOException("keystore unavailable") }
        try {
            val e = assertThrows(DbVault.Locked::class.java) { DbVault.prepare(ctx, name) }
            assertFalse(e.hasData)
            assertFalse(file(name).exists())
        } finally { DbVault.failSetup = null }
        AppDatabase.build(ctx, name).let { db -> runBlocking { db.categoryDao().count() }; db.close() }
        assertFalse(DbVault.isPlaintext(file(name)))
        clean(name)
    }

    @Test fun existingDataStaysUsableAndUnchangedWhenSetupFails() {
        val name = "fail-old.db"
        clean(name)
        file(name).parentFile?.mkdirs()
        val bytes = "SQLite format 3\u0000".toByteArray() + ByteArray(1024)
        file(name).writeBytes(bytes)
        DbVault.failSetup = { throw IOException("keystore unavailable") }
        try { assertNull(DbVault.prepare(ctx, name)) } finally { DbVault.failSetup = null }
        assertArrayEquals(bytes, file(name).readBytes())
        clean(name)
    }

    @Test fun aDiskThatFillsDuringConversionLosesNothingAndRetries() {
        val name = "fail-full.db"
        clean(name)
        val plain = androidx.room.Room.databaseBuilder(ctx, AppDatabase::class.java, name).addMigrations(*MIGRATIONS).build()
        runBlocking { plain.categoryDao().insertAll(listOf(cat)); plain.transactionDao().insertAll(txs(200)) }
        plain.close()
        DbVault.beforeSwap = { throw IOException("No space left on device") }
        try { assertNull(DbVault.prepare(ctx, name)) } finally { DbVault.beforeSwap = null }
        assertTrue(DbVault.isPlaintext(file(name)))
        assertFalse(File(file(name).path + ".encrypting").exists())
        val db = AppDatabase.build(ctx, name)
        assertEquals(txs(200).sumOf { it.amountMinor }, runBlocking { db.transactionDao().getAll() }.sumOf { it.amountMinor })
        db.close()
        assertFalse(DbVault.isPlaintext(file(name)))
        clean(name)
    }

    @Test fun aRestoreThatFillsTheDiskRollsBack() {
        val name = "fail-restore.db"
        clean(name)
        val db = AppDatabase.build(ctx, name)
        val repo = Repository(db)
        runBlocking { db.categoryDao().insertAll(listOf(cat)); db.transactionDao().insertAll(txs(10)) }
        val before = runBlocking { db.transactionDao().getAll() }
        val sql = db.openHelper.writableDatabase
        // The cap belongs to a connection, so it is set inside a transaction: that is the one restore writes with.
        sql.beginTransaction()
        try {
            val pages = sql.query("PRAGMA page_count").use { it.moveToFirst(); it.getLong(0) }
            val cap = sql.query("PRAGMA max_page_count = $pages").use { it.moveToFirst(); it.getLong(0) }
            assertEquals(pages, cap)
            sql.setTransactionSuccessful()
        } finally { sql.endTransaction() }
        val failed = runCatching { runBlocking { repo.restore(BackupData(listOf(cat), txs(5_000), emptyList(), emptyList())) } }
        val error = failed.exceptionOrNull()
        assertTrue("the restore should run out of space, got $error", error.toString().contains("full", ignoreCase = true))
        assertEquals(before, runBlocking { db.transactionDao().getAll() })
        db.close()
        clean(name)
    }
}

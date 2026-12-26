package com.spendza.app

import android.os.Process
import android.util.Log
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendza.app.data.AppDatabase
import com.spendza.app.data.CategoryEntity
import com.spendza.app.data.DbVault
import com.spendza.app.data.MIGRATIONS
import com.spendza.app.data.TransactionEntity
import com.spendza.app.data.TxType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Runs against throwaway database names; the app's own database is only read. */
@RunWith(AndroidJUnit4::class)
class DbEncryptionTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val phase get() = InstrumentationRegistry.getArguments().getString("phase")

    private fun file(name: String) = ctx.getDatabasePath(name)
    private fun key(name: String) = File(ctx.noBackupFilesDir, "$name.key")
    private fun clean(name: String) {
        file(name).parentFile?.listFiles()?.filter { it.name.startsWith(name) }?.forEach { it.delete() }
        key(name).delete()
    }

    /** A database exactly as earlier versions of the app wrote it: no encryption. */
    private fun seedPlain(name: String, rows: Int): Pair<List<CategoryEntity>, List<TransactionEntity>> {
        clean(name)
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, name).addMigrations(*MIGRATIONS).build()
        return runBlocking {
            db.categoryDao().insertAll(listOf(CategoryEntity(1, "Food ₹ 'quoted'", "food", 0xFF00FF00, TxType.EXPENSE, true, 0)))
            db.transactionDao().insertAll(
                (1..rows).map { TransactionEntity(it.toLong(), TxType.EXPENSE, 100L + it, 1, 20_000L + it % 300, "note $it — चाय", it.toLong(), null, false) },
            )
            (db.categoryDao().getAll() to db.transactionDao().getAll()).also { db.close() }
        }
    }

    private fun read(name: String): Pair<List<CategoryEntity>, List<TransactionEntity>> {
        val db = AppDatabase.build(ctx, name)
        return runBlocking { (db.categoryDao().getAll() to db.transactionDao().getAll()).also { db.close() } }
    }

    @Test fun theAppDatabaseIsEncrypted() {
        runBlocking { AppDatabase.get(ctx).categoryDao().count() }
        // The file itself is the evidence: the status flag describes whichever database was prepared last.
        assertTrue(file("spendza.db").length() > 0)
        assertFalse(DbVault.isPlaintext(file("spendza.db")))
    }

    @Test fun anExistingDatabaseIsEncryptedWithEveryRowKept() {
        val name = "enc-migrate.db"
        val before = seedPlain(name, 500)
        assertTrue(DbVault.isPlaintext(file(name)))
        assertEquals(before, read(name))
        assertFalse(DbVault.isPlaintext(file(name)))
        assertEquals("second start", before, read(name))
        clean(name)
    }

    @Test fun aLargeHistoryMigrates() {
        val name = "enc-large.db"
        val before = seedPlain(name, 100_000)
        val start = System.currentTimeMillis()
        AppDatabase.build(ctx, name).close()
        Log.i("SpendzaPerf", "encrypting 100000 rows took ${System.currentTimeMillis() - start} ms")
        assertEquals(before, read(name))
        clean(name)
    }

    @Test fun leftoversOfAnInterruptedAttemptAreDiscarded() {
        val name = "enc-leftover.db"
        val before = seedPlain(name, 20)
        File(file(name).path + ".encrypting").writeText("half written")
        assertEquals(before, read(name))
        assertFalse(File(file(name).path + ".encrypting").exists())
        clean(name)
    }

    @Test fun aFileThatCannotBeConvertedIsLeftByteForByte() {
        val name = "enc-broken.db"
        clean(name)
        file(name).parentFile?.mkdirs()
        val bytes = "SQLite format 3\u0000".toByteArray() + ByteArray(4096) { (it % 251).toByte() }
        file(name).writeBytes(bytes)
        assertNull(DbVault.prepare(ctx, name))
        assertArrayEquals(bytes, file(name).readBytes())
        clean(name)
    }

    @Test fun aMissingKeyLocksWithoutTouchingTheDataAndSetAsideKeepsIt() {
        val name = "enc-nokey.db"
        seedPlain(name, 20)
        AppDatabase.build(ctx, name).close()
        val bytes = file(name).readBytes()
        val saved = key(name).readBytes()
        key(name).delete()
        assertThrows(DbVault.Locked::class.java) { DbVault.prepare(ctx, name) }
        assertArrayEquals(bytes, file(name).readBytes())
        key(name).writeBytes(saved.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() })
        assertThrows(DbVault.Locked::class.java) { DbVault.prepare(ctx, name) }
        assertArrayEquals(bytes, file(name).readBytes())
        DbVault.setAside(ctx, name)
        val kept = file(name).parentFile!!.listFiles()!!.single { it.name.startsWith("$name.locked-") }
        assertArrayEquals(bytes, kept.readBytes())
        clean(name)
    }

    /** Run alone: ends its own process after the encrypted copy is verified and before it replaces the original. */
    @Test fun killedBeforeTheSwap() {
        assumeTrue(phase == "kill")
        val (_, txs) = seedPlain("enc-kill.db", 200)
        File(ctx.filesDir, "enc-kill.count").writeText(txs.sumOf { it.amountMinor }.toString())
        DbVault.beforeSwap = { Process.killProcess(Process.myPid()); Thread.sleep(10_000) }
        AppDatabase.build(ctx, "enc-kill.db")
    }

    @Test fun afterTheKillEverythingIsStillThere() {
        assumeTrue(phase == "verify")
        assertTrue("the original must still be in place", DbVault.isPlaintext(file("enc-kill.db")))
        val txs = read("enc-kill.db").second
        assertEquals(200, txs.size)
        assertEquals(File(ctx.filesDir, "enc-kill.count").readText().toLong(), txs.sumOf { it.amountMinor })
        assertFalse(DbVault.isPlaintext(file("enc-kill.db")))
        clean("enc-kill.db")
    }
}

package com.spendza.app

import android.util.Log
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendza.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** 100,000 transactions on the device: backup, restore and every tab, then the earlier data is put back. */
@RunWith(AndroidJUnit4::class)
class LargeHistoryUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun hundredThousandTransactionsBackUpRestoreAndDisplay() {
        rule.startIfOnboarding()
        val db = AppDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext)
        val repo = Repository(db)
        val original = runBlocking { BackupCodec.decode(repo.backupJson()) }
        try {
            val cid = original.categories.first { it.kind == TxType.EXPENSE }.id
            val today = LocalDate.now().toEpochDay()
            val many = (1L..100_000L).map {
                TransactionEntity(id = 1_000_000 + it, type = TxType.EXPENSE, amountMinor = 100 + it % 97, categoryId = cid, epochDay = today - it % 1500, note = "bulk $it")
            }
            var t = System.currentTimeMillis()
            fun mark(label: String) { Log.i("SpendzaPerf", "$label ${System.currentTimeMillis() - t} ms"); t = System.currentTimeMillis() }
            runBlocking {
                repo.restore(original.copy(transactions = many)); mark("restore 100k")
                val json = repo.backupJson(); mark("encode 100k (${json.length} chars)")
                assertEquals(many.size, BackupCodec.decode(json).transactions.size); mark("decode 100k")
            }
            listOf("Transactions", "Analytics", "Budgets", "Intelligence", "Home").forEach {
                rule.openTab(it); rule.waitForIdle(); mark("tab $it")
            }
        } finally {
            runBlocking { repo.restore(original) }
        }
    }
}

package com.spendza.app

import com.spendza.app.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LargeHistoryTest {
    private val cat = CategoryEntity(id = 1, name = "Food", iconKey = "food", color = 0, kind = TxType.EXPENSE)
    private val txs = (1L..100_000L).map {
        TransactionEntity(id = it, type = TxType.EXPENSE, amountMinor = 1000 + it % 997, categoryId = 1, epochDay = 17_000 + it % 3650, note = "Lunch near office $it", createdAt = it)
    }
    private val data = BackupData(listOf(cat), txs, emptyList(), emptyList())

    @Test fun hundredThousandTransactionsRoundTripUnderTheSizeLimit() {
        val json = BackupCodec.encode(data)
        val size = json.toByteArray().size
        println("100k backup bytes: $size")
        assertTrue("must stay under the 25 MB restore limit", size < 25 * 1024 * 1024)
        assertEquals(data, BackupCodec.decode(json))
    }

    @Test fun truncatedBackupFromAnInterruptedWriteIsRejected() {
        val json = BackupCodec.encode(data.copy(transactions = txs.take(500)))
        for (cut in listOf(0, 1, json.length / 3, json.length - 70, json.length - 1)) {
            assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode(json.substring(0, cut)) }
        }
    }
}

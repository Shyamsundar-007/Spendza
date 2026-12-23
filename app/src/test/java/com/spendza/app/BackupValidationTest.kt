package com.spendza.app

import com.spendza.app.data.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupValidationTest {
    private val cat = CategoryEntity(id = 1, name = "Food", iconKey = "food", color = 0, kind = TxType.EXPENSE)
    private val tx = TransactionEntity(id = 1, type = TxType.EXPENSE, amountMinor = 100, categoryId = 1, epochDay = 20_000)
    private fun data(vararg t: TransactionEntity) = BackupData(listOf(cat), t.toList(), emptyList(), emptyList())
    private fun rejects(json: String) {
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode(json) }
    }

    @Test fun validDataRoundTrips() = assertEquals(data(tx), BackupCodec.decode(BackupCodec.encode(data(tx))))
    @Test fun duplicateTransactionIdsAreRejected() = rejects(BackupCodec.encode(data(tx, tx.copy(amountMinor = 200))))
    @Test fun duplicateRecurringDayIsRejected() =
        rejects(BackupCodec.encode(data(tx.copy(recurringId = 5), tx.copy(id = 2, recurringId = 5))))
    @Test fun outOfRangeDateIsRejected() = rejects(BackupCodec.encode(data(tx.copy(epochDay = Long.MAX_VALUE))))
    @Test fun duplicateBudgetsAreRejected() = rejects(
        BackupCodec.encode(data(tx).copy(budgets = listOf(BudgetEntity(1, 100), BudgetEntity(1, 200)))),
    )
    @Test fun deeplyNestedJsonIsRejected() = rejects("{\"a\":" + "[".repeat(200_000))
}

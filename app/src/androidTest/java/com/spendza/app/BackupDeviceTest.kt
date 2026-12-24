package com.spendza.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.spendza.app.data.BackupCodec
import com.spendza.app.data.BackupCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Uses Android's own org.json, which unit tests do not. Works on strings only: no files or app data are touched. */
@RunWith(AndroidJUnit4::class)
class BackupDeviceTest {
    private val v1 = """{"app":"Spendza","version":1,"exportedAt":1750000000000,"categories":[{"id":1,"name":"Food","icon":"food","color":4283215696,"kind":"EXPENSE","isDefault":true,"sortOrder":0},{"id":2,"name":"Regular Income","icon":"salary","color":4283215696,"kind":"INCOME","isDefault":true,"sortOrder":1}],"transactions":[{"id":10,"type":"EXPENSE","amount":12345,"categoryId":1,"day":20300,"note":"Tea \/ snacks ₹","createdAt":1750000000000,"recurringId":null,"sample":false},{"id":11,"type":"INCOME","amount":5000000,"categoryId":2,"day":20301,"note":"","createdAt":1750000000001,"recurringId":null,"sample":false}],"budgets":[{"categoryId":1,"amount":500000}],"recurring":[]}"""
    private val v2 = """{"app":"Spendza","version":2,"exportedAt":1750000000000,"categories":[{"id":1,"name":"Food","icon":"food","color":4283215696,"kind":"EXPENSE","isDefault":true,"sortOrder":0},{"id":2,"name":"Regular Income","icon":"salary","color":4283215696,"kind":"INCOME","isDefault":true,"sortOrder":1}],"transactions":[{"id":10,"type":"EXPENSE","amount":12345,"categoryId":1,"day":20300,"note":"Tea \/ snacks ₹","createdAt":1750000000000,"recurringId":null,"sample":false},{"id":11,"type":"INCOME","amount":5000000,"categoryId":2,"day":20301,"note":"","createdAt":1750000000001,"recurringId":null,"sample":false}],"budgets":[{"categoryId":1,"amount":500000}],"recurring":[],"subscriptions":[{"id":1,"name":"Music","amount":11900,"freq":"MONTHLY","anchor":20300,"next":20330,"method":"UPI","categoryId":1,"status":"ACTIVE","reminder":true,"createdAt":1}],"subscriptionPayments":[],"loans":[],"loanPayments":[]}"""

    private fun rejection(s: String) = runCatching { BackupCodec.decode(s) }.exceptionOrNull()?.message.orEmpty()

    @Test fun backupsFromOlderVersionsRestore() {
        for (old in listOf(v1, v2)) {
            val d = BackupCodec.decode(old)
            assertEquals(2, d.transactions.size)
            assertEquals(12345L, d.transactions[0].amountMinor)
            assertEquals("Tea / snacks ₹", d.transactions[0].note)
        }
        assertEquals(1, BackupCodec.decode(v2).subscriptions.size)
    }

    @Test fun currentBackupSurvivesEncryptionOnDevice() {
        val d = BackupCodec.decode(v2)
        val odd = d.copy(transactions = d.transactions.map { it.copy(note = "a/b \"q\" </x> 🍵 \n\t \u2028 " + '\uD83D') })
        val bytes = BackupCrypto.encrypt(BackupCodec.encode(odd).toByteArray(), "password-123".toCharArray())
        val back = BackupCodec.decode(String(BackupCrypto.decrypt(bytes, "password-123".toCharArray()), Charsets.UTF_8))
        assertEquals(odd.transactions.size, back.transactions.size)
    }

    @Test fun badFilesAreRejectedWithAReason() {
        assertTrue(rejection("").contains("empty"))
        assertTrue(rejection("Date,Type,Category,Amount,Note\n").contains("CSV"))
        assertTrue(rejection("hello").contains("not a Spendza backup"))
        assertTrue(rejection(v2.dropLast(40)).contains("damaged"))
        assertTrue(rejection(v2.replace("\"amount\":12345", "\"amount\":-1")).contains("invalid amount"))
        assertTrue(rejection(v2.replace("\"day\":20300,", "")).contains("problem in transactions"))
        val v3 = BackupCodec.encode(BackupCodec.decode(v2))
        assertTrue(rejection(v3.replace("12345", "12346")).contains("integrity"))
    }
}

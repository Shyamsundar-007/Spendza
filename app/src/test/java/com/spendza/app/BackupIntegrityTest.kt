package com.spendza.app

import com.spendza.app.data.*
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.GeneralSecurityException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupIntegrityTest {
    private val cat = CategoryEntity(id = 1, name = "Food", iconKey = "food", color = 0, kind = TxType.EXPENSE)
    private val tx = TransactionEntity(id = 1, type = TxType.EXPENSE, amountMinor = 100, categoryId = 1, epochDay = 20_000, note = "a \"quote\" / ₹")
    private val data = BackupData(listOf(cat), listOf(tx), emptyList(), emptyList())
    private fun json() = JSONObject(BackupCodec.encode(data))
    private fun rejects(o: JSONObject) {
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode(o.toString()) }
    }

    @Test fun reserialisedBackupStillPasses() = assertEquals(data, BackupCodec.decode(json().toString(2)))
    @Test fun alteredAmountIsRejected() = rejects(json().also { it.getJSONArray("transactions").getJSONObject(0).put("amount", 101) })
    @Test fun missingChecksumIsRejected() = rejects(json().also { it.remove("sha256") })
    @Test fun version2WithoutChecksumStillRestores() =
        assertEquals(data, BackupCodec.decode(json().put("version", 2).also { it.remove("sha256") }.toString()))

    @Test fun alteredEncryptedBackupIsRejected() {
        val bytes = BackupCrypto.encrypt(BackupCodec.encode(data).toByteArray(), "pw".toCharArray())
        bytes[bytes.size - 1] = (bytes.last().toInt() xor 1).toByte()
        assertThrows(GeneralSecurityException::class.java) { BackupCrypto.decrypt(bytes, "pw".toCharArray()) }
    }
}

package com.spendza.app

import com.spendza.app.data.*
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupSafetyTest {
    private val data = BackupData(
        listOf(CategoryEntity(id = 1, name = "Food", iconKey = "food", color = 0, kind = TxType.EXPENSE)),
        listOf(TransactionEntity(id = 1, type = TxType.EXPENSE, amountMinor = 100, categoryId = 1, epochDay = 20_000)),
        emptyList(), emptyList(),
    )
    private val bytes = BackupCodec.encode(data).toByteArray()

    private fun failure(open: () -> OutputStream, readBack: () -> ByteArray) =
        assertThrows(IllegalStateException::class.java) { BackupFile.writeVerified(bytes, open, readBack) }.message

    @Test fun aCompleteWriteSucceeds() {
        val out = ByteArrayOutputStream()
        BackupFile.writeVerified(bytes, { out }, { out.toByteArray() })
    }

    @Test fun aFullDiskShortFileOrUnreadableFileIsNeverSuccess() {
        val full = object : OutputStream() {
            override fun write(b: Int) = throw IOException("No space left on device")
        }
        assertEquals(BackupFile.INCOMPLETE, failure({ full }, { bytes }))
        assertEquals(BackupFile.INCOMPLETE, failure({ ByteArrayOutputStream() }, { bytes.copyOf(bytes.size / 2) }))
        assertEquals(BackupFile.INCOMPLETE, failure({ ByteArrayOutputStream() }, { throw IOException("gone") }))
    }

    @Test fun aCutOffPlainBackupIsRejected() {
        for (n in listOf(0, 1, bytes.size / 4, bytes.size / 2, bytes.size - 1)) {
            assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode(String(bytes.copyOf(n))) }
        }
    }

    @Test fun loweringTheVersionDoesNotSwitchOffTheChecksum() {
        val o = JSONObject(String(bytes)).put("version", 2)
        o.getJSONArray("transactions").getJSONObject(0).put("amount", 999)
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.decode(o.toString()) }
    }

    @Test fun anUnencryptedBackupHasToBeAskedForTwice() {
        assertEquals(BackupCrypto.PLAIN_WARNING, BackupCrypto.newPasswordProblem("", "", false))
        assertNull(BackupCrypto.newPasswordProblem("", "", true))
        assertEquals("Use at least 8 characters", BackupCrypto.newPasswordProblem("short", "short", true))
        assertEquals("Passwords don't match", BackupCrypto.newPasswordProblem("long enough", "different!", false))
        assertNull(BackupCrypto.newPasswordProblem("long enough", "long enough", false))
    }
}

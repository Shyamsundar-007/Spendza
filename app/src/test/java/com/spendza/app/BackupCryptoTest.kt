package com.spendza.app

import com.spendza.app.data.BackupCrypto
import org.junit.Assert.*
import org.junit.Test
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupCryptoTest {
    private val plain = "secret ledger ₹".toByteArray()
    private val pw = "correct horse".toCharArray()

    /** Writes a file exactly as earlier releases did (SPZB1, 150,000 iterations). */
    private fun legacy(): ByteArray {
        val salt = ByteArray(16) { it.toByte() }
        val iv = ByteArray(12) { (it + 7).toByte() }
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pw, salt, 150_000, 256)).encoded
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(raw, "AES"), GCMParameterSpec(128, iv))
        return "SPZB1".toByteArray() + salt + iv + c.doFinal(plain)
    }

    @Test fun oldEncryptedBackupsStillOpen() {
        assertTrue(BackupCrypto.isEncrypted(legacy()))
        assertArrayEquals(plain, BackupCrypto.decrypt(legacy(), pw))
    }

    @Test fun aShortPasswordFromAnOlderVersionStillOpensItsBackup() {
        val short = "abc123".toCharArray()
        assertTrue(short.size < BackupCrypto.MIN_NEW_PASSWORD)
        assertArrayEquals(plain, BackupCrypto.decrypt(BackupCrypto.encrypt(plain, short), short))
    }

    @Test fun newBackupsUseTheStrongerFormatAndRoundTrip() {
        val b = BackupCrypto.encrypt(plain, pw)
        assertEquals("SPZB2", String(b.copyOfRange(0, 5)))
        assertArrayEquals(plain, BackupCrypto.decrypt(b, pw))
    }

    @Test fun wrongPasswordDowngradedHeaderAndTruncationAreRejected() {
        val b = BackupCrypto.encrypt(plain, pw)
        assertThrows(GeneralSecurityException::class.java) { BackupCrypto.decrypt(b, "nope".toCharArray()) }
        val downgraded = b.clone().also { it[4] = '1'.code.toByte() }
        assertThrows(GeneralSecurityException::class.java) { BackupCrypto.decrypt(downgraded, pw) }
        assertThrows(GeneralSecurityException::class.java) { BackupCrypto.decrypt(b.copyOf(b.size - 3), pw) }
    }
}

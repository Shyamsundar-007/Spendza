package com.spendza.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.VisibleForTesting
import net.zetetic.database.DatabaseErrorHandler
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestOutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts the database at rest (SQLCipher). The database key is 32 random bytes, stored wrapped by an
 * Android Keystore key that never leaves the phone.
 *
 * The rule everywhere here: never delete or overwrite data that has not been proven readable somewhere else.
 *  - An existing unencrypted database is copied into a new encrypted file, compared row by row, and only then
 *    moved over the original in one atomic step. Any failure leaves the original in use, to be retried next start.
 *  - A new install never starts an unencrypted database: if encryption cannot be set up, nothing is created.
 *  - An encrypted database whose key cannot be read is reported ([Locked]) and left exactly as it is.
 */
object DbVault {
    /** [hasData] is false when this is a new install that could not set up encryption: nothing exists to lose. */
    class Locked(message: String, val hasData: Boolean = true) : IllegalStateException(message)

    /** False while the app is still using an unencrypted database because encrypting it has not succeeded. */
    @Volatile var encrypted = false
        private set

    /** Lets a test stop the process at the worst moment: after verification, before the swap. */
    @VisibleForTesting var beforeSwap: (() -> Unit)? = null

    /** Lets a test make encryption setup fail. */
    @VisibleForTesting var failSetup: (() -> Unit)? = null

    /** Only JVM tests, which cannot load the native library, turn this off. */
    @VisibleForTesting var requireForNewData = true

    private const val ALIAS = "spendza_db_key"
    private const val PLAIN_HEADER = "SQLite format 3\u0000"
    private val keepOnCorruption = DatabaseErrorHandler { _, _ -> }

    private fun keyFile(ctx: Context, name: String) = File(ctx.noBackupFilesDir, "$name.key")

    fun isPlaintext(file: File): Boolean {
        if (!file.isFile || file.length() < 16) return false
        val head = ByteArray(16)
        file.inputStream().use { if (it.read(head) != 16) return false }
        return String(head, Charsets.US_ASCII) == PLAIN_HEADER
    }

    /** True when opening [name] will first have to convert it, which can take seconds for a long history. */
    fun needsEncryption(context: Context, name: String = "spendza.db") = isPlaintext(context.getDatabasePath(name))

    /** The password to open [name] with, or null to open it unencrypted. */
    @Synchronized
    fun prepare(context: Context, name: String): ByteArray? {
        encrypted = false
        val ctx = context.applicationContext
        val db = ctx.getDatabasePath(name)
        val tmp = File(db.path + ".encrypting")
        remove(tmp) // left behind by an interrupted attempt; the original is still complete
        val exists = db.isFile && db.length() > 0
        if (exists && !isPlaintext(db)) {
            val password = try {
                System.loadLibrary("sqlcipher")
                password(readKey(ctx, name)).also { check(opens(db, it)) }
            } catch (e: Throwable) {
                throw Locked("Your data is on this phone but cannot be unlocked. Nothing has been deleted.")
            }
            encrypted = true
            return password
        }
        return try {
            System.loadLibrary("sqlcipher")
            failSetup?.invoke()
            db.parentFile?.mkdirs()
            val password = password(runCatching { readKey(ctx, name) }.getOrNull() ?: createKey(ctx, name))
            if (exists) encrypt(db, tmp, password)
            encrypted = true
            password
        } catch (e: Throwable) {
            android.util.Log.w("SpendzaDb", "Database encryption postponed: " + e.javaClass.simpleName)
            remove(tmp)
            if (!exists && requireForNewData) throw Locked("Secure storage could not be set up, so nothing has been saved.", hasData = false)
            null
        }
    }

    /** Moves a locked database and its key out of the way, keeping both, so the app can start empty. */
    @Synchronized
    fun setAside(context: Context, name: String = "spendza.db") {
        val db = context.getDatabasePath(name)
        val suffix = ".locked-" + System.currentTimeMillis()
        listOf(db, File(db.path + "-wal"), File(db.path + "-shm"), keyFile(context, name)).forEach {
            if (it.exists()) check(it.renameTo(File(it.path + suffix))) { "Could not move the old data aside" }
        }
    }

    /** Writes an unencrypted copy, for tests that compare rows across an upgrade. */
    @VisibleForTesting
    fun exportPlaintext(context: Context, name: String, out: File) {
        System.loadLibrary("sqlcipher")
        out.delete()
        val db = context.getDatabasePath(name)
        val key = password(readKey(context, name))
        val source = open(db, key)
        val version = try { source.version } finally { source.close() }
        copyInto(out, ByteArray(0), from = db, fromKey = key, version = version)
    }

    /**
     * Creates [to] and copies everything in [from] into it (SQLCipher's export). The new file is the main database
     * of the connection, so that connection is allowed to create it.
     */
    private fun copyInto(to: File, toKey: ByteArray, from: File, fromKey: ByteArray, version: Int) {
        val target = SQLiteDatabase.openOrCreateDatabase(to.path, toKey, null, keepOnCorruption)
        try {
            val path = from.path.replace("'", "''")
            val key = String(fromKey, Charsets.US_ASCII)
            val clause = if (key.isEmpty()) "''" else "\"$key\""
            target.rawExecSQL("ATTACH DATABASE '$path' AS source KEY $clause")
            target.rawExecSQL("SELECT sqlcipher_export('main', 'source')")
            target.rawExecSQL("DETACH DATABASE source")
            target.version = version // the export does not carry it over
        } finally {
            target.close()
        }
    }

    private fun open(file: File, password: ByteArray): SQLiteDatabase =
        SQLiteDatabase.openDatabase(file.path, password, null, SQLiteDatabase.OPEN_READWRITE, keepOnCorruption, null)

    private fun opens(file: File, password: ByteArray): Boolean {
        val db = open(file, password)
        return try { text(db, "SELECT count(*) FROM sqlite_master"); true } finally { db.close() }
    }

    private fun text(db: SQLiteDatabase, sql: String): String =
        db.rawQuery(sql, null as Array<String>?).use { c -> check(c.moveToFirst()); c.getString(0) }

    private fun encrypt(plain: File, tmp: File, password: ByteArray) {
        val source = open(plain, ByteArray(0))
        val version: Int
        val expected: String
        try {
            // Folds the write-ahead log into the main file, so the file is complete on its own.
            check(text(source, "PRAGMA journal_mode=DELETE").equals("delete", ignoreCase = true))
            version = source.version
            expected = fingerprint(source)
        } finally {
            source.close()
        }
        copyInto(tmp, password, from = plain, fromKey = ByteArray(0), version = version)
        val copy = open(tmp, password)
        try {
            check(text(copy, "PRAGMA integrity_check") == "ok")
            check(copy.version == version)
            check(fingerprint(copy) == expected) { "The encrypted copy differs" }
        } finally {
            copy.close()
        }
        check(!isPlaintext(tmp))
        FileOutputStream(tmp, true).use { it.fd.sync() }
        // A leftover log belongs to the old file and must never be applied to the new one.
        listOf("-wal", "-shm", "-journal").forEach { File(plain.path + it).delete() }
        beforeSwap?.invoke()
        Files.move(tmp.toPath(), plain.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    /** A digest of every table name and every value in it. */
    private fun fingerprint(db: SQLiteDatabase): String {
        val md = MessageDigest.getInstance("SHA-256")
        // Buffered: hashing each value on its own is slow for a large history.
        val out = DataOutputStream(BufferedOutputStream(DigestOutputStream(DiscardOutput, md), 1 shl 16))
        fun put(b: ByteArray) { out.writeInt(b.size); out.write(b) }
        fun put(t: String) = put(t.toByteArray(Charsets.UTF_8))
        val tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name", null as Array<String>?).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
        for (t in tables) {
            put(t)
            db.rawQuery("SELECT * FROM \"$t\" ORDER BY rowid", null as Array<String>?).use { c ->
                while (c.moveToNext()) for (i in 0 until c.columnCount) {
                    val type = c.getType(i)
                    out.writeByte(type)
                    if (type == android.database.Cursor.FIELD_TYPE_BLOB) put(c.getBlob(i))
                    else put(c.getString(i) ?: "")
                }
            }
        }
        out.flush()
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private object DiscardOutput : OutputStream() {
        override fun write(b: Int) = Unit
        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }

    private fun remove(file: File) {
        listOf("", "-wal", "-shm", "-journal").forEach { File(file.path + it).delete() }
    }

    /** SQLCipher's raw-key form, which skips password stretching: the key is already random. */
    private fun password(key: ByteArray) = ("x'" + key.joinToString("") { "%02x".format(it) } + "'").toByteArray(Charsets.US_ASCII)

    private fun wrappingKey(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as SecretKey?)?.let { return it }
        check(create) { "The database key is gone" }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build(),
        )
        return gen.generateKey()
    }

    private fun createKey(ctx: Context, name: String): ByteArray {
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, wrappingKey(create = true)) }
        val bytes = cipher.iv + cipher.doFinal(key)
        val tmp = File(keyFile(ctx, name).path + ".tmp")
        FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
        check(tmp.renameTo(keyFile(ctx, name)))
        check(readKey(ctx, name).contentEquals(key))
        return key
    }

    private fun readKey(ctx: Context, name: String): ByteArray {
        val bytes = keyFile(ctx, name).readBytes()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, wrappingKey(create = false), GCMParameterSpec(128, bytes, 0, 12))
        return cipher.doFinal(bytes, 12, bytes.size - 12)
    }
}

package com.spendza.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class BackupData(
    val categories: List<CategoryEntity>,
    val transactions: List<TransactionEntity>,
    val budgets: List<BudgetEntity>,
    val recurring: List<RecurringEntity>,
)

object BackupCodec {
    fun encode(data: BackupData): String {
        val o = JSONObject()
        o.put("app", "Spendza")
        o.put("version", 1)
        o.put("exportedAt", System.currentTimeMillis())
        o.put("categories", JSONArray().also { a ->
            data.categories.forEach {
                a.put(JSONObject().put("id", it.id).put("name", it.name).put("icon", it.iconKey).put("color", it.color)
                    .put("kind", it.kind.name).put("isDefault", it.isDefault).put("sortOrder", it.sortOrder))
            }
        })
        o.put("transactions", JSONArray().also { a ->
            data.transactions.forEach {
                a.put(JSONObject().put("id", it.id).put("type", it.type.name).put("amount", it.amountMinor)
                    .put("categoryId", it.categoryId).put("day", it.epochDay).put("note", it.note)
                    .put("createdAt", it.createdAt).put("recurringId", it.recurringId ?: JSONObject.NULL)
                    .put("sample", it.isSample))
            }
        })
        o.put("budgets", JSONArray().also { a ->
            data.budgets.forEach { a.put(JSONObject().put("categoryId", it.categoryId).put("amount", it.amountMinor)) }
        })
        o.put("recurring", JSONArray().also { a ->
            data.recurring.forEach {
                a.put(JSONObject().put("id", it.id).put("type", it.type.name).put("amount", it.amountMinor)
                    .put("categoryId", it.categoryId).put("note", it.note).put("freq", it.freq.name)
                    .put("start", it.startEpochDay).put("last", it.lastGeneratedEpochDay ?: JSONObject.NULL)
                    .put("active", it.active))
            }
        })
        return o.toString()
    }

    /** Parses and fully validates a backup. Throws IllegalArgumentException with a readable message. */
    fun decode(json: String): BackupData {
        try {
            val o = JSONObject(json)
            require(o.optString("app") == "Spendza") { "This is not a Spendza backup" }
            require(o.optInt("version", 0) == 1) { "Unsupported backup version" }

            fun <T> JSONArray.mapObjs(f: (JSONObject) -> T): List<T> = (0 until length()).map { f(getJSONObject(it)) }

            val cats = o.getJSONArray("categories").mapObjs {
                CategoryEntity(
                    id = it.getLong("id"), name = it.getString("name"), iconKey = it.getString("icon"),
                    color = it.getLong("color"), kind = TxType.valueOf(it.getString("kind")),
                    isDefault = it.optBoolean("isDefault"), sortOrder = it.optInt("sortOrder"),
                )
            }
            val ids = cats.map { it.id }.toSet()
            require(ids.size == cats.size) { "Backup has duplicate categories" }

            val txs = o.getJSONArray("transactions").mapObjs {
                val amount = it.getLong("amount")
                require(amount in 1..Money.MAX_MINOR) { "Backup contains an invalid amount" }
                val cid = it.getLong("categoryId")
                require(cid in ids) { "Backup references a missing category" }
                TransactionEntity(
                    id = it.getLong("id"), type = TxType.valueOf(it.getString("type")), amountMinor = amount,
                    categoryId = cid, epochDay = it.getLong("day"), note = it.optString("note", ""),
                    createdAt = it.optLong("createdAt"),
                    recurringId = if (it.isNull("recurringId")) null else it.getLong("recurringId"),
                    isSample = it.optBoolean("sample"),
                )
            }
            val buds = o.getJSONArray("budgets").mapObjs {
                val amount = it.getLong("amount")
                require(amount in 1..Money.MAX_MINOR) { "Backup contains an invalid budget" }
                val cid = it.getLong("categoryId")
                require(cid == OVERALL_BUDGET_ID || cid in ids) { "Backup references a missing category" }
                BudgetEntity(cid, amount)
            }
            val recs = o.getJSONArray("recurring").mapObjs {
                val amount = it.getLong("amount")
                require(amount in 1..Money.MAX_MINOR) { "Backup contains an invalid recurring amount" }
                val cid = it.getLong("categoryId")
                require(cid in ids) { "Backup references a missing category" }
                RecurringEntity(
                    id = it.getLong("id"), type = TxType.valueOf(it.getString("type")), amountMinor = amount,
                    categoryId = cid, note = it.optString("note", ""), freq = Freq.valueOf(it.getString("freq")),
                    startEpochDay = it.getLong("start"),
                    lastGeneratedEpochDay = if (it.isNull("last")) null else it.getLong("last"),
                    active = it.optBoolean("active", true),
                )
            }
            return BackupData(cats, txs, buds, recs)
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            throw IllegalArgumentException("The backup file is damaged")
        }
    }
}

/** Optional password protection for backup files: PBKDF2-HMAC-SHA256 + AES-256-GCM. */
object BackupCrypto {
    private val MAGIC = "SPZB1".toByteArray()
    private const val SALT = 16
    private const val IV = 12
    private const val ITER = 150_000

    fun isEncrypted(b: ByteArray) = b.size > MAGIC.size && b.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)

    private fun key(pw: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(pw, salt, ITER, 256)
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return SecretKeySpec(raw, "AES")
    }

    fun encrypt(plain: ByteArray, pw: CharArray): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(SALT).also { rnd.nextBytes(it) }
        val iv = ByteArray(IV).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(pw, salt), GCMParameterSpec(128, iv))
        return MAGIC + salt + iv + c.doFinal(plain)
    }

    /** Throws GeneralSecurityException when the password is wrong or the data was altered. */
    fun decrypt(data: ByteArray, pw: CharArray): ByteArray {
        var p = MAGIC.size
        val salt = data.copyOfRange(p, p + SALT); p += SALT
        val iv = data.copyOfRange(p, p + IV); p += IV
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(pw, salt), GCMParameterSpec(128, iv))
        return c.doFinal(data, p, data.size - p)
    }
}

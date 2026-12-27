package com.spendza.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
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
    val subscriptions: List<SubscriptionEntity> = emptyList(),
    val subscriptionPayments: List<SubscriptionPaymentEntity> = emptyList(),
    val loans: List<LoanEntity> = emptyList(),
    val loanPayments: List<LoanPaymentEntity> = emptyList(),
)

object BackupCodec {
    fun encode(data: BackupData): String {
        val o = JSONObject()
        o.put("app", "Spendza")
        o.put("version", 3)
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
        o.put("subscriptions", JSONArray().also { a ->
            data.subscriptions.forEach {
                a.put(JSONObject().put("id", it.id).put("name", it.name).put("amount", it.amountMinor).put("freq", it.freq.name)
                    .put("anchor", it.anchorEpochDay).put("next", it.nextDueEpochDay).put("method", it.paymentMethod)
                    .put("categoryId", it.categoryId).put("status", it.status.name).put("reminder", it.reminderOn)
                    .put("createdAt", it.createdAt))
            }
        })
        o.put("subscriptionPayments", JSONArray().also { a ->
            data.subscriptionPayments.forEach {
                a.put(JSONObject().put("id", it.id).put("subscriptionId", it.subscriptionId).put("due", it.dueEpochDay)
                    .put("paid", it.paidEpochDay).put("amount", it.amountMinor).put("transactionId", it.transactionId ?: JSONObject.NULL))
            }
        })
        o.put("loans", JSONArray().also { a ->
            data.loans.forEach {
                a.put(JSONObject().put("id", it.id).put("name", it.name).put("original", it.originalMinor)
                    .put("outstanding", it.outstandingMinor).put("emi", it.emiMinor).put("freq", it.freq.name)
                    .put("rateBps", it.annualRateBps ?: JSONObject.NULL).put("interestType", it.interestType.name)
                    .put("anchor", it.anchorEpochDay).put("next", it.nextDueEpochDay).put("start", it.startEpochDay)
                    .put("end", it.endEpochDay ?: JSONObject.NULL).put("tenure", it.tenurePeriods ?: JSONObject.NULL)
                    .put("status", it.status.name).put("reminder", it.reminderOn).put("categoryId", it.categoryId)
                    .put("createdAt", it.createdAt))
            }
        })
        o.put("loanPayments", JSONArray().also { a ->
            data.loanPayments.forEach {
                a.put(JSONObject().put("id", it.id).put("loanId", it.loanId).put("due", it.dueEpochDay).put("paid", it.paidEpochDay)
                    .put("amount", it.amountMinor).put("principal", it.principalMinor).put("interest", it.interestMinor)
                    .put("balance", it.balanceAfterMinor).put("transactionId", it.transactionId ?: JSONObject.NULL))
            }
        })
        o.put("sha256", checksum(o))
        return o.toString()
    }

    /** SHA-256 over a key-sorted form of everything except the checksum itself. Detects damage, not deliberate forgery. */
    private fun checksum(o: JSONObject): String {
        val md = MessageDigest.getInstance("SHA-256")
        // Fed piece by piece: building one canonical String would double the memory a large history needs.
        fun put(t: String) = md.update(t.toByteArray(Charsets.UTF_8))
        fun walk(v: Any?, skip: String?) {
            when (v) {
                is JSONObject -> {
                    put("{")
                    v.keys().asSequence().filter { it != skip }.sorted().forEachIndexed { n, k ->
                        if (n > 0) put(",")
                        put(JSONObject.quote(k)); put(":"); walk(v.get(k), null)
                    }
                    put("}")
                }
                is JSONArray -> {
                    put("[")
                    for (n in 0 until v.length()) { if (n > 0) put(","); walk(v.get(n), null) }
                    put("]")
                }
                is String -> put(JSONObject.quote(v))
                else -> put(v.toString())
            }
        }
        walk(o, "sha256")
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Parses and fully validates a backup. Throws IllegalArgumentException with a readable message. */
    fun decode(json: String): BackupData {
        val text = json.removePrefix("\uFEFF").trimStart()
        require(text.isNotEmpty()) { "That file is empty" }
        require(!text.startsWith("Date,Type,Category")) { "That is a CSV export, not a backup. Choose the .spzb file" }
        require(text.startsWith("{")) { "That is not a Spendza backup. Choose the .spzb file" }
        // Named in the error so a rejected file can be diagnosed. Never includes any of the data.
        var part = "file structure"
        try {
            val o = JSONObject(text)
            require(o.optString("app") == "Spendza") { "This is not a Spendza backup" }
            require(o.optInt("version", 0) in 1..3) { "Unsupported backup version" }

            fun <T> JSONArray.mapObjs(f: (JSONObject) -> T): List<T> = (0 until length()).map { f(getJSONObject(it)) }

            val days = -25567L..84006L // 1900-01-01 to 2200-01-01
            fun JSONObject.day(k: String): Long = getLong(k).also { require(it in days) { "Backup contains an invalid date" } }
            fun <T> unique(list: List<T>, key: (T) -> Any) =
                require(list.map(key).toSet().size == list.size) { "Backup has duplicate records" }

            part = "categories"
            val cats = LegacyNames.normalize(o.getJSONArray("categories").mapObjs {
                CategoryEntity(
                    id = it.getLong("id"), name = it.getString("name"), iconKey = it.getString("icon"),
                    color = it.getLong("color"), kind = TxType.valueOf(it.getString("kind")),
                    isDefault = it.optBoolean("isDefault"), sortOrder = it.optInt("sortOrder"),
                )
            })
            val ids = cats.map { it.id }.toSet()
            require(ids.size == cats.size) { "Backup has duplicate categories" }

            part = "transactions"
            val txs = o.getJSONArray("transactions").mapObjs {
                val amount = it.getLong("amount")
                require(amount in 1..Money.MAX_MINOR) { "Backup contains an invalid amount" }
                val cid = it.getLong("categoryId")
                require(cid in ids) { "Backup references a missing category" }
                TransactionEntity(
                    id = it.getLong("id"), type = TxType.valueOf(it.getString("type")), amountMinor = amount,
                    categoryId = cid, epochDay = it.day("day"), note = it.optString("note", ""),
                    createdAt = it.optLong("createdAt"),
                    recurringId = if (it.isNull("recurringId")) null else it.getLong("recurringId"),
                    isSample = it.optBoolean("sample"),
                )
            }
            part = "budgets"
            val buds = o.getJSONArray("budgets").mapObjs {
                val amount = it.getLong("amount")
                require(amount in 1..Money.MAX_MINOR) { "Backup contains an invalid budget" }
                val cid = it.getLong("categoryId")
                require(cid == OVERALL_BUDGET_ID || cid in ids) { "Backup references a missing category" }
                BudgetEntity(cid, amount)
            }
            part = "recurring entries"
            val recs = o.getJSONArray("recurring").mapObjs {
                val amount = it.getLong("amount")
                require(amount in 1..Money.MAX_MINOR) { "Backup contains an invalid recurring amount" }
                val cid = it.getLong("categoryId")
                require(cid in ids) { "Backup references a missing category" }
                RecurringEntity(
                    id = it.getLong("id"), type = TxType.valueOf(it.getString("type")), amountMinor = amount,
                    categoryId = cid, note = it.optString("note", ""), freq = Freq.valueOf(it.getString("freq")),
                    startEpochDay = it.day("start"),
                    lastGeneratedEpochDay = if (it.isNull("last")) null else it.day("last"),
                    active = it.optBoolean("active", true),
                )
            }
            unique(txs) { it.id }
            unique(txs.filter { it.recurringId != null }) { it.recurringId!! to it.epochDay }
            unique(buds) { it.categoryId }
            unique(recs) { it.id }
            fun JSONObject.list(name: String): JSONArray = optJSONArray(name) ?: JSONArray()
            fun JSONObject.longOrNull(k: String): Long? = if (isNull(k)) null else getLong(k)

            part = "subscriptions"
            val subs = o.list("subscriptions").mapObjs {
                val amount = it.getLong("amount")
                require(amount in 1..Money.MAX_MINOR) { "Backup contains an invalid subscription amount" }
                val cid = it.getLong("categoryId")
                require(cid in ids) { "Backup references a missing category" }
                SubscriptionEntity(
                    id = it.getLong("id"), name = it.getString("name"), amountMinor = amount,
                    freq = BillFreq.valueOf(it.getString("freq")), anchorEpochDay = it.day("anchor"),
                    nextDueEpochDay = it.day("next"), paymentMethod = it.optString("method", ""), categoryId = cid,
                    status = SubStatus.valueOf(it.getString("status")), reminderOn = it.optBoolean("reminder", true),
                    createdAt = it.optLong("createdAt"),
                )
            }
            val subIds = subs.map { it.id }.toSet()
            require(subIds.size == subs.size) { "Backup has duplicate subscriptions" }
            part = "subscription payments"
            val subPays = o.list("subscriptionPayments").mapObjs {
                val amount = it.getLong("amount")
                require(amount in 1..Money.MAX_MINOR) { "Backup contains an invalid subscription payment" }
                val sid = it.getLong("subscriptionId")
                require(sid in subIds) { "Backup has a payment for a missing subscription" }
                SubscriptionPaymentEntity(
                    id = it.getLong("id"), subscriptionId = sid, dueEpochDay = it.day("due"),
                    paidEpochDay = it.day("paid"), amountMinor = amount, transactionId = it.longOrNull("transactionId"),
                )
            }
            require(subPays.map { it.subscriptionId to it.dueEpochDay }.toSet().size == subPays.size) { "Backup has duplicate subscription payments" }

            part = "loans"
            val loans = o.list("loans").mapObjs {
                val emi = it.getLong("emi")
                val original = it.getLong("original")
                val outstanding = it.getLong("outstanding")
                require(emi in 1..Money.MAX_MINOR && original in 1..Money.MAX_MINOR && outstanding in 0..Money.MAX_MINOR) { "Backup contains an invalid loan amount" }
                val cid = it.getLong("categoryId")
                require(cid in ids) { "Backup references a missing category" }
                require(it.isNull("rateBps") || it.getInt("rateBps") in 0..10_000) { "Backup contains an invalid interest rate" }
                require(it.isNull("tenure") || it.getInt("tenure") in 1..1200) { "Backup contains an invalid tenure" }
                LoanEntity(
                    id = it.getLong("id"), name = it.getString("name"), originalMinor = original, outstandingMinor = outstanding,
                    emiMinor = emi, freq = BillFreq.valueOf(it.getString("freq")),
                    annualRateBps = if (it.isNull("rateBps")) null else it.getInt("rateBps"),
                    interestType = InterestType.valueOf(it.getString("interestType")),
                    anchorEpochDay = it.day("anchor"), nextDueEpochDay = it.day("next"), startEpochDay = it.day("start"),
                    endEpochDay = if (it.isNull("end")) null else it.day("end"), tenurePeriods = if (it.isNull("tenure")) null else it.getInt("tenure"),
                    status = LoanStatus.valueOf(it.getString("status")), reminderOn = it.optBoolean("reminder", true),
                    categoryId = cid, createdAt = it.optLong("createdAt"),
                )
            }
            val loanIds = loans.map { it.id }.toSet()
            require(loanIds.size == loans.size) { "Backup has duplicate loans" }
            part = "loan payments"
            val loanPays = o.list("loanPayments").mapObjs {
                val lid = it.getLong("loanId")
                require(lid in loanIds) { "Backup has a payment for a missing loan" }
                require(it.getLong("amount") in 1..Money.MAX_MINOR) { "Backup contains an invalid loan payment" }
                require(it.getLong("principal") in 0..Money.MAX_MINOR && it.getLong("interest") in 0..Money.MAX_MINOR &&
                    it.getLong("balance") in 0..Money.MAX_MINOR) { "Backup contains an invalid loan payment" }
                LoanPaymentEntity(
                    id = it.getLong("id"), loanId = lid, dueEpochDay = it.day("due"), paidEpochDay = it.day("paid"),
                    amountMinor = it.getLong("amount"), principalMinor = it.getLong("principal"), interestMinor = it.getLong("interest"),
                    balanceAfterMinor = it.getLong("balance"), transactionId = it.longOrNull("transactionId"),
                )
            }
            require(loanPays.map { it.loanId to it.dueEpochDay }.toSet().size == loanPays.size) { "Backup has duplicate loan payments" }
            unique(subPays) { it.id }
            unique(loanPays) { it.id }
            // Versions 1 and 2 were written without a checksum and stay restorable. A checksum that is present is
            // always checked, so lowering the version number does not switch the check off.
            if (o.getInt("version") >= 3 || o.has("sha256")) require(o.optString("sha256") == checksum(o)) { "Backup failed its integrity check" }
            return BackupData(cats, txs, buds, recs, subs, subPays, loans, loanPays)
        } catch (e: StackOverflowError) {
            throw IllegalArgumentException("The backup file is damaged")
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            throw IllegalArgumentException("The backup file is damaged (problem in $part)")
        }
    }
}

/** Writes a backup and proves it by reading it back. A failure (such as a full disk) is never reported as success. */
object BackupFile {
    const val INCOMPLETE = "The backup was not saved completely. Don't rely on that file: keep your previous backup and try again under a new name."

    fun writeVerified(bytes: ByteArray, open: () -> java.io.OutputStream, readBack: () -> ByteArray) {
        try {
            open().use { it.write(bytes) }
            check(readBack().contentEquals(bytes))
        } catch (e: Exception) {
            throw IllegalStateException(INCOMPLETE, e)
        }
    }
}

/** Optional password protection for backup files: PBKDF2-HMAC-SHA256 + AES-256-GCM. */
object BackupCrypto {
    /** SPZB1 files (150,000 iterations) stay readable; new files are SPZB2. */
    private val MAGIC_V1 = "SPZB1".toByteArray()
    private val MAGIC = "SPZB2".toByteArray()
    private const val SALT = 16
    private const val IV = 12
    private const val ITER_V1 = 150_000
    private const val ITER = 600_000
    /** For new backups only. Existing files open with whatever password they were made with. */
    const val MIN_NEW_PASSWORD = 8
    const val PLAIN_WARNING = "Without a password, anyone who gets this file can read it. Tap again to save it anyway."

    /** Why a new backup cannot be saved yet, or null. An unencrypted one has to be asked for twice. */
    fun newPasswordProblem(pw: String, repeat: String, plainConfirmed: Boolean): String? = when {
        pw.isEmpty() -> if (plainConfirmed) null else PLAIN_WARNING
        pw.length < MIN_NEW_PASSWORD -> "Use at least $MIN_NEW_PASSWORD characters"
        pw != repeat -> "Passwords don't match"
        else -> null
    }

    private fun hasMagic(b: ByteArray, m: ByteArray) = b.size > m.size && b.copyOfRange(0, m.size).contentEquals(m)

    fun isEncrypted(b: ByteArray) = hasMagic(b, MAGIC) || hasMagic(b, MAGIC_V1)

    private fun key(pw: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(pw, salt, iterations, 256)
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return SecretKeySpec(raw, "AES")
    }

    fun encrypt(plain: ByteArray, pw: CharArray): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(SALT).also { rnd.nextBytes(it) }
        val iv = ByteArray(IV).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(pw, salt, ITER), GCMParameterSpec(128, iv))
        return MAGIC + salt + iv + c.doFinal(plain)
    }

    /** Throws GeneralSecurityException when the password is wrong or the data was altered. */
    fun decrypt(data: ByteArray, pw: CharArray): ByteArray {
        if (data.size < MAGIC.size + SALT + IV + 16) throw java.security.GeneralSecurityException("Backup file is too short or damaged")
        var p = MAGIC.size
        val salt = data.copyOfRange(p, p + SALT); p += SALT
        val iv = data.copyOfRange(p, p + IV); p += IV
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(pw, salt, if (hasMagic(data, MAGIC_V1)) ITER_V1 else ITER), GCMParameterSpec(128, iv))
        return c.doFinal(data, p, data.size - p)
    }
}

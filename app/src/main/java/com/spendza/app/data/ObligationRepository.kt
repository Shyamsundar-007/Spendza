package com.spendza.app.data

import androidx.room.withTransaction

enum class PayResult { PAID, DUPLICATE, TOO_EARLY, NOT_ACTIVE, NOT_FOUND }

/** Subscriptions and EMIs live in separate tables and are never merged. Each payment creates one expense transaction. */
class ObligationRepository(private val db: AppDatabase) {
    private val subDao = db.subscriptionDao()
    private val loanDao = db.loanDao()
    private val txs = db.transactionDao()

    val subscriptions = subDao.observeAll()
    val subscriptionPayments = subDao.observeAllPayments()
    val loanList = loanDao.observeAll()
    val loanPayments = loanDao.observeAllPayments()

    companion object {
        /** A cycle can be marked paid at most this many days before it is due, which stops double taps paying two cycles. */
        const val EARLY_WINDOW_DAYS = 7L
    }

    private fun checkName(n: String) {
        require(n.isNotBlank()) { "Name is required" }
        require(n.trim().length <= 60) { "Name is too long" }
    }

    // ---- subscriptions ----
    private fun clean(s: SubscriptionEntity): SubscriptionEntity {
        checkName(s.name)
        require(s.amountMinor in 1..Money.MAX_MINOR) { "Enter a valid amount" }
        return s.copy(name = s.name.trim(), paymentMethod = s.paymentMethod.trim().take(40))
    }

    suspend fun addSubscription(s: SubscriptionEntity): Long {
        val c = clean(s)
        return subDao.insert(c.copy(id = 0, anchorEpochDay = c.nextDueEpochDay))
    }

    suspend fun updateSubscription(s: SubscriptionEntity) {
        val c = clean(s)
        db.withTransaction {
            val old = subDao.get(c.id) ?: return@withTransaction
            val moved = old.nextDueEpochDay != c.nextDueEpochDay || old.freq != c.freq
            subDao.update(c.copy(anchorEpochDay = if (moved) c.nextDueEpochDay else old.anchorEpochDay))
        }
    }

    suspend fun setSubscriptionStatus(id: Long, status: SubStatus, today: Long) {
        db.withTransaction {
            val s = subDao.get(id) ?: return@withTransaction
            var next = s.nextDueEpochDay
            // Resuming never back-bills the time it was paused.
            if (status == SubStatus.ACTIVE && s.status != SubStatus.ACTIVE && next < today) {
                next = BillSchedule.firstOnOrAfter(s.anchorEpochDay, s.freq, today)
            }
            subDao.update(s.copy(status = status, nextDueEpochDay = next))
        }
    }

    suspend fun deleteSubscription(id: Long) = subDao.delete(id)

    suspend fun markSubscriptionPaid(id: Long, today: Long, paidDay: Long = today): PayResult = db.withTransaction {
        val s = subDao.get(id) ?: return@withTransaction PayResult.NOT_FOUND
        if (s.status != SubStatus.ACTIVE) return@withTransaction PayResult.NOT_ACTIVE
        if (s.nextDueEpochDay > today + EARLY_WINDOW_DAYS) return@withTransaction PayResult.TOO_EARLY
        val next = BillSchedule.nextAfter(s.anchorEpochDay, s.freq, s.nextDueEpochDay)
        val pid = subDao.insertPayment(
            SubscriptionPaymentEntity(subscriptionId = s.id, dueEpochDay = s.nextDueEpochDay, paidEpochDay = paidDay, amountMinor = s.amountMinor),
        )
        if (pid == -1L) {
            subDao.update(s.copy(nextDueEpochDay = next))
            return@withTransaction PayResult.DUPLICATE
        }
        val txId = txs.insert(
            TransactionEntity(type = TxType.EXPENSE, amountMinor = s.amountMinor, categoryId = s.categoryId, epochDay = paidDay, note = "${s.name} subscription"),
        )
        subDao.linkPayment(pid, txId)
        subDao.update(s.copy(nextDueEpochDay = next))
        PayResult.PAID
    }

    // ---- loans / EMIs ----
    private fun clean(l: LoanEntity): LoanEntity {
        checkName(l.name)
        require(l.originalMinor in 1..Money.MAX_MINOR) { "Enter the original loan amount" }
        require(l.outstandingMinor in 0..Money.MAX_MINOR) { "Enter the outstanding balance" }
        require(l.outstandingMinor <= l.originalMinor) { "Outstanding balance cannot exceed the original amount" }
        require(l.emiMinor in 1..Money.MAX_MINOR) { "Enter the EMI amount" }
        l.annualRateBps?.let { require(it in 0..10_000) { "Interest rate must be between 0% and 100%" } }
        l.tenurePeriods?.let { require(it in 1..1200) { "Enter a valid tenure" } }
        l.endEpochDay?.let { require(it >= l.startEpochDay) { "Completion date must not be before the start date" } }
        return l.copy(name = l.name.trim())
    }

    suspend fun addLoan(l: LoanEntity): Long {
        val c = clean(l)
        require(c.outstandingMinor > 0) { "Outstanding balance must be above zero" }
        return loanDao.insert(c.copy(id = 0, anchorEpochDay = c.nextDueEpochDay, status = LoanStatus.ACTIVE))
    }

    suspend fun updateLoan(l: LoanEntity) {
        val c = clean(l)
        db.withTransaction {
            val old = loanDao.get(c.id) ?: return@withTransaction
            val moved = old.nextDueEpochDay != c.nextDueEpochDay || old.freq != c.freq
            loanDao.update(c.copy(anchorEpochDay = if (moved) c.nextDueEpochDay else old.anchorEpochDay))
        }
    }

    suspend fun closeLoan(id: Long) {
        db.withTransaction {
            val l = loanDao.get(id) ?: return@withTransaction
            loanDao.update(l.copy(status = LoanStatus.CLOSED))
        }
    }

    suspend fun deleteLoan(id: Long) = loanDao.delete(id)

    /** Records one EMI: splits it into interest and principal, lowers the balance and adds one expense transaction. */
    suspend fun payLoan(id: Long, today: Long, paidDay: Long = today, amountMinor: Long? = null): PayResult = db.withTransaction {
        val l = loanDao.get(id) ?: return@withTransaction PayResult.NOT_FOUND
        if (l.status != LoanStatus.ACTIVE) return@withTransaction PayResult.NOT_ACTIVE
        if (l.nextDueEpochDay > today + EARLY_WINDOW_DAYS) return@withTransaction PayResult.TOO_EARLY
        val sp = LoanMath.split(l.interestType, l.outstandingMinor, l.originalMinor, l.annualPct, l.freq, amountMinor ?: l.emiMinor)
        val newBalance = l.outstandingMinor - sp.principalMinor
        val next = BillSchedule.nextAfter(l.anchorEpochDay, l.freq, l.nextDueEpochDay)
        val pid = loanDao.insertPayment(
            LoanPaymentEntity(
                loanId = l.id, dueEpochDay = l.nextDueEpochDay, paidEpochDay = paidDay, amountMinor = sp.totalMinor,
                principalMinor = sp.principalMinor, interestMinor = sp.interestMinor, balanceAfterMinor = newBalance,
            ),
        )
        if (pid == -1L) {
            loanDao.update(l.copy(nextDueEpochDay = next))
            return@withTransaction PayResult.DUPLICATE
        }
        val txId = txs.insert(
            TransactionEntity(type = TxType.EXPENSE, amountMinor = sp.totalMinor, categoryId = l.categoryId, epochDay = paidDay, note = "${l.name} EMI"),
        )
        loanDao.linkPayment(pid, txId)
        loanDao.update(l.copy(outstandingMinor = newBalance, nextDueEpochDay = next, status = if (newBalance <= 0) LoanStatus.CLOSED else LoanStatus.ACTIVE))
        PayResult.PAID
    }
}

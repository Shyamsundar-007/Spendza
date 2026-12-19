package com.spendza.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions ORDER BY nextDueEpochDay, id")
    fun observeAll(): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM subscriptions")
    suspend fun getAll(): List<SubscriptionEntity>

    @Query("SELECT * FROM subscription_payments")
    suspend fun getAllPayments(): List<SubscriptionPaymentEntity>

    @Insert
    suspend fun insertAll(list: List<SubscriptionEntity>)

    @Insert
    suspend fun insertPayments(list: List<SubscriptionPaymentEntity>)

    @Query("DELETE FROM subscriptions")
    suspend fun deleteAll()

    @Query("SELECT * FROM subscriptions WHERE id = :id")
    suspend fun get(id: Long): SubscriptionEntity?

    @Insert
    suspend fun insert(s: SubscriptionEntity): Long

    @Update
    suspend fun update(s: SubscriptionEntity)

    @Query("DELETE FROM subscriptions WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE subscriptions SET categoryId = :to WHERE categoryId = :from")
    suspend fun reassign(from: Long, to: Long)

    @Query("SELECT * FROM subscription_payments ORDER BY dueEpochDay DESC, id DESC")
    fun observeAllPayments(): Flow<List<SubscriptionPaymentEntity>>

    @Query("SELECT * FROM subscription_payments WHERE subscriptionId = :id ORDER BY dueEpochDay DESC")
    suspend fun payments(id: Long): List<SubscriptionPaymentEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPayment(p: SubscriptionPaymentEntity): Long

    @Query("UPDATE subscription_payments SET transactionId = :tx WHERE id = :id")
    suspend fun linkPayment(id: Long, tx: Long)
}

@Dao
interface LoanDao {
    @Query("SELECT * FROM loans ORDER BY status, nextDueEpochDay, id")
    fun observeAll(): Flow<List<LoanEntity>>

    @Query("SELECT * FROM loans")
    suspend fun getAll(): List<LoanEntity>

    @Query("SELECT * FROM loan_payments")
    suspend fun getAllPayments(): List<LoanPaymentEntity>

    @Insert
    suspend fun insertAll(list: List<LoanEntity>)

    @Insert
    suspend fun insertPayments(list: List<LoanPaymentEntity>)

    @Query("DELETE FROM loans")
    suspend fun deleteAll()

    @Query("SELECT * FROM loans WHERE id = :id")
    suspend fun get(id: Long): LoanEntity?

    @Insert
    suspend fun insert(l: LoanEntity): Long

    @Update
    suspend fun update(l: LoanEntity)

    @Query("DELETE FROM loans WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE loans SET categoryId = :to WHERE categoryId = :from")
    suspend fun reassign(from: Long, to: Long)

    @Query("SELECT * FROM loan_payments ORDER BY dueEpochDay DESC, id DESC")
    fun observeAllPayments(): Flow<List<LoanPaymentEntity>>

    @Query("SELECT * FROM loan_payments WHERE loanId = :id ORDER BY dueEpochDay DESC")
    suspend fun payments(id: Long): List<LoanPaymentEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPayment(p: LoanPaymentEntity): Long

    @Query("UPDATE loan_payments SET transactionId = :tx WHERE id = :id")
    suspend fun linkPayment(id: Long, tx: Long)
}

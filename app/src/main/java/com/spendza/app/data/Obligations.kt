package com.spendza.app.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class BillFreq(val label: String, val monthsPerPeriod: Int) { MONTHLY("Monthly", 1), YEARLY("Yearly", 12) }
enum class SubStatus(val label: String) { ACTIVE("Active"), PAUSED("Paused"), CANCELLED("Cancelled") }
enum class LoanStatus(val label: String) { ACTIVE("Active"), CLOSED("Closed") }
enum class InterestType(val label: String) {
    REDUCING("Reducing balance"), FLAT("Flat rate"), NONE("No / unknown interest")
}

/** A recurring service charge. This is an expense, never debt. */
@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val amountMinor: Long,
    val freq: BillFreq,
    /** Billing date every later date is derived from, so month-end clamping never drifts. */
    val anchorEpochDay: Long,
    /** First unpaid billing date. */
    val nextDueEpochDay: Long,
    val paymentMethod: String = "",
    val categoryId: Long,
    val status: SubStatus = SubStatus.ACTIVE,
    val reminderOn: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "subscription_payments",
    foreignKeys = [
        ForeignKey(
            entity = SubscriptionEntity::class,
            parentColumns = ["id"],
            childColumns = ["subscriptionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["subscriptionId", "dueEpochDay"], unique = true)],
)
data class SubscriptionPaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val subscriptionId: Long,
    val dueEpochDay: Long,
    val paidEpochDay: Long,
    val amountMinor: Long,
    /** The single expense transaction that represents this payment. */
    val transactionId: Long? = null,
)

/** A loan repayment obligation. Outstanding balance here is real debt. */
@Entity(tableName = "loans")
data class LoanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val originalMinor: Long,
    val outstandingMinor: Long,
    val emiMinor: Long,
    val freq: BillFreq,
    /** Annual interest in basis points (10.5% = 1050). Null when unknown. */
    val annualRateBps: Int? = null,
    val interestType: InterestType = InterestType.REDUCING,
    val anchorEpochDay: Long,
    val nextDueEpochDay: Long,
    val startEpochDay: Long,
    val endEpochDay: Long? = null,
    val tenurePeriods: Int? = null,
    val status: LoanStatus = LoanStatus.ACTIVE,
    val reminderOn: Boolean = true,
    val categoryId: Long,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val annualPct: Double? get() = annualRateBps?.let { it / 100.0 }
}

@Entity(
    tableName = "loan_payments",
    foreignKeys = [
        ForeignKey(
            entity = LoanEntity::class,
            parentColumns = ["id"],
            childColumns = ["loanId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["loanId", "dueEpochDay"], unique = true)],
)
data class LoanPaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val loanId: Long,
    val dueEpochDay: Long,
    val paidEpochDay: Long,
    val amountMinor: Long,
    val principalMinor: Long,
    val interestMinor: Long,
    val balanceAfterMinor: Long,
    val transactionId: Long? = null,
)

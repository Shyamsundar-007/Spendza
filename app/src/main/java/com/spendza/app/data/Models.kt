package com.spendza.app.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class TxType { EXPENSE, INCOME }

enum class Freq(val label: String) { DAILY("Daily"), WEEKLY("Weekly"), MONTHLY("Monthly") }

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val iconKey: String,
    /** ARGB colour packed in a Long, e.g. 0xFF1F4D3A. */
    val color: Long,
    val kind: TxType,
    val isDefault: Boolean = false,
    val sortOrder: Int = 0,
)

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index("categoryId"),
        Index("epochDay"),
        // Guarantees a recurring rule can never create two records for the same day.
        Index(value = ["recurringId", "epochDay"], unique = true),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: TxType,
    /** Amount in minor units (paise / cents). Always positive; the type decides the sign. */
    val amountMinor: Long,
    val categoryId: Long,
    val epochDay: Long,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val recurringId: Long? = null,
    val isSample: Boolean = false,
)

/** categoryId == 0 is the overall monthly budget. Budgets repeat every month. */
@Entity(tableName = "budgets")
data class BudgetEntity(
    @PrimaryKey val categoryId: Long,
    val amountMinor: Long,
)

@Entity(tableName = "recurring")
data class RecurringEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: TxType,
    val amountMinor: Long,
    val categoryId: Long,
    val note: String = "",
    val freq: Freq,
    val startEpochDay: Long,
    val lastGeneratedEpochDay: Long? = null,
    val active: Boolean = true,
)

const val OVERALL_BUDGET_ID = 0L

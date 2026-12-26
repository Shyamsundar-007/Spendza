package com.spendza.app.data

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * Version 2 adds Subscriptions and EMIs as four separate tables. Nothing existing is touched,
 * so all version-1 user data is preserved. Destructive migration is deliberately NOT enabled.
 */
val MIGRATION_1_2_SQL: List<String> = listOf(
    "CREATE TABLE IF NOT EXISTS `subscriptions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `amountMinor` INTEGER NOT NULL, `freq` TEXT NOT NULL, `anchorEpochDay` INTEGER NOT NULL, `nextDueEpochDay` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `categoryId` INTEGER NOT NULL, `status` TEXT NOT NULL, `reminderOn` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
    "CREATE TABLE IF NOT EXISTS `subscription_payments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `subscriptionId` INTEGER NOT NULL, `dueEpochDay` INTEGER NOT NULL, `paidEpochDay` INTEGER NOT NULL, `amountMinor` INTEGER NOT NULL, `transactionId` INTEGER, FOREIGN KEY(`subscriptionId`) REFERENCES `subscriptions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_subscription_payments_subscriptionId_dueEpochDay` ON `subscription_payments` (`subscriptionId`, `dueEpochDay`)",
    "CREATE TABLE IF NOT EXISTS `loans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `originalMinor` INTEGER NOT NULL, `outstandingMinor` INTEGER NOT NULL, `emiMinor` INTEGER NOT NULL, `freq` TEXT NOT NULL, `annualRateBps` INTEGER, `interestType` TEXT NOT NULL, `anchorEpochDay` INTEGER NOT NULL, `nextDueEpochDay` INTEGER NOT NULL, `startEpochDay` INTEGER NOT NULL, `endEpochDay` INTEGER, `tenurePeriods` INTEGER, `status` TEXT NOT NULL, `reminderOn` INTEGER NOT NULL, `categoryId` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
    "CREATE TABLE IF NOT EXISTS `loan_payments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `loanId` INTEGER NOT NULL, `dueEpochDay` INTEGER NOT NULL, `paidEpochDay` INTEGER NOT NULL, `amountMinor` INTEGER NOT NULL, `principalMinor` INTEGER NOT NULL, `interestMinor` INTEGER NOT NULL, `balanceAfterMinor` INTEGER NOT NULL, `transactionId` INTEGER, FOREIGN KEY(`loanId`) REFERENCES `loans`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_loan_payments_loanId_dueEpochDay` ON `loan_payments` (`loanId`, `dueEpochDay`)",
)

/**
 * Version 3 renames the default income category "Regular Income" to "Income" in place (same id, icon, colour and
 * default flag), so every transaction, budget, recurring rule and loan keeps pointing at it. A custom income category
 * already called "Income" is renamed first so no duplicate appears. No tables change.
 */
val MIGRATION_2_3_SQL: List<String> = listOf(
    "UPDATE categories SET name = 'Income (' || id || ')' WHERE kind = 'INCOME' AND isDefault = 0 AND lower(name) = 'income' AND EXISTS (SELECT 1 FROM categories WHERE kind = 'INCOME' AND isDefault = 1 AND name = 'Regular Income')",
    "UPDATE categories SET name = 'Income' WHERE kind = 'INCOME' AND isDefault = 1 AND name = 'Regular Income'",
)

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        MIGRATION_2_3_SQL.forEach { db.execSQL(it) }
    }
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        MIGRATION_1_2_SQL.forEach { db.execSQL(it) }
    }
}

val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)

@Database(
    entities = [
        CategoryEntity::class, TransactionEntity::class, BudgetEntity::class, RecurringEntity::class,
        SubscriptionEntity::class, SubscriptionPaymentEntity::class, LoanEntity::class, LoanPaymentEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun transactionDao(): TransactionDao
    abstract fun budgetDao(): BudgetDao
    abstract fun recurringDao(): RecurringDao
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun loanDao(): LoanDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        val isOpen get() = instance != null

        @VisibleForTesting
        fun forget() = synchronized(this) { instance?.close(); instance = null }

        /** One shared instance for the UI and the reminder receivers. */
        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) { instance ?: build(context).also { instance = it } }

        /** Throws [DbVault.Locked] if the database is encrypted and cannot be opened. */
        fun build(context: Context, name: String = "spendza.db"): AppDatabase {
            val password = DbVault.prepare(context, name)
            val builder = Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, name)
                .addMigrations(*MIGRATIONS)
            if (password != null) builder.openHelperFactory(SupportOpenHelperFactory(password))
            return builder.build()
        }
    }
}

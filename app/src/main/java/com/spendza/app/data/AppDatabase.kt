package com.spendza.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

/**
 * Add a Migration here whenever [version] is bumped. Destructive migration is deliberately
 * NOT enabled so user data is never silently wiped.
 */
val MIGRATIONS: Array<Migration> = arrayOf()

@Database(
    entities = [CategoryEntity::class, TransactionEntity::class, BudgetEntity::class, RecurringEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun transactionDao(): TransactionDao
    abstract fun budgetDao(): BudgetDao
    abstract fun recurringDao(): RecurringDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "spendza.db")
                .addMigrations(*MIGRATIONS)
                .build()
    }
}

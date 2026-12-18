package com.spendza.app

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spendza.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ObligationRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var ob: ObligationRepository
    private var bills = 0L

    private fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day).toEpochDay()

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db)
        ob = ObligationRepository(db)
        runBlocking { repo.ensureDefaults(); bills = db.categoryDao().getAll().first { it.name == "Bills" }.id }
    }

    @After fun tearDown() { db.close() }

    private fun sub(next: Long, amt: Long = 19_900) = SubscriptionEntity(name = "Netflix", amountMinor = amt, freq = BillFreq.MONTHLY, anchorEpochDay = 0, nextDueEpochDay = next, categoryId = bills)
    private fun loan(next: Long, out: Long = 10_000_000, emi: Long = 888_488, pct: Int? = 1200) = LoanEntity(
        name = "Bike loan", originalMinor = out, outstandingMinor = out, emiMinor = emi, freq = BillFreq.MONTHLY, annualRateBps = pct,
        anchorEpochDay = 0, nextDueEpochDay = next, startEpochDay = next, categoryId = bills,
    )

    @Test fun markPaidCreatesExactlyOneExpenseAndAdvances() = runBlocking {
        val today = d(2025, 3, 10)
        val id = ob.addSubscription(sub(today))
        assertEquals(PayResult.PAID, ob.markSubscriptionPaid(id, today))
        val tx = db.transactionDao().getAll()
        assertEquals(1, tx.size)
        assertEquals(19_900L, tx[0].amountMinor)
        assertEquals(TxType.EXPENSE, tx[0].type)
        val s = db.subscriptionDao().get(id)!!
        assertEquals(d(2025, 4, 10), s.nextDueEpochDay)
        val pays = db.subscriptionDao().payments(id)
        assertEquals(1, pays.size)
        assertEquals(tx[0].id, pays[0].transactionId)
    }

    @Test fun doubleTapDoesNotPayTheNextCycle() = runBlocking {
        val today = d(2025, 3, 10)
        val id = ob.addSubscription(sub(today))
        assertEquals(PayResult.PAID, ob.markSubscriptionPaid(id, today))
        assertEquals(PayResult.TOO_EARLY, ob.markSubscriptionPaid(id, today))
        assertEquals(1, db.transactionDao().getAll().size)
        assertEquals(1, db.subscriptionDao().payments(id).size)
    }

    @Test fun overdueSubscriptionCanBePaidLate() = runBlocking {
        val id = ob.addSubscription(sub(d(2025, 3, 1)))
        assertEquals(1, BillSchedule.missedCount(d(2025, 3, 1), BillFreq.MONTHLY, d(2025, 3, 1), d(2025, 3, 10)))
        assertEquals(PayResult.PAID, ob.markSubscriptionPaid(id, d(2025, 3, 10)))
        assertEquals(d(2025, 4, 1), db.subscriptionDao().get(id)!!.nextDueEpochDay)
        assertEquals(d(2025, 3, 10), db.transactionDao().getAll()[0].epochDay)
    }

    @Test fun pausedAndCancelledCannotBePaid() = runBlocking {
        val id = ob.addSubscription(sub(d(2025, 3, 10)))
        ob.setSubscriptionStatus(id, SubStatus.PAUSED, d(2025, 3, 10))
        assertEquals(PayResult.NOT_ACTIVE, ob.markSubscriptionPaid(id, d(2025, 3, 10)))
        ob.setSubscriptionStatus(id, SubStatus.CANCELLED, d(2025, 3, 10))
        assertEquals(PayResult.NOT_ACTIVE, ob.markSubscriptionPaid(id, d(2025, 3, 10)))
        assertEquals(0, db.transactionDao().getAll().size)
    }

    @Test fun resumingDoesNotBackBillPausedMonths() = runBlocking {
        val id = ob.addSubscription(sub(d(2025, 3, 10)))
        ob.setSubscriptionStatus(id, SubStatus.PAUSED, d(2025, 3, 11))
        ob.setSubscriptionStatus(id, SubStatus.ACTIVE, d(2025, 6, 1))
        assertEquals(d(2025, 6, 10), db.subscriptionDao().get(id)!!.nextDueEpochDay)
    }

    @Test fun changingNextDateMovesTheAnchorAndMonthEndStaysCorrect() = runBlocking {
        val id = ob.addSubscription(sub(d(2025, 1, 15)))
        val s = db.subscriptionDao().get(id)!!
        ob.updateSubscription(s.copy(nextDueEpochDay = d(2025, 1, 31)))
        val moved = db.subscriptionDao().get(id)!!
        assertEquals(d(2025, 1, 31), moved.anchorEpochDay)
        assertEquals(PayResult.PAID, ob.markSubscriptionPaid(id, d(2025, 1, 31)))
        assertEquals(d(2025, 2, 28), db.subscriptionDao().get(id)!!.nextDueEpochDay)
    }

    @Test fun emiPaymentSplitsInterestAndReducesBalance() = runBlocking {
        val today = d(2025, 3, 5)
        val id = ob.addLoan(loan(today))
        assertEquals(PayResult.PAID, ob.payLoan(id, today))
        val l = db.loanDao().get(id)!!
        assertEquals(10_000_000L - 788_488L, l.outstandingMinor)
        assertEquals(d(2025, 4, 5), l.nextDueEpochDay)
        val p = db.loanDao().payments(id).single()
        assertEquals(100_000L, p.interestMinor)
        assertEquals(788_488L, p.principalMinor)
        assertEquals(888_488L, p.amountMinor)
        assertEquals(l.outstandingMinor, p.balanceAfterMinor)
        val tx = db.transactionDao().getAll().single()
        assertEquals(888_488L, tx.amountMinor)
        assertEquals(tx.id, p.transactionId)
    }

    @Test fun emiDoubleTapAndClosedLoanAreRejected() = runBlocking {
        val today = d(2025, 3, 5)
        val id = ob.addLoan(loan(today))
        assertEquals(PayResult.PAID, ob.payLoan(id, today))
        assertEquals(PayResult.TOO_EARLY, ob.payLoan(id, today))
        ob.closeLoan(id)
        assertEquals(PayResult.NOT_ACTIVE, ob.payLoan(id, d(2025, 4, 5)))
        assertEquals(1, db.transactionDao().getAll().size)
    }

    @Test fun finalEmiClosesTheLoanAndNeverOverpays() = runBlocking {
        val today = d(2025, 3, 5)
        val id = ob.addLoan(loan(today, out = 500_000, emi = 888_488, pct = 1200))
        assertEquals(PayResult.PAID, ob.payLoan(id, today))
        val l = db.loanDao().get(id)!!
        assertEquals(0L, l.outstandingMinor)
        assertEquals(LoanStatus.CLOSED, l.status)
        assertEquals(505_000L, db.transactionDao().getAll().single().amountMinor)
    }

    @Test fun subscriptionsAndLoansStaySeparate() = runBlocking {
        val today = d(2025, 3, 10)
        ob.addSubscription(sub(today))
        ob.addLoan(loan(today))
        val subs = db.subscriptionDao().getAll()
        val loans = db.loanDao().getAll()
        assertEquals(10_000_000L, ObligationMath.totalOutstanding(loans))
        assertEquals(19_900L, ObligationMath.subscriptionMonthly(subs))
        assertEquals(888_488L, ObligationMath.loanMonthly(loans))
    }

    @Test fun deletingKeepsRecordedSpending() = runBlocking {
        val today = d(2025, 3, 10)
        val sid = ob.addSubscription(sub(today)); ob.markSubscriptionPaid(sid, today)
        val lid = ob.addLoan(loan(today)); ob.payLoan(lid, today)
        ob.deleteSubscription(sid); ob.deleteLoan(lid)
        assertEquals(0, db.subscriptionDao().payments(sid).size)
        assertEquals(0, db.loanDao().payments(lid).size)
        assertEquals(2, db.transactionDao().getAll().size)
    }

    @Test fun categoryDeletionKeepsObligationsConsistent() = runBlocking {
        repo.saveCategory(CategoryEntity(name = "Custom", iconKey = "more", color = 0xFF1F4D3AL, kind = TxType.EXPENSE))
        val custom = db.categoryDao().getAll().first { it.name == "Custom" }
        val sid = ob.addSubscription(sub(d(2025, 3, 10)).copy(categoryId = custom.id))
        assertTrue(repo.deleteCategory(custom.id))
        assertNotEquals(custom.id, db.subscriptionDao().get(sid)!!.categoryId)
    }

    @Test fun validationRejectsBadInput() {
        fun bad(block: suspend () -> Unit) { try { runBlocking { block() }; fail("expected rejection") } catch (e: IllegalArgumentException) { } }
        val today = d(2025, 3, 10)
        bad { ob.addSubscription(sub(today).copy(name = "  ")) }
        bad { ob.addSubscription(sub(today, amt = 0)) }
        bad { ob.addLoan(loan(today).copy(outstandingMinor = 20_000_000)) }
        bad { ob.addLoan(loan(today, pct = 10_001)) }
        bad { ob.addLoan(loan(today).copy(emiMinor = 0)) }
        bad { ob.addLoan(loan(today).copy(tenurePeriods = 0)) }
        bad { ob.addLoan(loan(today).copy(endEpochDay = today - 5)) }
    }

    // ---- migration: the hand-written SQL must produce the schema Room expects ----
    private fun rows(c: Cursor, vararg cols: String): List<String> {
        val out = ArrayList<String>()
        c.use { while (it.moveToNext()) out.add(cols.joinToString("|") { n -> it.getString(it.getColumnIndexOrThrow(n)) ?: "null" }) }
        return out.sorted()
    }

    @Test fun migrationSqlMatchesRoomSchema() {
        val room = db.openHelper.writableDatabase
        val plain = SQLiteDatabase.create(null)
        MIGRATION_1_2_SQL.forEach { plain.execSQL(it) }
        for (t in listOf("subscriptions", "subscription_payments", "loans", "loan_payments")) {
            assertEquals("columns of $t",
                rows(room.query("PRAGMA table_info($t)"), "name", "type", "notnull", "dflt_value", "pk"),
                rows(plain.rawQuery("PRAGMA table_info($t)", null), "name", "type", "notnull", "dflt_value", "pk"))
            assertEquals("foreign keys of $t",
                rows(room.query("PRAGMA foreign_key_list($t)"), "table", "from", "to", "on_update", "on_delete"),
                rows(plain.rawQuery("PRAGMA foreign_key_list($t)", null), "table", "from", "to", "on_update", "on_delete"))
            val ri = rows(room.query("PRAGMA index_list($t)"), "name", "unique", "origin").filter { it.startsWith("index_") }
            val pi = rows(plain.rawQuery("PRAGMA index_list($t)", null), "name", "unique", "origin").filter { it.startsWith("index_") }
            assertEquals("indices of $t", ri, pi)
        }
        plain.close()
    }
}

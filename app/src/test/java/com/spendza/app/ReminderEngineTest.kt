package com.spendza.app

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReminderEngineTest {
    private lateinit var ctx: Context
    private lateinit var db: AppDatabase
    private lateinit var ob: ObligationRepository
    private var bills = 0L
    private val today = LocalDate.of(2025, 6, 10).toEpochDay()

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        shadowOf(ctx as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        ob = ObligationRepository(db)
        runBlocking { Repository(db).ensureDefaults(); bills = db.categoryDao().getAll().first { it.name == "Bills" }.id }
    }

    @After fun tearDown() { db.close() }

    private fun nm() = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private fun shown() = shadowOf(nm()).allNotifications
    private fun title(n: Notification) = n.extras.getString(Notification.EXTRA_TITLE)
    private fun text(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    private fun sub(next: Long, status: SubStatus = SubStatus.ACTIVE, rem: Boolean = true) = SubscriptionEntity(
        name = "Netflix", amountMinor = 19_900, freq = BillFreq.MONTHLY, anchorEpochDay = next, nextDueEpochDay = next,
        categoryId = bills, status = status, reminderOn = rem,
    )

    private fun loan(next: Long) = LoanEntity(
        name = "Bike loan", originalMinor = 5_000_000, outstandingMinor = 5_000_000, emiMinor = 450_000, freq = BillFreq.MONTHLY,
        anchorEpochDay = next, nextDueEpochDay = next, startEpochDay = next, categoryId = bills,
    )

    @Test fun postsOneDayBeforeWithExactWordingAndOnlyOnce() = runBlocking {
        ob.addSubscription(sub(today + 1))
        ob.addLoan(loan(today + 1))
        assertEquals(2, ReminderEngine.run(ctx, db, today))
        val all = shown()
        assertEquals(2, all.size)
        assertEquals("Upcoming Payment Reminder", title(all.first { text(it).contains("Netflix") }))
        assertEquals("Your Netflix subscription of \u20B9199 is due tomorrow.", text(all.first { text(it).contains("Netflix") }))
        assertEquals("EMI Reminder", title(all.first { text(it).contains("EMI") }))
        assertEquals("Your \u20B94,500 EMI is due tomorrow.", text(all.first { text(it).contains("EMI") }))
        assertEquals(0, ReminderEngine.run(ctx, db, today))
        assertEquals(2, shown().size)
    }

    @Test fun nothingForCancelledPausedDisabledOrClosed() = runBlocking {
        val s1 = ob.addSubscription(sub(today + 1)); ob.setSubscriptionStatus(s1, SubStatus.CANCELLED, today)
        val s2 = ob.addSubscription(sub(today + 1)); ob.setSubscriptionStatus(s2, SubStatus.PAUSED, today)
        ob.addSubscription(sub(today + 1, rem = false))
        val l = ob.addLoan(loan(today + 1)); ob.closeLoan(l)
        assertEquals(0, ReminderEngine.run(ctx, db, today))
        assertEquals(0, shown().size)
    }

    @Test fun changingTheDateMovesTheReminder() = runBlocking {
        val id = ob.addSubscription(sub(today + 1))
        assertEquals(1, ReminderEngine.run(ctx, db, today))
        ob.updateSubscription(db.subscriptionDao().get(id)!!.copy(nextDueEpochDay = today + 5))
        assertEquals(0, ReminderEngine.run(ctx, db, today + 1))
        assertEquals(1, ReminderEngine.run(ctx, db, today + 4))
        assertEquals(2, shown().size)
    }

    @Test fun overdueIsReportedOncePerDay() = runBlocking {
        ob.addSubscription(sub(today - 2))
        assertEquals(1, ReminderEngine.run(ctx, db, today))
        assertEquals(0, ReminderEngine.run(ctx, db, today))
        assertEquals(1, ReminderEngine.run(ctx, db, today + 1))
    }

    @Test fun payingStopsFurtherReminders() = runBlocking {
        val id = ob.addSubscription(sub(today + 1))
        ob.markSubscriptionPaid(id, today)
        assertEquals(0, ReminderEngine.run(ctx, db, today))
    }

    @Test fun morningAlarmTimeIsNineOclock() {
        val z = ZoneId.of("Asia/Kolkata")
        fun next(h: Int, m: Int) = ZonedDateTime.of(2025, 6, 10, h, m, 0, 0, z).let { ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(ReminderEngine.nextTriggerMillis(it)), z) }
        assertEquals(ZonedDateTime.of(2025, 6, 10, 9, 0, 0, 0, z), next(8, 0))
        assertEquals(ZonedDateTime.of(2025, 6, 11, 9, 0, 0, 0, z), next(9, 0))
        assertEquals(ZonedDateTime.of(2025, 6, 11, 9, 0, 0, 0, z), next(22, 30))
    }

    @Test fun scheduleRegistersOneFutureAlarmAndReplacesIt() {
        ReminderEngine.schedule(ctx)
        ReminderEngine.schedule(ctx)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val alarms = shadowOf(am).scheduledAlarms
        assertEquals(1, alarms.size)
        assertTrue(alarms[0].triggerAtMs > System.currentTimeMillis())
    }

    @Test fun bootAndTimeChangeReceiversAreRegistered() {
        val pm = ctx.packageManager
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) {
            val names = pm.queryBroadcastReceivers(Intent(action), 0).map { it.activityInfo.name }
            assertTrue("no receiver for $action: $names", names.any { it.endsWith("BootReceiver") })
        }
    }

    @Test fun manifestHasNoInternetPermission() {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
        assertFalse(info.requestedPermissions.orEmpty().contains("android.permission.INTERNET"))
    }
}

package com.spendza.app

import com.spendza.app.data.Reminder
import com.spendza.app.data.ReminderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class NotificationPrivacyTest {
    private val r = Reminder(
        ReminderKind.EMI, 7L, 20_000L, "emi-7-20000",
        title = "Car loan EMI due tomorrow", body = "₹12,500 is due", subText = "Car loan", overdue = false,
    )

    @Test fun unlockedAppShowsTheDetails() = assertEquals(r, ReminderEngine.forNotification(r, appLocked = false))

    @Test fun appLockHidesNameAndAmountButKeepsTheReminderIdentity() {
        val shown = ReminderEngine.forNotification(r, appLocked = true)
        for (secret in listOf("Car loan", "12,500", "EMI")) {
            assertFalse(listOf(shown.title, shown.body, shown.subText).any { secret in it })
        }
        assertEquals(r.key, shown.key)
    }
}

package com.spendza.app

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.spendza.app.data.AppDatabase
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Run alone in a fresh process: hides the database key, opens the app, then puts the key back. */
@RunWith(AndroidJUnit4::class)
class RecoveryScreenTest {
    @Test fun anUnreadableDatabaseShowsRecoveryInsteadOfCrashing() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("phase") == "locked")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val key = File(ctx.noBackupFilesDir, "spendza.db.key")
        val hidden = File(key.path + ".test")
        // Android 15+ delivers the boot broadcast again after a force-stop, so the reminder receiver may already
        // have opened the database in this process. Let it finish, then close it so the app has to open it afresh.
        Thread.sleep(5_000)
        AppDatabase.forget()
        val before = ctx.getDatabasePath("spendza.db").readBytes()
        check(key.renameTo(hidden))
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                // Looks at the real screen, and prints it if the recovery message never appears.
                val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                if (!device.wait(Until.hasObject(By.textContains("open your data")), 30_000)) {
                    val screen = java.io.ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
                    fail("no recovery screen; showing: " + Regex("(?:text|content-desc|package)=\"([^\"]+)\"").findAll(screen).map { it.groupValues[1] }.distinct().joinToString(" | "))
                }
            }
            check(before.contentEquals(ctx.getDatabasePath("spendza.db").readBytes())) { "the database changed" }
        } finally {
            check(hidden.renameTo(key))
        }
    }
}

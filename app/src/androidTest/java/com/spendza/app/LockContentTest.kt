package com.spendza.app

import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Needs a device PIN (set by emulator-checks.sh), so the lock really stays engaged. */
@RunWith(AndroidJUnit4::class)
class LockContentTest {
    @Test fun nothingFromTheAppIsOnScreenWhileLocked() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("pinSet") == "true")
        val instr = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instr)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var vm: AppViewModel? = null
            scenario.onActivity { vm = ViewModelProvider(it)[AppViewModel::class.java] }
            assertTrue(device.wait(Until.hasObject(By.desc("Settings")), 30_000))
            try {
                instr.runOnMainSync { vm!!.setAppLock(true) }
                Thread.sleep(1_000)
                device.pressHome()
                assertTrue(device.wait(Until.gone(By.desc("Settings")), 10_000))
                val ctx = instr.targetContext
                ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Thread.sleep(3_000)
                // Dismiss the system unlock prompt. With a PIN the first Back may only close the keyboard.
                var shown = false
                repeat(3) {
                    if (!shown) {
                        device.pressBack()
                        shown = device.wait(Until.hasObject(By.text("Spendza is locked")), 5_000)
                    }
                }
                if (!shown) {
                    val out = java.io.ByteArrayOutputStream()
                    device.dumpWindowHierarchy(out)
                    org.junit.Assert.fail("lock screen expected, UI=" + out.toString().take(4000))
                }
                assertTrue("app content must not exist while locked", !device.hasObject(By.desc("Settings")))
            } finally {
                instr.runOnMainSync { vm?.setAppLock(false) }
            }
        }
    }
}

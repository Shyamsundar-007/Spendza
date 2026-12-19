package com.spendza.app

import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Uses a plain ActivityScenario (no Compose test rule) so the app runs in real time, and UiAutomator to look at what is
 * really on screen. This image has no screen lock or biometrics, which is exactly the state the lock-out fix covers.
 */
@RunWith(AndroidJUnit4::class)
class LockTest {
    private val instr get() = InstrumentationRegistry.getInstrumentation()

    private fun pollUntil(timeoutMs: Long, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(200) }
        return cond()
    }

    @Test fun appLockWithoutAnyScreenLockUnlocksItselfAndSecureFlagFollowsTheSetting() {
        val status = BiometricManager.from(instr.targetContext).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
        assumeTrue("This image has a screen lock or biometrics enrolled", status == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED)
        val device = UiDevice.getInstance(instr)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var vm: AppViewModel? = null
            scenario.onActivity { vm = ViewModelProvider(it)[AppViewModel::class.java] }
            fun secure(): Boolean {
                var flags = 0
                scenario.onActivity { flags = it.window.attributes.flags }
                return flags and WindowManager.LayoutParams.FLAG_SECURE != 0
            }
            assertTrue("Home must be reached (onboarding is completed by earlier tests)", device.wait(Until.hasObject(By.desc("Settings")), 30_000))
            try {
                instr.runOnMainSync { vm!!.setAppLock(true) }
                assertTrue("FLAG_SECURE must be set while app lock is on", pollUntil(10_000) { secure() })
                // Background the app the way a user does: Home button, then open it again from the launcher intent.
                device.pressHome()
                assertTrue("launcher must come to the front", device.wait(Until.gone(By.desc("Settings")), 10_000))
                val launch = instr.targetContext.packageManager.getLaunchIntentForPackage(instr.targetContext.packageName)!!
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                instr.targetContext.startActivity(launch)
                val locked = device.wait(Until.hasObject(By.text("Spendza is locked")), 20_000)
                if (!locked) {
                    val out = java.io.ByteArrayOutputStream()
                    device.dumpWindowHierarchy(out)
                    fail("lock screen did not appear after backgrounding. prefs=${vm!!.prefs.value} UI=" + out.toString().take(3000))
                }
                device.findObject(By.text("Unlock")).click()
                // Nothing is enrolled, so the prompt could never succeed. The lock must switch itself off instead of trapping the data.
                assertTrue("app lock must switch itself off when no screen lock exists", pollUntil(15_000) { vm!!.prefs.value?.appLock == false })
                assertTrue("lock screen must disappear", device.wait(Until.gone(By.text("Spendza is locked")), 10_000))
                assertTrue("FLAG_SECURE must be cleared once the lock is off", pollUntil(10_000) { !secure() })
            } finally {
                instr.runOnMainSync { vm?.setAppLock(false) }
            }
        }
    }
}

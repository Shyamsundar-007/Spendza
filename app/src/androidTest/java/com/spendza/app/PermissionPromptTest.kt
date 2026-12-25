package com.spendza.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Runs first, on a fresh install: the EMI screen must ask for notification permission through the real system dialog. */
@RunWith(AndroidJUnit4::class)
class PermissionPromptTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun granted(): Boolean {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    @Test fun emiScreenAsksForNotificationPermissionAndAllowingWorks() {
        assumeTrue("Runtime notification permission needs Android 13+", Build.VERSION.SDK_INT >= 33)
        rule.startIfOnboarding()
        assumeTrue("Permission was already granted on this image", !granted())
        rule.onAllNodesWithText("EMIs")[0].performScrollTo().performClick()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val allowRes = By.res("com.android.permissioncontroller:id/permission_allow_button")
        // waitUntil keeps Compose's test clock running, which the screen needs in order to launch the permission request.
        try {
            rule.waitUntil(45_000) { device.hasObject(allowRes) || device.hasObject(By.text("Allow")) }
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            val out = java.io.ByteArrayOutputStream()
            device.dumpWindowHierarchy(out)
            val xml = out.toString()
            fun all(a: String) = Regex("$a=\"([^\"]+)\"").findAll(xml).map { it.groupValues[1] }.distinct().toList()
            val asked = InstrumentationRegistry.getInstrumentation().targetContext
                .getSharedPreferences("spendza_reminders", android.content.Context.MODE_PRIVATE).getBoolean("asked", false)
            val focus = device.executeShellCommand("dumpsys window").lines().filter { "mCurrentFocus" in it }.joinToString { it.trim() }
            org.junit.Assert.fail("permission dialog did not appear. asked=$asked focus=$focus packages=${all("package")} texts=${all("text")} descriptions=${all("content-desc")}")
        }
        val allow = device.findObject(allowRes) ?: device.findObject(By.text("Allow"))
        assertNotNull("System notification permission dialog did not appear", allow)
        allow.click()
        // The system dialog can ignore a tap that arrives while it is still animating in: tap again while it is shown.
        var lastTap = System.currentTimeMillis()
        rule.waitUntil(15_000) {
            if (!granted() && System.currentTimeMillis() - lastTap > 2_000) {
                (device.findObject(allowRes) ?: device.findObject(By.text("Allow")))?.click()
                lastTap = System.currentTimeMillis()
            }
            granted()
        }
    }
}

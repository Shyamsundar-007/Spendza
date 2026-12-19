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
        val allow = device.wait(Until.findObject(By.res("com.android.permissioncontroller:id/permission_allow_button")), 20_000)
            ?: device.wait(Until.findObject(By.text("Allow")), 5_000)
        assertNotNull("System notification permission dialog did not appear", allow)
        allow.click()
        rule.waitUntil(15_000) { granted() }
    }
}

package com.spendza.app

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Sets the lock preference so the script can kill and relaunch the app from outside. */
@RunWith(AndroidJUnit4::class)
class LockStateTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun setLock() {
        val wanted = InstrumentationRegistry.getArguments().getString("lock")
        assumeTrue(wanted != null)
        if (wanted == "on") rule.startIfOnboarding()
        val vm = rule.runOnUiThread { ViewModelProvider(rule.activity)[AppViewModel::class.java] }
        rule.runOnUiThread { vm.setAppLock(wanted == "on") }
        rule.waitUntil(10_000) { vm.prefs.value?.appLock == (wanted == "on") }
    }
}

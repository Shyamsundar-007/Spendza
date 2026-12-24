package com.spendza.app

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Needs a device PIN (set by emulator-checks.sh), so the lock really stays engaged. */
@RunWith(AndroidJUnit4::class)
class LockContentTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun vm(): AppViewModel = rule.runOnUiThread { ViewModelProvider(rule.activity)[AppViewModel::class.java] }
    private fun count(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().size

    @Test fun openSheetAndAppContentAreGoneWhileLocked() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("pinSet") == "true")
        rule.startIfOnboarding()
        val vm = vm()
        try {
            rule.runOnUiThread { vm.setAppLock(true) }
            rule.waitUntil(10_000) { vm.prefs.value?.appLock == true }
            rule.onNodeWithContentDescription("Add transaction").performClick()
            rule.waitForText("New expense")
            rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            rule.waitForText("Spendza is locked")
            assertTrue("sheet must not survive over the lock screen", count("New expense") == 0)
            assertTrue("app content must not exist while locked",
                rule.onAllNodesWithContentDescription("Settings").fetchSemanticsNodes().isEmpty())
        } finally {
            rule.runOnUiThread { vm.setAppLock(false) }
        }
    }

    @Test fun unsavedEntrySurvivesLocking() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("pinSet") == "true")
        rule.startIfOnboarding()
        val vm = vm()
        try {
            rule.runOnUiThread { vm.setAppLock(true) }
            rule.waitUntil(10_000) { vm.prefs.value?.appLock == true }
            rule.onNodeWithContentDescription("Add transaction").performClick()
            rule.waitForText("New expense")
            rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("432")
            rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            rule.waitForText("Spendza is locked")
            // Turning the lock off stands in for a successful unlock.
            rule.runOnUiThread { vm.setAppLock(false) }
            rule.waitForText("New expense")
            assertTrue("typed amount was lost",
                rule.onAllNodesWithText("432", substring = true).fetchSemanticsNodes().isNotEmpty())
        } finally {
            rule.runOnUiThread { vm.setAppLock(false); vm.sheet.value = null }
        }
    }
}

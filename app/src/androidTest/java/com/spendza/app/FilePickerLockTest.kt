package com.spendza.app

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/** App lock on, through the real system file picker and PIN prompt: an encrypted backup, then a restore of it. */
@RunWith(AndroidJUnit4::class)
class FilePickerLockTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instr)

    private fun shell(c: String) = device.executeShellCommand(c)
    private fun waitFor(s: BySelector, what: String) = run {
        runCatching { rule.waitUntil(20_000) { device.hasObject(s) } }
        device.findObject(s)
    } ?: run {
        val out = java.io.ByteArrayOutputStream()
        device.dumpWindowHierarchy(out)
        val seen = Regex("(?:text|content-desc)=\"([^\"]+)\"").findAll(out.toString()).map { it.groupValues[1] }.toList()
        throw AssertionError("$what not found. On screen: $seen")
    }

    private fun pump(what: String, timeout: Long = 20_000, done: () -> Boolean) {
        try {
            rule.waitUntil(timeout) { done() }
        } catch (e: Throwable) {
            waitFor(By.text(Pattern.compile("(?!)")), what)
        }
    }

    private fun enterPin() {
        // Wait through the Compose rule: its clock only draws frames while the test is waiting on it.
        pump("unlock prompt") { device.hasObject(By.text("Unlock Spendza")) }
        Thread.sleep(3_000)
        shell("input keyevent KEYCODE_1 KEYCODE_2 KEYCODE_3 KEYCODE_4")
        Thread.sleep(500)
        device.pressEnter()
        if (runCatching { pump("prompt closed", 8_000) { !device.hasObject(By.text("Unlock Spendza")) } }.isFailure) {
            // Some images do not route injected keys to the prompt: tap the on-screen keypad instead.
            listOf("1", "2", "3", "4").forEach { d -> (device.findObject(By.desc(d)) ?: device.findObject(By.text(d)))?.click(); Thread.sleep(300) }
            (device.findObject(By.desc("Next")) ?: device.findObject(By.desc("Done")) ?: device.findObject(By.desc("Enter")))?.click()
                ?: device.pressEnter()
        }
        try {
            rule.waitUntil(20_000) { rule.onAllNodes(androidx.compose.ui.test.hasText("Spendza is locked")).fetchSemanticsNodes().isEmpty() }
        } catch (e: Throwable) {
            val out = java.io.ByteArrayOutputStream()
            device.dumpWindowHierarchy(out)
            val seen = Regex("(?:text|content-desc|package)=\"([^\"]+)\"").findAll(out.toString()).map { it.groupValues[1] }.distinct().toList()
            throw AssertionError("still locked after entering the PIN. On screen: $seen; focus: " + shell("dumpsys window").lines().filter { "mCurrentFocus" in it })
        }
    }

    @Test fun backupAndRestoreThroughThePickerWithAppLockOn() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("pinSet") == "true")
        rule.startIfOnboarding()
        val vm = rule.runOnUiThread { ViewModelProvider(rule.activity)[AppViewModel::class.java] }
        try {
            rule.runOnUiThread { vm.setAppLock(true) }
            rule.waitUntil(10_000) { vm.prefs.value?.appLock == true }
            rule.onNodeWithContentDescription("Settings").performClick()
            rule.waitForText("Back up")
            rule.onNodeWithText("Back up").performScrollTo().performClick()
            rule.waitForText("Back up your data")
            rule.onAllNodes(hasSetTextAction())[0].performTextInput("secret12")
            rule.waitForText("Confirm password")
            rule.onAllNodes(hasSetTextAction())[1].performTextInput("secret12")
            rule.onNodeWithText("Choose location").performClick()

            waitFor(By.text(Pattern.compile("(?i)save")).clickable(true), "picker Save button").click()
            enterPin()
            var listing = ""
            rule.waitUntil(30_000) {
                listing = shell("ls -l /sdcard/Download")
                listing.lines().any { it.contains("spendza-backup") && !it.contains(" 0 ") }
            }
            Thread.sleep(3_000)

            rule.waitForText("Restore from backup")
            rule.onNodeWithText("Restore from backup").performScrollTo().performClick()
            waitFor(By.textContains("spendza-backup"), "backup file in picker").click()
            enterPin()
            rule.waitForText("Encrypted backup")
            rule.onAllNodes(hasSetTextAction())[0].performTextInput("secret12")
            rule.onNodeWithText("Unlock").performClick()
            rule.waitForText("Replace current data?", 40_000)
            rule.onNodeWithText("Replace").performClick()
            rule.waitForText("Backup restored", 40_000)
        } finally {
            rule.runOnUiThread { vm.setAppLock(false) }
        }
    }
}

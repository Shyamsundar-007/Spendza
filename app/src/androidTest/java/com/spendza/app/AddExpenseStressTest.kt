package com.spendza.app

import android.util.Log
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.spendza.app.data.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

private const val REPEATS = 15
private const val SAVED_FILE = "stress-saved.txt"

@RunWith(AndroidJUnit4::class)
class AddExpenseStressTest {
    @get:Rule val permissions: GrantPermissionRule = GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val instr get() = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = instr.targetContext
    private val db get() = AppDatabase.get(ctx)
    private val device get() = UiDevice.getInstance(instr)
    private val anim get() = InstrumentationRegistry.getArguments().getString("anim") ?: "off"

    private fun keyboardShown() = device.executeShellCommand("dumpsys input_method").contains("mInputShown=true")
    private fun exists(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun rows(note: String) = runBlocking { db.transactionDao().getAll() }.filter { it.note == note }
    private fun button() = rule.onNodeWithText("Add expense")
    private fun savedWithin(note: String, ms: Long) = runCatching { rule.waitUntil(ms) { rows(note).isNotEmpty() } }.isSuccess

    private fun hideKeyboard() {
        if (keyboardShown()) device.pressBack()
        val end = System.currentTimeMillis() + 5_000
        while (keyboardShown() && System.currentTimeMillis() < end) Thread.sleep(100)
    }

    /** Returns null on success, otherwise what went wrong. */
    private fun saveOnce(mode: String, delayMs: Long, i: Int): String? {
        val note = if (mode == "t3") "UI form expense $anim $i" else "stress-$anim-$mode-$delayMs-$i"
        if (exists("New expense")) {
            rule.onNodeWithContentDescription("Close").performScrollTo().performClick()
            rule.waitUntil(10_000) { !exists("New expense") }
        }
        rule.onNodeWithContentDescription("Add transaction").performClick()
        rule.waitForText("New expense")
        if (mode == "t3") {
            button().performScrollTo().performClick()
            rule.waitForText("Enter an amount above zero (max 2 decimals)")
            rule.waitForText("Pick a category")
        }
        val amount = rule.onAllNodes(hasSetTextAction())[0]
        if (mode == "t3") amount.performTextInput("abc")
        amount.performTextInput("250.50")
        rule.onAllNodesWithText("Bills").onLast().performScrollTo().performClick()
        rule.onNodeWithText("Note (optional)").performScrollTo().performTextInput(note)

        var kb = "unchecked"
        when (mode) {
            "open" -> {
                if (delayMs > 0) { Thread.sleep(delayMs); kb = keyboardShown().toString() }
                button().performScrollTo().performClick()
            }
            "closed" -> {
                Thread.sleep(500)
                val before = keyboardShown()
                hideKeyboard()
                Thread.sleep(delayMs)
                kb = "openedBefore=$before,atTap=${keyboardShown()}"
                button().performScrollTo().performClick()
            }
            "closing" -> {
                Thread.sleep(500)
                val before = keyboardShown()
                if (before) device.pressBack()
                kb = "openedBefore=$before"
                button().performScrollTo().performClick()
            }
            "touch" -> {
                button().performScrollTo()
                rule.waitForIdle()
                kb = keyboardShown().toString()
                val target = device.wait(Until.findObject(By.text("Add expense")), 3_000)
                if (target == null) return report(note, mode, delayMs, i, kb, "button not found on screen")
                target.click()
            }
            else -> button().performScrollTo().performClick()
        }

        if (!savedWithin(note, 15_000)) {
            val kbNow = keyboardShown()
            val open = exists("New expense")
            val amountErr = exists("Enter an amount above zero (max 2 decimals)")
            val categoryErr = exists("Pick a category")
            val screen = rule.screenDump()
            var second = "not tried"
            if (open) second = runCatching { button().performScrollTo().performClick(); savedWithin(note, 5_000) }.getOrElse { false }.toString()
            return report(note, mode, delayMs, i, kb, "NOT SAVED kbNow=$kbNow sheetOpen=$open amountError=$amountErr categoryError=$categoryErr secondTapSaved=$second screen=$screen")
        }
        Thread.sleep(300)
        val found = rows(note)
        if (found.size != 1 || found[0].amountMinor != 25_050L) return report(note, mode, delayMs, i, kb, "wrong rows: ${found.size}")
        File(ctx.filesDir, SAVED_FILE).appendText("$note\n")
        Log.i("STRESS", "OK anim=$anim mode=$mode delay=$delayMs i=$i kb=$kb")
        if (runCatching { rule.waitUntil(10_000) { !exists("New expense") } }.isFailure) return report(note, mode, delayMs, i, kb, "saved but sheet stayed open")
        runCatching { rule.waitUntil(8_000) { !exists("Added") } }
        return null
    }

    private fun report(note: String, mode: String, delayMs: Long, i: Int, kb: String, what: String): String {
        val line = "FAIL anim=$anim mode=$mode delay=$delayMs i=$i kb=$kb $what"
        Log.i("STRESS", line)
        return line
    }

    private fun repeatMode(mode: String, delayMs: Long = 0) {
        rule.startIfOnboarding()
        val failures = (1..REPEATS).mapNotNull { i ->
            runCatching { saveOnce(mode, delayMs, i) }.getOrElse { report("", mode, delayMs, i, "unknown", "exception ${it.message?.take(600)}") }
        }
        Log.i("STRESS", "TOTAL anim=$anim mode=$mode delay=$delayMs attempts=$REPEATS failed=${failures.size}")
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun keyboardOpen0() = repeatMode("open", 0)
    @Test fun keyboardOpen100() = repeatMode("open", 100)
    @Test fun keyboardOpen300() = repeatMode("open", 300)
    @Test fun keyboardOpen1000() = repeatMode("open", 1000)
    @Test fun keyboardClosed0() = repeatMode("closed", 0)
    @Test fun keyboardClosed1000() = repeatMode("closed", 1000)
    @Test fun tapWhileClosing() = repeatMode("closing")
    @Test fun realScreenTouch() = repeatMode("touch")
    @Test fun exactT3Flow() = repeatMode("t3")
}

/** Run in a new process after a force-stop. */
@RunWith(AndroidJUnit4::class)
class AddExpenseStressVerifyTest {
    @Test fun everySavedExpenseIsStoredExactlyOnce() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val t3 = InstrumentationRegistry.getArguments().getString("mode") == "t3"
        val expected = if (t3) listOf("UI form expense") else File(ctx.filesDir, SAVED_FILE).readLines()
        val counts = runBlocking { AppDatabase.get(ctx).transactionDao().getAll() }.groupingBy { it.note }.eachCount()
        val missing = expected.filter { it !in counts }
        val duplicated = expected.filter { (counts[it] ?: 0) > 1 }
        Log.i("STRESS", "VERIFY expected=${expected.size} missing=${missing.size} duplicated=${duplicated.size}")
        assertTrue("nothing recorded", expected.isNotEmpty())
        assertTrue("missing=$missing duplicated=$duplicated", missing.isEmpty() && duplicated.isEmpty())
    }
}

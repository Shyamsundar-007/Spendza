package com.spendza.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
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
import androidx.test.uiautomator.UiDevice
import com.spendza.app.data.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * With the keyboard open on Add expense, Back must close only the keyboard.
 * Uses real system input: the Back key, or an edge swipe when run with `-e nav gesture`
 * (scripts/back-checks.sh switches the navigation mode to match).
 */
@RunWith(AndroidJUnit4::class)
class BackKeyboardTest {
    @get:Rule val permissions: GrantPermissionRule = GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val instr get() = InstrumentationRegistry.getInstrumentation()
    private val device get() = UiDevice.getInstance(instr)
    private val gesture get() = InstrumentationRegistry.getArguments().getString("nav") == "gesture"

    private fun keyboardShown() = device.executeShellCommand("dumpsys input_method").contains("mInputShown=true")
    private fun sheetOpen() = rule.onAllNodesWithText("New expense").fetchSemanticsNodes().isNotEmpty()
    private fun field(index: Int) = rule.onAllNodes(hasSetTextAction())[index]
    private fun assertTyped(value: String) {
        val fields = rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes()
            .map { it.config.getOrNull(SemanticsProperties.EditableText)?.text }
        assertTrue("no field holds '$value'; fields hold $fields", value in fields)
    }

    private fun settle() {
        Thread.sleep(1_000)
        rule.waitForIdle()
    }

    private fun awaitKeyboard(shown: Boolean) {
        runCatching { rule.waitUntil(10_000) { keyboardShown() == shown } }
        assertEquals("keyboard shown (sheet open: ${sheetOpen()})", shown, keyboardShown())
    }

    private fun back() {
        if (gesture) {
            val y = device.displayHeight / 3
            device.executeShellCommand("input swipe 1 $y ${device.displayWidth * 2 / 3} $y 150")
        } else {
            device.executeShellCommand("input keyevent 4")
        }
        settle()
    }

    private fun backHidesOnlyTheKeyboard() {
        awaitKeyboard(true)
        settle()
        back()
        assertTrue("Back closed the whole form", sheetOpen())
        awaitKeyboard(false)
    }

    private fun backClosesTheForm() {
        back()
        runCatching { rule.waitUntil(10_000) { !sheetOpen() } }
        assertTrue("second Back should close the form", !sheetOpen())
    }

    private fun openForm() {
        rule.startIfOnboarding()
        rule.onNodeWithContentDescription("Add transaction").performClick()
        rule.waitForText("New expense")
    }

    /**
     * Flips the Repeat switch and confirms it took. A tap made while the sheet is still moving for the keyboard
     * is occasionally ignored on CI emulators, so this setup step (not the Back checks) may tap again.
     */
    private fun setRepeat(on: Boolean) {
        fun applied() = rule.onAllNodesWithText("Weekly").fetchSemanticsNodes().isNotEmpty() == on
        for (attempt in 1..3) {
            rule.onNode(isToggleable()).performScrollTo().performClick()
            if (runCatching { rule.waitUntil(3_000) { applied() } }.isSuccess) return
        }
        assertTrue("Repeat switch did not change", applied())
    }

    @Test
    fun firstBackHidesKeyboardAndSecondClosesForm() {
        openForm()
        field(0).performTextInput("250.50")
        backHidesOnlyTheKeyboard()
        assertTyped("250.50")
        backClosesTheForm()
    }

    @Test
    fun backKeepsEveryEnteredValueAndTheExpenseSaves() {
        val note = "back-regression-${System.currentTimeMillis()}"
        openForm()
        field(0).performTextInput("250.50")
        rule.onAllNodesWithText("Bills").onLast().performScrollTo().performClick()
        setRepeat(true)
        field(1).performScrollTo().performTextInput(note)
        backHidesOnlyTheKeyboard()
        assertTyped("250.50")
        assertTyped(note)
        rule.onNodeWithText("Weekly").assertExists()
        // Repeat was only switched on to prove it survives; switch it off so exactly one row is saved.
        setRepeat(false)
        rule.onNodeWithText("Add expense").performScrollTo().performClick()

        val db = AppDatabase.get(instr.targetContext)
        fun saved() = runBlocking { db.transactionDao().getAll() }.filter { it.note == note }
        rule.waitUntil(15_000) { saved().isNotEmpty() }
        val row = saved().single()
        assertEquals(25_050L, row.amountMinor)
        assertEquals(LocalDate.now().toEpochDay(), row.epochDay)
        assertEquals("Bills", runBlocking { db.categoryDao().get(row.categoryId) }?.name)
    }

    @Test
    fun formSurvivesRepeatedKeyboardOpenAndBack() {
        openForm()
        field(0).performTextInput("99")
        field(1).performScrollTo().performTextInput("again")
        backHidesOnlyTheKeyboard()
        repeat(6) { i ->
            field(i % 2).performScrollTo().performClick()
            backHidesOnlyTheKeyboard()
        }
        assertTyped("99")
        assertTyped("again")
    }
}

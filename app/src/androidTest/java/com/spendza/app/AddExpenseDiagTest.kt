package com.spendza.app

import android.graphics.Bitmap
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
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.spendza.app.data.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AddExpenseDiagTest {
    @get:Rule val permissions: GrantPermissionRule = GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val instr get() = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = instr.targetContext
    private val device get() = UiDevice.getInstance(instr)
    private val anim get() = InstrumentationRegistry.getArguments().getString("anim") ?: "off"

    private fun keyboardShown() = device.executeShellCommand("dumpsys input_method").contains("mInputShown=true")
    private fun exists(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun log(s: String) { Log.i("STRESS", "anim=$anim $s") }
    private fun within(ms: Long, c: () -> Boolean) = runCatching { rule.waitUntil(ms) { c() } }.isSuccess
    private fun button() = rule.onNodeWithText("Add expense")
    private fun shot(name: String) {
        val bmp = instr.uiAutomation.takeScreenshot() ?: return
        File(ctx.filesDir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }
    private fun where() = runCatching {
        val n = button().fetchSemanticsNode()
        "button=${n.boundsInWindow} root=${n.root}".substringBefore(" root=")
    }.getOrElse { "button=absent" }

    private fun open() {
        rule.onNodeWithContentDescription("Add transaction").performClick()
        rule.waitForText("New expense")
    }
    private fun close() {
        rule.onNodeWithContentDescription("Close").performScrollTo().performClick()
        rule.waitUntil(10_000) { !exists("New expense") }
    }

    private fun firstTap(variant: String) {
        rule.startIfOnboarding()
        for (i in 1..20) {
            open()
            if (variant == "settled") { within(5_000) { keyboardShown() }; Thread.sleep(1_000); rule.waitForIdle() }
            val before = "${where()} kb=${keyboardShown().takeIf { variant != "immediate" } ?: "unchecked"}"
            if (variant == "touch") { button().performScrollTo(); rule.waitForIdle() }
            if (variant == "touch") device.wait(Until.findObject(By.text("Add expense")), 3_000)?.click()
            else button().performScrollTo().performClick()
            if (!within(5_000) { exists("Pick a category") }) {
                log("FIRSTTAP variant=$variant i=$i IGNORED before[$before] after[${where()} kb=${keyboardShown()} sheetOpen=${exists("New expense")}]")
                shot("ignored-$variant-$anim-$i")
                Thread.sleep(2_000)
                val again = runCatching { button().performScrollTo().performClick(); within(3_000) { exists("Pick a category") } }.getOrElse { false }
                val touch = if (again) "not needed" else runCatching { device.findObject(By.text("Add expense")).click(); within(3_000) { exists("Pick a category") }.toString() }.getOrElse { "no node" }
                log("FIRSTTAP variant=$variant i=$i secondTapWorked=$again realTouchWorked=$touch")
                shot("after-$variant-$anim-$i")
                fail("tap ignored at attempt $i")
            }
            close()
        }
        log("FIRSTTAP variant=$variant 20 of 20 registered")
    }

    @Test fun firstTapImmediate() = firstTap("immediate")
    @Test fun firstTapSettled() = firstTap("settled")
    @Test fun firstTapRealTouch() = firstTap("touch")

    private fun closedSave(delayMs: Long) {
        rule.startIfOnboarding()
        var ok = 0; var failed = 0
        for (i in 1..15) {
            val note = "stress-closed-$anim-$delayMs-$i"
            open()
            rule.onAllNodes(hasSetTextAction())[0].performTextInput("250.50")
            rule.onAllNodesWithText("Bills").onLast().performScrollTo().performClick()
            rule.onNodeWithText("Note (optional)").performScrollTo().performTextInput(note)
            val opened = within(5_000) { keyboardShown() }
            Espresso.closeSoftKeyboard()
            val hidden = within(5_000) { !keyboardShown() }
            Thread.sleep(delayMs)
            val sheet = exists("New expense")
            val saved = sheet && runCatching {
                button().performScrollTo().performClick()
                within(10_000) { runBlocking { AppDatabase.get(ctx).transactionDao().getAll() }.count { it.note == note } == 1 }
            }.getOrElse { false }
            if (saved) { ok++; File(ctx.filesDir, "stress-saved.txt").appendText("$note\n"); within(10_000) { !exists("New expense") } }
            else {
                failed++; log("CLOSED delay=$delayMs i=$i FAIL opened=$opened hidden=$hidden sheetOpen=$sheet"); shot("closed-$anim-$delayMs-$i")
                break
            }
            if (!opened || !hidden) log("CLOSED delay=$delayMs i=$i note: opened=$opened hidden=$hidden")
            within(8_000) { !exists("Added") }
        }
        log("CLOSED delay=$delayMs saved=$ok failed=$failed")
        if (failed > 0) fail("closed keyboard save failed")
    }

    @Test fun closedKeyboard0() = closedSave(0)
    @Test fun closedKeyboard1000() = closedSave(1000)

    private fun back(kind: String) {
        rule.startIfOnboarding()
        for (i in 1..5) {
            if (!exists("New expense")) open()
            rule.onAllNodes(hasSetTextAction())[0].performTextInput("1")
            val opened = within(5_000) { keyboardShown() }
            Thread.sleep(1_000)
            if (i == 1) shot("$kind-$anim-before")
            device.executeShellCommand(if (kind == "key") "input keyevent 4" else "input swipe 2 ${device.displayHeight / 3} ${device.displayWidth * 2 / 3} ${device.displayHeight / 3} 200")
            Thread.sleep(2_000)
            rule.waitForIdle()
            log("BACK $kind i=$i keyboardWasOpen=$opened after: keyboardOpen=${keyboardShown()} sheetOpen=${exists("New expense")}")
            if (i == 1) shot("$kind-$anim-after")
            if (exists("New expense")) close()
        }
    }

    @Test fun backKey() = back("key")
    @Test fun backGesture() = back("gesture")
}

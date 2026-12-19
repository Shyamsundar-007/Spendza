package com.spendza.app

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.spendza.app.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class EmulatorTest {
    @get:Rule val permissions: GrantPermissionRule = GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val ctx: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val db: AppDatabase get() = AppDatabase.get(ctx)
    private val today: Long get() = LocalDate.now().toEpochDay()

    private fun vm(): AppViewModel = rule.runOnUiThread { ViewModelProvider(rule.activity)[AppViewModel::class.java] }
    private fun onMain(block: () -> Unit) = rule.runOnUiThread { block() }
    private fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() } }

    private fun billsId(): Long = runBlocking {
        withTimeout(20_000) { while (db.categoryDao().getAll().isEmpty()) delay(200) }
        db.categoryDao().getAll().first { it.name == "Bills" }.id
    }

    private fun seed() = runBlocking {
        val bills = billsId()
        val ob = ObligationRepository(db)
        if (db.subscriptionDao().getAll().none { it.name == "Netflix" }) {
            ob.addSubscription(SubscriptionEntity(name = "Netflix", amountMinor = 19_900, freq = BillFreq.MONTHLY, anchorEpochDay = today + 2, nextDueEpochDay = today + 2, categoryId = bills))
        }
        if (db.loanDao().getAll().none { it.name == "Bike loan" }) {
            ob.addLoan(
                LoanEntity(
                    name = "Bike loan", originalMinor = 10_000_000, outstandingMinor = 9_000_000, emiMinor = 888_488, freq = BillFreq.MONTHLY,
                    annualRateBps = 1200, anchorEpochDay = today + 20, nextDueEpochDay = today + 20, startEpochDay = today - 60, categoryId = bills,
                ),
            )
        }
        if (db.transactionDao().getAll().none { it.note == "Emulator coffee" }) {
            Repository(db).saveTransaction(TransactionEntity(type = TxType.EXPENSE, amountMinor = 25_050, categoryId = bills, epochDay = today, note = "Emulator coffee"))
        }
    }

    @Test fun t1_everyTabAndSettingsOpenWithoutCrashing() {
        rule.startIfOnboarding()
        listOf("Transactions", "Analytics", "Budgets", "Intelligence", "Home").forEach { tab ->
            rule.openTab(tab)
            rule.waitForIdle()
            assertFalse("Activity finished after opening $tab", rule.activity.isFinishing)
        }
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.waitForText("Back up")
        rule.onNodeWithText("Export to CSV").assertExists()
        rule.onNodeWithText("Restore from backup").assertExists()
        back()
        rule.waitForDesc("Settings")
    }

    @Test fun t2_seededDataAppearsOnItsScreens() {
        rule.startIfOnboarding(); seed()
        rule.openTab("Home")
        rule.onAllNodesWithText("Subscriptions")[0].performScrollTo().performClick()
        rule.waitForText("Netflix")
        back(); rule.waitForDesc("Settings")
        rule.onAllNodesWithText("EMIs")[0].performScrollTo().performClick()
        rule.waitForText("Bike loan")
        back(); rule.waitForDesc("Settings")
        rule.openTab("Transactions")
        rule.waitForText("Emulator coffee")
    }

    @Test fun t3_addExpenseFormValidatesAndSaves() {
        rule.startIfOnboarding(); seed()
        rule.openTab("Home")
        rule.onNodeWithContentDescription("Add transaction").performClick()
        rule.waitForText("New expense")
        rule.onNodeWithText("Add expense").performScrollTo().performClick()
        rule.waitForText("Enter an amount above zero (max 2 decimals)")
        rule.waitForText("Pick a category")
        val amount = rule.onAllNodes(hasSetTextAction())[0]
        amount.performTextInput("abc")
        assertTrue("letters must be rejected", rule.onAllNodesWithText("abc").fetchSemanticsNodes().isEmpty())
        amount.performTextInput("250.50")
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Enter an amount above zero (max 2 decimals)").fetchSemanticsNodes().isEmpty() }
        rule.onAllNodesWithText("Bills").onLast().performScrollTo().performClick()
        rule.onNodeWithText("Note (optional)").performScrollTo().performTextInput("UI form expense")
        rule.onNodeWithText("Add expense").performScrollTo().performClick()
        rule.waitUntil(15_000) { runBlocking { db.transactionDao().getAll() }.any { it.note == "UI form expense" && it.amountMinor == 25_050L } }
    }

    @Test fun t4_intelligenceAndAssistantWorkOnRealData() {
        rule.startIfOnboarding(); seed()
        rule.openTab("Intelligence")
        rule.waitForText("Financial health", 30_000)
        rule.onAllNodesWithContentDescription("Ask Spendza")[0].performClick()
        val first = Assistant.suggestions.first()
        rule.waitForText(first)
        rule.onNodeWithText(first).performClick()
        val vm = vm()
        rule.waitUntil(20_000) { vm.chat.value.size >= 2 }
        assertNotNull(vm.chat.value[1].reply)
        onMain { vm.clearChat() }
    }

    @Test fun t5_doubleSaveIsIgnoredAndARetryAfterAFailedSaveIsNotSwallowed() {
        rule.startIfOnboarding(); seed()
        val vm = vm()
        val bills = billsId()
        val t = TransactionEntity(type = TxType.EXPENSE, amountMinor = 4_200, categoryId = bills, epochDay = today, note = "dup-check")
        onMain { vm.saveTransaction(t, null); vm.saveTransaction(t, null) }
        rule.waitUntil(10_000) { runBlocking { db.transactionDao().getAll() }.any { it.note == "dup-check" } }
        Thread.sleep(1_500)
        assertEquals("a double tap must create exactly one transaction", 1, runBlocking { db.transactionDao().getAll() }.count { it.note == "dup-check" })
        val bad = t.copy(amountMinor = 0, note = "retry-check")
        onMain { vm.saveTransaction(bad, null) }
        Thread.sleep(800)
        val good = bad.copy(amountMinor = 1_100)
        onMain { vm.saveTransaction(good, null) }
        rule.waitUntil(10_000) { runBlocking { db.transactionDao().getAll() }.any { it.note == "retry-check" && it.amountMinor == 1_100L } }
    }

    @Test fun t6_remindersPostOnceAndAreNotRepeatedTheSameDay() {
        rule.startIfOnboarding(); seed()
        val bills = billsId()
        val ob = ObligationRepository(db)
        fun loan(name: String, due: Long) = LoanEntity(
            name = name, originalMinor = 5_000_000, outstandingMinor = 4_000_000, emiMinor = 500_000, freq = BillFreq.MONTHLY,
            annualRateBps = 1000, anchorEpochDay = due, nextDueEpochDay = due, startEpochDay = due - 400, categoryId = bills,
        )
        runBlocking {
            ob.addLoan(loan("Notify EMI", today + 1))
            ob.addLoan(loan("Long overdue EMI", today - 100))   // regression: used to be re-notified on every run
        }
        ctx.getSharedPreferences("spendza_reminders", Context.MODE_PRIVATE).edit().clear().commit()
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.cancelAll()
        val posted = runBlocking { ReminderEngine.run(ctx, db) }
        assertTrue("expected at least two reminders, got $posted", posted >= 2)
        fun titles() = nm.activeNotifications.map { it.notification.extras.getString(Notification.EXTRA_TITLE) to it.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() }
        rule.waitUntil(10_000) { titles().size >= 2 }
        assertTrue(titles().any { it.first == "EMI Reminder" && it.second?.contains("due tomorrow") == true })
        assertTrue(titles().any { it.first == "EMI overdue" })
        assertEquals("nothing may be re-posted on the same day", 0, runBlocking { ReminderEngine.run(ctx, db) })
    }

    @Test fun t7_backupRestoreAndCsvThroughRealFiles() {
        rule.startIfOnboarding(); seed()
        val vm = vm()
        val plain = File(ctx.cacheDir, "plain.spzb").apply { delete() }
        onMain { vm.backup(Uri.fromFile(plain), "") }
        rule.waitUntil(15_000) { plain.exists() && plain.length() > 0 }
        val data = BackupCodec.decode(String(plain.readBytes(), Charsets.UTF_8))
        assertTrue(data.subscriptions.any { it.name == "Netflix" })
        assertTrue(data.loans.any { it.name == "Bike loan" })

        val netflix = runBlocking { db.subscriptionDao().getAll() }.first { it.name == "Netflix" }
        runBlocking { ObligationRepository(db).deleteSubscription(netflix.id) }
        assertTrue(runBlocking { db.subscriptionDao().getAll() }.none { it.name == "Netflix" })
        onMain { vm.restoreFrom(Uri.fromFile(plain), null) }
        rule.waitUntil(15_000) { vm.restoreConfirm.value != null }
        onMain { vm.confirmRestore() }
        rule.waitUntil(15_000) { runBlocking { db.subscriptionDao().getAll() }.any { it.name == "Netflix" } }
        val after = runBlocking { BackupCodec.decode(Repository(db).backupJson()) }
        assertEquals(data.transactions.size, after.transactions.size)
        assertEquals(data.subscriptions.size, after.subscriptions.size)
        assertEquals(data.loans.size, after.loans.size)
        assertEquals(data.loanPayments.size, after.loanPayments.size)

        val enc = File(ctx.cacheDir, "enc.spzb").apply { delete() }
        onMain { vm.backup(Uri.fromFile(enc), "s3cret!") }
        rule.waitUntil(15_000) { enc.exists() && enc.length() > 0 }
        assertTrue(BackupCrypto.isEncrypted(enc.readBytes()))
        assertFalse(String(enc.readBytes(), Charsets.ISO_8859_1).contains("Netflix"))
        onMain { vm.restoreFrom(Uri.fromFile(enc), null) }
        rule.waitUntil(10_000) { vm.restorePasswordFor.value != null }
        onMain { vm.restorePasswordFor.value = null; vm.restoreFrom(Uri.fromFile(enc), "wrong") }
        Thread.sleep(2_500)
        assertNull("wrong password must not open the backup", vm.restoreConfirm.value)
        onMain { vm.restoreFrom(Uri.fromFile(enc), "s3cret!") }
        rule.waitUntil(15_000) { vm.restoreConfirm.value != null }
        onMain { vm.cancelRestore() }

        val csv = File(ctx.cacheDir, "export.csv").apply { delete() }
        onMain { vm.exportCsv(Uri.fromFile(csv)) }
        rule.waitUntil(15_000) { csv.exists() && csv.length() > 0 }
        val text = csv.readText()
        assertTrue(text.contains("Emulator coffee") && text.contains("Netflix") && text.contains("Bike loan"))
    }

    private fun pollUntil(timeoutMs: Long, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(200) }
        return cond()
    }

    @Test fun t8_appLockWithoutAnyScreenLockUnlocksItselfAndSecureFlagFollowsTheSetting() {
        rule.startIfOnboarding()
        val status = BiometricManager.from(ctx).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
        assumeTrue("This image has a screen lock or biometrics enrolled", status == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED)
        val vm = vm()
        val instr = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instr)
        fun secure() = rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        try {
            onMain { vm.setAppLock(true) }
            assertTrue("FLAG_SECURE must be set while app lock is on", pollUntil(10_000) { secure() })
            rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            // UiAutomator looks at what is really on screen, independent of Compose's test hooks.
            assertTrue("lock screen must appear after the app was backgrounded", device.wait(Until.hasObject(By.text("Spendza is locked")), 20_000))
            device.findObject(By.text("Unlock")).click()
            // Nothing is enrolled, so the prompt could never succeed. The lock must switch itself off instead of trapping the data.
            assertTrue("app lock must switch itself off when no screen lock exists", pollUntil(15_000) { vm.prefs.value?.appLock == false })
            assertTrue("lock screen must disappear", device.wait(Until.gone(By.text("Spendza is locked")), 10_000))
            assertTrue("FLAG_SECURE must be cleared once the lock is off", pollUntil(10_000) { !secure() })
        } finally {
            instr.runOnMainSync { vm.setAppLock(false) }
        }
    }
}

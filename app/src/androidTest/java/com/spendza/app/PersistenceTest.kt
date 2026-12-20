package com.spendza.app

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendza.app.data.AppDatabase
import com.spendza.app.data.CategoryPicker
import com.spendza.app.data.TxType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Runs after the app process was force-stopped: everything created earlier must still be there. */
@RunWith(AndroidJUnit4::class)
class PersistenceTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun dataAndSettingsSurviveAProcessRestart() {
        // Reaching Home without the Start screen proves the onboarding flag was persisted.
        rule.waitUntil(30_000) { rule.onAllNodesWithContentDescription("Settings").fetchSemanticsNodes().isNotEmpty() }
        val db = AppDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext)
        runBlocking {
            assertTrue(db.subscriptionDao().getAll().any { it.name == "Netflix" })
            assertTrue(db.loanDao().getAll().any { it.name == "Bike loan" })
            val notes = db.transactionDao().getAll().map { it.note }
            assertTrue("Emulator coffee missing", "Emulator coffee" in notes)
            assertTrue("UI form expense missing", "UI form expense" in notes)
            assertEquals("duplicate save must stay single", 1, notes.count { it == "dup-check" })
            val cats = db.categoryDao().getAll()
            assertTrue("Regular Income must not exist", cats.none { it.name == "Regular Income" })
            assertEquals(listOf("Personal Care", "Fitness"), CategoryPicker.options(cats, TxType.EXPENSE).map { it.name }.takeLast(2))
            assertEquals("Freelance", CategoryPicker.options(cats, TxType.INCOME).last().name)
        }
        val vm = rule.runOnUiThread { ViewModelProvider(rule.activity)[AppViewModel::class.java] }
        rule.waitUntil(10_000) { vm.prefs.value != null }
        assertTrue(vm.prefs.value!!.onboarded)
        assertTrue("app lock must have been switched off by the test", !vm.prefs.value!!.appLock)
        rule.openTab("Transactions")
        rule.waitForText("Emulator coffee")
    }
}

package com.spendza.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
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
import com.spendza.app.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/** Add tile, navigation to Settings > Categories, ordering and immediate refresh, on a real (emulated) device. */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class CategoryFlowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val db: AppDatabase get() = AppDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext)
    private fun cats() = runBlocking { db.categoryDao().getAll() }
    private fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() } }
    private fun waitForSeed() = runBlocking { withTimeout(20_000) { while (db.categoryDao().getAll().isEmpty()) delay(200) } }

    /**
     * The grid's tiles in the order the sheet shows them (the accessibility tree lists siblings in composition order,
     * so this does not depend on layout timing) must be exactly the categories the database says are offered for
     * [kind], followed by the Add tile. This proves the new category sits right before Add and Add is last.
     */
    private fun assertTilesMatchData(kind: TxType) {
        val expected = CategoryPicker.options(cats(), kind).map { it.name }
        var seen: List<String> = emptyList()
        try {
            rule.waitUntil(8_000) {
                val add = rule.onNodeWithContentDescription("Add category").fetchSemanticsNode()
                seen = add.parent!!.children.map { n ->
                    if (n.id == add.id) "+Add"
                    else n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: ""
                }
                val i = seen.indexOf("+Add")
                i >= expected.size && seen.subList(i - expected.size, i) == expected
            }
        } catch (e: ComposeTimeoutException) {
            fail("tiles do not match the data order: expected $expected right before +Add, saw $seen")
        }
    }

    /** Keeps the shared emulator data as it was (a longer Transactions list would hide rows other tests look for). */
    private fun removeTransactionsIn(categoryId: Long) = runBlocking {
        db.transactionDao().getAll().filter { it.categoryId == categoryId }.forEach { db.transactionDao().delete(it) }
    }

    private fun openNewTransactionSheet() {
        rule.openTab("Home")
        rule.onNodeWithContentDescription("Add transaction").performClick()
        rule.waitForText("New expense")
        rule.waitForDesc("Add category")
    }

    private fun createCategoryOnCategoriesScreen(name: String) {
        rule.waitForText("New category")
        rule.onNodeWithText("New category").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasSetTextAction())[0].performTextInput(name)
        rule.waitUntil(5_000) { rule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        var saved = false
        for (attempt in 1..3) {
            if (rule.onAllNodesWithText("Save").fetchSemanticsNodes().isNotEmpty()) {
                rule.onNodeWithText("Save").performScrollTo().performClick()
            }
            try {
                rule.waitUntil(8_000) { cats().any { it.name == name } }
                saved = true
                break
            } catch (e: ComposeTimeoutException) {
                // the tap can be swallowed while the sheet is still settling; try again
            }
        }
        assertTrue("category $name was not saved", saved)
        // wait until the editor sheet is gone, otherwise Back would close it instead of leaving the screen
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Save").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun a_expenseAddTileOpensExpenseCategoriesAndTheNewCategoryLandsBeforeAdd() {
        rule.startIfOnboarding(); waitForSeed()
        openNewTransactionSheet()
        assertTrue("Other must not be offered as a tile", rule.onAllNodesWithText("Other").fetchSemanticsNodes().isEmpty())
        assertTilesMatchData(TxType.EXPENSE)

        rule.onAllNodes(hasSetTextAction())[0].performTextInput("75")
        rule.onNodeWithContentDescription("Add category").performScrollTo().performClick()

        // Settings > Categories opens on the Expense tab
        rule.waitForText("New category")
        rule.waitForText("Food")
        assertTrue("Income categories must not show on the Expense tab", rule.onAllNodesWithText("Pocket Money").fetchSemanticsNodes().isEmpty())

        createCategoryOnCategoriesScreen("Fitness")
        back()

        // back on the sheet, form kept, new category visible without a restart
        rule.waitForText("New expense")
        rule.waitForText("Fitness")
        rule.waitUntil(10_000) { rule.onAllNodesWithText("New category").fetchSemanticsNodes().isEmpty() }
        rule.waitForText("75")
        assertTilesMatchData(TxType.EXPENSE)
        assertEquals("Fitness", CategoryPicker.options(cats(), TxType.EXPENSE).last().name)

        val fitness = cats().first { it.name == "Fitness" }
        assertEquals(TxType.EXPENSE, fitness.kind); assertFalse(fitness.isDefault)
        assertTrue("Add must never be stored as a category", cats().none { CategoryPicker.isReservedName(it.name) })

        rule.onAllNodesWithText("Fitness").onLast().performScrollTo().performClick()
        rule.onNodeWithText("Add expense").performScrollTo().performClick()
        rule.waitUntil(15_000) { runBlocking { db.transactionDao().getAll() }.any { it.amountMinor == 7_500L && it.categoryId == fitness.id } }
        removeTransactionsIn(fitness.id)
    }

    @Test fun b_incomeAddTileOpensIncomeCategoriesAndRegularIncomeIsNowIncome() {
        rule.startIfOnboarding(); waitForSeed()
        val all = cats()
        assertTrue(all.none { it.name == "Regular Income" })
        assertEquals(
            listOf("Income", "Gift", "Pocket Money"),
            all.filter { it.kind == TxType.INCOME && it.isDefault }.sortedBy { it.sortOrder }.map { it.name },
        )
        openNewTransactionSheet()
        rule.onAllNodesWithText("Income").onLast().performClick()
        rule.waitForText("New income")
        rule.waitForText("Gift")
        assertTrue(rule.onAllNodesWithText("Income").fetchSemanticsNodes().size >= 2)
        assertTilesMatchData(TxType.INCOME)

        rule.onNodeWithContentDescription("Add category").performScrollTo().performClick()
        rule.waitForText("New category")
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Food").fetchSemanticsNodes().isEmpty() }
        rule.waitForText("Pocket Money")

        createCategoryOnCategoriesScreen("Freelance")
        back()

        rule.waitForText("New income")
        rule.waitForText("Freelance")
        rule.waitUntil(10_000) { rule.onAllNodesWithText("New category").fetchSemanticsNodes().isEmpty() }
        assertTilesMatchData(TxType.INCOME)
        assertEquals("Freelance", CategoryPicker.options(cats(), TxType.INCOME).last().name)
        val freelance = cats().first { it.name == "Freelance" }
        assertEquals(TxType.INCOME, freelance.kind)

        rule.onAllNodes(hasSetTextAction())[0].performTextInput("900")
        rule.onAllNodesWithText("Freelance").onLast().performScrollTo().performClick()
        rule.onNodeWithText("Add income").performScrollTo().performClick()
        rule.waitUntil(15_000) {
            runBlocking { db.transactionDao().getAll() }.any { it.amountMinor == 90_000L && it.type == TxType.INCOME && it.categoryId == freelance.id }
        }
        removeTransactionsIn(freelance.id)
    }
}

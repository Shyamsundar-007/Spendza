package com.spendza.app

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Home dashboard: compact insight card, removed cards, section order, and Analytics navigation parity. Saves no data. */
@RunWith(AndroidJUnit4::class)
class HomeDashboardTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun count(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().size
    private fun countContaining(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().size
    private fun y(text: String): Float = rule.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y

    private fun showHome() {
        rule.startIfOnboarding()
        rule.openTab("Home")
        rule.waitForText("Recent transactions")
    }

    private fun assertOnAnalytics(how: String) {
        rule.waitForText("Spending by category")
        rule.waitUntil(10_000) { count("Recent transactions") == 0 }
        assertEquals("$how: Home content must be gone", 0, count("Recent transactions"))
        assertEquals("$how: exactly one Analytics screen", 1, count("Spending by category"))
        assertEquals("$how: Analytics trend section present", 1, count("Spending trend"))
    }

    @Test fun insightCardReplacesTheMonthlySpendingCard() {
        showHome()
        rule.onAllNodesWithTag("spend_insight").assertCountEquals(1)
        assertEquals("old monthly card heading", 0, countContaining("Spent in "))
        assertEquals("old daily average stat", 0, count("Daily average"))
        assertEquals("old net stat", 0, count("Net this month"))
    }

    @Test fun whereItWentIsGoneAndRecentTransactionsFollowIncomeVsExpenses() {
        showHome()
        assertEquals(0, count("Where it went"))
        assertEquals(1, count("Recent transactions"))
        assertEquals(1, count("Income vs expenses"))
        val chart = y("Income vs expenses")
        val recent = y("Recent transactions")
        assertTrue("Recent transactions ($recent) must sit below Income vs expenses ($chart)", recent > chart)
        val subs = y("Subscriptions")
        val insight = rule.onNodeWithTag("spend_insight").fetchSemanticsNode().positionInRoot.y
        assertTrue("insight card ($insight) sits above the shortcuts ($subs)", insight < subs)
        assertTrue("shortcuts ($subs) sit above Income vs expenses ($chart)", subs < chart)
    }

    @Test fun viewAnalyticsLinkAndAnalyticsTabOpenTheSameScreen() {
        showHome()
        rule.onNodeWithText("View Analytics \u2192").performScrollTo().performClick()
        assertOnAnalytics("View Analytics link")

        rule.openTab("Home")
        rule.waitForText("Recent transactions")
        rule.openTab("Analytics")
        assertOnAnalytics("Analytics tab")
    }

    @Test fun insightCardOpensAnalyticsToo() {
        showHome()
        rule.onNodeWithTag("spend_insight").performClick()
        assertOnAnalytics("insight card")
    }
}

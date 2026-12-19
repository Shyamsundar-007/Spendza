package com.spendza.app

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onAllNodes
import androidx.compose.ui.test.hasText as matcherHasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick

fun ComposeTestRule.waitForText(text: String, timeoutMs: Long = 20_000) =
    waitUntil(timeoutMs) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

fun ComposeTestRule.waitForDesc(desc: String, timeoutMs: Long = 20_000) =
    waitUntil(timeoutMs) { onAllNodesWithContentDescription(desc).fetchSemanticsNodes().isNotEmpty() }

/** First launch shows onboarding; later launches go straight to Home (recognised by the Settings gear). */
fun ComposeTestRule.startIfOnboarding() {
    waitUntil(30_000) {
        onAllNodesWithText("Start").fetchSemanticsNodes().isNotEmpty() ||
            onAllNodesWithContentDescription("Settings").fetchSemanticsNodes().isNotEmpty()
    }
    if (onAllNodesWithText("Start").fetchSemanticsNodes().isNotEmpty()) {
        onNodeWithText("Start").performClick()
        waitForDesc("Settings")
    }
}

fun ComposeTestRule.openTab(label: String) {
    onAllNodes(matcherHasText(label) and hasClickAction()).onFirst().performClick()
}

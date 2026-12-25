package com.spendza.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText as matcherHasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule

fun ComposeTestRule.waitForText(text: String, timeoutMs: Long = 20_000) {
    try {
        waitUntil(timeoutMs) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: ComposeTimeoutException) {
        throw AssertionError("'$text' did not appear. On screen: ${screenDump()}", e)
    }
}

/** Every text and description currently in the semantics tree, for failure messages. */
fun ComposeTestRule.screenDump(): String =
    onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes().flatMap { n ->
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            listOfNotNull(n.config.getOrNull(SemanticsProperties.EditableText)?.text?.let { "input=$it" })
    }.joinToString(" | ").take(1500)

fun ComposeTestRule.waitForDesc(desc: String, timeoutMs: Long = 20_000) =
    waitUntil(timeoutMs) { onAllNodesWithContentDescription(desc).fetchSemanticsNodes().isNotEmpty() }

/**
 * First launch shows onboarding; later launches go straight to Home. Home is composed underneath the onboarding
 * overlay, and is visible for a moment before the overlay appears, so "Settings exists" alone does not mean a tap
 * will reach Home. Wait for the stored preference to load, then for the overlay to be completely gone.
 */
fun AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>.startIfOnboarding() {
    val vm = runOnUiThread { ViewModelProvider(activity)[AppViewModel::class.java] }
    waitUntil(30_000) { vm.prefs.value != null }
    if (vm.prefs.value?.onboarded == false) {
        waitForText("Start", 30_000)
        onNodeWithText("Start").performClick()
    }
    waitUntil(30_000) {
        vm.prefs.value?.onboarded == true &&
            onAllNodesWithText("Start").fetchSemanticsNodes().isEmpty() &&
            onAllNodesWithContentDescription("Settings").fetchSemanticsNodes().isNotEmpty()
    }
    waitForIdle()
}

fun ComposeTestRule.openTab(label: String) {
    onAllNodes(matcherHasText(label) and hasClickAction()).onFirst().performClick()
}

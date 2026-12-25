package com.spendza.app

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Typed chat on a real device: follow-up context, survival across activity recreation, and reset on clear. Saves no data. */
@RunWith(AndroidJUnit4::class)
class AssistantChatTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun vm() = ViewModelProvider(rule.activity)[AppViewModel::class.java]

    private fun ask(question: String): String {
        val before = vm().chat.value.size
        // Send stays disabled until the data has loaded; a tap before that is ignored.
        rule.waitForText("Ask about your money", 30_000)
        rule.onNode(hasSetTextAction()).performTextInput(question)
        // The keyboard slides up outside Compose's clock and moves the Send button; close it so the tap cannot miss.
        Espresso.closeSoftKeyboard()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Send").performClick()
        try {
            rule.waitUntil(20_000) { vm().chat.value.size >= before + 2 }
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            throw AssertionError("no reply to '$question': before=$before now=${vm().chat.value.size} screen=${rule.screenDump()}", e)
        }
        rule.waitForIdle()
        return vm().chat.value.last().reply!!.title
    }

    @Test fun followUpsUseContextAndClearingResetsIt() {
        rule.startIfOnboarding()
        rule.openTab("Intelligence")
        rule.waitForText("Financial health", 30_000)
        rule.onAllNodesWithContentDescription("Ask Spendza")[0].performClick()
        rule.waitForDesc("Send")

        assertEquals("Food", ask("How much did I spend on food?"))
        val compared = ask("compare it with last month")
        assertTrue("follow-up lost its category: $compared", compared.startsWith("Food"))

        rule.activityRule.scenario.recreate()
        rule.waitForDesc("Send")
        val after = ask("what about groceries?")
        assertTrue("context lost after recreation: $after", after.startsWith("Groceries"))

        rule.onNodeWithContentDescription("Clear conversation").performClick()
        rule.waitUntil(10_000) { vm().chat.value.isEmpty() }
        assertEquals("Compare what?", ask("compare it"))
    }
}

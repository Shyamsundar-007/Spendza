package com.spendza.app

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Run alone in a fresh process: hides the database key, opens the app, then puts the key back. */
@RunWith(AndroidJUnit4::class)
class RecoveryScreenTest {
    @get:Rule val rule = createEmptyComposeRule()

    @Test fun anUnreadableDatabaseShowsRecoveryInsteadOfCrashing() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("phase") == "locked")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val key = File(ctx.noBackupFilesDir, "spendza.db.key")
        val hidden = File(key.path + ".test")
        val before = ctx.getDatabasePath("spendza.db").readBytes()
        check(key.renameTo(hidden))
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                rule.waitUntil(20_000) { rule.onAllNodesWithText("can't open your data", substring = true).fetchSemanticsNodes().isNotEmpty() }
            }
            check(before.contentEquals(ctx.getDatabasePath("spendza.db").readBytes())) { "the database changed" }
        } finally {
            check(hidden.renameTo(key))
        }
    }
}

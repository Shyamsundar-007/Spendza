package com.spendza.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendza.app.data.DbVault
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Used by scripts/upgrade-check.sh to compare rows: writes a readable copy inside the app's private storage. */
@RunWith(AndroidJUnit4::class)
class DbExportTest {
    @Test fun export() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("export") == "true")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        DbVault.exportPlaintext(ctx, "spendza.db", File(ctx.filesDir, "export.db"))
    }
}

package com.spendza.app

import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spendza.app.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Two runs, driven by emulator-checks.sh. The first kills the process after restore() has deleted and re-inserted
 * everything but before it commits. The second checks that the database still holds exactly the earlier records.
 */
@RunWith(AndroidJUnit4::class)
class InterruptedRestoreTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val marker = File(ctx.filesDir, "interrupted-restore.json")
    private val phase get() = InstrumentationRegistry.getArguments().getString("phase")
    private val repo get() = Repository(AppDatabase.get(ctx))

    @Test fun killDuringRestore() {
        assumeTrue(phase == "kill")
        runBlocking {
            val json = repo.backupJson()
            marker.writeText(json)
            val killer = object : AbstractList<BudgetEntity>() {
                override val size = 1
                override fun get(index: Int): BudgetEntity { Process.killProcess(Process.myPid()); Thread.sleep(10_000); error("unreachable") }
            }
            repo.restore(BackupData(BackupCodec.decode(json).categories, emptyList(), killer, emptyList()))
        }
    }

    @Test fun dataIsIntactAfterwards() {
        assumeTrue(phase == "verify")
        val before = BackupCodec.decode(marker.readText())
        assertEquals(before, runBlocking { BackupCodec.decode(repo.backupJson()) })
        marker.delete()
    }
}
